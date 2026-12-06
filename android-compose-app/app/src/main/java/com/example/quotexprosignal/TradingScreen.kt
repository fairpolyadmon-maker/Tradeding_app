package com.example.quotexprosignal

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private val BgDarkest = Color(0xFF070A12)
private val BgDark = Color(0xFF0F172A)
private val BgCard = Color(0xFF1E293B)
private val BorderSubtle = Color(0xFF334155)
private val AccentGreen = Color(0xFF00E676)
private val AccentRed = Color(0xFFFF1744)
private val AccentCyan = Color(0xFF38BDF8)
private val AccentGold = Color(0xFFFBBF24)
private val TextMain = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF94A3B8)

private const val UA_MOBILE =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
private const val UA_DESKTOP =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
private const val URL_DEMO = "https://market-qx.info/en/demo-trade"
private const val URL_LOGIN = "https://market-qx.info/en/sign-in"
private const val URL_MIRROR1 = "https://market-qx.pro/en/demo-trade"
private const val URL_MIRROR2 = "https://qxbroker.com/en/demo-trade"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TradingScreen(
    signalEngine: SignalEngine,
    autoTrader: AutoTraderEngine,
    onWebViewReady: (WebView) -> Unit,
    onOverlayChanged: (Boolean) -> Unit = {}
) {
    val sigState by signalEngine.uiState.collectAsState()
    val atState by autoTrader.uiState.collectAsState()

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var desktopMode by remember { mutableStateOf(false) }
    var showAutoPanel by remember { mutableStateOf(false) }
    var showSignalHud by remember { mutableStateOf(false) }
    var showBulkDialog by remember { mutableStateOf(false) }
    var activeMirror by remember { mutableStateOf("DEMO") }

    LaunchedEffect(showAutoPanel, showSignalHud) {
        onOverlayChanged(showAutoPanel || showSignalHud)
    }

    BackHandler(enabled = showAutoPanel || showSignalHud || (webViewRef?.canGoBack() == true)) {
        when {
            showAutoPanel -> showAutoPanel = false
            showSignalHud -> showSignalHud = false
            webViewRef?.canGoBack() == true -> webViewRef?.goBack()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDarkest)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Top Compact Control Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgDark)
                .border(BorderStroke(0.5.dp, BorderSubtle))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // AUTO button
            val autoBg = if (atState.isRunning) AccentRed else AccentGreen
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = autoBg.copy(alpha = if (showAutoPanel) 1f else 0.9f),
                modifier = Modifier.clickable {
                    showAutoPanel = !showAutoPanel
                    if (showAutoPanel) showSignalHud = false
                }
            ) {
                Text(
                    text = if (atState.isRunning) "● AUTO" else "🤖 AUTO",
                    color = Color(0xFF041008),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }

            // RADAR button
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (showSignalHud) AccentCyan else BgCard,
                border = BorderStroke(1.dp, if (showSignalHud) AccentCyan else BorderSubtle),
                modifier = Modifier.clickable {
                    showSignalHud = !showSignalHud
                    if (showSignalHud) showAutoPanel = false
                }
            ) {
                Text(
                    text = "📡",
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                )
            }

            // Scrollable Mirror + UA + Reload Chips
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MirrorChip("DEMO", activeMirror == "DEMO") {
                    activeMirror = "DEMO"
                    webViewRef?.loadUrl(URL_DEMO)
                }
                MirrorChip("LOGIN", activeMirror == "LOGIN") {
                    activeMirror = "LOGIN"
                    webViewRef?.loadUrl(URL_LOGIN)
                }
                MirrorChip("M1", activeMirror == "M1") {
                    activeMirror = "M1"
                    webViewRef?.loadUrl(URL_MIRROR1)
                }
                MirrorChip("M2", activeMirror == "M2") {
                    activeMirror = "M2"
                    webViewRef?.loadUrl(URL_MIRROR2)
                }
                MirrorChip(if (desktopMode) "🖥️ PC" else "📱 MOB", desktopMode) {
                    desktopMode = !desktopMode
                    webViewRef?.let { wv ->
                        wv.settings.userAgentString = if (desktopMode) UA_DESKTOP else UA_MOBILE
                        wv.settings.useWideViewPort = desktopMode
                        wv.settings.loadWithOverviewMode = desktopMode
                        wv.reload()
                    }
                }
                MirrorChip("🔄", false) {
                    webViewRef?.reload()
                }
            }
        }

        // Live Mini Status Strip (tapping toggles Auto-Trader)
        val sigColor = when (sigState.type) {
            "CALL" -> AccentGreen
            "PUT" -> AccentRed
            "SIDEWAYS" -> AccentGold
            else -> AccentCyan
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0B1120))
                .clickable {
                    showAutoPanel = !showAutoPanel
                    if (showAutoPanel) showSignalHud = false
                }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = sigState.pair,
                    color = TextMain,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = sigColor.copy(alpha = 0.16f),
                    border = BorderStroke(0.8.dp, sigColor.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = if (sigState.confidence > 0) "${sigState.type} ${sigState.confidence}%" else sigState.type,
                        color = sigColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${atState.currentClicks}x",
                    color = AccentGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "W:${atState.wins} L:${atState.losses}",
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = atState.clockStr,
                    color = AccentCyan,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Main WebView + Floating Overlays
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            javaScriptCanOpenWindowsAutomatically = true
                            setSupportMultipleWindows(false)
                            useWideViewPort = false
                            loadWithOverviewMode = false
                            builtInZoomControls = true
                            displayZoomControls = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            mediaPlaybackRequiresUserGesture = false
                            userAgentString = UA_MOBILE
                        }
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                if (view != null) {
                                    QuotexJsBridge.installLiveHooks(view)
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (view != null) {
                                    QuotexJsBridge.installLiveHooks(view)
                                }
                                CookieManager.getInstance().flush()
                            }
                        }

                        loadUrl(URL_DEMO)
                        webViewRef = this
                        onWebViewReady(this)
                    }
                }
            )

            if (showSignalHud) {
                SignalRadarOverlay(
                    state = sigState,
                    onToggleAudio = { signalEngine.toggleAudio() },
                    onClose = { showSignalHud = false },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(8.dp)
                )
            }

            if (showAutoPanel) {
                AutoTraderOverlay(
                    state = atState,
                    autoTrader = autoTrader,
                    onOpenBulk = { showBulkDialog = true },
                    onClose = { showAutoPanel = false },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                )
            }
        }
    }

    if (showBulkDialog) {
        BulkAddDialog(
            onDismiss = { showBulkDialog = false },
            onSubmit = { text ->
                autoTrader.addBulkSchedules(text)
                showBulkDialog = false
            }
        )
    }
}

