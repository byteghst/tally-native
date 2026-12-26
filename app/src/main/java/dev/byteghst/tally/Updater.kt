package dev.byteghst.tally

import android.app.ActivityManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// ---------------------------------------------------------------------------
// Updates without leaving the app: download the release APK, then hand it to Android's PackageInstaller.
// Android itself still shows one confirm screen. UpdateJob looks for new builds while the app is closed.
// ---------------------------------------------------------------------------

object Updater {
    enum class Phase { Idle, Downloading, Ready, Installing, Failed }

    var phase by mutableStateOf(Phase.Idle)
        private set

    /** 0 to 1 while downloading. */
    var progress by mutableStateOf(0f)
        private set

    /** The build [phase] is about. */
    var build by mutableStateOf(0)
        private set

    var error by mutableStateOf("")
        private set

    /** True while waiting for the user to allow "Install unknown apps". */
    var needsPermission by mutableStateOf(false)
        private set

    private lateinit var app: Context
    private var session = 0

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tally_update", Context.MODE_PRIVATE)

    private fun dir(): File = File(app.cacheDir, "updates").apply { mkdirs() }

    private fun file(n: Int): File = File(dir(), "Tally-build-$n.apk")

    /** A finished download of this app at exactly that build. Android checks the signature when installing. */
    private fun valid(f: File, n: Int): Boolean {
        if (!f.exists()) return false
        val info = app.packageManager.getPackageArchiveInfo(f.absolutePath, 0) ?: return false
        return info.packageName == app.packageName && info.longVersionCode == 10000L + n
    }

    fun init(ctx: Context) {
        app = ctx.applicationContext
        // Drop downloads that are already installed.
        dir().listFiles()?.forEach { f ->
            val n = f.name.removePrefix("Tally-build-").removeSuffix(".apk").toIntOrNull()
            if (n == null || n <= BuildConfig.BUILD_NUMBER) f.delete()
        }
    }

