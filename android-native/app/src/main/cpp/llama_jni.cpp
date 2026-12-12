#include <jni.h>
#include <android/log.h>
#include <llama.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>
#include <unistd.h>

#define TAG "CHASE-LLAMA"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static llama_model *g_model = nullptr;
static llama_context *g_context = nullptr;
static std::mutex g_mutex;
static std::atomic<bool> g_cancel{false};
static bool g_backend_ready = false;

static void throw_java(JNIEnv *env, const char *message) {
    jclass type = env->FindClass("java/lang/IllegalStateException");
    if (type) env->ThrowNew(type, message);
}

static std::string jstring_to_utf8(JNIEnv *env, jstring value) {
    if (!value) return {};
    const jsize length = env->GetStringLength(value);
    const jchar *chars = env->GetStringChars(value, nullptr);
    if (!chars) return {};
    std::string result;
    result.reserve(static_cast<size_t>(length) * 3);
    for (jsize i = 0; i < length; ++i) {
        uint32_t cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < length) {
            const uint32_t low = chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (low - 0xDC00);
                ++i;
            }
        }
        if (cp <= 0x7F) result.push_back(static_cast<char>(cp));
        else if (cp <= 0x7FF) {
            result.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            result.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp <= 0xFFFF) {
            result.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            result.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            result.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            result.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            result.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            result.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            result.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    env->ReleaseStringChars(value, chars);
    return result;
}

static size_t complete_utf8_prefix(const std::string &bytes) {
    size_t i = 0;
    while (i < bytes.size()) {
        const unsigned char lead = static_cast<unsigned char>(bytes[i]);
        size_t width = 0;
        if (lead <= 0x7F) width = 1;
        else if ((lead & 0xE0) == 0xC0) width = 2;
        else if ((lead & 0xF0) == 0xE0) width = 3;
        else if ((lead & 0xF8) == 0xF0) width = 4;
        else { ++i; continue; }
        if (i + width > bytes.size()) break;
        bool valid = true;
        for (size_t j = 1; j < width; ++j) {
            if ((static_cast<unsigned char>(bytes[i + j]) & 0xC0) != 0x80) { valid = false; break; }
        }
        if (!valid) { ++i; continue; }
        i += width;
    }
    return i;
}

static jstring utf8_to_jstring(JNIEnv *env, const std::string &bytes) {
    std::vector<jchar> utf16;
    utf16.reserve(bytes.size());
    for (size_t i = 0; i < bytes.size();) {
        const unsigned char lead = static_cast<unsigned char>(bytes[i]);
        uint32_t codepoint = 0;
        size_t width = 0;
        if (lead <= 0x7F) { codepoint = lead; width = 1; }
        else if ((lead & 0xE0) == 0xC0) { codepoint = lead & 0x1F; width = 2; }
        else if ((lead & 0xF0) == 0xE0) { codepoint = lead & 0x0F; width = 3; }
        else if ((lead & 0xF8) == 0xF0) { codepoint = lead & 0x07; width = 4; }
        else { ++i; continue; }
        if (i + width > bytes.size()) break;
        for (size_t j = 1; j < width; ++j) {
            codepoint = (codepoint << 6) | (static_cast<unsigned char>(bytes[i + j]) & 0x3F);
        }
        if (codepoint <= 0xFFFF) utf16.push_back(static_cast<jchar>(codepoint));
        else if (codepoint <= 0x10FFFF) {
            codepoint -= 0x10000;
            utf16.push_back(static_cast<jchar>(0xD800 + (codepoint >> 10)));
            utf16.push_back(static_cast<jchar>(0xDC00 + (codepoint & 0x3FF)));
        }
        i += width;
    }
    return env->NewString(utf16.data(), static_cast<jsize>(utf16.size()));
}

