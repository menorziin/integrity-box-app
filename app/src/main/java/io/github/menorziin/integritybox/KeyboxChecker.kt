package io.github.menorziin.integritybox

import android.util.Base64
import com.topjohnwu.superuser.Shell
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

object KeyboxChecker {

    private const val KEYBOX = "/data/adb/tricky_store/keybox.xml"
    private const val STATUS_URL = "https://android.googleapis.com/attestation/status"

    data class Result(
        val keyboxHash: String,
        val revoked: Boolean,
        val reason: String?,
    )

    /** Null quando não dá para conferir (sem root, sem keybox ou sem internet). */
    fun check(): Result? {
        val content = try {
            if (!Shell.getShell().isRoot) return null
            Shell.cmd("cat '$KEYBOX' 2>/dev/null").exec().out.joinToString("\n")
        } catch (_: Exception) {
            return null
        }

        val serials = serialsOf(content)
        if (serials.isEmpty()) return null

        val entries = try {
            JSONObject(download(STATUS_URL)).getJSONObject("entries")
        } catch (_: Exception) {
            return null
        }

        val hit = serials.firstOrNull { entries.has(it) }
        val reason = hit?.let { entries.optJSONObject(it)?.optString("reason")?.takeIf { r -> r.isNotBlank() } }

        return Result(sha256(content), hit != null, reason)
    }

    private fun serialsOf(xml: String): List<String> {
        val factory = CertificateFactory.getInstance("X.509")
        val pem = Regex("-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", RegexOption.DOT_MATCHES_ALL)

        return pem.findAll(xml).mapNotNull { match ->
            try {
                val body = match.groupValues[1].replace(Regex("\\s"), "")
                val der = Base64.decode(body, Base64.DEFAULT)
                val cert = factory.generateCertificate(ByteArrayInputStream(der)) as X509Certificate
                cert.serialNumber.toString(16).lowercase()
            } catch (_: Exception) {
                null
            }
        }.distinct().toList()
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun download(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.setRequestProperty("Cache-Control", "no-cache")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
