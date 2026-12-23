package com.detta.app

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import com.detta.app.data.prefs
import com.detta.app.databinding.ActivityMainBinding
import com.detta.app.service.DictationController
import com.detta.app.service.FloatingBubbleService
import com.detta.app.ui.HomeFragment
import com.detta.app.ui.HistoryFragment
import com.detta.app.ui.ModelsFragment
import com.detta.app.ui.OnboardingFragment
import com.detta.app.ui.SettingsFragment
import com.detta.app.ui.ThemeColors
import com.detta.app.update.UpdateManager
import com.detta.app.util.CrashLog
import com.detta.app.util.Permissions
import com.detta.app.util.copyToClipboard
import com.detta.app.util.dp
import com.detta.app.util.toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Le schermate a schede implementano questa interfaccia per aggiornarsi quando tornano visibili. */
interface Refreshable {
    fun refresh()
}

class MainActivity : AppCompatActivity() {

    private enum class Tab(val menuId: Int, val tag: String) {
        HOME(R.id.nav_home, "home"),
        MODELS(R.id.nav_models, "models"),
        HISTORY(R.id.nav_history, "history"),
        SETTINGS(R.id.nav_settings, "settings"),
    }

    private lateinit var binding: ActivityMainBinding
    private var currentTab = Tab.HOME
    private var onboardingShowing = false
    private var suppressNav = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // Il colore scelto in Impostazioni → Tema va applicato prima di creare le viste.
        setTheme(ThemeColors.styleRes(prefs.themeColor))
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupWindow()
        setupNav()

