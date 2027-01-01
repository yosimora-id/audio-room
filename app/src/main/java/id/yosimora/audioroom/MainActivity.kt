package id.yosimora.audioroom

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AudioRoomTheme { App(model) } }
    }
}

@Composable
private fun AudioRoomTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
private fun App(model: MainViewModel) {
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val queue by JobQueue.state.collectAsStateWithLifecycle()

    Scaffold { insets ->
        Column(Modifier.fillMaxSize().padding(insets).imePadding()) {
            TabRow(selectedTabIndex = model.tab) {
                listOf("Konversi", "Potong", "Editing Room").forEachIndexed { index, name ->
                    Tab(
                        selected = model.tab == index,
                        onClick = { model.tab = index; model.error = null },
                        text = { Text(name, maxLines = 1) },
                    )
                }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                model.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                when (model.tab) {
                    0 -> ConvertScreen(model)
                    1 -> TrimScreen(model, queue)
                    else -> EditScreen(model)
                }
                QueueCard(queue)
            }
        }
    }
}

@Composable
private fun QueueCard(queue: QueueState) {
    if (!queue.running && queue.messages.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (queue.running) {
                Text("Memproses ${queue.done + 1}/${queue.total}: ${queue.current}")
                LinearProgressIndicator(progress = { queue.progress }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = JobQueue::cancel) { Text("Batalkan") }
            } else {
                Text("Selesai. Hasil ada di Music/AudioRoom")
            }
            queue.messages.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