@Composable
private fun MirrorChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = if (active) AccentCyan.copy(alpha = 0.22f) else BgCard,
        border = BorderStroke(1.dp, if (active) AccentCyan else BorderSubtle),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (active) AccentCyan else TextMain,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun SignalRadarOverlay(
    state: SignalUiState,
    onToggleAudio: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = when (state.type) {
        "CALL" -> AccentGreen
        "PUT" -> AccentRed
        "SIDEWAYS" -> AccentGold
        else -> AccentCyan
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = BgDark.copy(alpha = 0.96f),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.7f)),
        shadowElevation = 10.dp
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "📡 SIGNAL RADAR (TREND LOCKED)",
                        color = AccentCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "${state.pair}  •  ⏱ ${state.timerText}",
                        color = TextMain,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = BgCard,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.clickable(onClick = onToggleAudio)
                    ) {
                        Text(
                            text = if (state.audioEnabled) "🔊" else "🔇",
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = AccentRed.copy(alpha = 0.2f),
                        border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.5f)),
                        modifier = Modifier.clickable(onClick = onClose)
                    ) {
                        Text(
                            text = "✕",
                            color = AccentRed,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Signal Badge Box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(accent.copy(alpha = 0.18f), BgCard)
                        )
                    )
                    .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.title,
                            color = accent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        if (state.confidence > 0) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = accent
                            ) {
                                Text(
                                    text = "${state.confidence}%",
                                    color = Color(0xFF041008),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(text = state.desc, color = TextMain, fontSize = 11.sp)
                    Text(text = "💡 ${state.tip}", color = AccentGold, fontSize = 10.sp)
                }
            }

            // Indicator Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatChip("EMA 9", state.ema9Text, AccentCyan, Modifier.weight(1f))
                StatChip("EMA 21", state.ema21Text, AccentGold, Modifier.weight(1f))
                StatChip("RSI 14", state.rsiText, TextMain, Modifier.weight(1f))
                val trColor = when (state.trendText) {
                    "UPTREND" -> AccentGreen
                    "DOWNTREND" -> AccentRed
                    else -> AccentGold
                }
                StatChip("TREND", state.trendText, trColor, Modifier.weight(1.1f))
            }
        }
    }
}

