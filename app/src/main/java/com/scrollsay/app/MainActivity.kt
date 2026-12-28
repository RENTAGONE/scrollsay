package com.scrollsay.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.scrollsay.app.core.Palette
import com.scrollsay.app.ui.HomeScreen
import com.scrollsay.app.ui.theme.ScrollSayTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Palette.BUTTER, Palette.BUTTER),
        )
        setContent {
            ScrollSayTheme {
                HomeScreen()
            }
        }
    }
}
