package id.yosimora.audioroom

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay

private val MEDIA = arrayOf("audio/*", "video/*", "application/ogg")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatPicker(selected: Format, onSelect: (Format) -> Unit) {
    Text("Format hasil", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Format.entries.forEach {
            FilterChip(selected = it == selected, onClick = { onSelect(it) }, label = { Text(it.label) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConvertScreen(model: MainViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        model.addFiles(it)
    }
    Button(onClick = { picker.launch(MEDIA) }, modifier = Modifier.fillMaxWidth()) {
        Text("Pilih video atau audio")
    }
    model.files.forEach { file ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(file.name, Modifier.weight(1f))
            TextButton(onClick = { model.files = model.files - file }) { Text("Hapus") }
        }
    }
    FormatPicker(model.format) { model.format = it }
    if (model.format.lossy) {
        Text("Kualitas", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(128, 192, 256, 320).forEach {
                FilterChip(
                    selected = model.bitrate == it,
                    onClick = { model.bitrate = it },
                    label = { Text("$it kbps") },
                )
            }
        }
    }
    NormalizeSwitch(model)
    Button(
        onClick = model::convert,
        enabled = model.files.isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Konversi ${model.files.size} file") }
}

private fun time(ms: Long): String =
    String.format(Locale.US, "%d:%04.1f", ms / 60000, (ms % 60000) / 1000.0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrimScreen(model: MainViewModel, queue: QueueState) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.openForTrim(it)
    }
    OutlinedButton(onClick = { picker.launch(MEDIA) }, modifier = Modifier.fillMaxWidth()) {
        Text(model.trimFile?.name ?: "Pilih file untuk dipotong")
    }
    val file = model.trimFile ?: return
    val max = model.trimDuration.toFloat().coerceAtLeast(1f)

    RangeSlider(
        value = model.trimStart.toFloat()..model.trimEnd.toFloat(),
        valueRange = 0f..max,
        onValueChange = {
            model.trimStart = it.start.toLong()
            model.trimEnd = it.endInclusive.toLong()
        },
    )
    Stepper("Mulai", model.trimStart) {
        model.trimStart = (model.trimStart + it).coerceIn(0L, model.trimEnd)
    }
    Stepper("Akhir", model.trimEnd) {
        model.trimEnd = (model.trimEnd + it).coerceIn(model.trimStart, model.trimDuration)
    }
    Preview(file.uri, model.trimStart, model.trimEnd)

    OutlinedTextField(
        value = model.trimName,
        onValueChange = { model.trimName = it },
        label = { Text("Nama file") },
        modifier = Modifier.fillMaxWidth(),
    )
    FormatPicker(model.trimFormat) { model.trimFormat = it }
    NormalizeSwitch(model)
    Button(
        onClick = model::trim,
        enabled = model.trimEnd - model.trimStart >= 500 && !queue.running,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Potong (${time(model.trimEnd - model.trimStart)})") }

    val output = queue.lastOutput
    if (!queue.running && output != null) {
        OutlinedButton(onClick = { setRingtone(context, output) }, modifier = Modifier.fillMaxWidth()) {
            Text("Jadikan hasil terakhir nada dering")
        }
    }
}

@Composable
private fun Stepper(label: String, value: Long, change: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label ${time(value)}", Modifier.weight(1f))
        TextButton(onClick = { change(-1000) }) { Text("-1 dtk") }
        TextButton(onClick = { change(-100) }) { Text("-0,1") }
        TextButton(onClick = { change(100) }) { Text("+0,1") }
        TextButton(onClick = { change(1000) }) { Text("+1 dtk") }
    }
}

@Composable
private fun Preview(uri: Uri, start: Long, end: Long) {
    val context = LocalContext.current
    var player by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(uri) { mutableStateOf(false) }

    DisposableEffect(uri) {
        val created = try {
            MediaPlayer().apply {
                setDataSource(context, uri)
                prepare()
            }
        } catch (e: Exception) {
            null
        }
        player = created
        onDispose { created?.release() }
    }
    LaunchedEffect(playing) {
        val p = player ?: return@LaunchedEffect
        if (!playing) return@LaunchedEffect
        p.seekTo(start, MediaPlayer.SEEK_CLOSEST)
        p.start()
        delay((end - start).coerceAtLeast(0L))
        playing = false
    }
    LaunchedEffect(playing, player) {
        if (!playing) player?.takeIf { it.isPlaying }?.pause()
    }
    OutlinedButton(onClick = { playing = !playing }, enabled = player != null) {
        Text(if (playing) "Stop" else "Dengarkan potongan")
    }
}

private fun setRingtone(context: Context, uri: Uri) {
    if (!Settings.System.canWrite(context)) {
        Toast.makeText(context, "Izinkan dulu, lalu tekan tombolnya lagi", Toast.LENGTH_LONG).show()
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")),
        )
        return
    }
    val message = try {
        RingtoneManager.setActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE, uri)
        "Nada dering diganti"
    } catch (e: Exception) {
        "Gagal: ${e.message}"
    }
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

@Composable
fun EditScreen(model: MainViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.openForEdit(it)
    }
    val image = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.pickCover(it)
    }
    OutlinedButton(
        onClick = { picker.launch(arrayOf("audio/*", "application/ogg")) },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(model.editFile?.name ?: "Pilih lagu untuk diedit") }

    val file = model.editFile ?: return

    Field("Nama file", model.editName) { model.editName = it }
    Field("Judul", model.title) { model.title = it }
    Field("Penyanyi", model.artist) { model.artist = it }
    Field("Album", model.album) { model.album = it }

    if (Format.fromName(file.name)?.cover == true) {
        OutlinedButton(onClick = { image.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (model.cover == null) "Ganti sampul lagu" else "Pilih gambar lain")
        }
        model.coverPreview?.let {
            Image(it.asImageBitmap(), contentDescription = "Sampul baru", modifier = Modifier.size(160.dp))
        }
        model.cropSource?.let { source ->
            CropDialog(source, onCancel = { model.cropSource = null }) { left, top, side ->
                model.useCover(source, left, top, side)
            }
        }
    } else {
        Text("Sampul lagu hanya didukung untuk MP3, M4A, dan FLAC.")
    }
    Button(onClick = model::saveEdit, modifier = Modifier.fillMaxWidth()) { Text("Simpan sebagai file baru") }
}

@Composable
private fun Field(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = change,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun NormalizeSwitch(model: MainViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Samakan volume")
            Text("Proses jadi sedikit lebih lama", style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = model.normalize, onCheckedChange = { model.normalize = it })
    }
}
