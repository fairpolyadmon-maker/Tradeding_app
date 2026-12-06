package com.example.quotexprosignal

import android.app.Activity
import android.content.Context
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.random.Random

class AutoTraderEngine(
    context: Context,
    private val activityProvider: () -> Activity?,
    private val webViewProvider: () -> WebView?,
    private val isOverlayOpenProvider: () -> Boolean,
    private val signalEngine: SignalEngine
) {
    private val prefs = context.getSharedPreferences("quotex_pro_mobile_at_v1", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(AutoTraderUiState())
    val uiState: StateFlow<AutoTraderUiState> = _uiState.asStateFlow()

    private var executionToken: Int = 0
    private var lastTradeOffsetMs: Int? = null

    private fun pickRandomTradeOffsetMs(): Int {
        val candidates = (-5..5).filter { it != lastTradeOffsetMs }
        val chosen = candidates.random()
        lastTradeOffsetMs = chosen
        return chosen
    }
    private var logCounter: Long = 0L
    private var lastDomPollMs: Long = 0L
    private val clickIntervalMs: Long = 85L
    private val clickLeadMs: Long = 500L
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    init {
        loadState()
        addLog("অটো-ট্রেডার (2x MTG) প্রস্তুত। প্রথমে 🔍 টেস্ট চাপুন এবং Demo-তে পরীক্ষা করুন।", "info")
        startMasterClockLoop()
    }

    private fun loadState() {
        try {
            val baseAmount = prefs.getFloat("baseAmount", 1.0f).toDouble().coerceAtLeast(1.0)
            val durationSec = prefs.getInt("durationSec", 60).coerceIn(5, 300)
            val rawMax = prefs.getInt("maxClicks", 8)
            val legacyMap = mapOf(9 to 4, 27 to 8, 81 to 16, 243 to 32)
            val validMax = setOf(0, 4, 8, 16, 32)
            val maxClicks = if (rawMax in validMax) rawMax else (legacyMap[rawMax] ?: 8)

            val clickMode = prefs.getString("clickMode", "multi_click") ?: "multi_click"
            val currentClicks = prefs.getInt("currentClicks", 1).coerceAtLeast(1)
            val wins = prefs.getInt("wins", 0)
            val losses = prefs.getInt("losses", 0)

            val schedJson = prefs.getString("schedules", "[]") ?: "[]"
            val arr = JSONArray(schedJson)
            val list = ArrayList<ScheduleItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val rawStatus = o.optString("status", "PENDING")
                list.add(
                    ScheduleItem(
                        id = o.optString("id", "${System.currentTimeMillis()}_$i"),
                        time = o.optString("time", "12:00:00"),
                        dir = o.optString("dir", "BUY"),
                        status = if (rawStatus == "ACTIVE") "PENDING" else rawStatus,
                        note = o.optString("note", "")
                    )
                )
            }

            _uiState.value = _uiState.value.copy(
                currentClicks = currentClicks,
                wins = wins,
                losses = losses,
                baseAmount = baseAmount,
                durationSec = durationSec,
                maxClicks = maxClicks,
                clickMode = clickMode,
                schedules = sortSchedules(list)
            )
        } catch (_: Throwable) {
        }
    }

    private fun saveState() {
        try {
            val st = _uiState.value
            val arr = JSONArray()
            for (s in st.schedules) {
                val o = JSONObject()
                o.put("id", s.id)
                o.put("time", s.time)
                o.put("dir", s.dir)
                o.put("status", s.status)
                o.put("note", s.note)
                arr.put(o)
            }
            prefs.edit()
                .putFloat("baseAmount", st.baseAmount.toFloat())
                .putInt("durationSec", st.durationSec)
                .putInt("maxClicks", st.maxClicks)
                .putString("clickMode", st.clickMode)
                .putInt("currentClicks", st.currentClicks)
                .putInt("wins", st.wins)
                .putInt("losses", st.losses)
                .putString("schedules", arr.toString())
                .apply()
        } catch (_: Throwable) {
        }
    }

    private fun normalizeTime(raw: String): String? {
        val m = Regex("^(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$").find(raw.trim()) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].toIntOrNull() ?: return null
        val sec = if (m.groupValues[3].isNotEmpty()) (m.groupValues[3].toIntOrNull() ?: 0) else 0
        if (h !in 0..23 || min !in 0..59 || sec !in 0..59) return null
        return String.format(Locale.US, "%02d:%02d:%02d", h, min, sec)
    }

    private fun timeToSec(timeStr: String): Int {
        val p = timeStr.split(":")
        val h = p.getOrNull(0)?.toIntOrNull() ?: 0
        val m = p.getOrNull(1)?.toIntOrNull() ?: 0
        val s = p.getOrNull(2)?.toIntOrNull() ?: 0
        return (h * 3600) + (m * 60) + s
    }

    private fun getSlotTargetMs(timeStr: String, cal: Calendar): Long {
        val p = timeStr.split(":")
        val c = cal.clone() as Calendar
        c.set(Calendar.HOUR_OF_DAY, p.getOrNull(0)?.toIntOrNull() ?: 0)
        c.set(Calendar.MINUTE, p.getOrNull(1)?.toIntOrNull() ?: 0)
        c.set(Calendar.SECOND, p.getOrNull(2)?.toIntOrNull() ?: 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun sortSchedules(list: List<ScheduleItem>): List<ScheduleItem> =
        list.sortedBy { timeToSec(it.time) }

    fun addLog(msg: String, level: String = "info") {
        val ts = timeFmt.format(Date())
        logCounter++
        val next = (_uiState.value.logs + LogLine(logCounter, "[$ts] $msg", level)).takeLast(80)
        _uiState.value = _uiState.value.copy(logs = next)
    }

    fun clearLogs() {
        _uiState.value = _uiState.value.copy(logs = emptyList())
    }

    fun updateBaseAmount(v: Double) {
        _uiState.value = _uiState.value.copy(baseAmount = v.coerceAtLeast(1.0))
        saveState()
    }

    fun updateDurationSec(v: Int) {
        _uiState.value = _uiState.value.copy(durationSec = v.coerceIn(5, 300))
        saveState()
    }

    fun updateMaxClicks(v: Int) {
        _uiState.value = _uiState.value.copy(maxClicks = v)
        saveState()
    }

    fun updateClickMode(mode: String) {
        _uiState.value = _uiState.value.copy(clickMode = mode)
        saveState()
        addLog(
            "ক্লিক মোড: " + if (mode == "multi_click") "একাধিক ক্লিক (1→2→4 বার)" else "অ্যামাউন্ট গুণ ($1→$2→$4)",
            "info"
        )
    }

    fun addSchedule(rawTime: String, dir: String) {
        val norm = normalizeTime(rawTime)
        if (norm == null) {
            addLog("সঠিক সময় দিন (যেমন: 14:56)", "warn")
            return
        }
        val cleanDir = if (dir.equals("SELL", true) || dir.equals("PUT", true) || dir.equals("DOWN", true)) "SELL" else "BUY"
        val item = ScheduleItem(
            id = "${System.currentTimeMillis()}_${Random.nextInt(1000, 9999)}",
            time = norm,
            dir = cleanDir
        )
        _uiState.value = _uiState.value.copy(schedules = sortSchedules(_uiState.value.schedules + item))
        saveState()
        addLog("শিডিউল যোগ হয়েছে: ${norm.substring(0, 5)} -> $cleanDir", "info")
        if (!_uiState.value.isRunning) {
            addLog("👉 চালু করতে সবুজ START বাটনে ক্লিক করুন!", "warn")
        }
    }

    fun addBulkSchedules(bulkText: String) {
        val rx = Regex("(\\d{1,2}:\\d{2}(?::\\d{2})?).*\\b(BUY|SELL|CALL|PUT|UP|DOWN)\\b", RegexOption.IGNORE_CASE)
        val added = ArrayList<ScheduleItem>()
        for (line in bulkText.lines()) {
            val m = rx.find(line.trim()) ?: continue
            val norm = normalizeTime(m.groupValues[1]) ?: continue
            val tok = m.groupValues[2].uppercase(Locale.US)
            val dir = if (tok == "SELL" || tok == "PUT" || tok == "DOWN") "SELL" else "BUY"
            added.add(
                ScheduleItem(
                    id = "${System.currentTimeMillis()}_${added.size}_${Random.nextInt(100, 999)}",
                    time = norm,
                    dir = dir
                )
            )
        }
        if (added.isNotEmpty()) {
            _uiState.value = _uiState.value.copy(schedules = sortSchedules(_uiState.value.schedules + added))
            saveState()
            addLog("একসাথে ${added.size}টি শিডিউল যোগ হয়েছে।", "action")
        } else {
            addLog("ফরম্যাট সঠিক নয়! উদাহরণ: 14:56 BUY বা 15:02 SELL", "warn")
        }
    }

    fun removeSchedule(id: String) {
        _uiState.value = _uiState.value.copy(schedules = _uiState.value.schedules.filterNot { it.id == id })
        saveState()
    }

    fun clearSchedules() {
        _uiState.value = _uiState.value.copy(schedules = emptyList())
        saveState()
        addLog("সব শিডিউল মুছে ফেলা হয়েছে।", "info")
    }

    fun resetMultiplier() {
        _uiState.value = _uiState.value.copy(currentClicks = 1)
        saveState()
        addLog("ক্লিক কাউন্ট ১x-এ রিসেট করা হয়েছে।", "warn")
        scope.launch {
            QuotexJsBridge.setQuotexInvestment(webViewProvider(), _uiState.value.baseAmount)
        }
    }

    fun resetWinLoss() {
        _uiState.value = _uiState.value.copy(wins = 0, losses = 0)
        saveState()
        addLog("Win / Loss কাউন্ট 0 / 0-এ রিসেট করা হয়েছে।", "warn")
    }

    fun testDomPanel() {
        scope.launch {
            addLog("🔍 Quotex প্যানেল স্ক্যান করা হচ্ছে...", "info")
            val snap = QuotexJsBridge.inspectQuotexDOM(webViewProvider(), highlight = true)
            if (snap.ok) {
                updateSnapStats(snap)
                val balStr = if (snap.balance != null) "✅($${String.format(Locale.US, "%.2f", snap.balance)})" else "⏳"
                val timerSec = snap.quotexDurationSec ?: _uiState.value.durationSec
                addLog(
                    "টেস্ট: Bal $balStr | Timer ${timerSec}s | Inv ${if (snap.hasInv) "✅(${snap.invValue})" else "❌"} | Buy ${if (snap.hasBuy) "✅" else "❌"} | Sell ${if (snap.hasSell) "✅" else "❌"} | Box:${if (snap.resultToast.found) snap.resultToast.color else "OK"}",
                    if (snap.hasBuy && snap.hasSell) "win" else "warn"
                )
            } else {
                addLog("❌ প্যানেল পড়া যায়নি: ${snap.error ?: "WebView রেডি নয়"}", "loss")
            }
        }
    }

    fun startAutoTrader() {
        val pending = _uiState.value.schedules.filter { it.status == "PENDING" }
        if (pending.isEmpty()) {
            addLog("⚠️ শুরু করার আগে কমপক্ষে ১টি শিডিউল যোগ করুন!", "warn")
            setBanner("⚠️ কোনো পেন্ডিং শিডিউল নেই!", "loss")
            return
        }
        val cal = Calendar.getInstance()
        val nowMs = cal.timeInMillis
        val future = pending.filter { getSlotTargetMs(it.time, cal) >= nowMs - 2000L }
        if (future.isEmpty()) {
            addLog("⚠️ সব শিডিউলের সময় পার হয়ে গেছে! নতুন ভবিষ্যৎ সময় দিন।", "warn")
            setBanner("⚠️ সব শিডিউলের সময় পার হয়ে গেছে!", "loss")
            return
        }
        executionToken++
        _uiState.value = _uiState.value.copy(isRunning = true, isSlotBusy = false)
        saveState()
        val st = _uiState.value
        setBanner("🟢 চালু আছে — পরবর্তী শিডিউলের অপেক্ষা (${st.currentClicks}x)", "running")
        addLog("▶ Auto-Trader (2x) চালু | বেস: $${st.baseAmount} | ক্লিক: ${st.currentClicks}x | অপেক্ষমাণ: ${future.size}টি", "win")
    }

    fun stopAutoTrader(customBanner: String? = null) {
        executionToken++
        _uiState.value = _uiState.value.copy(isRunning = false, isSlotBusy = false)
        saveState()
        setBanner(customBanner ?: "⏹ Auto-Trader বন্ধ করা হয়েছে", "idle")
        addLog("⏹ Auto-Trader স্টপ করা হয়েছে।", "warn")
    }

    private fun setBanner(text: String, mode: String) {
        _uiState.value = _uiState.value.copy(bannerText = text, bannerMode = mode)
    }

    private fun updateSnapStats(snap: DomSnapshot) {
        val balText = if (snap.balance != null) {
            String.format(Locale.US, "$%.2f", snap.balance)
        } else {
            _uiState.value.balanceText
        }
        _uiState.value = _uiState.value.copy(balanceText = balText, activeTrades = snap.activeTrades)
    }

    private fun updateSlot(id: String, status: String, note: String) {
        val updated = _uiState.value.schedules.map {
            if (it.id == id) it.copy(status = status, note = note) else it
        }
        _uiState.value = _uiState.value.copy(schedules = updated)
        saveState()
    }

    private fun startMasterClockLoop() {
        scope.launch {
            while (true) {
                val cal = Calendar.getInstance()
                val nowMs = cal.timeInMillis
                val clockStr = timeFmt.format(cal.time)
                if (_uiState.value.clockStr != clockStr) {
                    _uiState.value = _uiState.value.copy(clockStr = clockStr)
                }

                if (!_uiState.value.isSlotBusy && (nowMs - lastDomPollMs > 2000L)) {
                    lastDomPollMs = nowMs
                    val wv = webViewProvider()
                    QuotexJsBridge.installLiveHooks(wv)
                    val snap = QuotexJsBridge.inspectQuotexDOM(wv, highlight = false)
                    if (snap.ok) {
                        updateSnapStats(snap)
                        signalEngine.onTick(snap.pair, snap.livePrice, snap.timer)
                    } else {
                        signalEngine.onTick(null, null, null)
                    }
                }

                val st = _uiState.value
                if (st.isRunning && !st.isSlotBusy) {
                    var dueSlot: ScheduleItem? = null
                    var dueTargetMs = 0L
                    for (s in st.schedules) {
                        if (s.status != "PENDING") continue
                        val tMs = getSlotTargetMs(s.time, cal)
                        val diff = tMs - nowMs
                        if (diff in -2000L..3500L) {
                            dueSlot = s
                            dueTargetMs = tMs
                            break
                        }
                    }

                    if (dueSlot != null) {
                        val slotCopy = dueSlot
                        val tMsCopy = dueTargetMs
                        scope.launch {
                            runScheduledSlot(slotCopy, tMsCopy)
                        }
                    } else {
                        val upcoming = st.schedules
                            .filter { it.status == "PENDING" && getSlotTargetMs(it.time, cal) > nowMs }
                            .minByOrNull { getSlotTargetMs(it.time, cal) }
                        if (upcoming != null) {
                            val diffSec = ceil((getSlotTargetMs(upcoming.time, cal) - nowMs) / 1000.0).toLong().coerceAtLeast(0L)
                            val mm = String.format(Locale.US, "%02d", diffSec / 60L)
                            val ss = String.format(Locale.US, "%02d", diffSec % 60L)
                            setBanner(
                                "🟢 পরবর্তী: ${upcoming.time.substring(0, 5)} (${upcoming.dir}) | ${st.currentClicks}x | বাকি $mm:$ss",
                                "running"
                            )
                        } else if (st.schedules.none { it.status == "PENDING" }) {
                            setBanner("✅ সব শিডিউল সম্পন্ন! (বর্তমান ক্লিক: ${st.currentClicks}x)", "running")
                        }
                    }
                }

                delay(50L)
            }
        }
    }

    private fun isCounterTrendDirection(direction: String, trend: String): Boolean {
        return (trend == "UPTREND" && direction == "SELL") ||
            (trend == "DOWNTREND" && direction == "BUY")
    }

    private suspend fun runScheduledSlot(slot: ScheduleItem, targetMs: Long) {
        if (_uiState.value.isSlotBusy || !_uiState.value.isRunning) return
        _uiState.value = _uiState.value.copy(isSlotBusy = true)
        val token = executionToken
        val shortTime = slot.time.substring(0, 5)
        val startClicks = _uiState.value.currentClicks

        try {
            // STRICT TREND FILTER: Never execute a scheduled trade against the live trend!
            val liveTrend1 = signalEngine.uiState.value.trendText
            if (isCounterTrendDirection(slot.dir, liveTrend1)) {
                updateSlot(slot.id, "SKIP", "🚫 স্কিপ ($liveTrend1)")
                addLog(
                    "🚫 ট্রেন্ড ফিল্টার ($liveTrend1): $shortTime ${slot.dir} ট্রেড ইগনোর করা হয়েছে (ট্রেন্ডের বিপরীতে ট্রেড হবে না)। বর্তমান ক্লিক ${startClicks}x অপরিবর্তিত।",
                    "warn"
                )
                setBanner("🚫 $shortTime ${slot.dir} স্কিপ ($liveTrend1-এর বিপরীত) | ক্লিক: ${startClicks}x", "running")
                return
            }

            val offsetMs = pickRandomTradeOffsetMs()
            val adjustedTargetMs = targetMs + offsetMs
            val offsetLabel = if (offsetMs >= 0) "+${offsetMs}ms" else "${offsetMs}ms"

            updateSlot(slot.id, "ACTIVE", "প্রস্তুত (${startClicks}x)")
            addLog("🔔 শিডিউল প্রস্তুত: $shortTime | ${slot.dir} | ট্রেন্ড: $liveTrend1 | ক্লিক: ${startClicks}x (টার্গেট 0:00 $offsetLabel)", "action")
            // 2x MTG pre-staging calculation
            val st0 = _uiState.value
            val potentialNextClicks = st0.currentClicks * 2
            val canPreStageNext = (st0.clickMode == "amount_multiply") &&
                (st0.maxClicks == 0 || potentialNextClicks <= st0.maxClicks)
            val preStageNextAmount = if (canPreStageNext) (st0.baseAmount * potentialNextClicks) else null

            // ----- TRADE 1 (PRE-ARMED, FIRES AT RANDOMIZED [-5ms..+5ms] AROUND 0:00) -----
            val res1 = executeSingleBatch(
                direction = slot.dir,
                clicksMultiplier = st0.currentClicks,
                label = "$shortTime মূল ট্রেড",
                token = token,
                targetMs = adjustedTargetMs,
                preStageNextAmount = preStageNextAmount
            )

            if (res1.aborted) {
                updateSlot(slot.id, "PENDING", "বাতিল")
                return
            }
            if (res1.error != null) {
                if (res1.preStagedNext) {
                    QuotexJsBridge.setQuotexInvestment(webViewProvider(), _uiState.value.baseAmount)
                }
                updateSlot(slot.id, "LOSS", "ত্রুটি")
                setBanner("⚠️ $shortTime ট্রেড ত্রুটি: ${res1.error}", "loss")
                return
            }

            if (res1.outcome == "WIN") {
                val cur = _uiState.value
                _uiState.value = cur.copy(wins = cur.wins + 1, currentClicks = 1)
                saveState()
                QuotexJsBridge.setQuotexInvestment(webViewProvider(), _uiState.value.baseAmount)
                val plStr = String.format(Locale.US, "%.2f", res1.netPL)
                updateSlot(slot.id, "WIN", "✅ WIN (+$$plStr)")
                addLog("✅ PROFIT! (+$$plStr) -> অ্যামাউন্ট $${_uiState.value.baseAmount} (1x)-এ রিসেট।", "win")
                setBanner("✅ $shortTime WIN | পরবর্তী: 1x ($${_uiState.value.baseAmount})", "running")
                return
            }

            if (res1.outcome == "DRAW") {
                val cur = _uiState.value
                val curClicks = cur.currentClicks
                val lastAmt = if (cur.clickMode == "multi_click") cur.baseAmount else cur.baseAmount * curClicks
                QuotexJsBridge.setQuotexInvestment(webViewProvider(), lastAmt)
                saveState()
                updateSlot(slot.id, "DRAW", "➖ রিফান্ড (${curClicks}x / $$lastAmt)")
                addLog("➖ রিফান্ড (DRAW)! শেষ অ্যামাউন্ট $$lastAmt (${curClicks}x) পরবর্তী ট্রেডে অপরিবর্তিত থাকবে।", "warn")
                setBanner("➖ $shortTime রিফান্ড | পরবর্তী অ্যামাউন্ট: $$lastAmt (${curClicks}x)", "running")
                return
            }

            // ----- TRADE 1 LOST -> 2x MTG INSTANT RECOVERY (TRADE 2) -----
            val curAfterLoss1 = _uiState.value
            _uiState.value = curAfterLoss1.copy(losses = curAfterLoss1.losses + 1)
            val nextClicksForTrade2 = _uiState.value.currentClicks * 2
            addLog("❌ ১ম ট্রেড LOSS -> ২ গুণ করে ${nextClicksForTrade2}x রিকভারি ট্রেড নেওয়া হচ্ছে!", "loss")

            if (_uiState.value.maxClicks > 0 && nextClicksForTrade2 > _uiState.value.maxClicks) {
                val maxC = _uiState.value.maxClicks
                _uiState.value = _uiState.value.copy(currentClicks = 1)
                saveState()
                QuotexJsBridge.setQuotexInvestment(webViewProvider(), _uiState.value.baseAmount)
                updateSlot(slot.id, "LOSS", "🛑 Max লিমিট (${maxC}x)")
                addLog("🛑 সর্বোচ্চ লিমিট (${maxC}x) অতিক্রম! নিরাপত্তার জন্য স্টপ ও 1x রিসেট।", "loss")
                stopAutoTrader("🛑 Max লিমিট (${maxC}x) পৌঁছেছে — স্টপ")
                return
            }

            _uiState.value = _uiState.value.copy(currentClicks = nextClicksForTrade2)
            saveState()
            updateSlot(slot.id, "ACTIVE", "রিকভারি (${nextClicksForTrade2}x)")

            // STRICT TREND CHECK BEFORE RECOVERY TRADE: never execute against reversed trend
            res1.lastSnap?.let { s ->
                if (s.ok) signalEngine.onTick(s.pair, s.livePrice, s.timer)
            }
            val liveTrend2 = signalEngine.uiState.value.trendText
            if (isCounterTrendDirection(slot.dir, liveTrend2)) {
                updateSlot(slot.id, "LOSS", "🚫 রিকভারি স্কিপ ($liveTrend2) → পরবর্তী ${nextClicksForTrade2}x")
                addLog(
                    "🚫 ট্রেন্ড ফিল্টার ($liveTrend2): রিকভারি ${slot.dir} ট্রেড স্কিপ করা হয়েছে (ট্রেন্ডের বিপরীতে ট্রেড হবে না)। পরবর্তী ট্রেন্ড-সম্মত শিডিউলে ${nextClicksForTrade2}x থাকবে।",
                    "warn"
                )
                setBanner("🚫 রিকভারি স্কিপ ($liveTrend2) | পরবর্তী: ${nextClicksForTrade2}x", "running")
                return
            }

            // ----- TRADE 2 (INSTANT RECOVERY) -----
            val skipInv = (_uiState.value.clickMode == "multi_click") || res1.preStagedNext
            val res2 = executeSingleBatch(
                direction = slot.dir,
                clicksMultiplier = nextClicksForTrade2,
                label = "$shortTime রিকভারি",
                token = token,
                targetMs = null,
                preloadedSnap = res1.lastSnap,
                skipInvestmentSet = skipInv,
                preStageNextAmount = null
            )

            if (res2.aborted) {
                updateSlot(slot.id, "LOSS", "স্টপ (পরবর্তী ${_uiState.value.currentClicks}x)")
                return
            }
            if (res2.error != null) {
                updateSlot(slot.id, "LOSS", "ত্রুটি (${_uiState.value.currentClicks}x)")
                setBanner("⚠️ রিকভারি ত্রুটি: ${res2.error}", "loss")
                return
            }

            if (res2.outcome == "WIN") {
                val cur = _uiState.value
                _uiState.value = cur.copy(wins = cur.wins + 1, currentClicks = 1)
                saveState()
                QuotexJsBridge.setQuotexInvestment(webViewProvider(), _uiState.value.baseAmount)
                val plStr = String.format(Locale.US, "%.2f", res2.netPL)
                updateSlot(slot.id, "WIN", "✅ রিকভারি WIN (+$$plStr)")
                addLog("✅ রিকভারি PROFIT! (+$$plStr) -> অ্যামাউন্ট $${_uiState.value.baseAmount} (1x)-এ রিসেট।", "win")
                setBanner("✅ $shortTime রিকভারি WIN! পরবর্তী: 1x ($${_uiState.value.baseAmount})", "running")
                return
            }

            if (res2.outcome == "DRAW") {
                val cur = _uiState.value
                val curClicks = cur.currentClicks
                val lastAmt = if (cur.clickMode == "multi_click") cur.baseAmount else cur.baseAmount * curClicks
                QuotexJsBridge.setQuotexInvestment(webViewProvider(), lastAmt)
                saveState()
                updateSlot(slot.id, "DRAW", "➖ রিকভারি রিফান্ড (${curClicks}x / $$lastAmt)")
                addLog("➖ রিকভারি রিফান্ড (DRAW)! শেষ অ্যামাউন্ট $$lastAmt (${curClicks}x) পরবর্তী ট্রেডে অপরিবর্তিত থাকবে।", "warn")
                setBanner("➖ রিকভারি রিফান্ড | পরবর্তী অ্যামাউন্ট: $$lastAmt (${curClicks}x)", "running")
                return
            }

            // ----- TRADE 2 ALSO LOST -> CARRY 2x TO NEXT SCHEDULED TIME (NO 3RD TRADE NOW) -----
            val curAfterLoss2 = _uiState.value
            _uiState.value = curAfterLoss2.copy(losses = curAfterLoss2.losses + 1)
            val carryClicks = _uiState.value.currentClicks * 2
            if (_uiState.value.maxClicks > 0 && carryClicks > _uiState.value.maxClicks) {
                val maxC = _uiState.value.maxClicks
                _uiState.value = _uiState.value.copy(currentClicks = 1)
                saveState()
                QuotexJsBridge.setQuotexInvestment(webViewProvider(), _uiState.value.baseAmount)
                updateSlot(slot.id, "LOSS", "🛑 Max লিমিট (${maxC}x)")
                addLog("❌ ২য় ট্রেডও LOSS! পরবর্তী ${carryClicks}x সর্বোচ্চ লিমিট (${maxC}x) ছাড়িয়ে গেছে -> স্টপ ও 1x রিসেট।", "loss")
                stopAutoTrader("🛑 Max লিমিট (${maxC}x) পৌঁছেছে — স্টপ")
                return
            }

            _uiState.value = _uiState.value.copy(currentClicks = carryClicks)
            saveState()
            updateSlot(slot.id, "LOSS", "❌ ২য় লস → পরবর্তী ${carryClicks}x")
            addLog("❌ ২য় ট্রেডও LOSS! এই সময়ের ২টি ট্রেড শেষ। পরবর্তী শিডিউলে ${carryClicks}x হবে!", "loss")
            setBanner("❌ $shortTime লস — পরবর্তী শিডিউলে ${carryClicks}x প্রস্তুত", "loss")
        } finally {
            _uiState.value = _uiState.value.copy(isSlotBusy = false)
            saveState()
        }
    }

    private suspend fun executeSingleBatch(
        direction: String,
        clicksMultiplier: Int,
        label: String,
        token: Int,
        targetMs: Long? = null,
        preloadedSnap: DomSnapshot? = null,
        skipInvestmentSet: Boolean = false,
        preStageNextAmount: Double? = null
    ): BatchResult {
        if (!_uiState.value.isRunning || token != executionToken) return BatchResult(aborted = true)

        val wv = webViewProvider()
        val st = _uiState.value
        val isMultiClick = st.clickMode == "multi_click"
        val amountPerClick = if (isMultiClick) st.baseAmount else (st.baseAmount * clicksMultiplier)
        val totalClicksToSend = if (isMultiClick) clicksMultiplier else 1

        val preSnap = preloadedSnap ?: QuotexJsBridge.inspectQuotexDOM(wv, highlight = false)
        if (!preSnap.ok) {
            addLog("⚠️ Quotex প্যানেল পাওয়া যায়নি! (${preSnap.error ?: "unknown"})", "loss")
            return BatchResult(error = preSnap.error ?: "Panel unavailable")
        }
        val hasDirBtn = if (direction == "BUY") preSnap.hasBuy else preSnap.hasSell
        if (!hasDirBtn) {
            addLog("❌ Quotex-এ $direction বাটন পাওয়া যায়নি!", "loss")
            return BatchResult(error = "$direction button not found")
        }

        val balanceBefore = preSnap.balance
        val useBalanceMode = balanceBefore != null
        val entryPrice = preSnap.livePrice
        val tradesBefore = preSnap.activeTrades
        val closedSigBefore = preSnap.latestClosed.signature
        val closedCountBefore = preSnap.latestClosed.closedCount
        var prevToastStillVisible = preSnap.resultToast.found

        updateSnapStats(preSnap)

        if (!skipInvestmentSet) {
            val setRes = QuotexJsBridge.setQuotexInvestment(wv, amountPerClick)
            if (!setRes.ok) {
                addLog("⚠️ Investment ($$amountPerClick) সেট হয়নি: ${setRes.error ?: "unknown"}", "warn")
            } else {
                if (!setRes.alreadySet) {
                    addLog("💵 Investment প্রস্তুত: $$amountPerClick (${setRes.method ?: "OK"})", "info")
                }
                if (targetMs == null || System.currentTimeMillis() >= targetMs - clickLeadMs) {
                    delay(60L)
                }
            }
        }

        if (targetMs != null) {
            val fireAtMs = targetMs - clickLeadMs
            while (_uiState.value.isRunning && token == executionToken) {
                val rem = fireAtMs - System.currentTimeMillis()
                if (rem <= 0L) break
                val secDisp = String.format(Locale.US, "%.1f", (targetMs - System.currentTimeMillis()) / 1000.0)
                setBanner("🎯 প্রস্তুত $label ($direction ${clicksMultiplier}x) — বাকি ${secDisp}s", "trading")
                delay(if (rem > 120L) 40L else if (rem > 20L) 8L else 1L)
            }
            if (!_uiState.value.isRunning || token != executionToken) return BatchResult(aborted = true)
        }

        val clickStartMs = System.currentTimeMillis()
        var successClicks = 0
        for (i in 1..totalClicksToSend) {
            if (!_uiState.value.isRunning || token != executionToken) return BatchResult(aborted = true)
            setBanner("⚡ $label: $direction ক্লিক $i/$totalClicksToSend ($$amountPerClick)", "trading")
            val clkRes = QuotexJsBridge.clickQuotexDirectionOnce(wv, direction)
            if (clkRes.ok) {
                successClicks++
            } else {
                addLog("❌ ক্লিক $i/$totalClicksToSend ব্যর্থ: ${clkRes.error ?: "DOM error"}", "loss")
            }
            if (i < totalClicksToSend) {
                delay(clickIntervalMs)
            }
        }

        if (successClicks == 0) {
            addLog("❌ কোনো ক্লিক সম্পন্ন হয়নি ($direction)।", "loss")
            return BatchResult(error = "No clicks placed")
        }

        val expectedStake = successClicks * amountPerClick
        addLog(
            "🚀 $label এন্ট্রি: $direction | $successClicks ক্লিক × $$amountPerClick = $${String.format(Locale.US, "%.2f", expectedStake)}",
            "action"
        )

        val effectiveDurationSec = preSnap.quotexDurationSec ?: st.durationSec
        val initWaitMs = if (effectiveDurationSec <= 10) 700L else 1200L
        delay(initWaitMs)
        if (!_uiState.value.isRunning || token != executionToken) return BatchResult(aborted = true)

        val afterPlaceSnap = QuotexJsBridge.inspectQuotexDOM(wv, highlight = false)
        val balanceAfterPlace = if (useBalanceMode && afterPlaceSnap.balance != null) afterPlaceSnap.balance else balanceBefore
        var minBalanceSeen = if (useBalanceMode && balanceBefore != null && balanceAfterPlace != null) {
            minOf(balanceBefore, balanceAfterPlace)
        } else balanceBefore
        var actualDeducted = if (useBalanceMode && balanceBefore != null && minBalanceSeen != null) {
            maxOf(0.0, balanceBefore - minBalanceSeen)
        } else expectedStake
        var sawActiveTrade = afterPlaceSnap.tradesDetected && afterPlaceSnap.activeTrades > tradesBefore
        if (!afterPlaceSnap.resultToast.found) {
            prevToastStillVisible = false
        }
        updateSnapStats(afterPlaceSnap)

        addLog("⏳ ট্রেড চলছে (${effectiveDurationSec}s)... RESULT (P/L) বক্সের অপেক্ষা", "info")

        val minDetectMs = if (effectiveDurationSec <= 10) 2200L else 4000L
        val fastPollStartMs = maxOf(minDetectMs, (effectiveDurationSec - 5) * 1000L)
        val preStageAtMs = maxOf(minDetectMs, (effectiveDurationSec - 4) * 1000L)
        val maxWaitMs = (effectiveDurationSec + 7) * 1000L

        var capturedToast: ResultToastInfo? = null
        var capturedClosed: ClosedTradeInfo? = null
        var capturedWsDeal: WsDealResult? = null
        var latestSnap: DomSnapshot = afterPlaceSnap
        var preStagedNext = false

        while (_uiState.value.isRunning && token == executionToken) {
            val elapsed = System.currentTimeMillis() - clickStartMs
            val remainSec = maxOf(0L, ceil((effectiveDurationSec * 1000L - elapsed) / 1000.0).toLong())
            setBanner("⏳ $label ($direction ${clicksMultiplier}x) | রেজাল্ট: ${remainSec}s", "trading")

            if (!preStagedNext && preStageNextAmount != null && elapsed >= preStageAtMs) {
                preStagedNext = true
                val ps = QuotexJsBridge.setQuotexInvestment(wv, preStageNextAmount)
                if (!ps.ok) preStagedNext = false
            }

            // Native Android PixelCopy scan when overlay is closed and near expiry
            if (!isOverlayOpenProvider() && elapsed >= fastPollStartMs) {
                val px = ChartPixelDetector.detectResultBox(activityProvider(), wv)
                if (px.found && (px.color == "RED" || px.color == "GREEN")) {
                    capturedToast = ResultToastInfo(
                        found = true,
                        color = px.color,
                        amount = if (px.color == "RED") 0.0 else null,
                        text = "RESULT (P/L) ${px.color} [Pixel]"
                    )
                    break
                }
            }

            val snap = QuotexJsBridge.inspectQuotexDOM(wv, highlight = false)
            if (snap.ok) {
                latestSnap = snap
                updateSnapStats(snap)

                if (useBalanceMode && balanceBefore != null && snap.balance != null && elapsed < fastPollStartMs) {
                    if (minBalanceSeen == null || snap.balance < minBalanceSeen) {
                        minBalanceSeen = snap.balance
                        actualDeducted = maxOf(0.0, balanceBefore - snap.balance)
                    }
                }

                if (snap.tradesDetected && snap.activeTrades > tradesBefore) {
                    sawActiveTrade = true
                }
                if (!snap.resultToast.found) {
                    prevToastStillVisible = false
                }

                // 1. WebSocket deal close event
                val ws = snap.wsDeal
                if (ws != null && ws.ts > clickStartMs + 2200L && elapsed >= minDetectMs) {
                    capturedWsDeal = ws
                    break
                }

                // 2. RESULT (P/L) DOM/MutationObserver/Canvas box
                if (snap.resultToast.found && (!prevToastStillVisible || elapsed >= 6000L) && elapsed >= minDetectMs) {
                    capturedToast = snap.resultToast
                    if (snap.activeTrades <= tradesBefore) {
                        if (snap.latestClosed.found && snap.latestClosed.signature != closedSigBefore) {
                            capturedClosed = snap.latestClosed
                        }
                        break
                    }
                }

                // 3. Closed Trade row (safe — never matches Payout!)
                if (snap.latestClosed.found && elapsed >= minDetectMs) {
                    val countInc = closedCountBefore != null && snap.latestClosed.closedCount != null &&
                        snap.latestClosed.closedCount > closedCountBefore
                    val sigChanged = snap.latestClosed.signature.isNotEmpty() &&
                        snap.latestClosed.signature != closedSigBefore
                    if (countInc || sigChanged) {
                        capturedClosed = snap.latestClosed
                        if (snap.activeTrades <= tradesBefore) break
                    }
                }

                // 4. Active trades dropped back
                if (sawActiveTrade && snap.tradesDetected && snap.activeTrades <= tradesBefore && elapsed >= minDetectMs) {
                    for (retry in 0 until 5) {
                        delay(120L)
                        if (!_uiState.value.isRunning || token != executionToken) return BatchResult(aborted = true)
                        if (!isOverlayOpenProvider()) {
                            val px2 = ChartPixelDetector.detectResultBox(activityProvider(), wv)
                            if (px2.found && (px2.color == "RED" || px2.color == "GREEN")) {
                                capturedToast = ResultToastInfo(
                                    found = true,
                                    color = px2.color,
                                    amount = if (px2.color == "RED") 0.0 else null,
                                    text = "RESULT (P/L) ${px2.color} [Pixel]"
                                )
                                break
                            }
                        }
                        val s2 = QuotexJsBridge.inspectQuotexDOM(wv, highlight = false)
                        if (s2.ok) {
                            latestSnap = s2
                            if (s2.resultToast.found) capturedToast = s2.resultToast
                            if (s2.wsDeal != null && s2.wsDeal.ts > clickStartMs + 2200L) capturedWsDeal = s2.wsDeal
                            if (s2.latestClosed.found && s2.latestClosed.signature != closedSigBefore) {
                                capturedClosed = s2.latestClosed
                            }
                            if (capturedToast != null || capturedWsDeal != null || capturedClosed != null) break
                        }
                    }
                    break
                }

                // 5. Balance jumped up (WIN/DRAW payout landed right at expiry!)
                if (useBalanceMode && balanceBefore != null && elapsed >= fastPollStartMs && snap.balance != null) {
                    if (snap.balance > balanceBefore + 0.01 && snap.activeTrades <= tradesBefore) {
                        break
                    }
                }
            }

            if (elapsed >= maxWaitMs) break
            delay(if (elapsed >= fastPollStartMs) 130L else 260L)
        }

        if (!_uiState.value.isRunning || token != executionToken) return BatchResult(aborted = true)

        var finalSnap = latestSnap
        if (capturedToast == null && capturedWsDeal == null && capturedClosed == null) {
            if (!isOverlayOpenProvider()) {
                val pxFinal = ChartPixelDetector.detectResultBox(activityProvider(), wv)
                if (pxFinal.found && (pxFinal.color == "RED" || pxFinal.color == "GREEN")) {
                    capturedToast = ResultToastInfo(
                        found = true,
                        color = pxFinal.color,
                        amount = if (pxFinal.color == "RED") 0.0 else null,
                        text = "RESULT (P/L) ${pxFinal.color} [Pixel]"
                    )
                }
            }
            if (capturedToast == null) {
                val sFinal = QuotexJsBridge.inspectQuotexDOM(wv, highlight = false)
                if (sFinal.ok) {
                    finalSnap = sFinal
                    updateSnapStats(sFinal)
                    if (sFinal.resultToast.found) capturedToast = sFinal.resultToast
                    if (sFinal.wsDeal != null && sFinal.wsDeal.ts > clickStartMs + 2200L) capturedWsDeal = sFinal.wsDeal
                    if (sFinal.latestClosed.found && sFinal.latestClosed.signature != closedSigBefore) {
                        capturedClosed = sFinal.latestClosed
                    }
                }
            }
        }

        // Real account balance confirms REFUND if stake was deducted and balance returned to exact balanceBefore
        val isBalanceRefund = useBalanceMode &&
            balanceBefore != null &&
            finalSnap.balance != null &&
            actualDeducted > 0.01 &&
            abs(finalSnap.balance - balanceBefore) <= 0.01

        // Priority 1: WebSocket Deal Settlement
        if (capturedWsDeal != null) {
            var outcome = when {
                capturedWsDeal.profit > 0.001 -> "WIN"
                abs(capturedWsDeal.profit) <= 0.001 && capturedWsDeal.amount > 0.0 -> "DRAW"
                else -> "LOSS"
            }
            if (isBalanceRefund) outcome = "DRAW"
            val netPL = when (outcome) {
                "WIN" -> capturedWsDeal.profit
                "DRAW" -> 0.0
                else -> -expectedStake
            }
            val outDisp = if (outcome == "DRAW") "REFUND (DRAW)" else outcome
            addLog("⚡ WS রেজাল্ট: ${if (netPL >= 0) "+" else ""}$${String.format(Locale.US, "%.2f", netPL)} => $outDisp", if (outcome == "WIN") "win" else if (outcome == "LOSS") "loss" else "warn")
            return BatchResult(outcome = outcome, netPL = netPL, lastSnap = finalSnap, preStagedNext = preStagedNext)
        }

        // Priority 2: RESULT (P/L) Box (DOM / MutationObserver / Canvas / PixelCopy)
        if (capturedToast != null && capturedToast.found) {
            var outcome = classifyPayout(capturedToast.color, capturedToast.amount, expectedStake, capturedToast.text)
            if (isBalanceRefund) outcome = "DRAW"
            val payoutVal = capturedToast.amount ?: 0.0
            val netPL = when (outcome) {
                "WIN" -> if (payoutVal > expectedStake) (payoutVal - expectedStake) else (expectedStake * 0.80)
                "DRAW" -> 0.0
                else -> -expectedStake
            }
            val outDisp = if (outcome == "DRAW") "REFUND (DRAW)" else outcome
            addLog(
                "🏷️ RESULT (P/L) [${capturedToast.color}]: \"${capturedToast.text}\" => $outDisp",
                if (outcome == "WIN") "win" else if (outcome == "LOSS") "loss" else "warn"
            )
            return BatchResult(outcome = outcome, netPL = netPL, lastSnap = finalSnap, preStagedNext = preStagedNext)
        }

        // Priority 3: Closed Trade Row
        if (capturedClosed != null && capturedClosed.found) {
            var outcome = classifyPayout(capturedClosed.color, capturedClosed.amount, expectedStake, capturedClosed.text)
            if (isBalanceRefund) outcome = "DRAW"
            val payoutVal = capturedClosed.amount ?: 0.0
            val netPL = when (outcome) {
                "WIN" -> if (payoutVal > expectedStake) (payoutVal - expectedStake) else (expectedStake * 0.80)
                "DRAW" -> 0.0
                else -> -expectedStake
            }
            val outDisp = if (outcome == "DRAW") "REFUND (DRAW)" else outcome
            addLog(
                "📋 ক্লোজড ট্রেড [${capturedClosed.color}]: ${capturedClosed.text} => $outDisp",
                if (outcome == "WIN") "win" else if (outcome == "LOSS") "loss" else "warn"
            )
            return BatchResult(outcome = outcome, netPL = netPL, lastSnap = finalSnap, preStagedNext = preStagedNext)
        }

        // Priority 4: Real Account Balance Delta
        if (useBalanceMode && balanceBefore != null && finalSnap.balance != null) {
            val balAfter = finalSnap.balance
            val netPL = balAfter - balanceBefore
            val outcome = when {
                netPL > 0.01 -> "WIN"
                abs(netPL) <= 0.01 && actualDeducted > 0.005 -> "DRAW"
                else -> "LOSS"
            }
            val outDisp = if (outcome == "DRAW") "REFUND (DRAW)" else outcome
            addLog(
                "💰 ব্যালেন্স চেক: $${String.format(Locale.US, "%.2f", balanceBefore)} → $${String.format(Locale.US, "%.2f", balAfter)} => $outDisp",
                if (outcome == "WIN") "win" else if (outcome == "LOSS") "loss" else "warn"
            )
            return BatchResult(outcome = outcome, netPL = if (outcome == "LOSS" && netPL >= 0.0) -expectedStake else netPL, lastSnap = finalSnap, preStagedNext = preStagedNext)
        }

        // Priority 5: Real Live Chart Price Fallback
        val exitPrice = finalSnap.livePrice
        if (entryPrice != null && exitPrice != null) {
            if (abs(exitPrice - entryPrice) < 1e-8) {
                addLog("📊 প্রাইস চেক ($direction): $entryPrice → $exitPrice => REFUND (DRAW)", "warn")
                return BatchResult(outcome = "DRAW", netPL = 0.0, lastSnap = finalSnap, preStagedNext = preStagedNext)
            }
            val outcome = if (direction == "BUY") {
                if (exitPrice > entryPrice) "WIN" else "LOSS"
            } else {
                if (exitPrice < entryPrice) "WIN" else "LOSS"
            }
            val estPL = if (outcome == "WIN") (expectedStake * 0.80) else -expectedStake
            addLog("📊 প্রাইস চেক ($direction): $entryPrice → $exitPrice => $outcome", if (outcome == "WIN") "win" else "loss")
            return BatchResult(outcome = outcome, netPL = estPL, lastSnap = finalSnap, preStagedNext = preStagedNext)
        }

        addLog("⚠️ RESULT (P/L) বক্স বা ব্যালেন্স পড়া যায়নি!", "warn")
        return BatchResult(error = "Result not detected", preStagedNext = preStagedNext)
    }

    private fun classifyPayout(color: String, amount: Double?, stake: Double, text: String = ""): String {
        if (text.isNotBlank() && Regex("\\b(refund|draw|tie|returned)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            return "DRAW"
        }
        // Refund pays back exact stake amount — check BEFORE color so green/red/gray refund is always DRAW!
        if (amount != null && stake > 0.0 && abs(amount - stake) <= 0.02) return "DRAW"
        if (color == "RED") return "LOSS"
        if (color == "GREEN") return "WIN"
        if (amount == null || amount <= 0.001) return "LOSS"
        if (amount > 1.02 * stake) return "WIN"
        return if (amount < stake) "LOSS" else "WIN"
    }
}
