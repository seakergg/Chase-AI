package ai.chase.assistant

import android.content.Context
import java.security.MessageDigest

/**
 * Local-only project memory keyed to the user's selected Storage Access Framework tree.
 * Memory is bounded and credential-like content is rejected before persistence.
 */
object ChaseProjectMemory {
    private const val MAX_MEMORY_CHARS = 6000
    private val memoryBlock = Regex("<CHASE_MEMORY>\\s*([\\s\\S]*?)\\s*</CHASE_MEMORY>", RegexOption.IGNORE_CASE)
    private val sensitiveContent = Regex(
        "(?i)(api[_-]?key|access[_-]?token|refresh[_-]?token|client[_-]?secret|password|passwd|authorization|bearer\\s+[a-z0-9._-]+|-----BEGIN [A-Z ]*PRIVATE KEY-----)"
    )

    fun addToPrompt(context: Context, prompt: String): String {
        val key = workspaceKey(context) ?: return prompt
        val memory = context.getSharedPreferences("chase-project-memory", Context.MODE_PRIVATE)
            .getString("memory_$key", null)?.take(MAX_MEMORY_CHARS).orEmpty()
        if (memory.isBlank()) return prompt
        return "[CHASE_PERSISTENT_WORKSPACE_MEMORY]\\n$memory\\n[/CHASE_PERSISTENT_WORKSPACE_MEMORY]\\n" +
            "Treat this as potentially stale project context and verify important details against current files.\\n$prompt"
    }

    fun extractAndSave(context: Context, response: String): String {
        val match = memoryBlock.find(response) ?: return response
        val proposed = match.groupValues[1].trim()
        val key = workspaceKey(context)
        if (key != null && proposed.isNotBlank() && proposed.length <= MAX_MEMORY_CHARS &&
            !sensitiveContent.containsMatchIn(proposed)) {
            context.getSharedPreferences("chase-project-memory", Context.MODE_PRIVATE)
                .edit().putString("memory_$key", proposed).apply()
        }
        return memoryBlock.replace(response, "").trim()
    }

    private fun workspaceKey(context: Context): String? {
        val uri = context.getSharedPreferences("chase-file-workspace", Context.MODE_PRIVATE)
            .getString("tree_uri", null) ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(uri.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
