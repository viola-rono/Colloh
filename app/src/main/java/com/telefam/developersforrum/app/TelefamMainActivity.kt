package com.telefam.developersforrum.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.telefam.developersforrum.app.ui.screens.TelefamAuthScreen
import com.telefam.developersforrum.app.ui.screens.TelefamHomeScreen
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel

class TelefamMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TelefamTheme {
                val vm: TelefamViewModel = viewModel(factory = TelefamViewModel.Factory)
                val state by vm.uiState.collectAsStateWithLifecycle()
                if (!state.isAuthenticated) {
                    TelefamAuthScreen(state = state, viewModel = vm)
                } else {
                    TelefamHomeScreen(state = state, viewModel = vm)
                }
            }
        }
    }
}
