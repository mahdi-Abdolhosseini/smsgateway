package ir.smsgateway.app

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView

/** Hosts the four screens (dashboard, sent, inbox, settings) behind a bottom navigation bar. */
class MainActivity : AppCompatActivity() {
    private lateinit var nav: BottomNavigationView
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun attachBaseContext(base: Context) {
        val scale = when (Prefs.fontScale(base)) { 0 -> 0.9f; 2 -> 1.15f; else -> 1.0f }
        val cfg = Configuration(base.resources.configuration)
        cfg.fontScale = scale
        super.attachBaseContext(base.createConfigurationContext(cfg))
    }

    /** Keeps the font-scale context from attachBaseContext while still letting AppCompat apply dark/light mode. */
    override fun applyOverrideConfiguration(overrideConfiguration: Configuration?) {
        if (overrideConfiguration != null) {
            val uiMode = overrideConfiguration.uiMode
            overrideConfiguration.setTo(baseContext.resources.configuration)
            overrideConfiguration.uiMode = uiMode
        }
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        nav = findViewById(R.id.nav)
        nav.setOnItemSelectedListener { item ->
            show(item.itemId)
            true
        }
        if (savedInstanceState == null) nav.selectedItemId = R.id.nav_dashboard

        val missing = Perms.missing(this)
        if (missing.isNotEmpty()) permLauncher.launch(missing.toTypedArray())
        if (Prefs.paired(this) && Prefs.run(this)) GatewayService.start(this)
    }

    private fun show(id: Int) {
        val f: Fragment = when (id) {
            R.id.nav_sent -> MessagesFragment.newInstance("sent")
            R.id.nav_inbox -> MessagesFragment.newInstance("recv")
            R.id.nav_settings -> SettingsFragment()
            else -> DashboardFragment()
        }
        supportFragmentManager.beginTransaction().replace(R.id.container, f).commit()
    }

    fun openSettings() {
        nav.selectedItemId = R.id.nav_settings
    }
}
