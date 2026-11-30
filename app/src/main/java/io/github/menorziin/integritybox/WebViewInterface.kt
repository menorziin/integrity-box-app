package io.github.menorziin.integritybox

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executor

/**
 * Implementa o objeto `window.ksu` com a mesma API do gerenciador do KernelSU
 * (exec, spawn, toast, fullScreen, moduleInfo, listPackages, getPackagesInfo...).
 */
class WebViewInterface(
    private val activity: MainActivity,
    private val webView: WebView,
    private val moduleDir: String,
) {

    private val directExecutor = Executor { it.run() }

    private fun newRootShell(): Shell = Shell.Builder.create().build()

    private inline fun <T> withNewRootShell(block: Shell.() -> T): T {
        val shell = newRootShell()
        try {
            return shell.block()
        } finally {
            try {
                shell.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun buildCommand(cmd: String, options: String?): String {
        val sb = StringBuilder()
        val opts = try {
            if (options.isNullOrBlank()) JSONObject() else JSONObject(options)
        } catch (_: Exception) {
            JSONObject()
        }
        val cwd = opts.optString("cwd")
        if (cwd.isNotEmpty()) sb.append("cd ").append(cwd).append(";")
        opts.optJSONObject("env")?.let { env ->
            env.keys().forEach { key -> sb.append("export ").append(key).append("=").append(env.getString(key)).append(";") }
        }
        sb.append(cmd)
        return sb.toString()
    }

    /** Roda JavaScript no frame principal (mesmo comportamento do KernelSU). */
    private fun runJs(code: String) {
        webView.post { webView.evaluateJavascript(code, null) }
    }

    /**
     * Chama a função de callback pelo nome. Procura primeiro na janela principal
     * e depois dentro dos iframes (a WebUI do Integrity Box abre páginas em iframes).
     */
    private fun invokeCallback(callbackFunc: String, args: String) {
        val name = JSONObject.quote(callbackFunc)
        runJs(
            """
            (function(){
              var n=$name, a=[$args];
              function r(w){
                try{ var f=w[n]; if(typeof f==='function'){ f.apply(w,a); return true; } }catch(e){}
                try{ for(var i=0;i<w.frames.length;i++){ if(r(w.frames[i])) return true; } }catch(e){}
                return false;
              }
              if(!r(window)){ try{ (0,eval)(n).apply(null,a); }catch(e){ console.error('ksu callback', n, e); } }
            })();
            """.trimIndent()
        )
    }

    @JavascriptInterface
    fun exec(cmd: String): String = withNewRootShell { ShellUtils.fastCmd(this, cmd) }

    @JavascriptInterface
    fun exec(cmd: String, callbackFunc: String) = exec(cmd, null, callbackFunc)

    @JavascriptInterface
    fun exec(cmd: String, options: String?, callbackFunc: String) {
        val command = buildCommand(cmd, options)
        val out = ArrayList<String>()
        val err = ArrayList<String>()
        val code = try {
            withNewRootShell { newJob().add(command).to(out, err).exec().code }
        } catch (e: Exception) {
            err.add(e.toString())
            1
        }
        invokeCallback(
            callbackFunc,
            "$code," + JSONObject.quote(out.joinToString("\n")) + "," + JSONObject.quote(err.joinToString("\n"))
        )
    }

    @JavascriptInterface
    fun spawn(command: String, args: String, options: String?, callbackFunc: String) {
        val sb = StringBuilder(command)
        if (args.isNotBlank()) {
            try {
                val arr = JSONArray(args)
                for (i in 0 until arr.length()) sb.append(' ').append(arr.getString(i))
            } catch (_: Exception) {
            }
        }
        val finalCommand = buildCommand(sb.toString(), options)
        val target = JSONObject.quote(callbackFunc)

        fun emit(path: String, event: String, value: String) {
            runJs("(function(){try{var o=(0,eval)($target);o$path.emit('$event',$value);}catch(e){console.error('ksu spawn',e);}})();")
        }

        Thread {
            val shell = newRootShell()
            try {
                val stdout = object : CallbackList<String>(directExecutor) {
                    override fun onAddElement(e: String) = emit(".stdout", "data", JSONObject.quote(e))
                }
                val stderr = object : CallbackList<String>(directExecutor) {
                    override fun onAddElement(e: String) = emit(".stderr", "data", JSONObject.quote(e))
                }
                val code = shell.newJob().add(finalCommand).to(stdout, stderr).exec().code
                emit("", "exit", code.toString())
                if (code != 0) emit("", "error", JSONObject.quote(finalCommand))
            } catch (e: Exception) {
                emit("", "error", JSONObject.quote(e.toString()))
            } finally {
                try {
                    shell.close()
                } catch (_: Exception) {
                }
            }
        }.start()
    }

    @JavascriptInterface
    fun toast(msg: String) {
        webView.post { Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show() }
    }

    @JavascriptInterface
    fun fullScreen(enable: Boolean) {
        activity.runOnUiThread { activity.setFullScreen(enable) }
    }

    @JavascriptInterface
    fun enableEdgeToEdge(enable: Boolean) {
        activity.runOnUiThread { activity.setEdgeToEdge(enable) }
    }

    @JavascriptInterface
    fun exit() {
        activity.runOnUiThread { activity.finish() }
    }

    @JavascriptInterface
    fun moduleInfo(): String {
        val info = JSONObject()
        val prop = withNewRootShell { ShellUtils.fastCmd(this, "cat '$moduleDir/module.prop' 2>/dev/null") }
        prop.lineSequence().forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) info.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim())
        }
        info.put("moduleDir", moduleDir)
        return info.toString()
    }

    @Suppress("DEPRECATION")
    private fun installedPackages(): List<PackageInfo> {
        val pm = activity.packageManager
        return if (Build.VERSION.SDK_INT >= 33) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
        } else {
            pm.getInstalledPackages(0)
        }
    }

    private fun isSystem(info: PackageInfo): Boolean =
        ((info.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0

    @JavascriptInterface
    fun listPackages(type: String): String {
        val result = JSONArray()
        installedPackages().forEach { info ->
            val keep = when (type.lowercase()) {
                "system" -> isSystem(info)
                "user" -> !isSystem(info)
                else -> true
            }
            if (keep) result.put(info.packageName)
        }
        return result.toString()
    }

    @JavascriptInterface
    fun listAllPackages(): String = listPackages("all")

    @JavascriptInterface
    fun listSystemPackages(): String = listPackages("system")

    @JavascriptInterface
    fun listUserPackages(): String = listPackages("user")

    @Suppress("DEPRECATION")
    @JavascriptInterface
    fun getPackagesInfo(packageNames: String): String {
        val names = try {
            val arr = JSONArray(packageNames)
            List(arr.length()) { arr.getString(it) }
        } catch (_: Exception) {
            packageNames.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }

        val pm = activity.packageManager
        val result = JSONArray()
        for (name in names) {
            val obj = JSONObject().put("packageName", name)
            try {
                val info = if (Build.VERSION.SDK_INT >= 33) {
                    pm.getPackageInfo(name, PackageManager.PackageInfoFlags.of(0))
                } else {
                    pm.getPackageInfo(name, 0)
                }
                val app = info.applicationInfo
                obj.put("versionName", info.versionName ?: "")
                obj.put("versionCode", if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong())
                obj.put("appLabel", app?.loadLabel(pm)?.toString() ?: name)
                obj.put("isSystem", isSystem(info))
                obj.put("uid", app?.uid ?: -1)
            } catch (e: Exception) {
                obj.put("error", "Package not found or inaccessible")
            }
            result.put(obj)
        }
        return result.toString()
    }
}
