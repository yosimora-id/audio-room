package id.yosimora.audioroom

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import java.io.File

object Cover {
    private const val MAX_LOAD = 2048
    private const val MAX_SAVE = 1000

    /** Memuat gambar (orientasi EXIF ikut diterapkan) dengan ukuran yang hemat memori. */
    fun load(context: Context, uri: Uri): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_LOAD) {
                val scale = MAX_LOAD.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1),
                )
            }
        }
    } catch (e: Exception) {
        null
    }

    /** Memotong persegi lalu menyimpannya sebagai JPEG di cache. */
    fun save(context: Context, source: Bitmap, left: Int, top: Int, side: Int): Pair<Uri, Bitmap> {
        val size = (minOf(side, MAX_SAVE) / 2 * 2).coerceAtLeast(2)
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(result).apply {
            drawColor(Color.WHITE) // JPEG tidak mengenal transparansi.
            drawBitmap(
                source,
                Rect(left, top, left + side, top + side),
                Rect(0, 0, size, size),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
        }
        val file = File(context.cacheDir, "cover_${System.nanoTime()}.jpg")
        file.outputStream().use { result.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return Uri.fromFile(file) to result
    }
}
