package ai.chase.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

data class ChatMessage(val fromUser: Boolean, val text: String)

/**
 * Native inference boundary. The UI never pretends that a model is loaded.
 * A llama.cpp/ GGUF JNI backend will implement this interface in the next stage.
 */
interface LocalInferenceEngine {
    val isReady: Boolean
    suspend fun load(modelPath: String)
    suspend fun generate(prompt: String): String
}

class NotConfiguredInferenceEngine : LocalInferenceEngine {
    override val isReady = false
    override suspend fun load(modelPath: String) {
        throw IllegalStateException("A natív GGUF inference motor még nincs csatlakoztatva.")
    }
    override suspend fun generate(prompt: String): String {
        throw IllegalStateException("Nincs betöltött helyi modell. A natív inference motor integrációja következik.")
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ChaseApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChaseApp() {
    val engine = remember { NotConfiguredInferenceEngine() }
    val messages = remember { mutableStateListOf<ChatMessage>() }
    var prompt by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Natív CHASE felület – a helyi modellmotor integrációja még hátravan.") }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Column { Text("CHASE AI"); Text("Natív Android", style = MaterialTheme.typography.labelSmall) } }
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp) {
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
                        Button(
                            enabled = prompt.isNotBlank() && !busy,
                            onClick = {
                                val text = prompt.trim()
                                prompt = ""
                                messages.add(ChatMessage(true, text))
                                busy = true
                                scope.launch {
                                    try {
                                        messages.add(ChatMessage(false, engine.generate(text)))
                                    } catch (e: Exception) {
                                        status = e.message ?: "A helyi modell nem érhető el."
                                        messages.add(ChatMessage(false, "A helyi modellmotor még nincs telepítve. A natív felület már működik, az inference backend fejlesztése következik."))
                                    } finally { busy = false }
                                }
                            }
                        ) { Text("Küldés") }
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp)) {
                Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(status, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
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
                                shape = MaterialTheme.shapes.large,
                                modifier = Modifier.widthIn(max = 320.dp)
                            ) {
                                Text(message.text, modifier = Modifier.padding(12.dp), color = if (message.fromUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
