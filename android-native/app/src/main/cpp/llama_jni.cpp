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
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    if (!path) return nullptr;

    if (g_context) { llama_free(g_context); g_context = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }

    if (!g_backend_ready) {
        llama_backend_init();
        g_backend_ready = true;
    }

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0; // CPU-safe baseline; GPU offload can be enabled per backend later.
    g_model = llama_model_load_from_file(path, model_params);
    env->ReleaseStringUTFChars(jpath, path);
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
Java_ai_chase_assistant_LlamaCppEngine_nativeGenerate(JNIEnv *env, jobject, jstring jprompt, jint max_tokens) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_cancel.store(false);
    if (!g_model || !g_context) {
        throw_java(env, "Nincs betöltött helyi modell.");
        return nullptr;
    }
    const char *prompt_chars = env->GetStringUTFChars(jprompt, nullptr);
    if (!prompt_chars) return nullptr;
    const std::string user_prompt(prompt_chars);
    env->ReleaseStringUTFChars(jprompt, prompt_chars);

    const llama_chat_message messages[] = {
        {"system", "You are CHASE, a helpful, honest, thoughtful AI assistant. Answer clearly and naturally."},
        {"user", user_prompt.c_str()}
    };
    const char *chat_template = llama_model_chat_template(g_model, nullptr);
    std::string formatted;
    if (chat_template) {
        std::vector<char> buffer(16384);
        int32_t length = llama_chat_apply_template(chat_template, messages, 2, true, buffer.data(), static_cast<int32_t>(buffer.size()));
        if (length < 0) {
            throw_java(env, "A modell chat sablonjának feldolgozása sikertelen.");
            return nullptr;
        }
        if (static_cast<size_t>(length) >= buffer.size()) {
            buffer.resize(static_cast<size_t>(length) + 1);
            length = llama_chat_apply_template(chat_template, messages, 2, true, buffer.data(), static_cast<int32_t>(buffer.size()));
            if (length < 0 || static_cast<size_t>(length) >= buffer.size()) {
                throw_java(env, "A modell chat sablonja túl nagy.");
                return nullptr;
            }
        }
        formatted.assign(buffer.data(), static_cast<size_t>(length));
    } else {
        formatted = "System: You are CHASE, a helpful AI assistant.\nUser: " + user_prompt + "\nAssistant:";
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

    llama_sampler_chain_params sampler_params = llama_sampler_chain_default_params();
    llama_sampler *sampler = llama_sampler_chain_init(sampler_params);
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.90f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.75f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string output;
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
        if (piece_size > 0) output.append(piece.data(), static_cast<size_t>(piece_size));

        if (position + 1 >= static_cast<llama_pos>(llama_n_ctx(g_context))) break;
        std::vector<llama_token> next{token};
        if (!decode_tokens(next, position)) break;
        ++position;
    }
    llama_sampler_free(sampler);
    if (g_cancel.load()) output += "\n[Generálás megszakítva]";
    return env->NewStringUTF(output.c_str());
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
