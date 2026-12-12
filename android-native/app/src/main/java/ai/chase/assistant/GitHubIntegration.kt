package ai.chase.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private class GitHubTokenStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("chase-github-secure", Context.MODE_PRIVATE)
    private val alias = "chase_github_token_key"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    fun save(token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        prefs.edit()
            .putString("nonce", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("token", Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP))
            .apply()
    }

    fun read(): String? = runCatching {
        val nonce = prefs.getString("nonce", null) ?: return null
        val encrypted = prefs.getString("token", null) ?: return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(nonce, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    fun clear() {
        prefs.edit().clear().apply()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias) }
    }
    fun hasToken(): Boolean = prefs.contains("token")
}

private data class GitHubRepo(val fullName: String, val defaultBranch: String, val privateRepo: Boolean)
private data class GitHubEntry(val name: String, val path: String, val type: String, val sha: String, val size: Long)
private data class GitHubTextFile(val path: String, val sha: String, val text: String)

private class GitHubApi(private val tokenStore: GitHubTokenStore) {
    private fun request(method: String, path: String, body: JSONObject? = null): String {
        val token = tokenStore.read() ?: throw IllegalStateException("Nincs GitHub-hozzáférés beállítva.")
        val connection = (URL("https://api.github.com" + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer " + token)
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "CHASE-AI-Android")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(response).optString("message") }.getOrDefault("")
                throw IllegalStateException("GitHub API (" + code + "): " + if (detail.isNotBlank()) detail else "A kérés nem sikerült.")
            }
            return response
        } finally { connection.disconnect() }
    }

    fun repositories(): List<GitHubRepo> {
        val array = JSONArray(request("GET", "/user/repos?per_page=100&sort=updated&affiliation=owner,collaborator,organization_member"))
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                add(GitHubRepo(item.optString("full_name"), item.optString("default_branch", "main"), item.optBoolean("private")))
            }
        }
    }

    private fun encodedPath(path: String): String = path.split("/").filter { it.isNotEmpty() }.joinToString("/") {
        URLEncoder.encode(it, "UTF-8").replace("+", "%20")
    }

    fun contents(repo: GitHubRepo, path: String): List<GitHubEntry> {
        val suffix = if (path.isBlank()) "" else "/" + encodedPath(path)
        val ref = URLEncoder.encode(repo.defaultBranch, "UTF-8")
        val array = JSONArray(request("GET", "/repos/" + repo.fullName + "/contents" + suffix + "?ref=" + ref))
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                add(GitHubEntry(item.optString("name"), item.optString("path"), item.optString("type"), item.optString("sha"), item.optLong("size")))
            }
        }.sortedWith(compareBy<GitHubEntry>({ it.type != "dir" }, { it.name.lowercase() }))
    }

    fun readTextFile(repo: GitHubRepo, entry: GitHubEntry): GitHubTextFile {
        require(entry.size <= 1000000L) { "A fájl nagyobb 1 MB-nál; a szerkesztő ezt nem nyitja meg." }
        val ref = URLEncoder.encode(repo.defaultBranch, "UTF-8")
        val obj = JSONObject(request("GET", "/repos/" + repo.fullName + "/contents/" + encodedPath(entry.path) + "?ref=" + ref))
        require(obj.optString("encoding") == "base64") { "Ez a fájl nem olvasható Base64 szövegként." }
        val bytes = Base64.decode(obj.optString("content").replace("\n", "").replace("\r", ""), Base64.DEFAULT)
        val text = String(bytes, Charsets.UTF_8)
        require(!text.contains('\u0000')) { "Bináris fájl szerkesztése nem támogatott." }
        return GitHubTextFile(obj.optString("path"), obj.optString("sha"), text)
    }

    fun commit(repo: GitHubRepo, file: GitHubTextFile, updatedText: String, message: String): String {
        require(message.isNotBlank()) { "A commitüzenet nem lehet üres." }
        val payload = JSONObject()
            .put("message", message.trim())
            .put("content", Base64.encodeToString(updatedText.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
            .put("sha", file.sha)
            .put("branch", repo.defaultBranch)
        val response = JSONObject(request("PUT", "/repos/" + repo.fullName + "/contents/" + encodedPath(file.path), payload))
        return response.optJSONObject("commit")?.optString("html_url").orEmpty()
    }
}

@Composable
internal fun GitHubWorkspaceScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val tokenStore = remember { GitHubTokenStore(context) }
    val api = remember { GitHubApi(tokenStore) }
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var connected by remember { mutableStateOf(tokenStore.hasToken()) }
    var repositories by remember { mutableStateOf<List<GitHubRepo>>(emptyList()) }
    var selectedRepo by remember { mutableStateOf<GitHubRepo?>(null) }
    var currentPath by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<GitHubEntry>>(emptyList()) }
    var openFile by remember { mutableStateOf<GitHubTextFile?>(null) }
    var editedText by remember { mutableStateOf("") }
    var commitMessage by remember { mutableStateOf("Update from CHASE AI") }
    var confirmCommit by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("A token titkosítva, Android Keystore-kulccsal védve tárolódik.") }

    fun loadRepositories() {
        scope.launch {
            busy = true
            try {
                repositories = withContext(Dispatchers.IO) { api.repositories() }
                selectedRepo = null
                openFile = null
                status = "Repository-k betöltve: " + repositories.size
            } catch (error: Exception) { status = error.message ?: "A repository-k betöltése nem sikerült." }
            finally { busy = false }
        }
    }

    fun loadContents(repo: GitHubRepo, path: String) {
        scope.launch {
            busy = true
            try {
                entries = withContext(Dispatchers.IO) { api.contents(repo, path) }
                currentPath = path
                openFile = null
                status = repo.fullName + " · " + if (path.isBlank()) "gyökér" else path
            } catch (error: Exception) { status = error.message ?: "A fájllista betöltése nem sikerült." }
            finally { busy = false }
        }
    }

    LaunchedEffect(Unit) { if (connected) loadRepositories() }

    Column(modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("GitHub", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (connected) TextButton(onClick = {
                tokenStore.clear()
                connected = false
                token = ""
                repositories = emptyList()
                selectedRepo = null
                openFile = null
                status = "GitHub-kapcsolat bontva; a helyi token törölve."
            }) { Text("Leválasztás") }
        }
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!connected) {
            Spacer(Modifier.height(12.dp))
            Text("Fine-grained GitHub personal access token szükséges. Jogosultság: Metadata (Read-only) és Contents (Read and write), lehetőleg csak a kiválasztott repository-kra.")
            OutlinedTextField(value = token, onValueChange = { token = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("GitHub token") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            Button(onClick = {
                val candidate = token.trim()
                if (!(candidate.startsWith("github_pat_") || candidate.startsWith("ghp_") || candidate.startsWith("gho_"))) {
                    status = "Nem felismert GitHub-token formátum."
                } else {
                    tokenStore.save(candidate)
                    token = ""
                    connected = true
                    loadRepositories()
                }
            }, enabled = token.isNotBlank() && !busy, modifier = Modifier.padding(top = 8.dp)) {
                Text("Titkosított mentés és csatlakozás")
            }
        } else if (selectedRepo == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Repository-k", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { loadRepositories() }, enabled = !busy) { Text("Frissítés") }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(repositories) { repo ->
                    Column(Modifier.fillMaxWidth().clickable { selectedRepo = repo; loadContents(repo, "") }.padding(vertical = 10.dp)) {
                        Text(repo.fullName, style = MaterialTheme.typography.bodyLarge)
                        Text((if (repo.privateRepo) "Privát" else "Nyilvános") + " · " + repo.defaultBranch, style = MaterialTheme.typography.labelSmall)
                    }
                    HorizontalDivider()
                }
            }
        } else {
            val repo = selectedRepo!!
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { selectedRepo = null; openFile = null }) { Text("Repository-k") }
                Text(repo.fullName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            }
            if (openFile == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (currentPath.isBlank()) "Fájlok" else currentPath, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { loadContents(repo, currentPath.substringBeforeLast('/', "")) },
                        enabled = currentPath.isNotBlank() && !busy) { Text("Vissza") }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(entries) { entry ->
                        Column(Modifier.fillMaxWidth().clickable {
                            if (entry.type == "dir") loadContents(repo, entry.path)
                            else scope.launch {
                                busy = true
                                try {
                                    val file = withContext(Dispatchers.IO) { api.readTextFile(repo, entry) }
                                    openFile = file
                                    editedText = file.text
                                    status = "Megnyitva: " + file.path
                                } catch (error: Exception) { status = error.message ?: "A fájl megnyitása nem sikerült." }
                                finally { busy = false }
                            }
                        }.padding(vertical = 10.dp)) {
                            Text((if (entry.type == "dir") "📁 " else "📄 ") + entry.name)
                            Text(if (entry.type == "dir") "Mappa" else entry.size.toString() + " bájt",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider()
                    }
                }
            } else {
                val file = openFile!!
                Text(file.path, style = MaterialTheme.typography.labelSmall)
                OutlinedTextField(value = editedText, onValueChange = { editedText = it },
                    modifier = Modifier.fillMaxWidth().weight(1f), minLines = 8, label = { Text("Fájl tartalma") })
                OutlinedTextField(value = commitMessage, onValueChange = { commitMessage = it },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Commit üzenet") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { openFile = null }, enabled = !busy) { Text("Mégse") }
                    Button(onClick = { confirmCommit = true }, enabled = !busy && editedText != file.text && commitMessage.isNotBlank()) { Text("Commit…") }
                }
            }
        }
    }

    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (confirmCommit && openFile != null && selectedRepo != null) {
        val file = openFile!!
        AlertDialog(
            onDismissRequest = { confirmCommit = false },
            title = { Text("Commit jóváhagyása") },
            text = {
                Column {
                    Text("Repository: " + selectedRepo!!.fullName)
                    Text("Fájl: " + file.path)
                    Text("Branch: " + selectedRepo!!.defaultBranch)
                    Spacer(Modifier.height(8.dp))
                    Text("Eredeti részlet: " + file.text.take(180))
                    Spacer(Modifier.height(6.dp))
                    Text("Új részlet: " + editedText.take(180))
                    Spacer(Modifier.height(8.dp))
                    Text("A módosítás közvetlenül a kiválasztott branch-re kerül.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCommit = false
                    scope.launch {
                        busy = true
                        try {
                            val activeRepo = selectedRepo ?: throw IllegalStateException("Nincs kiválasztott repository.")
                            val url = withContext(Dispatchers.IO) { api.commit(activeRepo, file, editedText, commitMessage) }
                            status = if (url.isNotBlank()) "Commit elkészült: " + url else "Commit elkészült."
                            openFile = null
                            loadContents(activeRepo, currentPath)
                        } catch (error: Exception) { status = error.message ?: "A commit nem sikerült." }
                        finally { busy = false }
                    }
                }) { Text("Commit véglegesítése") }
            },
            dismissButton = { TextButton(onClick = { confirmCommit = false }) { Text("Vissza") } }
        )
    }
}
