package io.github.menorziin.integritybox

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class InstallActivity : Activity() {

    companion object {
        const val EXTRA_URL = "zip_url"
        const val EXTRA_VERSION = "version"
    }

    private lateinit var log: TextView
    private lateinit var scroll: ScrollView
    private lateinit var button: Button
    private var running = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val url = intent.getStringExtra(EXTRA_URL)
        val version = intent.getStringExtra(EXTRA_VERSION) ?: ""

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        root.addView(TextView(this).apply {
            text = "Atualizando Integrity Box $version"
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(40, 32, 40, 16)
        })

        log = TextView(this).apply {
            setTextColor(Color.parseColor("#CFCFCF"))
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setPadding(40, 8, 40, 24)
            setTextIsSelectable(true)
        }
        scroll = ScrollView(this).apply { addView(log) }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        button = Button(this).apply {
            text = "Aguarde…"
            isEnabled = false
            gravity = Gravity.CENTER
        }
        root.addView(button, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(40, 0, 40, 32)
        })

        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }

        setContentView(root)

        if (url.isNullOrBlank()) {
            append("Link do zip não informado.")
            finishWithClose()
            return
        }

        running = true
        Thread { install(url) }.start()
    }

    private fun append(line: String) {
        runOnUiThread {
            log.append(line + "\n")
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun install(url: String) {
        val zip = File(cacheDir, "integrity-box-update.zip")
        try {
            append("- Baixando $url")
            download(url, zip)
            append("- ${zip.length() / 1024} KB baixados")

            val header = ByteArray(2)
            zip.inputStream().use { it.read(header) }
            if (header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte()) {
                append("! O arquivo baixado não é um zip. Instalação cancelada.")
                finishWithClose()
                return
            }
        } catch (e: Exception) {
            append("! Falha no download: ${e.message}")
            finishWithClose()
            return
        }

        val installer = """
            if [ -x /data/adb/ksu/bin/ksud ]; then
              /data/adb/ksu/bin/ksud module install '${zip.absolutePath}'
            elif [ -x /data/adb/ap/bin/apd ]; then
              /data/adb/ap/bin/apd module install '${zip.absolutePath}'
            elif command -v magisk >/dev/null 2>&1; then
              magisk --install-module '${zip.absolutePath}'
            else
              echo '! Nenhum gerenciador de root encontrado'; exit 1
            fi
        """.trimIndent()

        append("- Instalando")
        append("")

        // O instalador do módulo tem uma animação com códigos de terminal; tira eles do log.
        val ansi = Regex("\u001B\\[[0-9;?]*[A-Za-z]|\u001B[()][A-Z0-9]|\r")
        val output = object : CallbackList<String>({ it.run() }) {
            override fun onAddElement(e: String) {
                val clean = e.replace(ansi, "")
                if (clean.isNotBlank()) append(clean)
            }
        }

        val code = try {
            Shell.cmd(installer).to(output, output).exec().code
        } catch (e: Exception) {
            append("! ${e.message}")
            1
        }

        zip.delete()
        append("")

        if (code == 0) {
            append("- Pronto. Reinicie para aplicar a atualização.")
            runOnUiThread {
                running = false
                button.text = "Reiniciar agora"
                button.isEnabled = true
                button.setOnClickListener {
                    button.isEnabled = false
                    Thread { Shell.cmd("svc power reboot || reboot").exec() }.start()
                }
            }
        } else {
            append("! A instalação falhou (código $code).")
            finishWithClose()
        }
    }

    private fun finishWithClose() {
        runOnUiThread {
            running = false
            button.text = "Fechar"
            button.isEnabled = true
            button.setOnClickListener { finish() }
        }
    }

    private fun download(url: String, target: File) {
        var current = url
        repeat(5) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20000
            conn.readTimeout = 30000
            try {
                val status = conn.responseCode
                if (status in 300..399) {
                    current = URL(URL(current), conn.getHeaderField("Location")).toString()
                    return@repeat
                }
                if (status != 200) throw IllegalStateException("HTTP $status")
                conn.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
                return
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("redirecionamentos demais")
    }

    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!running) super.onBackPressed()
    }
}
