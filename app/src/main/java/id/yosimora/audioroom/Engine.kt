package id.yosimora.audioroom

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import java.io.File
import java.util.Locale

enum class Format(
    val label: String,
    val ext: String,
    val mime: String,
    val codec: String,
    val lossy: Boolean,
    val cover: Boolean,
) {
    MP3("MP3", "mp3", "audio/mpeg", "libmp3lame", true, true),
    M4A("M4A", "m4a", "audio/mp4", "aac", true, true),
    OGG("OGG", "ogg", "audio/ogg", "libvorbis", true, false),
    OPUS("OPUS", "opus", "audio/ogg", "libopus", true, false),
    FLAC("FLAC", "flac", "audio/flac", "flac", false, true),
    WAV("WAV", "wav", "audio/x-wav", "pcm_s16le", false, false);

    companion object {
        fun fromName(name: String): Format? =
            entries.firstOrNull { it.ext == name.substringAfterLast('.', "").lowercase() }
    }
}

data class Tags(val title: String, val artist: String, val album: String)

data class Job(
    val input: Uri,
    val outName: String,
    val format: Format,
    val bitrate: Int = 192,
    val startMs: Long? = null,
    val endMs: Long? = null,
    /** Tidak null = mode editing room: audio disalin tanpa encode ulang. */
    val tags: Tags? = null,
    val cover: Uri? = null,
)

data class Probe(
    val durationMs: Long,
    val hasAudio: Boolean,
    val coverIndex: Int?,
    val tags: Tags,
)

object Engine {
    private fun saf(context: Context, uri: Uri): String =
        FFmpegKitConfig.getSafParameterForRead(context, uri)

    fun probe(context: Context, uri: Uri): Probe? {
        val info = FFprobeKit.getMediaInformation(saf(context, uri)).mediaInformation ?: return null
        val streams = info.streams
        val audio = streams.firstOrNull { it.type == "audio" }
        var videoIndex = -1
        var coverIndex: Int? = null
        for (s in streams) {
            if (s.type != "video") continue
            videoIndex++
            val pic = s.allProperties?.optJSONObject("disposition")?.optInt("attached_pic") == 1
            if (pic && coverIndex == null) coverIndex = videoIndex
        }
        // OGG/OPUS menyimpan tag di stream, format lain di container.
        fun tag(key: String): String {
            for (source in listOf(info.tags, audio?.tags)) {
                if (source == null) continue
                for (k in source.keys()) {
                    if (k.equals(key, ignoreCase = true)) return source.optString(k)
                }
            }
            return ""
        }
        return Probe(
            durationMs = ((info.duration?.toDoubleOrNull() ?: 0.0) * 1000).toLong(),
            hasAudio = audio != null,
            coverIndex = coverIndex,
            tags = Tags(tag("title"), tag("artist"), tag("album")),
        )
    }

    private fun seconds(ms: Long) = String.format(Locale.US, "%.3f", ms / 1000.0)

    fun arguments(context: Context, job: Job, probe: Probe, output: File): Array<String> {
        val a = mutableListOf("-y", "-hide_banner")
        job.startMs?.let { a += listOf("-ss", seconds(it)) }
        job.endMs?.let { a += listOf("-to", seconds(it)) }
        a += listOf("-i", saf(context, job.input))

        val newCover = job.cover?.takeIf { job.format.cover }
        if (newCover != null) a += listOf("-i", saf(context, newCover))

        a += listOf("-map", "0:a:0", "-map_metadata", "0")
        when {
            newCover != null -> a += listOf(
                "-map", "1:v:0", "-c:v", "mjpeg", "-pix_fmt", "yuvj420p",
                "-filter:v", "scale='min(1000,iw)':-2", "-disposition:v", "attached_pic",
                "-metadata:s:v", "comment=Cover (front)",
            )
            job.format.cover && probe.coverIndex != null -> a += listOf(
                "-map", "0:v:${probe.coverIndex}", "-c:v", "copy", "-disposition:v", "attached_pic",
            )
            else -> a += "-vn"
        }

        val tags = job.tags
        if (tags == null) {
            a += listOf("-c:a", job.format.codec)
            if (job.format.lossy) a += listOf("-b:a", "${job.bitrate}k")
            if (job.format == Format.OPUS) a += listOf("-ac", "2")
        } else {
            a += listOf("-c:a", "copy")
            val flag = if (job.format == Format.OGG || job.format == Format.OPUS) {
                "-metadata:s:a:0"
            } else {
                "-metadata"
            }
            a += listOf(flag, "title=${tags.title}", flag, "artist=${tags.artist}", flag, "album=${tags.album}")
        }
        if (job.format == Format.MP3) a += listOf("-id3v2_version", "3")
        a += output.absolutePath
        return a.toTypedArray()
    }

    /** Menyalin hasil ke Music/AudioRoom. Nama yang sama otomatis diberi nomor. */
    fun publish(context: Context, file: File, name: String, format: Format): Uri {
        val resolver = context.contentResolver
        // Ikuti peta MIME perangkat supaya MediaStore tidak menambahkan ekstensi kedua.
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(format.ext)
            ?.takeIf { it.startsWith("audio/") } ?: format.mime
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "${safeName(name)}.${format.ext}")
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/AudioRoom")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Tidak bisa membuat file di folder Music")
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    fun safeName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trim('.').take(120).ifBlank { "audio" }

    fun displayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0)?.let { name -> return name }
        }
        return uri.lastPathSegment ?: "audio"
    }
}
