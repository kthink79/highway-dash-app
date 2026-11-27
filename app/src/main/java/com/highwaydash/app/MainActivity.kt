package com.highwaydash.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import com.highwaydash.app.ui.HighwayDashApp
import com.highwaydash.app.ui.theme.Hd
import com.highwaydash.app.ui.theme.HighwayDashTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            HighwayDashTheme {
                Box(Modifier.fillMaxSize().background(Hd.Bg).systemBarsPadding()) {
                    HighwayDashApp()
                }
            }
        }
    }
}
