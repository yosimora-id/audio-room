package id.yosimora.audioroom

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Picked(val uri: Uri, val name: String) {
    val baseName get() = name.substringBeforeLast('.')
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    var tab by mutableStateOf(0)
    var error by mutableStateOf<String?>(null)

    // Konversi
    var files by mutableStateOf(listOf<Picked>())
    var format by mutableStateOf(Format.MP3)
    var bitrate by mutableStateOf(192)
    var normalize by mutableStateOf(false)

    // Potong
    var trimFile by mutableStateOf<Picked?>(null)
    var trimDuration by mutableStateOf(0L)
    var trimStart by mutableStateOf(0L)
    var trimEnd by mutableStateOf(0L)
    var trimName by mutableStateOf("")
    var trimFormat by mutableStateOf(Format.MP3)

    // Editing room
    var editFile by mutableStateOf<Picked?>(null)
    var editName by mutableStateOf("")
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var album by mutableStateOf("")
    var cover by mutableStateOf<Uri?>(null)
    var coverPreview by mutableStateOf<Bitmap?>(null)
    /** Gambar yang sedang diatur posisinya karena belum 1:1. */
    var cropSource by mutableStateOf<Bitmap?>(null)

    init {
        if (!JobQueue.state.value.running) {
            app.cacheDir.listFiles { f -> f.name.startsWith("cover_") || f.name.startsWith("proses_") }
                ?.forEach { it.delete() }
        }
    }

    fun pickCover(uri: Uri) {
        viewModelScope.launch {
            error = null
            val image = withContext(Dispatchers.IO) { Cover.load(getApplication(), uri) }
            when {
                image == null -> error = "Gambar tidak bisa dibuka"
                image.width == image.height -> useCover(image, 0, 0, image.width)
                else -> cropSource = image
            }
        }
    }

    fun useCover(image: Bitmap, left: Int, top: Int, side: Int) {
        cropSource = null
        viewModelScope.launch {
            try {
                val (uri, preview) = withContext(Dispatchers.IO) {
                    Cover.save(getApplication(), image, left, top, side)
                }
                cover = uri
                coverPreview = preview
            } catch (e: Exception) {
                error = "Gagal menyiapkan sampul: ${e.message}"
            }
        }
    }

    /** File yang dikirim lewat menu Bagikan. */
    fun receiveShared(uris: List<Uri>) {
        if (uris.isEmpty()) return
        tab = 0
        error = null
        addFiles(uris)
    }

    private fun picked(uri: Uri) = Picked(uri, Engine.displayName(getApplication(), uri))

    fun addFiles(uris: List<Uri>) {
        files = (files + uris.map(::picked)).distinctBy { it.uri }
    }

    private fun load(uri: Uri, then: (Picked, Probe) -> Unit) {
        viewModelScope.launch {
            error = null
            val file = picked(uri)
            val probe = withContext(Dispatchers.IO) { Engine.probe(getApplication(), uri) }
            if (probe == null || !probe.hasAudio) error = "${file.name} tidak punya suara yang bisa dibaca"
            else then(file, probe)
        }
    }

    fun openForTrim(uri: Uri) = load(uri) { file, probe ->
        trimFile = file
        trimDuration = probe.durationMs
        trimStart = 0L
        trimEnd = probe.durationMs
        trimName = file.baseName + " (potongan)"
    }

    fun openForEdit(uri: Uri) = load(uri) { file, probe ->
        if (Format.fromName(file.name) == null) {
            error = "Format ini belum bisa diedit. Konversi dulu ke MP3, M4A, atau FLAC."
            return@load
        }
        editFile = file
        editName = file.baseName
        title = probe.tags.title
        artist = probe.tags.artist
        album = probe.tags.album
        cover = null
        coverPreview = null
        cropSource = null
    }

    fun convert() = JobQueue.add(
        getApplication(),
        files.map { Job(it.uri, it.baseName, format, bitrate, normalize = normalize) },
    )

    fun trim() {
        val file = trimFile ?: return
        JobQueue.add(
            getApplication(),
            listOf(Job(file.uri, trimName, trimFormat, 192, trimStart, trimEnd, normalize = normalize)),
        )
    }

    fun saveEdit() {
        val file = editFile ?: return
        val type = Format.fromName(file.name) ?: return
        JobQueue.add(
            getApplication(),
            listOf(Job(file.uri, editName, type, tags = Tags(title, artist, album), cover = cover)),
        )
    }
}
