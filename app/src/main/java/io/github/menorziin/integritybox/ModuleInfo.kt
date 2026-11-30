package io.github.menorziin.integritybox

import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.io.SuFile
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object ModuleInfo {

    private const val FALLBACK_UPDATE_URL =
        "https://raw.githubusercontent.com/MeowDump/Integrity-Box/refs/heads/main/release.json"

    private val KNOWN_DIRS = listOf(
        "/data/adb/modules/integrity-box",
        "/data/adb/modules/integrity_box",
        "/data/adb/modules/IntegrityBox",
    )

    data class Update(
        val version: String,
        val versionCode: Long,
        val installedVersion: String,
        val zipUrl: String,
        val changelog: String,
    )

    // O id do módulo já mudou entre versões (integrity-box, playintegrityfix...),
    // então procura pelo autor no module.prop em vez de confiar só no nome da pasta.
    fun findDir(): String? {
        KNOWN_DIRS.firstOrNull { SuFile("$it/webroot/index.html").isFile }?.let { return it }

        val script = """
            for d in /data/adb/modules/* /data/adb/modules_update/*; do
              [ -f "${'$'}d/webroot/index.html" ] || continue
              if grep -qiE '^support=.*MeowDump|^name=.*Integrity' "${'$'}d/module.prop" 2>/dev/null; then
                echo "${'$'}d"; break
              fi
            done
        """.trimIndent()

        return try {
            Shell.cmd(script).exec().out.firstOrNull { it.isNotBlank() }?.trim()
        } catch (_: Exception) {
            null
        }
    }

    fun readProp(dir: String): Map<String, String> {
        val lines = try {
            Shell.cmd("cat '$dir/module.prop'").exec().out
        } catch (_: Exception) {
            emptyList()
        }
        return lines.mapNotNull { line ->
            val idx = line.indexOf('=')
            if (idx > 0) line.substring(0, idx).trim() to line.substring(idx + 1).trim() else null
        }.toMap()
    }

    /** Retorna a atualização disponível, ou null se já está na última versão (ou se falhou). */
    fun checkUpdate(): Update? {
        val shell = try {
            Shell.getShell()
        } catch (_: Exception) {
            return null
        }
        if (!shell.isRoot) return null

        val dir = findDir() ?: return null
        val prop = readProp(dir)
        val installedCode = prop["versionCode"]?.toLongOrNull() ?: return null
        val url = prop["updateJson"]?.takeIf { it.startsWith("https://") } ?: FALLBACK_UPDATE_URL

        val json = try {
            JSONObject(download(url))
        } catch (_: Exception) {
            return null
        }

        val remoteCode = json.optLong("versionCode", 0)
        if (remoteCode <= installedCode) return null

        return Update(
            version = json.optString("version", remoteCode.toString()),
            versionCode = remoteCode,
            installedVersion = prop["version"] ?: installedCode.toString(),
            zipUrl = json.optString("zipUrl"),
            changelog = json.optString("changelog"),
        )
    }

    private fun download(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            conn.setRequestProperty("Cache-Control", "no-cache")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
