package io.github.sayururehan.wally.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import io.github.sayururehan.wally.BuildConfig
import io.github.sayururehan.wally.core.Versions
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

data class Release(val version: String, val notes: String, val apkUrl: String, val size: Long, val sha256: String?)

/**
 * Finds and installs new versions from GitHub Releases.
 *
 * This is the only code in Wally that uses the network. It only reads from GitHub, and sends nothing
 * about the user. CI fails if networking code appears anywhere else.
 */
class Updater(private val context: Context) {

    /** The newer release, or null if this version is the latest. */
    suspend fun findUpdate(): Release? = withContext(Dispatchers.IO) {
        val c = open("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
        try {
            if (c.responseCode == 404) return@withContext null // Nothing released yet.
            if (c.responseCode != 200) throw IOException("GitHub answered ${c.responseCode}")
            val o = JSONObject(c.inputStream.bufferedReader().readText())
            val version = o.getString("tag_name").removePrefix("v")
            if (!Versions.isNewer(version, BuildConfig.VERSION_NAME)) return@withContext null
            val assets = o.getJSONArray("assets")
            val apk = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name").endsWith(".apk") }
                ?: return@withContext null // The APK is still being uploaded.
            Release(
                version, o.optString("body").trim(), apk.getString("browser_download_url"), apk.getLong("size"),
                apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
            )
        } catch (e: JSONException) {
            throw IOException("GitHub sent an answer Wally couldn't read", e)
        } finally {
            c.disconnect()
        }
    }

    fun canInstall() = context.packageManager.canRequestPackageInstalls()

    /** Downloads the release and hands it to Android. Progress and failures appear in [status]. */
    suspend fun install(release: Release) = withContext(Dispatchers.IO) {
        val apk = File(context.cacheDir, "update.apk")
        try {
            status.value = Status.Downloading(0f)
            download(release, apk)
            installFile(apk)
        } catch (e: IOException) {
            status.value = Status.Failed(e.message ?: "The download failed")
        } finally {
            apk.delete()
        }
    }

    internal fun installFile(apk: File) {
        check(apk)
        status.value = Status.Installing
        commit(apk)
    }

    private fun download(release: Release, to: File) {
        val sha = MessageDigest.getInstance("SHA-256")
        val c = open(release.apkUrl)
        try {
            if (c.responseCode != 200) throw IOException("GitHub answered ${c.responseCode}")
            var done = 0L
            c.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n); sha.update(buffer, 0, n)
                        done += n
                        status.value = Status.Downloading((done.toFloat() / release.size).coerceIn(0f, 1f))
                    }
                }
            }
            if (done != release.size) throw IOException("The download was cut off. Try again.")
        } finally {
            c.disconnect()
        }
        val actual = sha.digest().joinToString("") { "%02x".format(it) }
        if (release.sha256 != null && release.sha256 != actual) throw IOException("The download was damaged. Try again.")
    }

    private fun check(apk: File) {
        val info = context.packageManager.getPackageArchiveInfo(apk.path, 0)
        if (info?.packageName != context.packageName) throw IOException("That file isn't an update for this app.")
    }

    /** Android refuses this unless the APK is signed with the same key as the installed app. */
    private fun commit(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("wally.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val result = PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags)
            session.commit(result.intentSender)
        }
    }

    private fun open(address: String): HttpURLConnection {
        var url = URL(address)
        repeat(5) {
            if (url.protocol != "https" || !isGitHub(url.host)) throw IOException("Refused to contact ${url.host}")
            val c = url.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false // Followed by hand, so every host is checked.
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "Wally")
            if (c.responseCode !in 301..308 || c.responseCode == 304) return c
            val next = c.getHeaderField("Location")
            c.disconnect()
            url = URL(url, next ?: throw IOException("GitHub sent a bad redirect"))
        }
        throw IOException("Too many redirects")
    }

    private fun isGitHub(host: String) =
        host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com")

    sealed interface Status {
        data object Idle : Status
        data class Downloading(val progress: Float) : Status
        data object Installing : Status
        data class Failed(val reason: String) : Status
    }

    companion object {
        val status = MutableStateFlow<Status>(Status.Idle)
    }
}

/** Android reports here how the installation went. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.status.value = Updater.Status.Idle
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                Updater.status.value = Updater.Status.Failed("This update is signed differently from your installed version, so Android refused it. Your data is safe.")
            else -> Updater.status.value =
                Updater.Status.Failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android couldn't install the update")
        }
    }
}
