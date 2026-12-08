package com.stiksound.studio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.app.NotificationCompat
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Foreground service (:node_engine) with clean manual start and stop.
 */
class WhatsAppEngineService : Service() {

    companion object {
        private const val CHANNEL_ID = "stiksound_node_engine"
        private const val NOTIF_ID = 1087
        const val ACTION_START = "com.stiksound.studio.ACTION_START_ENGINE"
        const val ACTION_STOP = "com.stiksound.studio.ACTION_STOP_ENGINE"

        @Volatile
        private var nodeStarted = false

        init {
            System.loadLibrary("native-lib")
            System.loadLibrary("node")
        }

        fun startEngine(context: Context) {
            val intent = Intent(context, WhatsAppEngineService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopEngine(context: Context) {
            val intent = Intent(context, WhatsAppEngineService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }

    private external fun startNodeWithArguments(arguments: Array<String>, dataDir: String): Int

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            com.stiksound.studio.engine.LocalBotMediaServer.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            Process.killProcess(Process.myPid())
            return START_NOT_STICKY
        }

        com.stiksound.studio.engine.AppLogger.bindPersistentLogFile(File(filesDir, "bot_worker.log"))
        com.stiksound.studio.engine.StickerProcessTracker.bindBotStateFile(File(filesDir, "bot_process_state.json"))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, buildNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }
        com.stiksound.studio.engine.LocalBotMediaServer.ensureStarted(this)
        if (!nodeStarted) {
            nodeStarted = true
            Thread {
                runCatching {
                    val nodeDir = extractNodeProjectIfNeeded()
                    val mainJs = File(nodeDir, "main.js").absolutePath
                    startNodeWithArguments(arrayOf("node", mainJs), filesDir.absolutePath)
                }
            }.start()
        }
        return START_STICKY
    }

    private fun extractNodeProjectIfNeeded(): File {
        val targetDir = File(filesDir, "nodejs-project")
        val marker = File(targetDir, ".extracted_sha256")
        // Re-extract whenever the bundled Node project changes, so app updates
        // actually replace main.js instead of reusing the first extracted copy.
        val assetHash = assets.open("nodejs-project.zip").use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
        if (File(targetDir, "main.js").exists() &&
            runCatching { marker.readText().trim() }.getOrDefault("") == assetHash
        ) {
            return targetDir
        }
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()

        assets.open("nodejs-project.zip").use { input ->
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val outFile = File(targetDir, entry.name)
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out -> zis.copyTo(out) }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        marker.writeText(assetHash)
        return targetDir
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "WAudioSticker Engine",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
        val openIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pending = if (openIntent != null) {
            android.app.PendingIntent.getActivity(
                this, 0, openIntent,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )
        } else null
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("WAudioSticker")
            .setContentText("WhatsApp service active")
            .setSmallIcon(com.stiksound.studio.R.drawable.ic_launcher_monochrome)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the service and media worker alive when the app is closed from Recents
        com.stiksound.studio.engine.LocalBotMediaServer.ensureStarted(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
