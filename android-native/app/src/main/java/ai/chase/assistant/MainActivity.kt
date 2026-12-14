package ai.chase.assistant

import android.app.Activity
import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.content.Intent
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.documentfile.provider.DocumentFile
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChatMessage(val fromUser: Boolean, val text: String)

private data class CodeExportBlock(val extension: String, val source: String)

private fun parseYoloPythonBlock(text: String): String? {
    val match = Regex("""<CHASE_PYTHON>\s*([\s\S]*?)\s*</CHASE_PYTHON>""").find(text) ?: return null
    return match.groupValues[1].takeIf { it.isNotBlank() && it.length <= 24000 }
}

private fun requestedCountLimit(text: String): Int? {
    if (!Regex("(?i)számolj\\s+el").containsMatchIn(text)) return null
    if (Regex("(?i)(ezerig|1000\\s*-?ig)").containsMatchIn(text)) return 1000
    val number = Regex("(?i)(\\d{1,4})\\s*-?ig").find(text)?.groupValues?.get(1)?.toIntOrNull()
    return number?.takeIf { it in 1..1000 }
}


private fun firstCodeExportBlock(text: String): CodeExportBlock? {
    val match = Regex("""```([A-Za-z0-9_+#.-]*)[ \t]*\r?\n([\s\S]*?)```""").find(text) ?: return null
    val language = match.groupValues[1].lowercase()
    val extension = when (language) {
        "kt", "kotlin" -> "kt"
        "java" -> "java"
        "py", "python" -> "py"
        "js", "javascript", "jsx" -> "js"
        "ts", "typescript", "tsx" -> "ts"
        "dart" -> "dart"
        "html" -> "html"
        "css" -> "css"
        "json" -> "json"
        "xml" -> "xml"
        "yaml", "yml" -> "yml"
        "sql" -> "sql"
        "sh", "bash" -> "sh"
        "c" -> "c"
        "cpp", "c++" -> "cpp"
        "cs", "csharp" -> "cs"
        "go" -> "go"
        "rs", "rust" -> "rs"
        "diff", "patch" -> "patch"
        else -> "txt"
    }
    val source = match.groupValues[2].trimEnd()
    return source.takeIf { it.isNotBlank() }?.let { CodeExportBlock(extension, it) }
}


private data class YoloFileChange(val path: String, val content: String)

private fun parseYoloFileChanges(response: String): List<YoloFileChange> {
    val pattern = Regex("""<CHASE_FILE\s+path="([^"]+)">\r?\n([\s\S]*?)</CHASE_FILE>""")
    val matches = pattern.findAll(response).toList()
    require(matches.size <= 10) { "YOLO módban egyszerre legfeljebb 10 fájl módosítható." }
    val changes = matches.map { match ->
        val path = match.groupValues[1].trim()
        val content = match.groupValues[2].trimEnd('\r', '\n')
        require(path.isNotBlank() && path.length <= 180) { "Érvénytelen fájlútvonal." }
        require(!path.startsWith("/") && !path.contains('\\') && !path.contains(':') && !path.contains('\u0000')) {
            "Csak relatív, a munkamappán belüli fájlútvonal engedélyezett."
        }
        val parts = path.split('/')
        val fileName = parts.last().lowercase()
        require(parts.all { it.isNotBlank() && it != "." && it != ".." } && parts.none { it == ".chase-backups" || it == ".git" }) {
            "A fájlútvonal kilépne a munkamappából vagy védett mappát érintene."
        }
        require(fileName != ".env" && !fileName.startsWith(".env.") &&
            !fileName.endsWith(".pem") && !fileName.endsWith(".key") &&
            !fileName.endsWith(".p12") && !fileName.endsWith(".jks") &&
            !fileName.endsWith(".keystore") && fileName != "id_rsa") {
            "A YOLO mód nem módosíthat titok- vagy kulcsfájlokat."
        }
        require(content.toByteArray(Charsets.UTF_8).size <= 524288) { "Egy fájl legfeljebb 512 KB lehet." }
        require(!content.contains('\u0000')) { "Bináris fájl nem írható YOLO módban." }
        YoloFileChange(path, content)
    }
    require(matches.map { it.groupValues[1].trim() }.distinct().size == matches.size) {
        "Ugyanaz a fájl többször szerepel a módosítási listában."
    }
    return changes
}

private fun applyYoloFileChanges(context: Context, changes: List<YoloFileChange>): String {
    if (changes.isEmpty()) return "Nincs alkalmazható CHASE_FILE módosítás a válaszban."
    val rootUri = context.getSharedPreferences("chase-file-workspace", Context.MODE_PRIVATE)
        .getString("tree_uri", null)?.let(Uri::parse)
        ?: throw IllegalStateException("YOLO módhoz előbb válassz munkamappát a Fájlok menüben.")
    val root = DocumentFile.fromTreeUri(context, rootUri)
        ?: throw IllegalStateException("A kiválasztott munkamappa már nem érhető el.")
    require(root.canWrite()) { "A kiválasztott munkamappa nem írható." }
    val resolver = context.contentResolver
    val originalContents = mutableMapOf<String, ByteArray>()
    for (change in changes) {
        val parts = change.path.split('/')
        var existingParent: DocumentFile? = root
        for (segment in parts.dropLast(1)) {
            val next = existingParent?.findFile(segment)
            if (next == null) existingParent = null else {
                require(next.isDirectory) { "Az útvonal egyik eleme nem mappa: " + segment }
                existingParent = next
            }
        }
        val existingFile = existingParent?.findFile(parts.last())
        require(existingFile == null || existingFile.isFile) { "A célútvonal nem fájl: " + change.path }
        if (existingFile != null) {
            val bytes = resolver.openInputStream(existingFile.uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("A meglévő fájl nem olvasható: " + change.path)
            require(bytes.size <= 524288) { "A meglévő fájl túl nagy a biztonságos automatikus mentéshez: " + change.path }
            require(!bytes.contains(0.toByte())) { "A meglévő fájl bináris, ezért nem írjuk felül: " + change.path }
            originalContents[change.path] = bytes
        }
    }
    val backupFolder = root.findFile(".chase-backups") ?: root.createDirectory(".chase-backups")
        ?: throw IllegalStateException("A biztonsági mentések mappája nem hozható létre.")
    require(backupFolder.isDirectory) { "A .chase-backups elem nem mappa." }

    var createdCount = 0
    var updatedCount = 0
    val backupNames = mutableListOf<String>()
    for (change in changes) {
        val parts = change.path.split('/')
        var parent = root
        for (segment in parts.dropLast(1)) {
            val existingDirectory = parent.findFile(segment)
            parent = existingDirectory ?: parent.createDirectory(segment)
                ?: throw IllegalStateException("A mappa nem hozható létre: " + segment)
            require(parent.isDirectory) { "Az útvonal egyik eleme nem mappa: " + segment }
        }
        val name = parts.last()
        val existing = parent.findFile(name)
        require(existing == null || existing.isFile) { "A célútvonal nem fájl: " + change.path }
        val originalBytes = originalContents[change.path]
        var backup: DocumentFile? = null
        if (existing != null && originalBytes != null) {
            val backupName = System.currentTimeMillis().toString() + "-" + backupNames.size + "-" + name + ".bak"
            backup = backupFolder.createFile("application/octet-stream", backupName)
                ?: throw IllegalStateException("Nem készíthető biztonsági mentés: " + change.path)
            try {
                resolver.openOutputStream(backup.uri, "wt")?.use { it.write(originalBytes) }
                    ?: throw IllegalStateException("A biztonsági mentés nem írható: " + change.path)
            } catch (error: Exception) {
                backup.delete()
                throw error
            }
            backupNames += backup.name ?: backupName
        }
        val target = existing ?: parent.createFile("text/plain", name)
            ?: throw IllegalStateException("A fájl nem hozható létre: " + change.path)
        try {
            resolver.openOutputStream(target.uri, "wt")?.use {
                it.write(change.content.toByteArray(Charsets.UTF_8))
                it.flush()
            } ?: throw IllegalStateException("A fájl nem írható: " + change.path)
            if (existing == null) createdCount++ else updatedCount++
        } catch (error: Exception) {
            if (originalBytes != null) {
                runCatching { resolver.openOutputStream(target.uri, "wt")?.use { it.write(originalBytes) } }
            } else if (existing == null) {
                runCatching { target.delete() }
            }
            throw error
        }
    }
    val backupNote = if (backupNames.isEmpty()) "Új fájloknál nem kellett mentés." else
        "Biztonsági mentések: .chase-backups/" + backupNames.joinToString()
    return "YOLO mód: " + createdCount + " új és " + updatedCount + " meglévő fájl automatikusan frissítve. " + backupNote
}

data class LocalModel(val uri: Uri, val name: String, val sizeBytes: Long, val privatePath: String)

private class ChatHistoryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("chase-chat-history", Context.MODE_PRIVATE)

    fun load(): List<ChatMessage> = runCatching {
        val saved = prefs.getString("messages", null) ?: return emptyList()
        val array = org.json.JSONArray(saved)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val text = item.optString("text")
                if (text.isNotBlank()) add(ChatMessage(item.optBoolean("fromUser"), text))
            }
        }
    }.getOrDefault(emptyList())

    fun save(messages: List<ChatMessage>) {
        val array = org.json.JSONArray()
        messages.takeLast(200).forEach { message ->
            array.put(org.json.JSONObject()
                .put("fromUser", message.fromUser)
                .put("text", message.text.take(12000)))
        }
        prefs.edit().putString("messages", array.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove("messages").apply()
    }
}