static bool decode_tokens(const std::vector<llama_token> &tokens, llama_pos start) {
    if (!g_context || tokens.empty()) return false;
    const int32_t batch_limit = static_cast<int32_t>(llama_n_batch(g_context));
    for (size_t offset = 0; offset < tokens.size(); offset += static_cast<size_t>(batch_limit)) {
        if (g_cancel.load()) return false;
        const size_t count = std::min(static_cast<size_t>(batch_limit), tokens.size() - offset);
        std::vector<llama_pos> positions(count);
        std::vector<int32_t> sequence_counts(count, 1);
        std::vector<llama_seq_id> sequence_ids(count, 0);
        std::vector<llama_seq_id *> sequence_ptrs(count);
        std::vector<int8_t> logits(count, 0);
        for (size_t i = 0; i < count; ++i) {
            positions[i] = start + static_cast<llama_pos>(offset + i);
            sequence_ptrs[i] = &sequence_ids[i];
        }
        logits[count - 1] = 1;

        llama_batch batch{};
        batch.n_tokens = static_cast<int32_t>(count);
        batch.token = const_cast<llama_token *>(tokens.data() + offset);
        batch.embd = nullptr;
        batch.pos = positions.data();
        batch.n_seq_id = sequence_counts.data();
        batch.seq_id = sequence_ptrs.data();
        batch.logits = logits.data();

        if (llama_decode(g_context, batch) != 0) return false;
    }
    return true;
}

extern "C" JNIEXPORT jstring JNICALL
Java_ai_chase_assistant_LlamaCppEngine_nativeLoad(JNIEnv *env, jobject, jstring jpath, jint context_size, jint requested_threads) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const std::string path = jstring_to_utf8(env, jpath);
    if (path.empty()) return env->NewStringUTF("A modell elérési útja üres vagy nem olvasható.");

    if (g_context) { llama_free(g_context); g_context = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }

    if (!g_backend_ready) {
        llama_backend_init();
        g_backend_ready = true;
    }

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0; // CPU-safe baseline; GPU offload can be enabled per backend later.
    g_model = llama_model_load_from_file(path.c_str(), model_params);
    if (!g_model) return env->NewStringUTF("A llama.cpp nem tudta betölteni a modellt. Ellenőrizd a modell architektúráját és a szabad memóriát.");

    const long online = sysconf(_SC_NPROCESSORS_ONLN);
    const int threads = std::max(1, std::min(static_cast<int>(online > 0 ? online : 2), static_cast<int>(std::max(1, requested_threads))));
    llama_context_params context_params = llama_context_default_params();
    context_params.n_ctx = static_cast<uint32_t>(std::max(512, std::min(8192, static_cast<int>(context_size))));
    context_params.n_batch = 256;
    context_params.n_ubatch = 128;
    context_params.n_threads = threads;
    context_params.n_threads_batch = threads;
    g_context = llama_init_from_model(g_model, context_params);
    if (!g_context) {
        llama_model_free(g_model);
        g_model = nullptr;
        return env->NewStringUTF("A modell betöltődött, de a futtatási környezet inicializálása nem sikerült. Próbálj kisebb kontextust vagy modellt.");
    }
    g_cancel.store(false);
    return env->NewStringUTF("");
}