    /** One button for everything: downloads if needed, then installs. */
    fun start(ctx: Context, u: UpdateInfo) {
        if (phase == Phase.Downloading) return
        build = u.build
        if (valid(file(u.build), u.build)) {
            phase = Phase.Ready
            install(ctx)
            return
        }
        phase = Phase.Downloading
        progress = 0f
        Store.scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { download(u) }.getOrDefault(false) }
            if (!ok) {
                fail("The download failed. Check your connection and try again.")
                return@launch
            }
            phase = Phase.Ready
            if (inForeground()) {
                install(app)
            } else {
                Notifier.post(app, Notifier.CH_UPDATES, "update", "Update downloaded", "Tap to install Tally 1.0.${u.build}")
            }
        }
    }

    private fun download(u: UpdateInfo): Boolean {
        val part = File(dir(), "download.part")
        val c = URL(u.url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "Tally-Android")
            if (c.responseCode !in 200..299) return false
            val total = c.contentLengthLong
            var done = 0L
            c.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val now = (done.toFloat() / total).coerceAtMost(1f)
                            if (now - progress >= 0.01f) progress = now
                        }
                    }
                }
            }
            if (total > 0 && done != total) return false
            val target = file(u.build)
            return part.renameTo(target) && valid(target, u.build)
        } finally {
            part.delete()
            c.disconnect()
        }
    }

    private fun install(ctx: Context) {
        if (!app.packageManager.canRequestPackageInstalls()) {
            needsPermission = true
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(i) }.onFailure { fail("Allow Tally to install apps in the phone's settings.") }
            return
        }
        needsPermission = false
        phase = Phase.Installing
        val apk = file(build)
        Store.scope.launch {
            val e = withContext(Dispatchers.IO) { runCatching { commit(apk) }.exceptionOrNull() } ?: return@launch
            val why = e.message ?: e.javaClass.simpleName
            if (runCatching { openSystemInstaller(apk) }.isSuccess) {
                phase = Phase.Ready
                Toast.makeText(app, "Using the system installer ($why)", Toast.LENGTH_LONG).show()
            } else {
                fail("Could not start the installer: $why")
            }
        }
    }

    /** Backup route: hand the APK to Android's own install screen. */
    private fun openSystemInstaller(apk: File) {
        val uri = FileProvider.getUriForFile(app, app.packageName + ".share", apk)
        prefs(app).edit().putBoolean("installing", true).apply()
        app.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }

    private fun commit(apk: File) {
        val installer = app.packageManager.packageInstaller
        session = 0
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(app.packageName)
        val id = installer.createSession(params)
        session = id
        installer.openSession(id).use { s ->
            s.openWrite("tally.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                s.fsync(out)
            }
            // Mutable: the installer adds its status to this intent.
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val reply = PendingIntent.getBroadcast(
                app, id, Intent(app, InstallReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable
            )
            prefs(app).edit().putBoolean("installing", true).commit()
            s.commit(reply.intentSender)
        }
    }

    @Suppress("DEPRECATION")
    fun status(ctx: Context, i: Intent) {
        val id = i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0)
        if (session != 0 && id != session) return // an older attempt
        when (val code = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (inForeground()) {
                    runCatching { ctx.startActivity(confirm) }
                } else {
                    confirmNotice(ctx, confirm)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> phase = Phase.Ready // cancelled by the user
            else -> fail(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed (code $code).")
        }
    }

    /** Android blocks opening the confirm screen from the background, so a notification opens it instead. */
    private fun confirmNotice(ctx: Context, confirm: Intent) {
        val open = PendingIntent.getActivity(ctx, 7100, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = androidx.core.app.NotificationCompat.Builder(ctx, Notifier.CH_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_tally)
            .setContentTitle("Update ready")
            .setContentText("Tap to finish installing")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify("update", 1, n) }
    }

    /** Runs in the new version, right after it replaced the old one. */
    fun installed(ctx: Context) {
        if (!prefs(ctx).getBoolean("installing", false)) return
        prefs(ctx).edit().remove("installing").apply()
        Notifier.post(ctx, Notifier.CH_UPDATES, "update", "Tally is updated", "Version 1.0.${BuildConfig.BUILD_NUMBER}. Tap to open.")
    }

    /** Called when the app comes back to the screen, for the return from the permission page. */
    fun resumed() {
        if (needsPermission && phase == Phase.Ready && app.packageManager.canRequestPackageInstalls()) install(app)
    }

    /** A tap on an update notification shows the popup again, even after "Maybe later". */
    fun handleIntent(i: Intent?) {
        if (i?.getStringExtra("type") != "update") return
        i.removeExtra("type")
        Store.dismissUpdate(0)
        Store.checkUpdate(silent = true)
    }

    private fun fail(message: String) {
        error = message
        phase = Phase.Failed
    }

    private fun inForeground(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) = Updater.status(ctx, i)
}

/** Looks for a new build every few hours and notifies once for each. */
class UpdateJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = Store.scope.launch {
            try {
                fetchUpdate()?.let { notifyOnce(it) }
            } catch (e: Exception) {
                // The next run tries again.
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    private fun notifyOnce(u: UpdateInfo) {
        val p = getSharedPreferences("tally_update", Context.MODE_PRIVATE)
        if (p.getInt("notified", 0) >= u.build) return
        if (!getSystemService(NotificationManager::class.java).areNotificationsEnabled()) return
        val what = u.notes.trim().ifEmpty { "Tap to update." }
        Notifier.post(this, Notifier.CH_UPDATES, "update", "Tally 1.0.${u.build} is available", what)
        p.edit().putInt("notified", u.build).apply()
    }

    companion object {
        private const val ID = 4100
        private const val EVERY_MS = 6 * 3_600_000L

        fun schedule(ctx: Context) {
            val jobs = ctx.getSystemService(JobScheduler::class.java)
            if (jobs.getPendingJob(ID) != null) return
            jobs.schedule(
                JobInfo.Builder(ID, ComponentName(ctx, UpdateJob::class.java))
                    .setPeriodic(EVERY_MS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build()
            )
        }
    }
}
