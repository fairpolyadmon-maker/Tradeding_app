package com.example.quotexprosignal

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    private var webView: WebView? = null
    @Volatile
    private var isOverlayOpen: Boolean = false
    private lateinit var signalEngine: SignalEngine
    private lateinit var autoTrader: AutoTraderEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.parseColor("#0B1120")),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.parseColor("#0B1120"))
        )

        signalEngine = SignalEngine()
        autoTrader = AutoTraderEngine(
            context = applicationContext,
            activityProvider = { this },
            webViewProvider = { webView },
            isOverlayOpenProvider = { isOverlayOpen },
            signalEngine = signalEngine
        )

        setContent {
            val atState by autoTrader.uiState.collectAsState()

            LaunchedEffect(atState.isRunning) {
                if (atState.isRunning) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF00E676),
                    secondary = Color(0xFF38BDF8),
                    background = Color(0xFF070A12),
                    onBackground = Color(0xFFF8FAFC),
                    surface = Color(0xFF0F172A),
                    onSurface = Color(0xFFF8FAFC)
                )
            ) {
                TradingScreen(
                    signalEngine = signalEngine,
                    autoTrader = autoTrader,
                    onWebViewReady = { wv -> webView = wv },
                    onOverlayChanged = { open -> isOverlayOpen = open }
                )
            }
        }
    }
}
