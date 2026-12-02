package vn.shimakaze.azurpromiliavi

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import vn.shimakaze.azurpromiliavi.ui.MainScreen
import vn.shimakaze.azurpromiliavi.ui.theme.AzurViTheme
import vn.shimakaze.azurpromiliavi.ui.theme.ThemeAccent
import vn.shimakaze.azurpromiliavi.ui.theme.ThemeMode

class MainActivity : ComponentActivity() {

    companion object {
        private const val KEY_THEME_MODE = "ui_theme_mode"
        private const val KEY_AMOLED = "ui_amoled"
        private const val KEY_DYNAMIC = "ui_dynamic_color"
        private const val KEY_ACCENT = "ui_accent"
    }

    private lateinit var engine: PatchEngine
    private var uiState by mutableStateOf<PatchEngine.UiSnapshot?>(null)

    private var themeMode by mutableStateOf(ThemeMode.DARK)
    private var amoledMode by mutableStateOf(false)
    private var dynamicColor by mutableStateOf(false)
    private var themeAccent by mutableStateOf(ThemeAccent.BLUE)

    private val pickZipLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            engine.onOfflineZipPicked(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(PatchEngine.PREFS_NAME, Context.MODE_PRIVATE)
        themeMode = ThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, ThemeMode.DARK.name))
        amoledMode = prefs.getBoolean(KEY_AMOLED, false)
        dynamicColor = prefs.getBoolean(KEY_DYNAMIC, false)
        themeAccent = ThemeAccent.fromKey(prefs.getString(KEY_ACCENT, ThemeAccent.BLUE.key))

        engine = PatchEngine.obtain(this) { snap ->
            uiState = snap
        }
        uiState = engine.buildSnapshot()
        engine.init()

        setContent {
            val snap = uiState ?: return@setContent
            AzurViTheme(
                themeMode = themeMode,
                useDynamicColor = dynamicColor,
                amoledMode = amoledMode,
                accent = themeAccent
            ) {
                MainScreen(
                    engine = engine,
                    state = snap,
                    themeMode = themeMode,
                    amoledMode = amoledMode,
                    dynamicColor = dynamicColor,
                    themeAccent = themeAccent,
                    onSelectThemeMode = { m ->
                        themeMode = m
                        prefs.edit().putString(KEY_THEME_MODE, m.name).apply()
                    },
                    onToggleAmoled = { en ->
                        amoledMode = en
                        prefs.edit().putBoolean(KEY_AMOLED, en).apply()
                    },
                    onToggleDynamicColor = { en ->
                        dynamicColor = en
                        prefs.edit().putBoolean(KEY_DYNAMIC, en).apply()
                    },
                    onSelectAccent = { acc ->
                        themeAccent = acc
                        prefs.edit().putString(KEY_ACCENT, acc.key).apply()
                    },
                    onPickOfflineZip = {
                        pickZipLauncher.launch(
                            arrayOf(
                                "application/zip",
                                "application/x-zip-compressed",
                                "application/octet-stream"
                            )
                        )
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        engine.onResume()
    }

    override fun onDestroy() {
        engine.detach(this)
        super.onDestroy()
    }
}
