package io.github.menorziin.integritybox

import android.annotation.SuppressLint
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.webkit.WebViewAssetLoader
import com.topjohnwu.superuser.Shell
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class MainActivity : Activity() {

    companion object {
        const val HOST = "mui.kernelsu.org"
        private const val FILE_CHOOSER_REQUEST = 1001
        const val EXTRA_SHOW_UPDATE = "show_update"
    }

    private lateinit var container: FrameLayout
    private var webView: WebView? = null
    private var edgeToEdge = false
    private var fullScreen = false
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        container = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(container)

        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            container.setOnApplyWindowInsetsListener { v, insets ->
                if (edgeToEdge || fullScreen) {
                    v.setPadding(0, 0, 0, 0)
                } else {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                }
                insets
            }
        }

        showMessage("Carregando Integrity Box…")

        Thread {
            val shell = try {
                Shell.getShell()
            } catch (e: Exception) {
                null
            }
            if (shell == null || !shell.isRoot) {
                runOnUiThread {
                    showMessage(
                        "Sem acesso root.\n\nAbra o KernelSU → Superusuário e libere o app \"Integrity Box\", depois abra o app de novo."
                    )
                }
                return@Thread
            }

            val moduleDir = ModuleInfo.findDir()
            runOnUiThread {
                if (moduleDir == null) {
                    showMessage("Módulo Integrity Box não encontrado.\n\nInstale o módulo e reinicie o aparelho.")
                } else {
                    setupWebView(moduleDir)
                }
            }

            if (moduleDir != null) {
                ModuleInfo.checkUpdate()?.let { update -> runOnUiThread { showUpdate(update) } }
                KeyboxChecker.check()?.let { result -> runOnUiThread { showRevoked(result) } }
            }
        }.start()

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2001)
        }
    }

    private fun showRevoked(result: KeyboxChecker.Result) {
        if (!result.revoked || isFinishing || isDestroyed) return

        val prefs = getSharedPreferences(App.PREFS, MODE_PRIVATE)
        if (prefs.getString("revoked_dialog", null) == result.keyboxHash) return
        prefs.edit().putString("revoked_dialog", result.keyboxHash).apply()

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Keybox revogado")
            .setMessage(
                "O Google revogou o keybox que está em uso" +
                    (result.reason?.let { " (motivo: $it)" } ?: "") +
                    ". O Play Integrity vai falhar até você trocar por outro."
            )
            .setPositiveButton("Ok", null)
            .show()
    }

    private fun showUpdate(update: ModuleInfo.Update) {
        if (isFinishing || isDestroyed) return

        val prefs = getSharedPreferences(App.PREFS, MODE_PRIVATE)
        val fromNotification = intent.getBooleanExtra(EXTRA_SHOW_UPDATE, false)
        if (!fromNotification && prefs.getLong("dialog_code", 0) >= update.versionCode) return
        prefs.edit().putLong("dialog_code", update.versionCode).apply()

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Atualização do Integrity Box")
            .setMessage("A versão ${update.version} saiu. Você está na ${update.installedVersion}.")
            .setNegativeButton("Depois", null)

        if (update.zipUrl.startsWith("https://")) {
            dialog.setPositiveButton("Atualizar") { _, _ ->
                startActivity(
                    Intent(this, InstallActivity::class.java)
                        .putExtra(InstallActivity.EXTRA_URL, update.zipUrl)
                        .putExtra(InstallActivity.EXTRA_VERSION, update.version)
                )
            }
        }
        if (update.changelog.startsWith("http")) {
            dialog.setNeutralButton("Novidades") { _, _ -> openExternal(Uri.parse(update.changelog)) }
        }
        dialog.show()
    }

    private fun showMessage(text: String) {
        container.removeAllViews()
        container.addView(
            TextView(this).apply {
                this.text = text
                setTextColor(Color.WHITE)
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(48, 48, 48, 48)
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun setupWebView(moduleDir: String) {
        WebView.setWebContentsDebuggingEnabled(true)

        val assetLoader = WebViewAssetLoader.Builder()
            .setDomain(HOST)
            .addPathHandler("/", SuFilePathHandler("$moduleDir/webroot"))
            .build()

        val view = WebView(this)
        view.setBackgroundColor(Color.BLACK)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                if (url.scheme.equals("ksu", true) && url.host.equals("icon", true)) {
                    return iconResponse(url.path?.trim('/') ?: "")
                }
                return assetLoader.shouldInterceptRequest(url)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.host == HOST) return false
                if (!request.isForMainFrame && (url.scheme == "http" || url.scheme == "https")) return false
                openExternal(url)
                return true
            }
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams,
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback
                return try {
                    startActivityForResult(fileChooserParams.createIntent(), FILE_CHOOSER_REQUEST)
                    true
                } catch (e: ActivityNotFoundException) {
                    fileCallback = null
                    false
                }
            }
        }

        view.addJavascriptInterface(WebViewInterface(this, view, moduleDir), "ksu")

        container.removeAllViews()
        container.addView(
            view,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )
        webView = view
        view.loadUrl("https://$HOST/index.html")
    }

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    private fun iconResponse(packageName: String): WebResourceResponse {
        return try {
            val drawable = packageManager.getApplicationIcon(packageName)
            val size = 96
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            WebResourceResponse("image/png", null, ByteArrayInputStream(out.toByteArray()))
        } catch (e: Exception) {
            WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), null)
        }
    }

    fun setEdgeToEdge(enable: Boolean) {
        edgeToEdge = enable
        container.requestApplyInsets()
    }

    @Suppress("DEPRECATION")
    fun setFullScreen(enable: Boolean) {
        fullScreen = enable
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let { controller ->
                if (enable) {
                    controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsets.Type.systemBars())
                } else {
                    controller.show(WindowInsets.Type.systemBars())
                }
            }
        } else {
            window.decorView.systemUiVisibility = if (enable) {
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
        container.requestApplyInsets()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == FILE_CHOOSER_REQUEST) {
            fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCallback = null
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    @Suppress("DEPRECATION")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val view = webView
        if (view != null && view.canGoBack()) {
            view.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        webView?.apply {
            removeJavascriptInterface("ksu")
            destroy()
        }
        webView = null
        super.onDestroy()
    }
}