        val initialTab = savedInstanceState?.getString(KEY_TAB)
            ?.let { name -> Tab.entries.firstOrNull { it.name == name } }
            ?: Tab.HOME
        showTab(initialTab, forceRecreate = true)
        if (!prefs.onboardingDone) showOnboarding()
        handleIntent(intent)
        maybeShowCrashReport()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_TAB, currentTab.name)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (!onboardingShowing && prefs.onboardingDone) {
            if (Permissions.hasOverlay(this)) FloatingBubbleService.start(this)
            (supportFragmentManager.findFragmentByTag(currentTab.tag) as? Refreshable)?.refresh()
            if (currentTab == Tab.HOME) DictationController.warmUp()
            UpdateManager.checkIfDue()
        }
    }

    /** Mostra il trace dell'ultimo crash (se non è ancora stato visto) con un pulsante per copiarlo. */
    private fun maybeShowCrashReport() {
        val trace = CrashLog.pendingCrash() ?: return
        CrashLog.markSeen()
        val c = this
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        box.addView(TextView(c).apply {
            text = "L'ultima volta Detta si è chiusa inaspettatamente. Copia i dettagli e inviali: aiutano a correggere il problema."
            setTextColor(ContextCompat.getColor(c, R.color.ink))
            textSize = 14f
            setLineSpacing(0f, 1.2f)
        })
        box.addView(ScrollView(c).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(220)).apply { topMargin = dp(12) }
            addView(TextView(c).apply {
                text = trace
                typeface = Typeface.MONOSPACE
                textSize = 11f
                setTextIsSelectable(true)
                setTextColor(ContextCompat.getColor(c, R.color.ink_muted))
            })
        })
        MaterialAlertDialogBuilder(c)
            .setTitle("Detta si è chiusa inaspettatamente")
            .setView(box)
            .setPositiveButton("Copia dettagli") { _, _ ->
                copyToClipboard("Detta errore", trace)
                toast("Dettagli copiati negli appunti.")
            }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true) {
            intent.removeExtra(EXTRA_OPEN_SETTINGS)
            if (prefs.onboardingDone) openSettings()
        }
    }

    /** Apre la scheda Modelli (usato dalla Home e dalle Impostazioni). */
    fun openModels() {
        binding.bottomNav.selectedItemId = R.id.nav_models
    }

    /** Apre la scheda Cronologia (usato dal riquadro statistiche della Home). */
    fun openHistory() {
        binding.bottomNav.selectedItemId = R.id.nav_history
    }

    /** Apre la scheda Impostazioni (usato dalla notifica di aggiornamento). */
    fun openSettings() {
        binding.bottomNav.selectedItemId = R.id.nav_settings
    }

    /** Riapre la configurazione iniziale (dalle Impostazioni). */
    fun restartOnboarding() {
        prefs.onboardingDone = false
        showOnboarding()
    }

    private fun setupWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
    }

    private fun setupNav() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            if (suppressNav) return@setOnItemSelectedListener true
            val tab = when (item.itemId) {
                R.id.nav_home -> Tab.HOME
                R.id.nav_models -> Tab.MODELS
                R.id.nav_history -> Tab.HISTORY
                R.id.nav_settings -> Tab.SETTINGS
                else -> return@setOnItemSelectedListener false
            }
            showTab(tab, forceRecreate = false)
            true
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (onboardingShowing) {
                    val fragment = supportFragmentManager.findFragmentById(R.id.onboardingContainer) as? OnboardingFragment
                    if (fragment == null || !fragment.onBackPressed()) {
                        // resta nell'onboarding
                    }
                    return
                }
                if (currentTab != Tab.HOME) {
                    binding.bottomNav.selectedItemId = R.id.nav_home
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun showTab(tab: Tab, forceRecreate: Boolean) {
        val fm = supportFragmentManager
        if (forceRecreate) {
            val clear = fm.beginTransaction()
            for (f in fm.fragments) {
                if (f !is OnboardingFragment) clear.remove(f)
            }
            clear.commitNow()
        }

        val tx = fm.beginTransaction()
        for (f in fm.fragments) {
            if (f is OnboardingFragment || f.tag == tab.tag) continue
            tx.hide(f)
        }
        val existing = fm.findFragmentByTag(tab.tag)
        if (existing == null) {
            val fragment: Fragment = when (tab) {
                Tab.HOME -> HomeFragment().also { home ->
                    home.onOpenModels = { openModels() }
                    home.onOpenHistory = { openHistory() }
                }
                Tab.MODELS -> ModelsFragment()
                Tab.HISTORY -> HistoryFragment()
                Tab.SETTINGS -> SettingsFragment()
            }
            tx.add(R.id.fragmentContainer, fragment, tab.tag)
        } else {
            tx.show(existing)
        }
        tx.commitNow()
        currentTab = tab
        (fm.findFragmentByTag(tab.tag) as? Refreshable)?.refresh()
    }

    private fun showOnboarding() {
        onboardingShowing = true
        binding.onboardingContainer.visibility = View.VISIBLE
        val fragment = OnboardingFragment().apply {
            listener = object : OnboardingFragment.Listener {
                override fun onOnboardingFinished(goToModels: Boolean) {
                    finishOnboarding(goToModels)
                }
            }
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.onboardingContainer, fragment, TAG_ONBOARDING)
            .commitNow()
    }

    private fun finishOnboarding(goToModels: Boolean) {
        onboardingShowing = false
        prefs.onboardingDone = true
        val fm = supportFragmentManager
        fm.findFragmentByTag(TAG_ONBOARDING)?.let { fm.beginTransaction().remove(it).commitNow() }
        binding.onboardingContainer.visibility = View.GONE
        val target = if (goToModels) Tab.MODELS else Tab.HOME
        suppressNav = true
        binding.bottomNav.selectedItemId = target.menuId
        suppressNav = false
        showTab(target, forceRecreate = true)
        if (target == Tab.HOME) DictationController.warmUp()
    }

    companion object {
        const val EXTRA_OPEN_SETTINGS = "com.detta.app.extra.OPEN_SETTINGS"
        private const val TAG_ONBOARDING = "onboarding"
        private const val KEY_TAB = "detta_tab"
    }
}
