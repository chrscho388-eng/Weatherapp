package at.chrscho.wetter

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Sucht neue Versionen in den GitHub-Releases, lädt sie und öffnet die Installation. */
object Updater {
    private const val RELEASES = "https://github.com/chrscho388-eng/Weatherapp/releases"

    fun installed(c: Context): String = c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "0"

    /** Neuere Version als die installierte oder null. Nicht im Hauptthread aufrufen. */
    fun check(c: Context): String? {
        // Die Weiterleitung auf das neueste Release nennt die Version, ohne das Abruflimit der GitHub-API.
        val latest = open("$RELEASES/latest", "HEAD") { versionOf(it.url.toString()) }
            ?: throw NetException(false, "Kein Release gefunden")
        return latest.takeIf { isNewer(it, installed(c)) }
    }

    /** Lädt die APK, falls sie noch nicht vorliegt. Nicht im Hauptthread aufrufen. */
    fun download(c: Context, version: String): File {
        val dir = File(c.cacheDir, "updates").apply { mkdirs() }
        val apk = File(dir, "Wetter-$version.apk")
        if (apk.exists()) return apk
        dir.listFiles()?.forEach { it.delete() }
        val part = File(dir, "download.part")
        open("$RELEASES/download/v$version/Wetter.apk", "GET") { con ->
            val size = con.inputStream.use { i -> part.outputStream().use { o -> i.copyTo(o) } }
            val expected = con.contentLengthLong
            if (expected >= 0 && size != expected) throw IOException("Download unvollständig")
        }
        if (!part.renameTo(apk)) error("Datei nicht gespeichert")
        return apk
    }

    /** Öffnet den Installationsdialog von Android. */
    fun install(c: Context, apk: File) {
        val uri = FileProvider.getUriForFile(c, "${c.packageName}.files", apk)
        c.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    internal fun versionOf(url: String): String? = Regex("/releases/tag/v(\\d+(?:\\.\\d+)*)$").find(url)?.groupValues?.get(1)

    internal fun isNewer(a: String, b: String): Boolean {
        val x = a.split(".").map { it.toIntOrNull() ?: 0 }
        val y = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    fun errorText(e: Throwable): String = when {
        e is NetException && e.offline -> "Keine Internetverbindung."
        e is IOException -> "Die Updates sind gerade nicht erreichbar. Bitte später erneut versuchen."
        else -> "Interner Fehler (${e.javaClass.simpleName})."
    }

    private fun <T> open(url: String, method: String, use: (HttpURLConnection) -> T): T {
        val con = URL(url).openConnection() as HttpURLConnection
        con.requestMethod = method
        con.connectTimeout = 15_000
        con.readTimeout = 30_000
        try {
            if (con.responseCode != 200) throw Store.httpError(con.responseCode)
            return use(con)
        } catch (e: NetException) {
            throw e
        } catch (e: IOException) {
            throw Store.netException(e)
        } finally {
            con.disconnect()
        }
    }
}
