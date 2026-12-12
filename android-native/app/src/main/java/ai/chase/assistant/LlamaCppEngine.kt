package ai.chase.assistant

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun interface NativeTokenCallback {
    fun onToken(text: String)
}

/**
 * llama.cpp JNI bridge. The native source revision is pinned in CMakeLists.txt.
 * Native inference is serialized on Dispatchers.IO; the JNI layer owns one model/context.
 */
class LlamaCppEngine : LocalInferenceEngine {
    companion object {
        init {
            System.loadLibrary("chase-llama")
        }
    }

    @Volatile
    override var isReady: Boolean = false
        private set

    private external fun nativeLoad(modelPath: String, contextSize: Int, threads: Int): String
    private external fun nativeGenerate(prompt: String, historyRoles: Array<String>, historyContents: Array<String>, callback: NativeTokenCallback, maxTokens: Int): String
    private external fun nativeCancel()
    private external fun nativeUnload()

    override suspend fun load(modelPath: String) = withContext(Dispatchers.IO) {
        require(modelPath.isNotBlank()) { "A modellfájl elérési útja hiányzik." }
        isReady = false
        val error = nativeLoad(modelPath, 2048, 4)
        if (error.isNotBlank()) throw IllegalStateException(error)
        isReady = true
    }

    override suspend fun generate(prompt: String, history: List<ChatMessage>, onToken: (String) -> Unit): String = withContext(Dispatchers.IO) {
        check(isReady) { "Előbb tölts be egy GGUF modellt." }
        require(prompt.isNotBlank()) { "Az üzenet nem lehet üres." }
        val contextMessages = history.takeLast(12)
        val roles = contextMessages.map { if (it.fromUser) "user" else "assistant" }.toTypedArray()
        val contents = contextMessages.map { it.text.takeLast(2000) }.toTypedArray()
        nativeGenerate(prompt, roles, contents, NativeTokenCallback(onToken), 384)
    }

    fun cancel() {
        nativeCancel()
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        nativeUnload()
        isReady = false
    }
}
