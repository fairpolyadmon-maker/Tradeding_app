package com.example.quotexprosignal

data class ScheduleItem(
    val id: String,
    val time: String,
    val dir: String,
    val status: String = "PENDING",
    val note: String = ""
)

data class LogLine(
    val id: Long,
    val text: String,
    val level: String = "info"
)

data class AutoTraderUiState(
    val isRunning: Boolean = false,
    val isSlotBusy: Boolean = false,
    val clockStr: String = "00:00:00",
    val balanceText: String = "--",
    val currentClicks: Int = 1,
    val activeTrades: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val bannerText: String = "স্টপ আছে — শিডিউল যুক্ত করে START চাপুন",
    val bannerMode: String = "idle",
    val baseAmount: Double = 1.0,
    val durationSec: Int = 60,
    val maxClicks: Int = 8,
    val clickMode: String = "multi_click",
    val schedules: List<ScheduleItem> = emptyList(),
    val logs: List<LogLine> = emptyList()
)

data class ResultToastInfo(
    val found: Boolean = false,
    val color: String = "",
    val amount: Double? = null,
    val text: String = ""
)

data class ClosedTradeInfo(
    val found: Boolean = false,
    val closedCount: Int? = null,
    val amount: Double? = null,
    val color: String = "",
    val signature: String = "",
    val text: String = ""
)

data class WsDealResult(
    val ts: Long = 0L,
    val profit: Double = 0.0,
    val amount: Double = 0.0,
    val isWin: Boolean = false
)

data class DomSnapshot(
    val ok: Boolean = false,
    val error: String? = null,
    val balance: Double? = null,
    val livePrice: Double? = null,
    val pair: String? = null,
    val timer: String? = null,
    val quotexDurationSec: Int? = null,
    val invValue: String? = null,
    val hasInv: Boolean = false,
    val hasBuy: Boolean = false,
    val hasSell: Boolean = false,
    val buyTag: String? = null,
    val sellTag: String? = null,
    val activeTrades: Int = 0,
    val tradesDetected: Boolean = false,
    val resultToast: ResultToastInfo = ResultToastInfo(),
    val latestClosed: ClosedTradeInfo = ClosedTradeInfo(),
    val wsDeal: WsDealResult? = null
)

data class JsActionResult(
    val ok: Boolean = false,
    val error: String? = null,
    val value: String? = null,
    val method: String? = null,
    val alreadySet: Boolean = false
)

data class BatchResult(
    val aborted: Boolean = false,
    val error: String? = null,
    val outcome: String? = null,
    val netPL: Double = 0.0,
    val lastSnap: DomSnapshot? = null,
    val preStagedNext: Boolean = false
)

data class PixelResultBox(
    val found: Boolean = false,
    val color: String = "",
    val score: Int = 0
)

data class Candle(
    val time: Long,
    val open: Double,
    var high: Double,
    var low: Double,
    var close: Double
)

data class SignalUiState(
    val pair: String = "EUR/GBP (OTC)",
    val type: String = "SCANNING",
    val confidence: Int = 0,
    val title: String = "মার্কেট স্ক্যানিং...",
    val desc: String = "EMA 9/21 ও RSI 14 কনফ্লুয়েন্স যাচাই হচ্ছে...",
    val tip: String = "ক্যান্ডেল EMA 9 রিটেস্ট করলে নিশ্চিত সিগন্যাল আসবে।",
    val ema9Text: String = "--",
    val ema21Text: String = "--",
    val rsiText: String = "--",
    val trendText: String = "SCANNING",
    val timerText: String = "00:00",
    val audioEnabled: Boolean = true
)
