package org.maeneko.senawg

import android.os.Bundle
import android.graphics.Color
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import org.maeneko.senawg.ui.AppRoot
import org.maeneko.senawg.ui.AppViewModel

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = AppViewModel((application as SenawgApp).graph) as T
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app paints under both bars itself; the system's own scrim would leave a pale strip under the navigation.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        openFrom(intent)
        setContent { AppRoot(vm) }
    }

    /** A second tap while the app is open must land on «Профиль» in the same window, not open another. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFrom(intent)
    }

    /**
     * A notice of the tray names the screen it wants. The extra is taken off the intent as it is read: a turn of the
     * phone must not reopen the same screen later.
     */
    private fun openFrom(intent: Intent?) {
        val target = intent?.getStringExtra(EXTRA_OPEN) ?: return
        intent.removeExtra(EXTRA_OPEN)
        vm.requestOpen(target)
    }

    companion object {
        /** A notification tapped: the section of the app it opens. */
        const val EXTRA_OPEN = "open"
        const val OPEN_PROFILE = "profile"
    }
}