/**
 * Native inference boundary. The UI never pretends that a model is loaded.
 * The llama.cpp/GGUF JNI backend supplies recent conversation turns to the model.
 */
interface LocalInferenceEngine {
    val isReady: Boolean
    suspend fun load(modelPath: String)
    suspend fun generate(prompt: String, history: List<ChatMessage>, systemInstruction: String = "", onToken: (String) -> Unit): String
}


private class ModelLibrary(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("chase-model-library", Context.MODE_PRIVATE)

    fun savedUri(): Uri? = prefs.getString("selected_model_uri", null)?.let(Uri::parse)

    fun remember(uri: Uri, name: String, sizeBytes: Long, privatePath: String) {
        prefs.edit()
            .putString("selected_model_uri", uri.toString())
            .putString("selected_model_name", name)
            .putLong("selected_model_size", sizeBytes)
            .putString("selected_model_path", privatePath)
            .apply()
    }

    fun savedModel(): LocalModel? {
        val uri = savedUri() ?: return null
        val name = prefs.getString("selected_model_name", null) ?: return null
        val path = prefs.getString("selected_model_path", null) ?: return null
        val file = File(path)
        if (!file.isFile || !file.canRead()) return null
        return LocalModel(uri, name, prefs.getLong("selected_model_size", 0L), file.absolutePath)
    }

    suspend fun inspectAndRemember(uri: Uri): LocalModel = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: "Kiválasztott GGUF modell"

        val size = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
            } ?: 0L

        val magic = resolver.openInputStream(uri)?.use { input ->
            ByteArray(4).also { buffer ->
                var offset = 0
                while (offset < buffer.size) {
                    val read = input.read(buffer, offset, buffer.size - offset)
                    if (read < 0) break
                    offset += read
                }
                if (offset != 4) ByteArray(0) else buffer
            }
        } ?: ByteArray(0)

        if (magic.size != 4 || magic[0] != 0x47.toByte() || magic[1] != 0x47.toByte() ||
            magic[2] != 0x55.toByte() || magic[3] != 0x46.toByte()
        ) {
            throw IllegalArgumentException("A kiválasztott fájl nem érvényes GGUF fájl.")
        }

        val modelDirectory = File(appContext.filesDir, "models").apply { mkdirs() }
        val safeName = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
        val target = File(modelDirectory, if (safeName.endsWith(".gguf", ignoreCase = true)) safeName else "$safeName.gguf")
        val temporary = File(modelDirectory, target.name + ".part")
        try {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            } ?: throw IllegalStateException("A modellfájl nem olvasható.")
            val copiedMagic = temporary.inputStream().use { input -> ByteArray(4).also { input.read(it) } }
            if (copiedMagic.size != 4 || copiedMagic[0] != 0x47.toByte() || copiedMagic[1] != 0x47.toByte() ||
                copiedMagic[2] != 0x55.toByte() || copiedMagic[3] != 0x46.toByte()
            ) throw IllegalArgumentException("A másolt fájl GGUF-ellenőrzése sikertelen.")
            if (size > 0L && temporary.length() != size) throw IllegalStateException("A modellfájl másolása nem lett teljes.")
            if (target.exists() && !target.delete()) throw IllegalStateException("A korábbi modellfájl nem cserélhető.")
            if (!temporary.renameTo(target)) throw IllegalStateException("A modell nem menthető az alkalmazás tárhelyére.")
        } catch (error: Exception) {
            temporary.delete()
            throw error
        }

        runCatching {
            resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val model = LocalModel(uri, name, target.length(), target.absolutePath)
        remember(uri, name, target.length(), target.absolutePath)
        model
    }

    suspend fun downloadDefault(onProgress: (Int) -> Unit): LocalModel = withContext(Dispatchers.IO) {
        val fileName = "Qwen2.5-1.5B-Instruct-Q4_K_M.gguf"
        val target = File(appContext.filesDir, "models/$fileName").also { it.parentFile?.mkdirs() }
        val temporary = File(target.parentFile, "$fileName.part")
        val source = URL("https://huggingface.co/bartowski/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/$fileName")
        val connection = (source.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "CHASE-AI-Android")
        }
        try {
            connection.connect()
            if (connection.responseCode !in 200..299) throw IllegalStateException("A modell letöltése sikertelen: HTTP ${connection.responseCode}.")
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var received = 0L
                    var lastPercent = -1
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        received += count
                        if (total > 0) {
                            val percent = ((received * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) { lastPercent = percent; onProgress(percent) }
                        }
                    }
                    output.fd.sync()
                }
            }
            val magic = temporary.inputStream().use { input -> ByteArray(4).also { input.read(it) } }
            if (!magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) throw IllegalStateException("A letöltött fájl nem érvényes GGUF modell.")
            if (total > 0 && temporary.length() != total) throw IllegalStateException("A modell letöltése hiányos.")
            if (target.exists() && !target.delete()) throw IllegalStateException("A régi modell nem cserélhető.")
            if (!temporary.renameTo(target)) throw IllegalStateException("A modell nem menthető az alkalmazás tárhelyére.")
        } catch (error: Exception) {
            temporary.delete()
            throw error
        } finally {
            connection.disconnect()
        }
        val uri = Uri.parse("https://huggingface.co/bartowski/Qwen2.5-1.5B-Instruct-GGUF")
        val model = LocalModel(uri, fileName, target.length(), target.absolutePath)
        remember(uri, fileName, target.length(), target.absolutePath)
        onProgress(100)
        model
    }

    fun forget() {
        prefs.getString("selected_model_path", null)?.let { path -> File(path).delete() }
        savedUri()?.let { uri ->
            runCatching {
                appContext.contentResolver.releasePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        prefs.edit().clear().apply()
    }
}

class MainActivity : ComponentActivity() {
    private val wakeIntentVersion = androidx.compose.runtime.mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ChaseApp(wakeIntentVersion = wakeIntentVersion.intValue) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        wakeIntentVersion.intValue++
    }

    override fun onResume() {
        super.onResume()
        wakeIntentVersion.intValue++
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChaseApp(wakeIntentVersion: Int) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val library = remember { ModelLibrary(context) }
    val history = remember { ChatHistoryStore(context) }
    val pythonRuntime = remember { ChasePythonRuntime(context) }
    val engine = remember { runCatching { LlamaCppEngine() }.getOrNull() }
    val messages = remember {
        mutableStateListOf<ChatMessage>().apply { addAll(history.load()) }
    }
    var selectedModel by remember { mutableStateOf(library.savedModel()) }
    var modelDownloadProgress by remember { mutableStateOf(-1) }
    var modelDownloadAttempted by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("CHASE AI – válassz egy GGUF modellt a helyi futtatáshoz.") }
    var showFiles by remember { mutableStateOf(false) }
    var showGitHub by remember { mutableStateOf(false) }
    var showSkills by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var legalAccepted by remember {
        mutableStateOf(context.getSharedPreferences("chase-legal", Context.MODE_PRIVATE)
            .getString("accepted-version", "") == LegalDocuments.VERSION)
    }
    var showLegalDocument by remember { mutableStateOf("") }
    var termsViewed by remember { mutableStateOf(false) }
    var privacyViewed by remember { mutableStateOf(false) }
    var termsChecked by remember { mutableStateOf(false) }
    var privacyChecked by remember { mutableStateOf(false) }
    var showScreenAutomationPermissionDialog by remember { mutableStateOf(false) }
    var showThinkingAvatar by remember { mutableStateOf(context.getSharedPreferences("chase-ui", Context.MODE_PRIVATE).getBoolean("show-thinking-avatar", true)) }
    var helloWakeEnabled by remember { mutableStateOf(context.getSharedPreferences("chase-wake", Context.MODE_PRIVATE).getBoolean("enabled", false)) }
    var activeSkillId by remember { mutableStateOf("") }
    var activeSkillProjectContext by remember { mutableStateOf("") }
    var pendingCodeExport by remember { mutableStateOf<CodeExportBlock?>(null) }
    var yoloMode by remember {
        mutableStateOf(context.getSharedPreferences("chase-yolo", Context.MODE_PRIVATE).getBoolean("enabled", false))
    }
    var agentContinuationAvailable by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var voiceMode by remember { mutableStateOf(false) }
    var voiceAutoListen by remember { mutableStateOf(false) }
    var voiceListening by remember { mutableStateOf(false) }
    var voiceTurnPending by remember { mutableStateOf(false) }
    var pendingVoiceSend by remember { mutableStateOf(false) }

    val speechRecognizer = remember(context) {
        if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
    }
    val speechRecognitionIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hu-HU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hu-HU")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
    }
    DisposableEffect(speechRecognizer) {
        if (speechRecognizer != null) {
            speechRecognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { status = "Hívásmód: hallgatlak…" }
                override fun onBeginningOfSpeech() { status = "Hívásmód: figyelek…" }
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() { status = "Hívásmód: feldolgozom a beszédet…" }
                override fun onError(error: Int) {
                    voiceListening = false
                    if (voiceMode && voiceAutoListen) status = "A beszédfelismerés megszakadt; újrapróbálom."
                }
                override fun onResults(results: Bundle?) {
                    voiceListening = false
                    val recognized = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (recognized.isNotBlank()) {
                        prompt = recognized
                        voiceTurnPending = true
                        pendingVoiceSend = true
                        status = "Beszéd felismerve, CHASE válaszol…"
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
        onDispose {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
    }
    val startVoiceRecognition: () -> Unit = {
        if (speechRecognizer == null) {
            voiceListening = false
            status = "Ezen az eszközön nem érhető el Android beszédfelismerő szolgáltatás."
        } else {
            voiceListening = true
            runCatching { speechRecognizer.startListening(speechRecognitionIntent) }
                .onFailure { voiceListening = false; status = "A mikrofon nem indítható el." }
        }
    }
    val microphonePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { voiceAutoListen = true; startVoiceRecognition() } else { voiceAutoListen = false; voiceMode = false; status = "A mikrofonengedély nélkül a hangbevitel nem használható." }
    }

    val startHelloWakeService: () -> Unit = {
        runCatching {
            context.startForegroundService(Intent(context, HelloChaseWakeService::class.java))
            context.getSharedPreferences("chase-wake", Context.MODE_PRIVATE).edit().putBoolean("enabled", true).apply()
            helloWakeEnabled = true
            status = "Hello Chase ébresztő elindítva. A mikrofon aktív marad, amíg le nem állítod."
        }.onFailure { status = "A Hello Chase nem indítható: " + (it.message ?: "ismeretlen hiba") }
    }
    val helloWakePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startHelloWakeService()
        else status = "A Hello Chase működéséhez mikrofonengedély szükséges."
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                startHelloWakeService()
            else helloWakePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        } else {
            status = "A Hello Chase ébresztéshez engedélyezd az értesítéseket, hogy a megszólítás után meg tudd nyitni az alkalmazást."
        }
    }

    LaunchedEffect(wakeIntentVersion) {
        val wakePrefs = context.getSharedPreferences("chase-wake", Context.MODE_PRIVATE)
        helloWakeEnabled = wakePrefs.getBoolean("enabled", false)
        if (wakePrefs.getBoolean("triggered", false)) {
            wakePrefs.edit().remove("triggered").apply()
            context.stopService(Intent(context, HelloChaseWakeService::class.java))
            wakePrefs.edit().putBoolean("enabled", false).apply()
            helloWakeEnabled = false
            voiceMode = true
            voiceAutoListen = true
            delay(700)
            startVoiceRecognition()
            status = "Hello Chase aktiválva · mondd, miben segíthetek."
        }
    }

    var ttsReady by remember { mutableStateOf(false) }
    val ttsHolder = remember { arrayOfNulls<TextToSpeech>(1) }
    val tts = remember {
        TextToSpeech(context) { result ->
            ttsReady = result == TextToSpeech.SUCCESS
            if (result == TextToSpeech.SUCCESS) {
                ttsHolder[0]?.setLanguage(Locale.forLanguageTag("hu-HU"))
                ttsHolder[0]?.setSpeechRate(1.0f)
            }
        }
    }
    SideEffect { ttsHolder[0] = tts }
    val speechBuffer = remember { StringBuilder() }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                status = "PDF szövegének feldolgozása…"
                busy = true
                try {
                    val pdfText = withContext(Dispatchers.IO) { PdfTextReader.extract(context, uri) }
                    require(pdfText.isNotBlank()) { "A PDF-ben nem található kijelölhető szöveg. A szkennelt PDF-hez OCR szükséges." }
                    messages.add(ChatMessage(false, "PDF felolvasása elindult. A teljes dokumentumot a beszédmotor olvassa fel."))
                    if (!ttsReady) throw IllegalStateException("A magyar beszédmotor még nem áll készen.")
                    tts.stop()
                    pdfText.chunked(2800).forEachIndexed { index, part ->
                        tts.speak(part, if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "chase-pdf-$index")
                    }
                    voiceMode = true
                    status = "A PDF felolvasása folyamatban. A Leállítás gombbal megszakítható."
                } catch (error: Exception) {
                    status = error.message ?: "A PDF felolvasása nem sikerült."
                } finally { busy = false }
            }
        }
    }
    DisposableEffect(tts) {
        onDispose { tts.stop(); tts.shutdown() }
    }


    val submitPrompt: () -> Unit = {
                                    agentContinuationAvailable = false

                                    val text = prompt.trim()
                                    if (voiceMode) voiceTurnPending = true
                                    prompt = ""
                                    messages.add(ChatMessage(true, text))
                                    busy = true
                                    generating = true
                                    scope.launch {
                                        try {
                                            val countLimit = requestedCountLimit(text)
                                            if (countLimit != null) {
                                                val countText = (1..countLimit).joinToString(", ")
                                                messages.add(ChatMessage(false, countText))
                                                if (voiceMode && ttsReady) {
                                                    tts.stop()
                                                    countText.chunked(180).forEachIndexed { index, part ->
                                                        tts.speak(part, if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "chase-count-$index")
                                                    }
                                                }
                                                status = "Számlálás kész: 1-től $countLimit-ig, kihagyás nélkül."
                                                return@launch
                                            }
                                            val activeEngine = engine
                                                ?: throw IllegalStateException("A natív AI-motor nem tölthető be.")
                                            if (!activeEngine.isReady) throw IllegalStateException("Nincs betöltött helyi modell. Válassz egy érvényes GGUF-fájlt.")
                                            val priorMessages = messages.dropLast(1).toList()
                                            val assistantIndex = messages.size
                                            messages.add(ChatMessage(false, ""))
                                            val mainHandler = Handler(Looper.getMainLooper())
                                            val baseInstruction = ChaseSkills.all.firstOrNull { it.id == activeSkillId }?.systemInstruction.orEmpty()
                                            val screenAutomationInstruction = if (BuildConfig.SCREEN_AUTOMATION_ENABLED) """
You also have bounded Python screen automation. For a requested screen task, emit one <CHASE_PYTHON> block using only screen(), tap(x,y), type_text(text), back(), wait(seconds), continue_task(), print(...), and range(n) (capped at 40). screen() returns visible non-password UI text and clickable element center coordinates. Inspect screen() before tapping; call continue_task() before each action. Never read or fill password, passcode, OTP, recovery-code or payment fields. For OAuth, open the official provider flow and let the user enter credentials and complete MFA; continue only after the user authenticates. Never bypass consent, CAPTCHA, MFA, permission prompts or security checks. Stop and ask the user if a credential, decision, or irreversible/security-sensitive action is needed. No more than 40 actions per run.
""" else "Screen automation is not available in this Standard edition. Do not emit CHASE_PYTHON tasks; use the file-workspace tools only."
                                            val yoloInstruction = if (activeSkillId == "programming" && yoloMode) """
YOLO MODE IS ENABLED BY THE USER. When you need to change project files, emit each complete replacement as exactly <CHASE_FILE path="relative/path"> followed by the full UTF-8 text content and </CHASE_FILE>. Do not wrap these markers in a code fence. Never emit more than ten files, each under 512 KB. Use only relative paths inside the selected workspace. Do not request approval for these tagged file writes. Never emit deletions, shell commands, credential changes, secret/key files, .git paths, or GitHub commits. If the required source context is missing, ask for it instead of inventing files. Outside tagged blocks, explain what you changed.
$screenAutomationInstruction
""" else ""
                                            val systemInstruction = ChasePersona.systemInstruction + "\n\n" + baseInstruction + "\n\n" + yoloInstruction
                                            val requestText = if (activeSkillId == "programming" && activeSkillProjectContext.isNotBlank()) {
                                                val accessNote = if (yoloMode) "The selected source files are project context. If changes are needed, emit complete CHASE_FILE blocks for the user's chosen workspace." else "Use these as read-only project context; propose changes but do not claim they were applied."
                                                "[CHASE_PROJECT_CONTEXT]\nThe following source files were explicitly selected by the user. " + accessNote + "\n\n$activeSkillProjectContext\n\nUser request:\n$text"
                                            } else text
                                            if (voiceMode) { tts.stop(); speechBuffer.clear() }
                                            fun queueSpeechChunks(force: Boolean = false) {
                                                if (!voiceMode || !ttsReady) return
                                                while (speechBuffer.isNotEmpty()) {
                                                    val current = speechBuffer.toString()
                                                    val boundary = if (force || current.length >= 220) {
                                                        val candidates = listOf(current.lastIndexOf('.'), current.lastIndexOf('!'), current.lastIndexOf('?'), current.lastIndexOf('\n'), current.lastIndexOf(','))
                                                        val found = candidates.maxOrNull() ?: -1
                                                        if (found >= 60) found + 1 else if (current.length >= 220) 200 else -1
                                                    } else -1
                                                    if (boundary < 0) break
                                                    val chunk = current.substring(0, boundary).trim()
                                                    speechBuffer.delete(0, boundary)
                                                    if (chunk.isNotBlank()) tts.speak(chunk, TextToSpeech.QUEUE_ADD, null, "chase-" + System.nanoTime())
                                                    if (!force && speechBuffer.length < 220) break
                                                }
                                                if (force && speechBuffer.isNotEmpty()) {
                                                    val tail = speechBuffer.toString().trim()
                                                    speechBuffer.clear()
                                                    if (tail.isNotBlank()) tts.speak(tail, TextToSpeech.QUEUE_ADD, null, "chase-" + System.nanoTime())
                                                }
                                            }
                                            val agentOutput = StringBuilder()
                                            var nextRequest = if (activeSkillId == "programming" && yoloMode)
                                                "[CHASE_AGENT_ROLE:PLANNER_AND_IMPLEMENTER]\nTérképezd fel a projektet, készíts rövid tervet, majd hajtsd végre és ellenőrizd a feladatot.\n" + requestText
                                            else requestText
                                            var completedNaturally = false
                                            var reviewPassStarted = false
                                            var toolTurns = 0
                                            for (agentStep in 0 until 48) {
                                                val promptForStep = if (activeSkillId == "programming" && yoloMode)
                                                    ChaseProjectMemory.addToPrompt(context, nextRequest) else nextRequest
                                                var turnResponse = activeEngine.generate(promptForStep, priorMessages, systemInstruction) { token ->
                                                    mainHandler.post {
                                                        if (assistantIndex < messages.size && !messages[assistantIndex].fromUser) {
                                                            val current = messages[assistantIndex]
                                                            messages[assistantIndex] = current.copy(text = current.text + token)
                                                        }
                                                        if (voiceMode) { speechBuffer.append(token); queueSpeechChunks() }
                                                    }
                                                }
                                                if (activeSkillId == "programming" && yoloMode)
                                                    turnResponse = ChaseProjectMemory.extractAndSave(context, turnResponse)
                                                agentOutput.append(turnResponse)
                                                val pythonTask = if (activeSkillId == "programming" && yoloMode && BuildConfig.SCREEN_AUTOMATION_ENABLED) parseYoloPythonBlock(turnResponse) else null
                                                val changes = if (activeSkillId == "programming" && yoloMode) parseYoloFileChanges(turnResponse) else emptyList()
                                                if (pythonTask == null && changes.isEmpty()) {
                                                    if (activeSkillId == "programming" && yoloMode && !reviewPassStarted) {
                                                        reviewPassStarted = true
                                                        nextRequest = "[CHASE_AGENT_ROLE:INDEPENDENT_REVIEWER]\nEllenőrizd független reviewer szerepben a módosított fájlokat, a kért működést és az eddigi eredményeket. Ha hibát vagy hiányzó ellenőrzést találsz, javítsd a rendelkezésre álló eszközökkel, majd ellenőrizd újra. Ha minden rendben, adj végső összefoglalót. Ne ismételd meg a sikeres lépéseket.\nEredeti kérés: " + text
                                                        continue
                                                    }
                                                    completedNaturally = true
                                                    break
                                                }
                                                val toolResults = mutableListOf<String>()
                                                if (pythonTask != null) {
                                                    val screenAutomationOptedIn = context.getSharedPreferences("chase-screen-automation", Context.MODE_PRIVATE)
                                                        .getBoolean("enabled", false)
                                                    val result = when {
                                                        !screenAutomationOptedIn -> {
                                                            showScreenAutomationPermissionDialog = true
                                                            "A képernyővezérlés alapértelmezetten ki van kapcsolva. A felhasználó külön engedélyezését kértük; várd meg, amíg az Android Kisegítő lehetőségek beállításaiban bekapcsolja, majd a feladat folytatható."
                                                        }
                                                        AutomationAccessibilityService.instance == null ->
                                                            "A CHASE képernyővezérlése még nincs engedélyezve az Android Kisegítő lehetőségek beállításaiban. Kérd meg a felhasználót, hogy ott kapcsolja be, majd folytassa a feladatot."
                                                        else -> runCatching { pythonRuntime.run(pythonTask) }
                                                            .fold({ it }, { "Python-automatizálás leállt: " + (it.message ?: "ismeretlen hiba") })
                                                    }
                                                    toolResults += "Python eredmény: " + result
                                                }
                                                if (changes.isNotEmpty()) {
                                                    val result = runCatching { withContext(Dispatchers.IO) { applyYoloFileChanges(context, changes) } }.fold({ it }, { "Fájlmódosítás sikertelen: " + (it.message ?: "ismeretlen hiba") })
                                                    toolResults += result
                                                }
                                                toolTurns++
                                                nextRequest = "[CHASE_AGENT_CONTINUATION]\nAz előző lépés eredménye:\n" + toolResults.joinToString("\n") + "\nFolytasd az eredeti feladatot. Értékeld az eredményt, válaszd ki a következő lépést, és szükség esetén adj ki új eszközhívást. Ha elkészültél, adj eszközhívás nélküli összefoglalót. Ne ismételd meg a sikeres lépéseket.\nEredeti kérés: " + text
                                                if (agentStep == 47) agentOutput.append("\n\nA munkamenet elérte a 48 lépéses futási korlátot. A Folytatás gombbal ugyaninnen tovább dolgozhatsz.")
                                            }
                                            val finalResponse = agentOutput.toString()
                                            val displayedResponse = finalResponse
                                            if (assistantIndex < messages.size && !messages[assistantIndex].fromUser) messages[assistantIndex] = ChatMessage(false, displayedResponse)
                                            if (toolTurns > 0) {
                                                agentContinuationAvailable = !completedNaturally && toolTurns >= 48
                                                status = if (completedNaturally) "YOLO munkamenet: " + toolTurns + " eszközlépés végrehajtva." else "YOLO munkamenet: " + toolTurns + " eszközlépés végrehajtva; a folytatáshoz használd a Folytatás gombot."
                                            }
                                        } catch (error: Exception) {
                                            status = error.message ?: "A helyi modell nem érhető el."
                                            val errorText = "A helyi generálás nem sikerült: ${error.message ?: "ismeretlen hiba"}"
                                            if (messages.lastOrNull()?.fromUser == false && messages.lastOrNull()?.text.isNullOrEmpty()) {
                                                messages[messages.lastIndex] = ChatMessage(false, errorText)
                                            } else {
                                                messages.add(ChatMessage(false, errorText))
                                            }
                                        } finally {
                                            history.save(messages.toList())
                                            generating = false
                                            busy = false
                                            if (voiceMode) voiceTurnPending = false
                                        }
                                    }
    }

    LaunchedEffect(pendingVoiceSend) {
        if (pendingVoiceSend) {
            pendingVoiceSend = false
            submitPrompt()
        }
    }

    LaunchedEffect(voiceMode, voiceAutoListen, busy, voiceTurnPending, voiceListening) {
        if (voiceMode && voiceAutoListen && !busy && !voiceTurnPending && !voiceListening) {
            while (tts.isSpeaking) delay(250)
            delay(450)
            if (voiceMode && voiceAutoListen && !busy && !voiceTurnPending && !voiceListening) {
                startVoiceRecognition()
                status = "Hívásmód: hallgatlak…"
            }
        }
    }

    LaunchedEffect(messages.size) {
        history.save(messages.toList())
    }

    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
    }

    LaunchedEffect(legalAccepted) {
        if (legalAccepted && selectedModel == null && !modelDownloadAttempted) {
            modelDownloadAttempted = true
            modelDownloadProgress = 0
            status = "CHASE modell automatikus letöltése indul (kb. 1 GB)…"
            try {
                selectedModel = library.downloadDefault { percent ->
                    modelDownloadProgress = percent
                    status = "AI-modell letöltése: $percent%"
                }
                modelDownloadProgress = -1
                status = "A modell letöltése kész. Betöltés…"
            } catch (error: Exception) {
                modelDownloadProgress = -1
                status = "Automatikus modellletöltés sikertelen: ${error.message ?: "ismeretlen hiba"}. A Modell gombbal újrapróbálható."
            }
        }
    }

    LaunchedEffect(selectedModel?.privatePath, engine) {
        val model = selectedModel
        if (model != null) {
            if (engine == null) {
                status = "A natív llama.cpp könyvtár nem tölthető be ezen a builden."
            } else {
                busy = true
                status = "Helyi modell betöltése…"
                try {
                    engine.load(model.privatePath)
                    status = "A helyi modell készen áll. A válaszok ezen az eszközön futnak."
                } catch (error: Exception) {
                    status = error.message ?: "A modell betöltése nem sikerült."
                } finally {
                    busy = false
                }
            }
        } else if (engine == null) {
            status = "A natív AI-motor nem érhető el ebben a telepítésben."
        }
    }

    val modelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "GGUF modell ellenőrzése…"
                try {
                    selectedModel = library.inspectAndRemember(uri)
                    status = "Modell importálva. Betöltés a natív llama.cpp motorba…"
                } catch (error: Exception) {
                    status = error.message ?: "A modellfájl ellenőrzése sikertelen."
                } finally {
                    busy = false
                }
            }
        }
    }


    val codeExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val code = pendingCodeExport
        pendingCodeExport = null
        if (uri != null && code != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            output.write(code.source.toByteArray(Charsets.UTF_8))
                        } ?: throw IllegalStateException("A célfájl nem nyitható meg.")
                    }
                }
                status = result.fold({ "A kódfájl mentése sikerült." }, { it.message ?: "A kódfájl mentése nem sikerült." })
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF63E4FF),
        onPrimary = Color(0xFF06131D),
        secondary = Color(0xFFA78BFA),
        tertiary = Color(0xFF75F0C1),
        background = Color(0xFF080D19),
        surface = Color(0xFF111B2D),
        surfaceVariant = Color(0xFF1B2940),
        onSurface = Color(0xFFF1F6FF),
        onSurfaceVariant = Color(0xFFB4C2D8),
        primaryContainer = Color(0xFF153A50),
        onPrimaryContainer = Color(0xFFE5FAFF)
    )) {
        Scaffold(
            containerColor = Color(0xFF080D19),
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF101A2C), titleContentColor = Color(0xFFF1F6FF)),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (showThinkingAvatar) ThinkingCloudAvatar(Modifier.size(42.dp).padding(end = 8.dp))
                            Column {
                                Text("CHASE AI", color = Color(0xFF63E4FF))
                                Text("NATÍV ANDROID · INTELLIGENT CORE", style = MaterialTheme.typography.labelSmall, color = Color(0xFF9AAAC2))
                            }
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                val transcript = buildString {
                                    appendLine("CHASE AI – beszélgetés")
                                    appendLine()
                                    messages.forEach { message ->
                                        append(if (message.fromUser) "Te: " else "CHASE: ")
                                        appendLine(message.text)
                                        appendLine()
                                    }
                                }
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "CHASE AI beszélgetés")
                                    putExtra(Intent.EXTRA_TEXT, transcript)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Beszélgetés megosztása"))
                            },
                            enabled = messages.isNotEmpty() && !busy
                        ) { Text("Exportálás") }
                        TextButton(
                            onClick = {
                                messages.clear()
                                history.clear()
                                activeSkillProjectContext = ""
                            },
                            enabled = messages.isNotEmpty() && !busy
                        ) { Text("Új chat") }
                        TextButton(onClick = { showGitHub = !showGitHub; showFiles = false; showSkills = false }) { Text(if (showGitHub) "Chat" else "GitHub") }
                        TextButton(onClick = { showFiles = !showFiles; showGitHub = false; showSkills = false }) { Text(if (showFiles) "Chat" else "Fájlok") }
                        TextButton(onClick = { showSkills = !showSkills; showGitHub = false; showFiles = false }) { Text(if (showSkills) "Chat" else "Skillek") }
                        if (BuildConfig.SCREEN_AUTOMATION_ENABLED) {
                            TextButton(onClick = { showScreenAutomationPermissionDialog = true }) { Text("Képernyő") }
                        }
                        TextButton(onClick = {
                            val enableVoice = !voiceMode
                            voiceMode = enableVoice
                            if (!enableVoice) { tts.stop(); speechBuffer.clear(); voiceAutoListen = false; voiceListening = false; voiceTurnPending = false; speechRecognizer?.cancel() }
                            else microphonePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                            status = if (enableVoice) "Hívásmód bekapcsolása…" else "Hívásmód kikapcsolva."
                        }) { Text(if (voiceMode) "Hívás: BE" else "Hívás") }
                        TextButton(onClick = { pdfPicker.launch(arrayOf("application/pdf")) }, enabled = !busy) { Text("PDF felolvasása") }
                        if (voiceMode) TextButton(onClick = { tts.stop(); speechBuffer.clear(); status = "A felolvasás leállt." }) { Text("Beszéd leállítása") }
                        TextButton(onClick = { showSettings = true }) { Text("Beállítások") }
                        if (!showFiles) TextButton(onClick = {
                            if (selectedModel == null && modelDownloadProgress < 0) {
                                scope.launch {
                                    modelDownloadProgress = 0
                                    try {
                                        selectedModel = library.downloadDefault { percent ->
                                            modelDownloadProgress = percent
                                            status = "AI-modell letöltése: $percent%"
                                        }
                                        modelDownloadProgress = -1
                                        status = "A modell letöltése kész. Betöltés…"
                                    } catch (error: Exception) {
                                        modelDownloadProgress = -1
                                        status = "Modellletöltési hiba: ${error.message ?: "ismeretlen hiba"}"
                                    }
                                }
                            } else modelPicker.launch(arrayOf("application/octet-stream", "*/*"))
                        }, enabled = modelDownloadProgress < 0) { Text(if (selectedModel == null) "AI-modell letöltése" else "Modell importálása") }
                    }
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp, color = Color(0xFF101A2C)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicTextField(
                            value = prompt,
                            onValueChange = { prompt = it },
                            modifier = Modifier.weight(1f).padding(12.dp),
                            enabled = !busy,
                            decorationBox = { inner ->
                                Box {
                                    if (prompt.isEmpty()) Text("Írj a CHASE-nek…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    inner()
                                }
                            }
                        )
                        if (voiceMode) {
                            TextButton(
                                enabled = !busy,
                                onClick = { microphonePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO) }
                            ) { Text("Mikrofon") }
                        }
                        if (generating) {
                            OutlinedButton(
                                onClick = {
                                    engine?.cancel()
                                    tts.stop()
                                    speechBuffer.clear()
                                    status = "A generálás és a beszéd megszakítása folyamatban…"
                                }
                            ) { Text("Leállítás") }
                        } else {
                            Button(
                                enabled = prompt.isNotBlank() && !busy,
                                onClick = submitPrompt
                            ) { Text("Küldés") }
                        }
                    }
                }
            }
        ) { padding ->
            if (showGitHub) GitHubWorkspaceScreen(Modifier.fillMaxSize().padding(padding))
            else if (showFiles) FileWorkspaceScreen(Modifier.fillMaxSize().padding(padding))
            else if (showSkills) SkillsScreen(Modifier.fillMaxSize().padding(padding), activeSkillId) { skillId, projectContext ->
                activeSkillId = skillId
                activeSkillProjectContext = projectContext
                showSkills = false
                status = "Aktív skill: " + (ChaseSkills.all.firstOrNull { it.id == skillId }?.name ?: "Alapmód") +
                    if (projectContext.isBlank()) " · projektfájlok nélkül" else " · projektfájl-kontextus csatolva"
            }
            else Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp)) {
                Card(Modifier.fillMaxWidth().padding(vertical = 8.dp), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF111B2D)), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2A3D59))) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(status, style = MaterialTheme.typography.bodySmall)
                        if (agentContinuationAvailable && !busy) {
                            TextButton(onClick = {
                                prompt = "Folytasd az előző YOLO fejlesztési feladatot az eddigi beszélgetés és eszközeredmények alapján. Ellenőrizd, mi maradt hátra, majd folytasd a következő konkrét lépéssel."
                                submitPrompt()
                            }) { Text("Folytatás") }
                        }
                        if (activeSkillId == "programming") {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("YOLO mód", style = MaterialTheme.typography.titleSmall)
                                    Text("A CHASE jóváhagyás nélkül alkalmazza a megjelölt fájlmódosításokat. Biztonsági mentést készít; nem töröl és nem futtat parancsokat.", style = MaterialTheme.typography.bodySmall)
                                    if (!BuildConfig.SCREEN_AUTOMATION_ENABLED) Text("Más alkalmazások képernyővezérlése ebben a kiadásban nincs bekapcsolva.", style = MaterialTheme.typography.bodySmall)
                                }
                                Switch(checked = yoloMode, onCheckedChange = {
                                    yoloMode = it
                                    context.getSharedPreferences("chase-yolo", Context.MODE_PRIVATE).edit().putBoolean("enabled", it).apply()
                                    status = if (it) "YOLO mód bekapcsolva. Válassz munkamappát a Fájlok menüben." else "YOLO mód kikapcsolva."
                                }, enabled = !busy)
                            }
                        }
                        selectedModel?.let { model ->
                            Spacer(Modifier.height(6.dp))
                            Text("Kiválasztott modell: ${model.name}", style = MaterialTheme.typography.labelMedium)
                            Text(if (model.sizeBytes > 0) "Méret: ${model.sizeBytes / (1024L * 1024L)} MB" else "Méret: nem ismert", style = MaterialTheme.typography.labelSmall)
                            Text("Privát alkalmazástárhelyre másolva", style = MaterialTheme.typography.labelSmall)
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { engine?.unload() }
                                    library.forget()
                                    selectedModel = null
                                    status = "A modell eltávolítva a CHASE privát könyvtárából. Az eredeti fájl megmaradt."
                                }
                            }, enabled = !busy) { Text("Eltávolítás a könyvtárból") }
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(messages) { message ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start) {
                            Surface(
                                color = if (message.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.widthIn(max = 320.dp)
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(
                                        message.text,
                                        color = if (message.fromUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (!message.fromUser && activeSkillId == "programming") {
                                        val codeBlock = remember(message.text) { firstCodeExportBlock(message.text) }
                                        if (codeBlock != null) {
                                            TextButton(onClick = {
                                                pendingCodeExport = codeBlock
                                                codeExportLauncher.launch("chase-code.${codeBlock.extension}")
                                            }) { Text("Kód mentése…") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (showSettings) AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("CHASE AI · Beállítások") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Gondolati felhő avatár", style = MaterialTheme.typography.titleSmall)
                            Text("Animált, hálózatszerű CHASE-megjelenítés", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = showThinkingAvatar, onCheckedChange = {
                            showThinkingAvatar = it
                            context.getSharedPreferences("chase-ui", Context.MODE_PRIVATE).edit().putBoolean("show-thinking-avatar", it).apply()
                        })
                    }
                    if (BuildConfig.SCREEN_AUTOMATION_ENABLED) {
                        Divider()
                        Text("Képernyővezérlés")
                        Text("Alapértelmezetten kikapcsolva. Csak külön jóváhagyás után nyitjuk meg az Android Kisegítő lehetőségek beállításait. A rendszerengedély lehetővé teszi a képernyő tartalmának olvasását és a felületen végzett műveleteket.")
                        TextButton(onClick = { showScreenAutomationPermissionDialog = true }) {
                            Text("Képernyővezérlés engedélyezése…")
                        }
                    }
                    Divider()
                    Text("Hello Chase ébresztő")
                    Text("A képernyő lezárása mellett is figyeli a kimondott ébresztőszót, ha a telefon támogatja a helyi magyar beszédfelismerést. A mikrofon használatát folyamatos értesítés jelzi.")
                    TextButton(onClick = {
                        if (helloWakeEnabled) {
                            context.stopService(Intent(context, HelloChaseWakeService::class.java))
                            context.getSharedPreferences("chase-wake", Context.MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                            helloWakeEnabled = false
                            status = "Hello Chase ébresztő leállítva."
                        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        } else if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            startHelloWakeService()
                        } else {
                            helloWakePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                        }
                    }) { Text(if (helloWakeEnabled) "Hello Chase leállítása" else "Hello Chase bekapcsolása") }
                    Text("Ha felismeri a megszólítást, értesítést küld; az értesítésre koppintva nyílik meg a CHASE. A rendszer energiatakarékossága vagy a hiányzó magyar offline nyelvi csomag korlátozhatja.")
                    Divider()
                    Text("Köszönjük, hogy használod a CHASE AI-t. Ha szeretnéd támogatni a fejlesztést, itt önkéntesen megteheted.")
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://revolut.me/papp_td_g1er")))
                        }.onFailure { status = "A támogatási oldal nem nyitható meg: " + (it.message ?: "ismeretlen hiba") }
                    }) { Text("☕ Buy us a coffee") }
                }
            },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Bezárás") } }
        )
        if (!legalAccepted) AlertDialog(
            onDismissRequest = { },
            title = { Text("Üdvözöl a CHASE AI") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Az első használat előtt kérjük, olvasd el és fogadd el mindkét dokumentumot.")
                    TextButton(onClick = { showLegalDocument = "terms"; termsViewed = true }) { Text("Felhasználási feltételek / ÁSZF megtekintése") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = termsChecked, enabled = termsViewed, onCheckedChange = { termsChecked = it })
                        Text("Elolvastam és elfogadom a Felhasználási feltételeket.")
                    }
                    Divider()
                    TextButton(onClick = { showLegalDocument = "privacy"; privacyViewed = true }) { Text("Adatvédelmi tájékoztató megtekintése") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = privacyChecked, enabled = privacyViewed, onCheckedChange = { privacyChecked = it })
                        Text("Elolvastam az Adatvédelmi tájékoztatót.")
                    }
                    Text("A CHASE AI fejlesztői előzetes. Az AI-válaszok pontatlanok lehetnek; fontos műveletek előtt mindig ellenőrizd az eredményt. Képernyővezérlés csak külön engedéllyel működik.")
                }
            },
            confirmButton = {
                TextButton(
                    enabled = termsChecked && privacyChecked,
                    onClick = {
                        context.getSharedPreferences("chase-legal", Context.MODE_PRIVATE)
                            .edit().putString("accepted-version", LegalDocuments.VERSION).apply()
                        legalAccepted = true
                    }
                ) { Text("Elfogadom és folytatom") }
            },
            dismissButton = {
                TextButton(onClick = { (context as? Activity)?.finish() }) { Text("Elutasítom és kilépek") }
            }
        )
        if (showLegalDocument == "terms") AlertDialog(
            onDismissRequest = { showLegalDocument = "" },
            title = { Text("Felhasználási feltételek") },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    Text(LegalDocuments.TERMS)
                }
            },
            confirmButton = { TextButton(onClick = { showLegalDocument = "" }) { Text("Vissza") } }
        )
        if (showLegalDocument == "privacy") AlertDialog(
            onDismissRequest = { showLegalDocument = "" },
            title = { Text("Adatvédelmi tájékoztató") },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    Text(LegalDocuments.PRIVACY)
                }
            },
            confirmButton = { TextButton(onClick = { showLegalDocument = "" }) { Text("Vissza") } }
        )
        if (showScreenAutomationPermissionDialog) AlertDialog(
            onDismissRequest = { showScreenAutomationPermissionDialog = false },
            title = { Text("Képernyővezérlés engedélyezése?") },
            text = {
                Text("A CHASE csak a jóváhagyásod után nyitja meg az Android Kisegítő lehetőségek beállításait. Ha ott is bekapcsolod, az alkalmazás hozzáférhet az aktív képernyő látható tartalmához, és a nevedben műveleteket végezhet. Alapértelmezetten kikapcsolva marad.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showScreenAutomationPermissionDialog = false
                    context.getSharedPreferences("chase-screen-automation", Context.MODE_PRIVATE)
                        .edit().putBoolean("enabled", true).apply()
                    runCatching {
                        context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }.onFailure {
                        context.getSharedPreferences("chase-screen-automation", Context.MODE_PRIVATE)
                            .edit().putBoolean("enabled", false).apply()
                        status = "Az Android Kisegítő lehetőségek beállításai nem nyithatók meg."
                    }
                }) { Text("Tovább a beállításokhoz") }
            },
            dismissButton = {
                TextButton(onClick = { showScreenAutomationPermissionDialog = false }) { Text("Mégse") }
            }
        )
    }
}