extern "C" JNIEXPORT jstring JNICALL
Java_ai_chase_assistant_LlamaCppEngine_nativeGenerate(JNIEnv *env, jobject, jstring jprompt, jstring jsystem_instruction, jobjectArray jhistory_roles, jobjectArray jhistory_contents, jobject callback, jint max_tokens) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_cancel.store(false);
    if (!g_model || !g_context) {
        throw_java(env, "Nincs betöltött helyi modell.");
        return nullptr;
    }
    const std::string user_prompt = jstring_to_utf8(env, jprompt);
    const std::string skill_instruction = jstring_to_utf8(env, jsystem_instruction);
    if (user_prompt.empty()) {
        throw_java(env, "Az üzenet nem olvasható vagy üres.");
        return nullptr;
    }

    std::vector<std::string> history_roles;
    std::vector<std::string> history_contents;
    if (jhistory_roles && jhistory_contents) {
        const jsize role_count = env->GetArrayLength(jhistory_roles);
        const jsize content_count = env->GetArrayLength(jhistory_contents);
        const jsize count = std::min<jsize>(12, std::min(role_count, content_count));
        history_roles.reserve(static_cast<size_t>(count));
        history_contents.reserve(static_cast<size_t>(count));
        for (jsize i = 0; i < count; ++i) {
            auto role_value = static_cast<jstring>(env->GetObjectArrayElement(jhistory_roles, i));
            auto content_value = static_cast<jstring>(env->GetObjectArrayElement(jhistory_contents, i));
            if (!role_value || !content_value) continue;
            const std::string role = jstring_to_utf8(env, role_value);
            const std::string content = jstring_to_utf8(env, content_value);
            if (role == "user" || role == "assistant") {
                history_roles.push_back(role);
                history_contents.push_back(content);
            }
            env->DeleteLocalRef(role_value);
            env->DeleteLocalRef(content_value);
        }
    }

    std::vector<llama_chat_message> messages;
    messages.reserve(history_roles.size() + 2);
    std::string system_content = "You are CHASE, a helpful, honest, thoughtful AI assistant. Answer clearly and naturally.";
    if (!skill_instruction.empty()) system_content += "\\n\\nActive skill instructions:\\n" + skill_instruction.substr(0, 6000);
    messages.push_back({"system", system_content.c_str()});
    for (size_t i = 0; i < history_roles.size(); ++i) {
        messages.push_back({history_roles[i].c_str(), history_contents[i].c_str()});
    }
    messages.push_back({"user", user_prompt.c_str()});
    const char *chat_template = llama_model_chat_template(g_model, nullptr);
    std::string formatted;
    if (chat_template) {
        std::vector<char> buffer(16384);
        int32_t length = llama_chat_apply_template(chat_template, messages.data(), static_cast<int32_t>(messages.size()), true, buffer.data(), static_cast<int32_t>(buffer.size()));
        if (length < 0) {
            throw_java(env, "A modell chat sablonjának feldolgozása sikertelen.");
            return nullptr;
        }
        if (static_cast<size_t>(length) >= buffer.size()) {
            buffer.resize(static_cast<size_t>(length) + 1);
            length = llama_chat_apply_template(chat_template, messages.data(), static_cast<int32_t>(messages.size()), true, buffer.data(), static_cast<int32_t>(buffer.size()));
            if (length < 0 || static_cast<size_t>(length) >= buffer.size()) {
                throw_java(env, "A modell chat sablonja túl nagy.");
                return nullptr;
            }
        }
        formatted.assign(buffer.data(), static_cast<size_t>(length));
    } else {
        formatted = "System: You are CHASE, a helpful AI assistant.\n";
        for (size_t i = 0; i < history_roles.size(); ++i) formatted += history_roles[i] + ": " + history_contents[i] + "\n";
        formatted += "User: " + user_prompt + "\nAssistant:";
    }

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    std::vector<llama_token> prompt_tokens(formatted.size() + 32);
    int32_t token_count = llama_tokenize(vocab, formatted.c_str(), static_cast<int32_t>(formatted.size()),
                                         prompt_tokens.data(), static_cast<int32_t>(prompt_tokens.size()), true, false);
    if (token_count < 0) {
        prompt_tokens.resize(static_cast<size_t>(-token_count));
        token_count = llama_tokenize(vocab, formatted.c_str(), static_cast<int32_t>(formatted.size()),
                                     prompt_tokens.data(), static_cast<int32_t>(prompt_tokens.size()), true, false);
    }
    if (token_count <= 0 || static_cast<uint32_t>(token_count + 16) >= llama_n_ctx(g_context)) {
        throw_java(env, "A kérés túl hosszú ehhez a modell-kontextushoz.");
        return nullptr;
    }
    prompt_tokens.resize(static_cast<size_t>(token_count));
    llama_memory_clear(llama_get_memory(g_context), false);
    if (!decode_tokens(prompt_tokens, 0)) {
        if (g_cancel.load()) return env->NewStringUTF("[Generálás megszakítva]");
        throw_java(env, "A modell nem tudta feldolgozni a promptot.");
        return nullptr;
    }

    jclass callback_class = callback ? env->GetObjectClass(callback) : nullptr;
    jmethodID on_token_method = callback_class ? env->GetMethodID(callback_class, "onToken", "(Ljava/lang/String;)V") : nullptr;
    if (!on_token_method) {
        throw_java(env, "A token callback nem érhető el.");
        return nullptr;
    }

    llama_sampler_chain_params sampler_params = llama_sampler_chain_default_params();
    llama_sampler *sampler = llama_sampler_chain_init(sampler_params);
    if (!sampler) {
        throw_java(env, "A mintavételező inicializálása sikertelen.");
        return nullptr;
    }
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.90f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.75f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string output;
    std::string pending_utf8;
    llama_pos position = token_count;
    const int limit = std::max(1, std::min(1024, static_cast<int>(max_tokens)));
    for (int step = 0; step < limit && !g_cancel.load(); ++step) {
        const llama_token token = llama_sampler_sample(sampler, g_context, -1);
        llama_sampler_accept(sampler, token);
        if (llama_vocab_is_eog(vocab, token)) break;

        std::vector<char> piece(256);
        int32_t piece_size = llama_token_to_piece(vocab, token, piece.data(), static_cast<int32_t>(piece.size()), 0, false);
        if (piece_size < 0) {
            piece.resize(static_cast<size_t>(-piece_size) + 1);
            piece_size = llama_token_to_piece(vocab, token, piece.data(), static_cast<int32_t>(piece.size()), 0, false);
        }
        if (piece_size > 0) {
            const std::string piece_bytes(piece.data(), static_cast<size_t>(piece_size));
            output.append(piece_bytes);
            pending_utf8.append(piece_bytes);
            const size_t safe_length = complete_utf8_prefix(pending_utf8);
            if (safe_length > 0) {
                const std::string safe_chunk = pending_utf8.substr(0, safe_length);
                pending_utf8.erase(0, safe_length);
                jstring chunk = utf8_to_jstring(env, safe_chunk);
                if (chunk) {
                    env->CallVoidMethod(callback, on_token_method, chunk);
                    env->DeleteLocalRef(chunk);
                }
                if (env->ExceptionCheck()) break;
            }
        }

        if (position + 1 >= static_cast<llama_pos>(llama_n_ctx(g_context))) break;
        std::vector<llama_token> next{token};
        if (!decode_tokens(next, position)) break;
        ++position;
    }
    if (!env->ExceptionCheck() && !pending_utf8.empty()) {
        const size_t final_length = complete_utf8_prefix(pending_utf8);
        const std::string final_safe = pending_utf8.substr(0, final_length);
        jstring final_chunk = final_safe.empty() ? nullptr : utf8_to_jstring(env, final_safe);
        if (final_chunk) {
            env->CallVoidMethod(callback, on_token_method, final_chunk);
            env->DeleteLocalRef(final_chunk);
        }
    }
    llama_sampler_free(sampler);
    if (env->ExceptionCheck()) return nullptr;
    if (g_cancel.load()) output += "\n[Generálás megszakítva]";
    return utf8_to_jstring(env, output);
}

extern "C" JNIEXPORT void JNICALL
Java_ai_chase_assistant_LlamaCppEngine_nativeCancel(JNIEnv *, jobject) {
    g_cancel.store(true);
}

extern "C" JNIEXPORT void JNICALL
Java_ai_chase_assistant_LlamaCppEngine_nativeUnload(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_cancel.store(true);
    if (g_context) { llama_free(g_context); g_context = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
}
