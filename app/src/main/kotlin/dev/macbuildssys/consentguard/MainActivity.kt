/*
Created on Sun Sep 20 15:47:00 2026

@author: macbuildssys
*/

package dev.macbuildssys.consentguard

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var statusHint: TextView
    private lateinit var statusCard: View
    private lateinit var statusDot: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        statusHint = findViewById(R.id.statusHint)
        statusCard = findViewById(R.id.statusCard)
        statusDot = findViewById(R.id.statusDot)
        ConsentBlockerService.forgetOldHistory(this)

        showAccessibilityIcon()

        findViewById<View>(R.id.openSettingsButton).setOnClickListener {
            /* A few device makers ship without the accessibility settings
               screen as a separate page. The general settings are the next
               best place, and a crash is never right. */
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (e: ActivityNotFoundException) {
                try {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(this, R.string.settings_missing, Toast.LENGTH_LONG).show()
                }
            }
        }

        findViewById<View>(R.id.openRulesButton).setOnClickListener {
            startActivity(Intent(this, RulesActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        val on = ConsentBlockerService.isEnabled(this)
        statusText.setText(if (on) R.string.status_enabled else R.string.status_disabled)
        statusHint.setText(if (on) R.string.status_enabled_hint else R.string.status_disabled_hint)
        statusCard.setBackgroundResource(if (on) R.drawable.bg_status_on else R.drawable.bg_status_off)
        statusDot.setBackgroundResource(if (on) R.drawable.bg_dot_on else R.drawable.bg_dot_off)
        val textColor = getColor(if (on) R.color.cg_on_primary_container else R.color.cg_on_warn_container)
        statusText.setTextColor(textColor)
        statusHint.setTextColor(textColor)
    }

    /* The button for the accessibility settings wears the icon of the
       Android accessibility app on this phone, the one people know from
       their own settings. It is the phone's own picture, loaded here, not a
       copy shipped with ConsentGuard. When the phone has neither app, a plain
       accessibility figure is drawn instead. */
    private fun showAccessibilityIcon() {
        val view = findViewById<ImageView>(R.id.accessibilityIcon)
        val icon = ACCESSIBILITY_APPS.firstNotNullOfOrNull { loadAppIcon(it) }
        if (icon != null) {
            view.setImageDrawable(icon)
        } else {
            view.setBackgroundResource(R.drawable.bg_tile)
            val pad = (10 * resources.displayMetrics.density).toInt()
            view.setPadding(pad, pad, pad, pad)
            view.setImageResource(R.drawable.ic_accessibility)
        }
    }

    private fun loadAppIcon(packageName: String): Drawable? =
        try {
            packageManager.getApplicationIcon(packageName)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }

    companion object {
        /* Google's Android Accessibility Suite first, then the Samsung one. */
        private val ACCESSIBILITY_APPS = listOf(
            "com.google.android.marvin.talkback",
            "com.samsung.android.accessibility.talkback"
        )
    }
}