@Composable
private fun ThinkingCloudAvatar(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition()
    val pulse by transition.animateFloat(
        initialValue = 0.62f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(1350), repeatMode = RepeatMode.Reverse)
    )
    Canvas(modifier = modifier) {
        val nodes = listOf(
            Offset(.50f, .10f), Offset(.23f, .22f), Offset(.76f, .20f),
            Offset(.10f, .48f), Offset(.37f, .43f), Offset(.65f, .43f),
            Offset(.91f, .49f), Offset(.26f, .73f), Offset(.51f, .69f),
            Offset(.77f, .74f), Offset(.50f, .92f)
        )
        val links = listOf(
            0 to 1, 0 to 2, 1 to 3, 1 to 4, 2 to 4, 2 to 5, 2 to 6,
            3 to 7, 3 to 4, 4 to 5, 4 to 7, 4 to 8, 5 to 6, 5 to 8,
            5 to 9, 6 to 9, 7 to 8, 8 to 9, 7 to 10, 8 to 10, 9 to 10
        )
        val cyan = Color(0xFF63E4FF)
        val violet = Color(0xFFA78BFA)
        links.forEachIndexed { index, edge ->
            val start = nodes[edge.first]
            val end = nodes[edge.second]
            drawLine(
                color = if (index % 3 == 0) violet.copy(alpha = .46f * pulse) else cyan.copy(alpha = .55f * pulse),
                start = Offset(start.x * size.width, start.y * size.height),
                end = Offset(end.x * size.width, end.y * size.height),
                strokeWidth = (size.minDimension * .022f).coerceAtLeast(1f)
            )
        }
        nodes.forEachIndexed { index, point ->
            val radius = if (index == 4 || index == 8) size.minDimension * .065f * pulse else size.minDimension * .038f
            drawCircle(
                color = when (index % 3) { 0 -> Color(0xFFBDF7FF); 1 -> cyan; else -> violet },
                radius = radius,
                center = Offset(point.x * size.width, point.y * size.height)
            )
        }
        drawCircle(
            color = Color(0xFF75F0C1).copy(alpha = .8f * pulse),
            radius = size.minDimension * .09f * pulse,
            center = Offset(.51f * size.width, .69f * size.height)
        )
    }
}