@Composable
private fun AutoTraderOverlay(
    state: AutoTraderUiState,
    autoTrader: AutoTraderEngine,
    onOpenBulk: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Exclusive dropdown state: only one section open at a time
    var expandedSection by remember { mutableStateOf<String?>("schedule") }
    var expandSchedule by remember { mutableStateOf(false) }
    var expandLog by remember { mutableStateOf(false) }

    val defaultTime = remember {
        val cal = Calendar.getInstance()
        cal.add(Calendar.MINUTE, 2)
        SimpleDateFormat("HH:mm", Locale.US).format(cal.time)
    }
    var timeText by remember { mutableStateOf(defaultTime) }
    var selectedDir by remember { mutableStateOf("BUY") }
    var baseAmtText by remember(state.baseAmount) {
        mutableStateOf(
            if (state.baseAmount % 1.0 == 0.0) state.baseAmount.toInt().toString()
            else state.baseAmount.toString()
        )
    }
    var durText by remember(state.durationSec) { mutableStateOf(state.durationSec.toString()) }
    var showMaxMenu by remember { mutableStateOf(false) }

    val isAnyEnlarged = (expandedSection == "schedule" && expandSchedule) ||
        (expandedSection == "log" && expandLog)

    val bannerColor = when (state.bannerMode) {
        "running", "win" -> AccentGreen
        "loss" -> AccentRed
        "warn", "busy" -> AccentGold
        else -> AccentCyan
    }

    val maxClickOptions = listOf(
        4 to "4x (1→2→4)",
        8 to "8x (1→2→4→8)",
        16 to "16x",
        32 to "32x",
        0 to "কোনো লিমিট নেই"
    )
    val maxClickLabel = maxClickOptions.firstOrNull { it.first == state.maxClicks }?.second
        ?: "${state.maxClicks}x"

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(if (isAnyEnlarged) 0.94f else 0.82f),
        shape = RoundedCornerShape(16.dp),
        color = BgDark.copy(alpha = 0.97f),
        border = BorderStroke(1.2.dp, BorderSubtle),
        shadowElevation = 14.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "🤖 AUTO-TRADER (2x)",
                        color = AccentGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = BgCard,
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Text(
                            text = state.clockStr,
                            color = AccentCyan,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = AccentRed.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.5f)),
                    modifier = Modifier.clickable(onClick = onClose)
                ) {
                    Text(
                        text = "✕",
                        color = AccentRed,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            // Always-Visible Stats Row (with W/L Reset button)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                StatChip("ব্যালেন্স", state.balanceText, AccentGreen, Modifier.weight(1.15f))
                StatChip("ক্লিক (2x)", "${state.currentClicks}x", AccentGold, Modifier.weight(0.9f))
                StatChip("অ্যাক্টিভ", "${state.activeTrades}", AccentCyan, Modifier.weight(0.75f))

                // W / L Box with inline Reset button
                Column(
                    modifier = Modifier
                        .weight(1.25f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(BgCard)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "W / L",
                            color = TextMuted,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = AccentGold.copy(alpha = 0.2f),
                            border = BorderStroke(0.8.dp, AccentGold.copy(alpha = 0.65f)),
                            modifier = Modifier.clickable { autoTrader.resetWinLoss() }
                        ) {
                            Text(
                                text = "↺ রিসেট",
                                color = AccentGold,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = "${state.wins} / ${state.losses}",
                        color = TextMain,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                }
            }

            // Live Status Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(bannerColor.copy(alpha = 0.14f))
                    .border(1.dp, bannerColor.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Text(
                    text = state.bannerText,
                    color = bannerColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Primary Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = {
                        if (state.isRunning) autoTrader.stopAutoTrader()
                        else autoTrader.startAutoTrader()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isRunning) AccentRed else AccentGreen,
                        contentColor = Color(0xFF041008)
                    ),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(36.dp)
                ) {
                    Text(
                        text = if (state.isRunning) "⏹ STOP" else "▶ START",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                Button(
                    onClick = { autoTrader.resetMultiplier() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BgCard,
                        contentColor = AccentGold
                    ),
                    border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(0.8f)
                        .height(36.dp)
                ) {
                    Text("↺ 1x", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = { autoTrader.testDomPanel() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BgCard,
                        contentColor = AccentCyan
                    ),
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(0.95f)
                        .height(36.dp)
                ) {
                    Text("🔍 টেস্ট", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Scrollable Exclusive Dropdown Accordions (Only 1 visible at a time)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                // 1. Trade Settings Dropdown
                AccordionSection(
                    title = "⚙️ ট্রেড সেটিংস (2x MTG)",
                    isExpanded = expandedSection == "settings",
                    onToggle = {
                        expandedSection = if (expandedSection == "settings") null else "settings"
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CompactInputBox(
                                label = "বেস অ্যামাউন্ট ($)",
                                value = baseAmtText,
                                onValueChange = { v ->
                                    baseAmtText = v
                                    v.toDoubleOrNull()?.let { if (it >= 1.0) autoTrader.updateBaseAmount(it) }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            CompactInputBox(
                                label = "ট্রেড টাইম (সে.)",
                                value = durText,
                                onValueChange = { v ->
                                    durText = v
                                    v.toIntOrNull()?.let { if (it in 5..300) autoTrader.updateDurationSec(it) }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Max Clicks Selector
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(BgDarkest)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                    .clickable { showMaxMenu = true }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Text("সর্বোচ্চ ক্লিক লিমিট (2x MTG)", color = TextMuted, fontSize = 9.5.sp)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = maxClickLabel,
                                        color = AccentGold,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text("▼", color = TextMuted, fontSize = 10.sp)
                                }
                            }
                            DropdownMenu(
                                expanded = showMaxMenu,
                                onDismissRequest = { showMaxMenu = false },
                                modifier = Modifier.background(BgCard)
                            ) {
                                maxClickOptions.forEach { (value, label) ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = label,
                                                color = if (value == state.maxClicks) AccentGreen else TextMain,
                                                fontSize = 12.sp,
                                                fontWeight = if (value == state.maxClicks) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            autoTrader.updateMaxClicks(value)
                                            showMaxMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        // Click Mode Pills
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ModeTogglePill(
                                text = "1→2→4 ক্লিক",
                                selected = state.clickMode == "multi_click",
                                onClick = { autoTrader.updateClickMode("multi_click") },
                                modifier = Modifier.weight(1f)
                            )
                            ModeTogglePill(
                                text = "\$1→\$2→\$4 গুণ",
                                selected = state.clickMode == "amount_multiply",
                                onClick = { autoTrader.updateClickMode("amount_multiply") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // 2. Add Schedule Dropdown
                AccordionSection(
                    title = "⏰ ট্রেড শিডিউল যোগ",
                    isExpanded = expandedSection == "add",
                    onToggle = {
                        expandedSection = if (expandedSection == "add") null else "add"
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            CompactInputBox(
                                label = "সময় (HH:mm)",
                                value = timeText,
                                onValueChange = { timeText = it },
                                modifier = Modifier.weight(1f)
                            )
                            ModeTogglePill(
                                text = "▲ BUY",
                                selected = selectedDir == "BUY",
                                onClick = { selectedDir = "BUY" },
                                selectedColor = AccentGreen,
                                modifier = Modifier
                                    .weight(0.75f)
                                    .height(42.dp)
                            )
                            ModeTogglePill(
                                text = "▼ SELL",
                                selected = selectedDir == "SELL",
                                onClick = { selectedDir = "SELL" },
                                selectedColor = AccentRed,
                                modifier = Modifier
                                    .weight(0.75f)
                                    .height(42.dp)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                onClick = {
                                    autoTrader.addSchedule(timeText, selectedDir)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentCyan,
                                    contentColor = Color(0xFF041018)
                                ),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                            ) {
                                Text("+ শিডিউল যোগ", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Button(
                                onClick = onOpenBulk,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BgCard,
                                    contentColor = AccentGold
                                ),
                                border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                            ) {
                                Text("📋 Bulk Paste", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // 3. Scheduled Trades Dropdown (with Enlarge toggle)
                AccordionSection(
                    title = "📅 নির্ধারিত শিডিউল (${state.schedules.size})",
                    isExpanded = expandedSection == "schedule",
                    onToggle = {
                        expandedSection = if (expandedSection == "schedule") null else "schedule"
                    },
                    headerTrailing = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (expandSchedule) AccentCyan.copy(alpha = 0.25f) else BgDarkest,
                                border = BorderStroke(
                                    0.8.dp,
                                    if (expandSchedule) AccentCyan else BorderSubtle
                                ),
                                modifier = Modifier.clickable {
                                    expandSchedule = !expandSchedule
                                    expandedSection = "schedule"
                                }
                            ) {
                                Text(
                                    text = if (expandSchedule) "⤡ ছোট" else "⤢ বড়",
                                    color = if (expandSchedule) AccentCyan else TextMain,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            if (state.schedules.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = AccentRed.copy(alpha = 0.16f),
                                    border = BorderStroke(0.8.dp, AccentRed.copy(alpha = 0.45f)),
                                    modifier = Modifier.clickable { autoTrader.clearSchedules() }
                                ) {
                                    Text(
                                        text = "সব মুছুন",
                                        color = AccentRed,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                ) {
                    val listHeight = if (expandSchedule) 380.dp else 155.dp
                    if (state.schedules.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "কোনো শিডিউল নেই — উপরে '⏰ ট্রেড শিডিউল যোগ' থেকে যোগ করুন",
                                color = TextMuted,
                                fontSize = 11.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(listHeight),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(state.schedules, key = { it.id }) { item ->
                                val dirColor = if (item.dir == "BUY") AccentGreen else AccentRed
                                val stColor = when (item.status) {
                                    "WIN" -> AccentGreen
                                    "LOSS" -> AccentRed
                                    "ACTIVE", "SKIP" -> AccentGold
                                    "DRAW" -> AccentCyan
                                    else -> TextMuted
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(BgDarkest)
                                        .border(0.8.dp, BorderSubtle, RoundedCornerShape(7.dp))
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = item.time.take(5),
                                            color = TextMain,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = dirColor.copy(alpha = 0.18f)
                                        ) {
                                            Text(
                                                text = item.dir,
                                                color = dirColor,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                        Column {
                                            Text(
                                                text = item.status,
                                                color = stColor,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (item.note.isNotBlank()) {
                                                Text(
                                                    text = item.note,
                                                    color = TextMuted,
                                                    fontSize = 9.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = "✕",
                                        color = AccentRed,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clickable { autoTrader.removeSchedule(item.id) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Live Log Dropdown (with Enlarge toggle)
                AccordionSection(
                    title = "📜 লাইভ লগ (${state.logs.size})",
                    isExpanded = expandedSection == "log",
                    onToggle = {
                        expandedSection = if (expandedSection == "log") null else "log"
                    },
                    headerTrailing = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (expandLog) AccentCyan.copy(alpha = 0.25f) else BgDarkest,
                                border = BorderStroke(
                                    0.8.dp,
                                    if (expandLog) AccentCyan else BorderSubtle
                                ),
                                modifier = Modifier.clickable {
                                    expandLog = !expandLog
                                    expandedSection = "log"
                                }
                            ) {
                                Text(
                                    text = if (expandLog) "⤡ ছোট" else "⤢ বড়",
                                    color = if (expandLog) AccentCyan else TextMain,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = BgDarkest,
                                border = BorderStroke(0.8.dp, BorderSubtle),
                                modifier = Modifier.clickable { autoTrader.clearLogs() }
                            ) {
                                Text(
                                    text = "ক্লিয়ার",
                                    color = TextMuted,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                ) {
                    val logHeight = if (expandLog) 380.dp else 155.dp
                    val reversedLogs = remember(state.logs) { state.logs.asReversed() }
                    if (reversedLogs.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("কোনো লগ নেই", color = TextMuted, fontSize = 11.sp)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(logHeight)
                                .clip(RoundedCornerShape(8.dp))
                                .background(BgDarkest)
                                .border(0.8.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                .padding(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(reversedLogs, key = { it.id }) { line ->
                                val col = when (line.level) {
                                    "win" -> AccentGreen
                                    "loss" -> AccentRed
                                    "warn" -> AccentGold
                                    "action" -> AccentCyan
                                    else -> TextMain
                                }
                                Text(
                                    text = line.text,
                                    color = col,
                                    fontSize = 10.5.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccordionSection(
    title: String,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    headerTrailing: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(BgCard)
            .border(
                1.dp,
                if (isExpanded) AccentCyan.copy(alpha = 0.6f) else BorderSubtle,
                RoundedCornerShape(10.dp)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = if (isExpanded) "▼" else "▶",
                    color = if (isExpanded) AccentCyan else TextMuted,
                    fontSize = 10.sp
                )
                Text(
                    text = title,
                    color = if (isExpanded) TextMain else TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (headerTrailing != null) {
                Spacer(modifier = Modifier.width(6.dp))
                headerTrailing()
            }
        }
        if (isExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun StatChip(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(BgCard)
            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            color = TextMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CompactInputBox(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(BgDarkest)
            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(text = label, color = TextMuted, fontSize = 9.5.sp)
        Spacer(modifier = Modifier.height(2.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                color = TextMain,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            ),
            cursorBrush = SolidColor(AccentCyan),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ModeTogglePill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedColor: Color = AccentCyan
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) selectedColor.copy(alpha = 0.2f) else BgDarkest)
            .border(
                1.dp,
                if (selected) selectedColor else BorderSubtle,
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) selectedColor else TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun BulkAddDialog(
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgDark,
        titleContentColor = TextMain,
        textContentColor = TextMain,
        title = {
            Text(
                text = "📋 একসাথে শিডিউল যোগ (Bulk)",
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AccentCyan
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "প্রতি লাইনে সময় ও BUY/SELL লিখুন:\nউদাহরণ:\n14:56 BUY\n15:02 SELL\n15:10 CALL",
                    color = TextMuted,
                    fontSize = 11.sp
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("14:56 BUY\n15:02 SELL", color = TextMuted) },
                    minLines = 5,
                    maxLines = 10,
                    textStyle = TextStyle(
                        color = TextMain,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(text) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentGreen,
                    contentColor = Color(0xFF041008)
                )
            ) {
                Text("যোগ করুন", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BgCard,
                    contentColor = TextMain
                )
            ) {
                Text("বাতিল")
            }
        }
    )
}
