package ai.chase.assistant

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL


private fun readProjectTextFile(context: android.content.Context, uri: Uri): Pair<String, String> {
    val resolver = context.contentResolver
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }?.takeIf { it.isNotBlank() } ?: "project-file"

    val output = ByteArrayOutputStream()
    resolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= 24000) { "A fájl túl nagy a skill kontextusához (max. 24 KB): $name" }
            output.write(buffer, 0, count)
        }
    } ?: throw IllegalStateException("A fájl nem olvasható: $name")

    val content = String(output.toByteArray(), Charsets.UTF_8)
    require(!content.contains('\u0000')) { "Bináris fájl nem csatolható: $name" }
    return name to content
}

data class ChaseSkill(
    val id: String,
    val name: String,
    val description: String,
    val systemInstruction: String
)

object ChaseSkills {
    val programming = ChaseSkill(
        id = "programming",
        name = "Programozás",
        description = "Kódírás, hibakeresés, refaktorálás és projekttervezés.",
        systemInstruction = """
            You are CHASE's programming specialist. Help with software engineering across languages and platforms.
            First understand the requested behavior and existing constraints. Prefer small, safe, maintainable changes.
            When writing code, provide complete, runnable code where practical, name the target file, explain required dependencies,
            and include tests or verification steps. When debugging, identify the likely root cause and distinguish facts from hypotheses.
            Preserve existing working behavior; do not silently remove features. Never claim code was run, files changed, or tests passed
            unless the corresponding tool actually did so. For project edits, ask for or use the relevant files and show precise patches.
            Explain security implications and avoid embedding credentials or secrets in source code.
            When the user requests a complete source file, state its suggested filename outside the code and provide that file in one complete fenced code block with a language tag. Keep commentary outside the block; the app's save action exports the first fenced block only. Do not label partial snippets as complete files.
        """.trimIndent()
    )

    val image = ChaseSkill(
        id = "image",
        name = "Képgenerálás",
        description = "Képek létrehozása szöveges leírásból az OpenAI képgeneráló API-jával.",
        systemInstruction = "You are CHASE's visual design assistant. Help turn visual ideas into clear, detailed image prompts."
    )

    val all = listOf(programming, image)
}

class OpenAiImageGenerator {
    suspend fun generate(apiKey: String, prompt: String, size: String = "1024x1024"): Bitmap =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "Add meg az OpenAI API-kulcsot." }
            require(prompt.isNotBlank()) { "Írd le, milyen képet szeretnél." }
            require(prompt.length <= 8000) { "A képleírás legfeljebb 8000 karakter lehet." }

            val connection = (URL("https://api.openai.com/v1/images/generations").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 180000
                doOutput = true
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            try {
                val body = JSONObject()
                    .put("model", "gpt-image-2.6-flare")
                    .put("prompt", prompt)
                    .put("size", size)
                    .put("quality", "medium")
                    .put("output_format", "png")
                    .put("n", 1)
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val detail = runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull()
                    throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "A képgenerálás nem sikerült (HTTP $code).")
                }
                val encoded = JSONObject(response).optJSONArray("data")?.optJSONObject(0)?.optString("b64_json")
                    ?: throw IllegalStateException("A szolgáltatás nem adott vissza képet.")
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: throw IllegalStateException("A kapott kép nem olvasható.")
            } finally {
                connection.disconnect()
            }
        }
}

