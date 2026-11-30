package io.github.menorziin.integritybox

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class StatusActivity : Activity() {

    private lateinit var moduleValue: TextView
    private lateinit var updateValue: TextView
    private lateinit var keyboxValue: TextView
    private lateinit var lastCheck: TextView
    private lateinit var updateButton: Button
    private lateinit var refreshButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        content.addView(TextView(this).apply {
            text = "Status"
            setTextColor(Color.WHITE)
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, dp(16))
        })

        moduleValue = addCard(content, "Módulo")
        updateValue = addCard(content, "Atualização")
        keyboxValue = addCard(content, "Keybox")

        updateButton = button("Atualizar módulo").apply { visibility = View.GONE }
        content.addView(updateButton)

        refreshButton = button("Verificar de novo").apply { setOnClickListener { refresh() } }
        content.addView(refreshButton)

        content.addView(button("Abrir Integrity Box").apply {
            setOnClickListener {
                startActivity(Intent(this@StatusActivity, MainActivity::class.java))
                finish()
            }
        })

        lastCheck = TextView(this).apply {
            setTextColor(Color.parseColor("#8A8A8A"))
            textSize = 13f
            setPadding(0, dp(16), 0, 0)
        }
        content.addView(lastCheck)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(content)
        }

        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            scroll.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }

        setContentView(scroll)
        refresh()
    }

    private fun refresh() {
        refreshButton.isEnabled = false
        updateButton.visibility = View.GONE
        moduleValue.text = "Verificando…"
        updateValue.text = "Verificando…"
        keyboxValue.text = "Verificando…"
        showLastCheck()

        Thread {
            val dir = ModuleInfo.findDir()
            val prop = dir?.let { ModuleInfo.readProp(it) }
            val update = if (dir != null) ModuleInfo.checkUpdate() else null
            val keybox = KeyboxChecker.check()

            getSharedPreferences(App.PREFS, Context.MODE_PRIVATE).edit()
                .putLong("last_check", System.currentTimeMillis()).apply()

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread

                moduleValue.text = when {
                    dir == null -> "Não encontrado (ou sem acesso root)"
                    else -> "Versão ${prop?.get("version")?.removePrefix("v") ?: "?"}\n$dir"
                }

                updateValue.text = when {
                    dir == null -> "—"
                    update == null -> "Nenhuma versão nova encontrada"
                    else -> "Versão ${update.version.removePrefix("v")} disponível"
                }

                if (update != null && update.zipUrl.startsWith("https://")) {
                    updateButton.visibility = View.VISIBLE
                    updateButton.setOnClickListener {
                        startActivity(
                            Intent(this, InstallActivity::class.java)
                                .putExtra(InstallActivity.EXTRA_URL, update.zipUrl)
                                .putExtra(InstallActivity.EXTRA_VERSION, update.version)
                        )
                    }
                }

                keyboxValue.text = when {
                    keybox == null -> "Não foi possível conferir (sem keybox ou sem internet)"
                    keybox.revoked -> "Revogado pelo Google" + (keybox.reason?.let { " ($it)" } ?: "")
                    else -> "Válido, fora da lista de revogação"
                }
                keyboxValue.setTextColor(
                    if (keybox?.revoked == true) Color.parseColor("#FF6B6B") else Color.WHITE
                )

                refreshButton.isEnabled = true
                showLastCheck()
            }
        }.start()
    }

    private fun showLastCheck() {
        val time = getSharedPreferences(App.PREFS, Context.MODE_PRIVATE).getLong("last_check", 0)
        lastCheck.text = if (time == 0L) {
            "Ainda não houve checagem."
        } else if (System.currentTimeMillis() - time < DateUtils.MINUTE_IN_MILLIS) {
            "Última checagem: agora mesmo"
        } else {
            "Última checagem: " + DateUtils.getRelativeTimeSpanString(
                time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
            )
        }
    }

    private fun addCard(parent: LinearLayout, title: String): TextView {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#16181F"))
                cornerRadius = dp(14).toFloat()
            }
        }
        card.addView(TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#4DA3FF"))
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
        })
        val value = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(0, dp(4), 0, 0)
        }
        card.addView(value)
        parent.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) })
        return value
    }

    private fun button(label: String) = Button(this).apply {
        text = label
        isAllCaps = false
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
