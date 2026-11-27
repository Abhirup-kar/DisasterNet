package org.disasternet.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import org.disasternet.app.ui.navigation.DisasterNetAppShell
import org.disasternet.app.ui.viewmodel.DisasterNetViewModel

class MainActivity : AppCompatActivity() {

    private val viewModel: DisasterNetViewModel by viewModels {
        val app = application as DisasterNetApp
        DisasterNetViewModel.Factory(app, app.container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DisasterNetAppShell(viewModel = viewModel)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions(this)
    }
}
