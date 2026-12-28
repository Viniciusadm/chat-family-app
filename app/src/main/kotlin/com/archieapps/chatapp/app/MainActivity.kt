package com.archieapps.chatapp.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.archieapps.chatapp.push.ChatTarget
import com.archieapps.chatapp.push.MessageNotifications
import com.archieapps.chatapp.ui.components.AlertHost
import com.archieapps.chatapp.ui.components.LocalImageLoader
import com.archieapps.chatapp.ui.components.LocalStatusBarIcons
import com.archieapps.chatapp.ui.components.StatusBarIcons
import com.archieapps.chatapp.ui.components.ToastHost
import com.archieapps.chatapp.ui.components.behindOverlay
import com.archieapps.chatapp.ui.theme.AppTheme
import com.archieapps.chatapp.ui.theme.darkColors
import com.archieapps.chatapp.ui.theme.isDarkTheme
import com.archieapps.chatapp.ui.theme.lightColors

private val navigationScrim = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : ComponentActivity() {
    private var ready = false
    private var opening by mutableStateOf<ChatTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { !ready }
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) opening = MessageNotifications.targetOf(intent)
        val app = application as ChatApplication
        setContent {
            val mode by app.themes.mode.collectAsStateWithLifecycle()
            val dark = isDarkTheme(mode)
            val statusBarIcons = remember { StatusBarIcons() }
            val lightIcons = dark || statusBarIcons.forceLight
            LaunchedEffect(dark, lightIcons) { styleWindow(dark, lightIcons) }
            AppTheme(dark) {
                CompositionLocalProvider(
                    LocalImageLoader provides app.images,
                    LocalStatusBarIcons provides statusBarIcons,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        val alerts by app.messenger.alerts.collectAsStateWithLifecycle()
                        Box(Modifier.behindOverlay(alerts.isNotEmpty())) {
                            AppNavigation(app, opening, onOpened = { opening = null }, onReady = { ready = true })
                        }
                        AlertHost(app.messenger)
                        ToastHost(app.messenger)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        MessageNotifications.targetOf(intent)?.let { opening = it }
    }

    private fun styleWindow(dark: Boolean, lightBarIcons: Boolean) {
        window.setBackgroundDrawable((if (dark) darkColors else lightColors).background.toArgb().toDrawable())
        enableEdgeToEdge(
            statusBarStyle = if (lightBarIcons) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, navigationScrim)
            },
            navigationBarStyle = if (lightBarIcons) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, navigationScrim)
            },
        )
    }
}