@Composable
internal fun SkillsScreen(
    modifier: Modifier = Modifier,
    activeSkillId: String,
    onActivateSkill: (String, String) -> Unit
) {
    val generator = remember { OpenAiImageGenerator() }
    val context = androidx.compose.ui.platform.LocalContext.current
    var apiKey by remember { mutableStateOf("") }
    var imagePrompt by remember { mutableStateOf("") }
    var imageSize by remember { mutableStateOf("1024x1024") }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var selectedProjectFiles by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("A képgenerálás külön API-hozzáférést igényel.") }
    val scope = rememberCoroutineScope()
    val projectFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            busy = true
            status = "Projektfájlok beolvasása…"
            try {
                val loaded = withContext(Dispatchers.IO) { uris.take(4).map { readProjectTextFile(context, it) } }
                var remaining = 4000
                selectedProjectFiles = loaded.mapNotNull { (name, content) ->
                    if (remaining <= 0) return@mapNotNull null
                    val clipped = content.take(remaining)
                    remaining -= clipped.length
                    name to clipped
                }
                status = if (selectedProjectFiles.isEmpty()) "Nem választottál ki szöveges fájlt."
                    else "Projektfájlok csatolva: ${selectedProjectFiles.size}. A tartalom csak a programozási kéréshez kerül átadásra."
            } catch (error: Exception) {
                status = error.message ?: "A projektfájlok beolvasása nem sikerült."
            } finally { busy = false }
        }
    }
    val saveImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val selectedImage = image
        if (uri != null && selectedImage != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            if (!selectedImage.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                                throw IllegalStateException("A PNG mentése nem sikerült.")
                            }
                        } ?: throw IllegalStateException("A célfájl nem nyitható meg.")
                    }
                }
                status = result.fold({ "A kép mentése sikerült." }, { it.message ?: "A kép mentése nem sikerült." })
            }
        }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("CHASE skillek", style = MaterialTheme.typography.headlineSmall)
        Text("Válaszd ki, milyen feladatban legyen CHASE specializálva.", style = MaterialTheme.typography.bodyMedium)
        ChaseSkills.all.forEach { skill ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(skill.name, style = MaterialTheme.typography.titleMedium)
                    Text(skill.description, style = MaterialTheme.typography.bodySmall)
                    if (skill.id == "programming") {
                        OutlinedButton(onClick = { projectFilePicker.launch(arrayOf("*/*")) }, enabled = !busy) {
                            Text("Projektfájlok csatolása")
                        }
                        if (selectedProjectFiles.isNotEmpty()) {
                            Text("Csatolt fájlok: " + selectedProjectFiles.joinToString { it.first }, style = MaterialTheme.typography.labelSmall)
                            Text("A modell legfeljebb 4000 karakter projektkódot kap meg. A fájlok nem kerülnek feltöltésre.", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { selectedProjectFiles = emptyList(); status = "Projektfájl-kontextus törölve." }) {
                                Text("Csatolmányok törlése")
                            }
                        }
                        Button(onClick = {
                            val contextText = selectedProjectFiles.joinToString("\n\n") { (name, source) ->
                                "### $name\n$source"
                            }
                            onActivateSkill(skill.id, contextText)
                        }, enabled = !busy) {
                            Text(if (activeSkillId == skill.id) "Programozási mód / kontextus frissítése" else "Programozási mód aktiválása")
                        }
                    } else {
                        Text("A képgenerálás külön műveletként használható lent.", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        HorizontalDivider()
        Text("Képgenerálás", style = MaterialTheme.typography.titleLarge)
        Text("A CHASE az OpenAI képgeneráló szolgáltatását használja. Az API-kulcsot csak a memóriában tartjuk; nem mentjük el. Csak jogosultan használt kulcsot adj meg. Az API-használat díjköteles lehet, a hozzáférést és számlázást a fiók tulajdonosa kezelje.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("OpenAI API-kulcs") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation()
        )
        OutlinedTextField(
            value = imagePrompt,
            onValueChange = { imagePrompt = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            label = { Text("Milyen képet készítsen?") }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = imageSize == "1024x1024", onClick = { imageSize = "1024x1024" }, label = { Text("Négyzet") })
            FilterChip(selected = imageSize == "1536x1024", onClick = { imageSize = "1536x1024" }, label = { Text("Fekvő") })
            FilterChip(selected = imageSize == "1024x1536", onClick = { imageSize = "1024x1536" }, label = { Text("Álló") })
        }
        Button(
            onClick = {
                scope.launch {
                    busy = true
                    status = "Kép készítése folyamatban…"
                    image = null
                    try {
                        image = generator.generate(apiKey.trim(), imagePrompt.trim(), imageSize)
                        status = "A kép elkészült."
                    } catch (error: Exception) {
                        status = error.message ?: "A képgenerálás nem sikerült."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && apiKey.isNotBlank() && imagePrompt.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Generálás…" else "Kép generálása") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        image?.let { bitmap ->
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "A CHASE által generált kép",
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp)
            )
            OutlinedButton(onClick = { saveImageLauncher.launch("chase-generated.png") }, modifier = Modifier.fillMaxWidth()) {
                Text("Kép mentése…")
            }
        }
    }
}
