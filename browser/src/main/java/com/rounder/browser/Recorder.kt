package com.rounder.browser

import android.app.Activity
import android.app.Notification
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.core.app.ServiceCompat
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Films the browsing session to a video in the phone's Movies folder. Android asks before every recording. */
class RecorderService : Service() {
    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var display: VirtualDisplay? = null
    private var output: ParcelFileDescriptor? = null
    private var file: Uri? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP || intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val stop = android.app.PendingIntent.getService(this, 0, Intent(this, RecorderService::class.java).setAction(STOP), android.app.PendingIntent.FLAG_IMMUTABLE)
        val shown = Notification.Builder(this, Channel.TOOLS.make(this)).setSmallIcon(R.drawable.ic_record).setContentTitle("Recording the screen")
            .addAction(Notification.Action.Builder(null, "Stop", stop).build()).setOngoing(true).build()
        ServiceCompat.startForeground(this, 4, shown, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
        @Suppress("DEPRECATION") // the replacement needs Android 13
        val consent: Intent? = intent.getParcelableExtra("consent")
        if (consent == null || runCatching { record(consent) }.isFailure) {
            Browser.ui?.say("The recording couldn't be started")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun record(consent: Intent) {
        val projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, consent)!!
        this.projection = projection
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopSelf()
        }, Browser.main)
        val metrics = resources.displayMetrics
        // Phones' video encoders want even sizes, and more than 1080 across only makes the file larger.
        val scale = minOf(1f, 1080f / minOf(metrics.widthPixels, metrics.heightPixels))
        val width = (metrics.widthPixels * scale).toInt() / 16 * 16
        val height = (metrics.heightPixels * scale).toInt() / 16 * 16
        val out = createFile()
        output = out
        @Suppress("DEPRECATION") // the replacement needs Android 12
        val recorder = MediaRecorder().apply {
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            setVideoSize(width, height)
            setVideoFrameRate(30)
            setVideoEncodingBitRate(6_000_000)
            setOutputFile(out.fileDescriptor)
            prepare()
        }
        this.recorder = recorder
        display = projection.createVirtualDisplay("Recording", width, height, metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, recorder.surface, null, null)
        recorder.start()
        started = true
        isOn = true
        Browser.ui?.showTask("Recording the screen", "Stop") { stop() }
    }

    private fun createFile(): ParcelFileDescriptor {
        val name = "Browsing " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")) + ".mp4"
        if (Build.VERSION.SDK_INT < 29) {
            val video = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), name)
            file = FileProvider.getUriForFile(this, "$packageName.files", video)
            return ParcelFileDescriptor.open(video, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
        file = uri
        return contentResolver.openFileDescriptor(uri, "rw")!!
    }

    override fun onDestroy() {
        isOn = false
        display?.release()
        // Stopping within the first moments leaves nothing worth keeping, and the recorder says so by failing.
        val ok = started && runCatching { recorder?.stop() }.isSuccess
        recorder?.release()
        output?.close()
        projection?.stop()
        val file = file
        if (file != null) {
            if (!ok) contentResolver.delete(file, null, null)
            else if (Build.VERSION.SDK_INT >= 29) contentResolver.update(file, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
        Browser.ui?.run {
            hideTask()
            if (ok) say("The recording is in your Movies folder", "Watch") { Downloads.open(this, file!!, "video/mp4") }
        }
    }

    companion object {
        private const val STOP = "stop"
        var isOn = false
            private set

        fun start(ui: MainActivity) {
            ui.forResult(ui.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()) { consent ->
                if (consent != null) ui.startForegroundService(Intent(ui, RecorderService::class.java).putExtra("consent", consent))
            }
        }

        fun stop() {
            Browser.app.stopService(Intent(Browser.app, RecorderService::class.java))
        }
    }
}