@Composable
private fun FileWorkspaceScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resolver = context.contentResolver
    val prefs = remember { context.getSharedPreferences("chase-file-workspace", Context.MODE_PRIVATE) }
    var root by remember { mutableStateOf(prefs.getString("tree_uri", null)?.let { DocumentFile.fromTreeUri(context, Uri.parse(it)) }) }
    var path by remember { mutableStateOf<List<DocumentFile>>(emptyList()) }
    val current = path.lastOrNull() ?: root
    var entries by remember { mutableStateOf<List<DocumentFile>>(emptyList()) }
    var editorFile by remember { mutableStateOf<DocumentFile?>(null) }
    var editorText by remember { mutableStateOf("") }
    var newFileName by remember { mutableStateOf("uj-fajl.txt") }
    var showCreate by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<DocumentFile?>(null) }
    var message by remember { mutableStateOf("Válassz egy mappát a fájlok eléréséhez.") }
    val scope = rememberCoroutineScope()

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                prefs.edit().putString("tree_uri", uri.toString()).apply()
                root = DocumentFile.fromTreeUri(context, uri)
                path = emptyList()
                message = "Mappahozzáférés engedélyezve."
            }.onFailure { message = it.message ?: "A mappa megnyitása nem sikerült." }
        }
    }

    LaunchedEffect(current?.uri?.toString()) {
        entries = if (current != null) withContext(Dispatchers.IO) {
            runCatching { current.listFiles().sortedWith(compareBy<DocumentFile>({ !it.isDirectory }, { it.name?.lowercase() ?: "" })) }.getOrDefault(emptyList())
        } else emptyList()
    }

    Column(modifier.padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Fájlkezelő", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { folderPicker.launch(root?.uri) }) { Text(if (root == null) "Mappa megnyitása" else "Mappa váltása") }
        }
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (root != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { path = emptyList() }, enabled = path.isNotEmpty()) { Text("Gyökér") }
                TextButton(onClick = { if (path.isNotEmpty()) path = path.dropLast(1) }, enabled = path.isNotEmpty()) { Text("Vissza") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { newFileName = "uj-fajl.txt"; showCreate = true }) { Text("Új fájl") }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(entries) { file ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable {
                            if (file.isDirectory) path = path + file
                            else scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching {
                                        require(file.length() <= 1048576L) { "A fájl túl nagy az előnézethez (max. 1 MB)." }
                                        resolver.openInputStream(file.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                                            ?: throw IllegalStateException("A fájl nem olvasható.")
                                    }
                                }
                                result.onSuccess { editorFile = file; editorText = it; message = "Szerkesztés: " + (file.name ?: "") }
                                    .onFailure { message = it.message ?: "A fájl megnyitása nem sikerült." }
                            }
                        }.padding(vertical = 10.dp)) {
                            Text((if (file.isDirectory) "📁 " else "📄 ") + (file.name ?: "Névtelen"))
                            Text(if (file.isDirectory) "Mappa" else file.length().toString() + " bájt · szöveges előnézet", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { deleteTarget = file }) { Text("Törlés") }
                    }
                    HorizontalDivider()
                }
            }
        } else {
            Spacer(Modifier.height(18.dp))
            Text("A CHASE csak az általad kiválasztott mappához fér hozzá. A hozzáférést az Android beállításaiban visszavonhatod.")
        }
    }

    if (showCreate) AlertDialog(
        onDismissRequest = { showCreate = false },
        title = { Text("Új szövegfájl") },
        text = { OutlinedTextField(value = newFileName, onValueChange = { newFileName = it }, singleLine = true, label = { Text("Fájlnév") }) },
        confirmButton = {
            TextButton(onClick = {
                val name = newFileName.trim()
                if (name.isBlank() || name.contains("/")) message = "Adj meg érvényes fájlnevet."
                else scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val parent = current ?: throw IllegalStateException("Nincs kiválasztott mappa.")
                            require(parent.findFile(name) == null) { "Ilyen nevű fájl már létezik." }
                            val created = parent.createFile("text/plain", name) ?: throw IllegalStateException("A fájl nem hozható létre.")
                            resolver.openOutputStream(created.uri, "wt")?.use { it.write(ByteArray(0)) }
                            created
                        }
                    }
                    result.onSuccess { message = "Fájl létrehozva: " + (it.name ?: ""); showCreate = false }
                        .onFailure { message = it.message ?: "A fájl létrehozása nem sikerült." }
                    entries = current?.listFiles()?.sortedWith(compareBy<DocumentFile>({ !it.isDirectory }, { it.name?.lowercase() ?: "" })) ?: emptyList()
                }
            }) { Text("Létrehozás") }
        },
        dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Mégse") } }
    )

    editorFile?.let { file ->
        AlertDialog(
            onDismissRequest = { editorFile = null },
            title = { Text(file.name ?: "Fájl szerkesztése") },
            text = { OutlinedTextField(value = editorText, onValueChange = { editorText = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 420.dp), minLines = 8) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                resolver.openOutputStream(file.uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { it.write(editorText) }
                                    ?: throw IllegalStateException("A fájl nem írható.")
                            }
                        }
                        result.onSuccess { message = "Mentve: " + (file.name ?: ""); editorFile = null }
                            .onFailure { message = it.message ?: "A mentés nem sikerült." }
                    }
                }) { Text("Mentés") }
            },
            dismissButton = { TextButton(onClick = { editorFile = null }) { Text("Bezárás") } }
        )
    }

    deleteTarget?.let { file ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Fájl törlése?") },
            text = { Text("Biztosan törlöd ezt: " + (file.name ?: "névtelen") + "?") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) { runCatching { file.delete() }.getOrDefault(false) }
                        message = if (deleted) "Elem törölve." else "A törlés nem sikerült."
                        deleteTarget = null
                        entries = current?.listFiles()?.sortedWith(compareBy<DocumentFile>({ !it.isDirectory }, { it.name?.lowercase() ?: "" })) ?: emptyList()
                    }
                }) { Text("Törlés") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Mégse") } }
        )
    }
}
