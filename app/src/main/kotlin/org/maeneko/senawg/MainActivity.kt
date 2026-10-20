package org.maeneko.senawg

import android.os.Bundle
import android.graphics.Color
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
        setContent { AppRoot(vm) }
    }

    override fun onStart() {
        super.onStart()
        (application as SenawgApp).graph.onScreen.value = true
    }

    override fun onStop() {
        (application as SenawgApp).graph.onScreen.value = false
        super.onStop()
    }
}
