package io.github.menorziin.integritybox

import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import com.topjohnwu.superuser.io.SuFile
import com.topjohnwu.superuser.io.SuFileInputStream
import java.io.File
import java.net.URLConnection

/**
 * Serve os arquivos do webroot do módulo lendo-os com root,
 * do mesmo jeito que o gerenciador do KernelSU faz.
 */
class SuFilePathHandler(directory: String) : WebViewAssetLoader.PathHandler {

    private val root: File = File(directory).absoluteFile
    private val rootPath: String = root.path.trimEnd('/') + "/"

    override fun handle(path: String): WebResourceResponse {
        val clean = path.substringBefore('?').substringBefore('#').trimStart('/')
        val target = File(root, if (clean.isEmpty()) "index.html" else clean)
        val normalized = normalize(target.path)

        if (normalized == null || !normalized.startsWith(rootPath)) {
            return notFound()
        }

        val file = SuFile(normalized)
        if (!file.isFile) {
            return notFound()
        }

        return try {
            val mime = mimeOf(normalized)
            val textual = mime.startsWith("text/") || mime.endsWith("javascript") ||
                mime.endsWith("json") || mime.endsWith("svg+xml")
            val response = WebResourceResponse(mime, if (textual) "utf-8" else null, SuFileInputStream.open(file))
            response.responseHeaders = mapOf("Cache-Control" to "no-cache")
            response
        } catch (e: Exception) {
            notFound()
        }
    }

    private fun notFound() = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), null)

    // Resolve "." e ".." sem tocar no disco (o app não tem acesso ao /data/adb).
    private fun normalize(path: String): String? {
        val parts = ArrayDeque<String>()
        for (segment in path.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isEmpty()) return null else parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        return "/" + parts.joinToString("/")
    }

    private fun mimeOf(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "html", "htm" -> "text/html"
            "js", "mjs" -> "application/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "ico" -> "image/x-icon"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            "txt", "md", "sh", "prop", "toml" -> "text/plain"
            else -> URLConnection.guessContentTypeFromName(path) ?: "application/octet-stream"
        }
    }
}
