package com.lokal.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lokal.studio.ui.LokalApp
import com.lokal.studio.ui.theme.LokalStudioTheme
import com.lokal.studio.viewmodel.StudioViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LokalStudioTheme {
                val studioViewModel: StudioViewModel = viewModel()
                LokalApp(viewModel = studioViewModel)
            }
        }
    }
}
