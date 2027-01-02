package id.yosimora.audioroom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class QueueState(
    val running: Boolean = false,
    val current: String = "",
    val progress: Float = 0f,
    val done: Int = 0,
    val total: Int = 0,
    val messages: List<String> = emptyList(),
    val lastOutput: Uri? = null,
)

/** Antrean hanya disentuh dari main thread. */
object JobQueue {
    val state = MutableStateFlow(QueueState())
    val pending = ArrayDeque<Job>()
    var cancelled = false

    fun add(context: Context, jobs: List<Job>) {
        if (jobs.isEmpty()) return
        cancelled = false
        pending.addAll(jobs)
        state.update {
            if (it.running) it.copy(total = it.total + jobs.size)
            else QueueState(running = true, total = jobs.size)
        }
        val service = Intent(context, ConvertService::class.java)
        // Teruskan izin baca ke service, penting untuk file yang datang dari menu Bagikan.
        val uris = jobs.map { it.input }.filter { it.scheme == "content" }
        if (uris.isNotEmpty()) {
            service.clipData = ClipData.newRawUri("input", uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            service.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            ContextCompat.startForegroundService(context, service)
        } catch (e: SecurityException) {
            ContextCompat.startForegroundService(context, Intent(context, ConvertService::class.java))
        }
    }

    fun cancel() {
        cancelled = true
        pending.clear()
        FFmpegKit.cancel()
    }
}

class ConvertService : Service() {
    private val scope: CoroutineScope = MainScope()
    private var working = false
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Proses audio", NotificationManager.IMPORTANCE_LOW),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        ServiceCompat.startForeground(
            this, ID, notification("Menyiapkan…", 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        if (!working) {
            working = true
            scope.launch { drain() }
        }
        return START_NOT_STICKY
    }

    private suspend fun drain() {
        while (true) {
            val job = JobQueue.pending.removeFirstOrNull() ?: break
            JobQueue.state.update { it.copy(current = job.outName, progress = 0f) }
            notify(job.outName, 0)
            var output: Uri? = null
            val message = try {
                val (uri, note) = process(job)
                output = uri
                "✓ ${job.outName}.${job.format.ext}$note"
            } catch (e: Exception) {
                "✗ ${job.outName}: ${e.message}"
            }
            JobQueue.state.update {
                it.copy(
                    done = it.done + 1,
                    messages = it.messages + message,
                    lastOutput = output ?: it.lastOutput,
                )
            }
        }
        JobQueue.state.update { it.copy(running = false, current = "", progress = 0f) }
        working = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(lastStartId)
    }

    /** Mengembalikan lokasi hasil dan catatan tambahan untuk pengguna. */
    private suspend fun process(job: Job): Pair<Uri, String> {
        val probe = withContext(Dispatchers.IO) { Engine.probe(this@ConvertService, job.input) }
            ?: error("file tidak bisa dibaca")
        if (!probe.hasAudio) error("file ini tidak punya suara")
        if (JobQueue.cancelled) error("dibatalkan")

        val length = (job.endMs ?: probe.durationMs) - (job.startMs ?: 0L)
        var loudness: Loudness? = null
        var note = ""
        if (job.normalize) {
            val log = run(Engine.measureArguments(this, job), job.outName, length, 0f, 0.5f)
            loudness = Engine.parseLoudness(log)
            if (loudness == null) note = " (volume tidak diubah)"
            if (JobQueue.cancelled) error("dibatalkan")
        }

        val temp = File(cacheDir, "proses_${System.nanoTime()}.${job.format.ext}")
        try {
            run(
                Engine.arguments(this, job, probe, temp, loudness),
                job.outName,
                length,
                if (job.normalize) 0.5f else 0f,
                1f,
            )
            val uri = withContext(Dispatchers.IO) {
                Engine.publish(this@ConvertService, temp, job.outName, job.format)
            }
            return uri to note
        } finally {
            temp.delete()
        }
    }

    /** Menjalankan FFmpeg, melaporkan progres di rentang [from, to], mengembalikan log. */
    private suspend fun run(
        arguments: Array<String>,
        name: String,
        length: Long,
        from: Float,
        to: Float,
    ): String {
        val result = CompletableDeferred<Pair<String?, String>>()
        var lastPercent = -1
        FFmpegKit.executeWithArgumentsAsync(
            arguments,
            { session ->
                val code = session.returnCode
                val log = session.allLogsAsString
                val failure = when {
                    ReturnCode.isSuccess(code) -> null
                    ReturnCode.isCancel(code) -> "dibatalkan"
                    else -> log.trim().lines().takeLast(2).joinToString(" ")
                }
                result.complete(failure to log)
            },
            null,
            { stats ->
                if (length > 0) {
                    val part = (stats.time.toDouble() / length).toFloat().coerceIn(0f, 1f)
                    val fraction = from + part * (to - from)
                    JobQueue.state.update { it.copy(progress = fraction) }
                    val percent = (fraction * 100).toInt()
                    if (percent != lastPercent && percent % 5 == 0) {
                        lastPercent = percent
                        notify(name, percent)
                    }
                }
            },
        )
        val (failure, log) = result.await()
        if (failure != null) error(failure)
        return log
    }

    private fun notification(text: String, percent: Int): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_foreground)
            .setContentTitle("Audio Room")
            .setContentText(text)
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    private fun notify(text: String, percent: Int) {
        getSystemService(NotificationManager::class.java).notify(ID, notification(text, percent))
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "proses"
        const val ID = 1
    }
}
