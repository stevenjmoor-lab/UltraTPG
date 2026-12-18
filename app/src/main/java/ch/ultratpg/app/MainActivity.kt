package ch.ultratpg.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import ch.ultratpg.app.ui.UltraTpgNavHost
import ch.ultratpg.app.ui.theme.UltraTpgTheme

class MainActivity : ComponentActivity() {

    /** Onglet demandé par une notification (ex. Favoris). */
    private val requestedTab = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedTab.value = intent?.getStringExtra(EXTRA_TAB)
        setContent {
            UltraTpgTheme {
                UltraTpgNavHost(
                    requestedTab = requestedTab.value,
                    onTabHandled = { requestedTab.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestedTab.value = intent.getStringExtra(EXTRA_TAB)
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_FAVORITES = "favorites"
    }
}
