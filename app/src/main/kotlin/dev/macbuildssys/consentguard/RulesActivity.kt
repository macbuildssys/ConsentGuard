/*
Created on Wed Oct 14 16:05:00 2026

@author: macbuildssys
*/

package dev.macbuildssys.consentguard

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast

/* The apps ConsentGuard leaves alone. Apps are always shown and typed by the
   name on the home screen, never by package name. Adding or removing an app
   is saved at once. Every app is shown with its own icon, and an app that is
   no longer installed gets the plain Android icon. */
class RulesActivity : Activity() {

    private class InstalledApp(val label: String, val folded: String, val info: ResolveInfo)

    private lateinit var nameInput: AutoCompleteTextView
    private lateinit var listBox: LinearLayout
    private lateinit var emptyText: TextView

    /* Every installed app that has a home screen icon. Read on a background
       thread, since asking every app for its name can take long enough on a
       full phone to freeze the screen. Null until read. */
    @Volatile private var installedApps: List<InstalledApp>? = null

    /* Icons already loaded, by folded app name. Touched on the main thread
       only. */
    private val iconCache = HashMap<String, Drawable>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_rules)

        nameInput = findViewById(R.id.appNameInput)
        listBox = findViewById(R.id.skippedAppsList)
        emptyText = findViewById(R.id.emptySkippedText)

        findViewById<View>(R.id.backButton).setOnClickListener { finish() }
        findViewById<Button>(R.id.addAppButton).setOnClickListener { addTypedApp() }
        findViewById<View>(R.id.showProtectedButton).setOnClickListener { showProtectedApps() }
        nameInput.setOnEditorActionListener { _, _, _ ->
            addTypedApp()
            true
        }

        showSkippedApps()
        Thread {
            val apps = launcherApps().map {
                val label = it.loadLabel(packageManager).toString()
                InstalledApp(label, SafeZoneWords.fold(label), it)
            }
            val icons = HashMap<String, Drawable>()
            for (name in savedNames()) {
                val folded = SafeZoneWords.fold(name)
                apps.firstOrNull { it.folded == folded }?.let { icons[folded] = it.info.loadIcon(packageManager) }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                installedApps = apps
                iconCache.putAll(icons)
                val names = apps.map { it.label }.toSet().sortedBy { SafeZoneWords.fold(it) }
                nameInput.setAdapter(SuggestionAdapter(names))
                showSkippedApps()
            }
        }.start()
    }

    private fun launcherApps() =
        packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != packageName }

    /* The icon of an app by its folded name. An app that cannot be found, for
       example because it was removed from the phone, gets the plain Android
       icon. */
    private fun iconFor(folded: String): Drawable {
        iconCache[folded]?.let { return it }
        val app = installedApps?.firstOrNull { it.folded == folded }
        if (app != null) {
            val icon = app.info.loadIcon(packageManager)
            iconCache[folded] = icon
            return icon
        }
        return packageManager.defaultActivityIcon
    }

    /* Each view gets its own copy, since one drawable cannot be drawn at two
       sizes in two places at once. */
    private fun copyOf(icon: Drawable): Drawable = icon.constantState?.newDrawable(resources) ?: icon

    private fun savedNames(): MutableList<String> {
        val raw = getSharedPreferences(ConsentBlockerService.PREFS_NAME, MODE_PRIVATE)
            .getString(ConsentBlockerService.KEY_SKIPPED_APPS, "") ?: ""
        return raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
    }

    private fun saveNames(names: List<String>) {
        getSharedPreferences(ConsentBlockerService.PREFS_NAME, MODE_PRIVATE).edit()
            .putString(ConsentBlockerService.KEY_SKIPPED_APPS, names.joinToString("\n"))
            .apply()
    }

    /* Only a name that matches an installed app is accepted, so a typing
       mistake can never end up on the list looking as if it worked. */
    private fun addTypedApp() {
        val typed = nameInput.text.toString().trim()
        if (typed.isEmpty()) return
        val installed = installedApps
        if (installed == null) {
            Toast.makeText(this, R.string.apps_still_loading, Toast.LENGTH_SHORT).show()
            return
        }
        val folded = SafeZoneWords.fold(typed)
        val match = installed.firstOrNull { it.folded == folded }?.label
        if (match == null) {
            Toast.makeText(this, getString(R.string.app_not_found, typed), Toast.LENGTH_LONG).show()
            return
        }
        val names = savedNames()
        if (names.none { SafeZoneWords.fold(it) == folded }) {
            names.add(match)
            saveNames(names)
        }
        nameInput.setText("")
        (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(nameInput.windowToken, 0)
        showSkippedApps()
        Toast.makeText(this, getString(R.string.app_saved, match), Toast.LENGTH_SHORT).show()
    }

    private fun showSkippedApps() {
        listBox.removeAllViews()
        val names = savedNames()
        emptyText.visibility = if (names.isEmpty()) View.VISIBLE else View.GONE
        listBox.visibility = if (names.isEmpty()) View.GONE else View.VISIBLE
        for (name in names) {
            val row = layoutInflater.inflate(R.layout.item_app, listBox, false)
            row.findViewById<TextView>(R.id.appName).text = name
            row.findViewById<ImageView>(R.id.appIcon)
                .setImageDrawable(copyOf(iconFor(SafeZoneWords.fold(name))))

            val remove = row.findViewById<Button>(R.id.removeButton)
            remove.visibility = View.VISIBLE
            remove.contentDescription = getString(R.string.remove_app, name)
            remove.setOnClickListener {
                val remaining = savedNames()
                remaining.removeAll { SafeZoneWords.fold(it) == SafeZoneWords.fold(name) }
                saveNames(remaining)
                showSkippedApps()
            }
            listBox.addView(row)
        }
    }

    /* Lets the person check, on their own phone, which installed apps
       ConsentGuard will never touch: the built in ones and the ones they
       added themselves. It uses the same checks the service uses, so the
       list is the real behaviour and not a promise. */
    private fun showProtectedApps() {
        Thread {
            val addedByPerson = savedNames().map { SafeZoneWords.fold(it) }.toSet()
            val seen = HashSet<String>()
            val rows = ArrayList<Pair<String, Drawable>>()
            for (info in launcherApps()) {
                val label = info.loadLabel(packageManager).toString()
                val text = when {
                    SafeZoneWords.fold(label) in addedByPerson -> getString(R.string.added_by_you, label)
                    SafeZoneWords.isSafeZone(this, info.activityInfo.packageName) -> label
                    else -> continue
                }
                if (seen.add(text)) rows.add(text to info.loadIcon(packageManager))
            }
            rows.sortBy { SafeZoneWords.fold(it.first) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val dialog = AlertDialog.Builder(this).setTitle(R.string.protected_title)
                    .setPositiveButton(android.R.string.ok, null)
                if (rows.isEmpty()) {
                    dialog.setMessage(R.string.no_protected_apps)
                } else {
                    val list = ListView(this)
                    list.divider = null
                    list.adapter = AppRowAdapter(rows)
                    dialog.setView(list)
                }
                dialog.show()
            }
        }.start()
    }

    /* The rows of the protected apps dialog: icon and name, nothing to tap. */
    private inner class AppRowAdapter(private val rows: List<Pair<String, Drawable>>) : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun isEnabled(position: Int) = false

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView ?: layoutInflater.inflate(R.layout.item_app, parent, false)
            row.findViewById<TextView>(R.id.appName).text = rows[position].first
            row.findViewById<ImageView>(R.id.appIcon).setImageDrawable(copyOf(rows[position].second))
            return row
        }
    }

    /* The suggestions under the name field, each with its app icon. */
    private inner class SuggestionAdapter(names: List<String>) :
        ArrayAdapter<String>(this@RulesActivity, R.layout.item_suggestion, R.id.suggestionName, names) {

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = super.getView(position, convertView, parent)
            val name = getItem(position)
            if (name != null) {
                view.findViewById<ImageView>(R.id.suggestionIcon)
                    .setImageDrawable(copyOf(iconFor(SafeZoneWords.fold(name))))
            }
            return view
        }
    }
}
