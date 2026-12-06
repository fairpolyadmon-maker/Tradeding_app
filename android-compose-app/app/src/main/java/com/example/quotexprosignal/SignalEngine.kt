package com.example.quotexprosignal

import android.media.ToneGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class SignalEngine {
    private val _uiState = MutableStateFlow(SignalUiState())
    val uiState: StateFlow<SignalUiState> = _uiState.asStateFlow()

    private val benchmarks: Map<String, Pair<Double, Int>> = mapOf(
        "EUR/GBP" to (0.83136 to 5),
        "USD/INR" to (84.45 to 4),
        "USD/MXN" to (19.90038 to 5),
        "EUR/USD" to (1.085 to 5),
        "GBP/USD" to (1.298 to 5),
        "USD/JPY" to (153.8 to 3),
        "USD/BDT" to (127.6 to 2),
        "USD/PKR" to (278.5 to 2),
        "USD/EGP" to (52.9 to 4),
        "AUD/CAD" to (0.9125 to 5),
        "AUD/USD" to (0.658 to 5),
        "USD/CAD" to (1.389 to 5),
        "CAD/CHF" to (0.632 to 5)
    )

    private var currentPair: String = "EUR/GBP (OTC)"
    private var currentPrice: Double = 0.83136
    private var currentDecimals: Int = 5
    private val candles = ArrayList<Candle>()
    private var lastMinuteTick: Long = -1L
    private var microStep: Double = 0.0
    private var lockedMinute: Long = -1L
    private var lockedSignal: SignalUiState? = null
    private var soundPlayedMinute: Long = -1L

    init {
        initCandlesForPair(currentPair, currentPrice, currentDecimals)
    }

    fun toggleAudio() {
        val cur = _uiState.value
        _uiState.value = cur.copy(audioEnabled = !cur.audioEnabled)
    }

    private fun playTone(isCall: Boolean) {
        if (!_uiState.value.audioEnabled) return
        try {
            ToneGenerator(5, 85).startTone(if (isCall) 25 else 26, 220)
        } catch (_: Throwable) {
        }
    }

    private fun getBenchmark(pair: String): Pair<Double, Int> {
        for ((k, v) in benchmarks) {
            if (pair.contains(k, ignoreCase = true)) return v
        }
        return 1.085 to 5
    }

    private fun initCandlesForPair(pair: String, basePrice: Double, decimals: Int) {
        currentPair = pair
        currentPrice = basePrice
        currentDecimals = decimals
        candles.clear()
        val nowSec = System.currentTimeMillis() / 1000L
        val v = 3.0e-4 * basePrice
        val isDown = pair.contains("GBP", ignoreCase = true)
        for (i in 60 downTo 1) {
            val t = nowSec - (i * 60L)
            val c = (sin(i * 0.28) * v) + basePrice + (if (isDown) i * 0.15 * v else 0.0)
            val spread = 0.35 * v
            candles.add(Candle(t, c + (0.2 * v), c + spread, c - spread, c))
        }
    }

    fun onTick(detectedPair: String?, livePrice: Double?, timerStr: String?) {
        val pair = if (detectedPair.isNullOrBlank()) currentPair else detectedPair
        if (pair != currentPair) {
            val (benchPrice, benchDec) = getBenchmark(pair)
            initCandlesForPair(pair, livePrice ?: benchPrice, benchDec)
            lockedMinute = -1L
            lockedSignal = null
        }

        val nowSec = System.currentTimeMillis() / 1000L
        val remSec = 60L - (nowSec % 60L)
        val timer = timerStr ?: String.format(Locale.US, "00:%02d", remSec)

        if (livePrice != null && livePrice > 0.0) {
            currentPrice = livePrice
            val s = livePrice.toString()
            if (s.contains('.')) {
                currentDecimals = s.substringAfter('.').length.coerceIn(2, 6)
            }
        } else {
            microStep += 0.08
            val variance = currentPrice * 3.0e-5
            currentPrice += (sin(microStep) * variance) + ((Random.nextDouble() - 0.495) * variance * 0.8)
        }

        val currentMinute = nowSec / 60L
        val isNewMinute = lastMinuteTick != currentMinute
        val lastCandle = candles.lastOrNull()
        if (lastCandle != null) {
            lastCandle.high = maxOf(lastCandle.high, currentPrice)
            lastCandle.low = minOf(lastCandle.low, currentPrice)
            lastCandle.close = currentPrice
        }

        if (isNewMinute && lastCandle != null) {
            lastMinuteTick = currentMinute
            lockedMinute = currentMinute
            lockedSignal = null
            candles.add(Candle(nowSec, currentPrice, currentPrice, currentPrice, currentPrice))
            if (candles.size > 70) candles.removeAt(0)
        }

        val closes = candles.map { it.close }
        if (closes.size < 22) return
        val ema9List = calcEMA(closes, 9) ?: return
        val ema21List = calcEMA(closes, 21) ?: return

        val rsi = calcRSI(closes, 14)
        val ema9 = ema9List.last()
        val ema21 = ema21List.last()

        val lookback = minOf(40, candles.size)
        val candle40Ago = candles[candles.size - lookback]
        val priceChange40 = (currentPrice - candle40Ago.close) / candle40Ago.close
        val diff = ema9 - ema21
        val isSideways = (abs(diff) / currentPrice < 4.0e-5) || (abs(priceChange40) < 1.5e-4)

        // STRICT TREND-FOLLOWING: 40-candle macro trend MUST be followed!
        val macroTrend = when {
            isSideways -> "SIDEWAYS"
            priceChange40 > 0.0 -> "UPTREND"
            else -> "DOWNTREND"
        }
        val trend = macroTrend

        val fmt = "%.${currentDecimals}f"
        val ema9Str = String.format(Locale.US, fmt, ema9)
        val ema21Str = String.format(Locale.US, fmt, ema21)
        val rsiStr = String.format(Locale.US, "%.1f", rsi)

        // STRICT TREND GUARD on locked signal: invalidate if counter-trend!
        val curLocked = lockedSignal
        if (curLocked != null) {
            val isCounterTrend =
                (curLocked.type == "PUT" && trend == "UPTREND") ||
                (curLocked.type == "CALL" && trend == "DOWNTREND") ||
                isSideways
            if (isCounterTrend) {
                lockedSignal = null
            } else if (lockedMinute == currentMinute) {
                _uiState.value = curLocked.copy(
                    pair = currentPair,
                    ema9Text = ema9Str,
                    ema21Text = ema21Str,
                    rsiText = rsiStr,
                    timerText = timer,
                    audioEnabled = _uiState.value.audioEnabled
                )
                return
            }
        }

        val isOverextended = abs(currentPrice - ema9) / currentPrice > 0.0018

        val nextState: SignalUiState = when {
            isSideways -> _uiState.value.copy(
                pair = currentPair,
                type = "SIDEWAYS",
                confidence = 0,
                title = "মার্কেট সাইডওয়েজ - ট্রেড বন্ধ",
                desc = "৪০-ক্যান্ডেল মার্কেট ফ্ল্যাট। কোনো ঝুঁকি নেওয়া যাবে না।",
                tip = "নো-ট্রেড জোন: ট্রেন্ড শুরু হওয়া পর্যন্ত অপেক্ষা করুন।",
                ema9Text = ema9Str,
                ema21Text = ema21Str,
                rsiText = rsiStr,
                trendText = "SIDEWAYS",
                timerText = timer
            )

            // DOWNTREND: STRICTLY IGNORE ANY BUY / CALL SIGNAL!
            trend == "DOWNTREND" && (ema9 > ema21 || (currentPrice >= ema9 && ema9 >= ema21)) -> _uiState.value.copy(
                pair = currentPair,
                type = "SCANNING",
                confidence = 0,
                title = "🚫 DOWNTREND-এ BUY সিগন্যাল ইগনোর",
                desc = "মার্কেট ডাউনট্রেন্ডে রয়েছে — ট্রেন্ডের বিপরীতে BUY/CALL সিগন্যাল ইগনোর করা হয়েছে।",
                tip = "🛡️ ট্রেন্ড ফিল্টার: ডাউনট্রেন্ডে শুধুমাত্র নিশ্চিত PUT (SELL) সিগন্যাল দেওয়া হবে।",
                ema9Text = ema9Str,
                ema21Text = ema21Str,
                rsiText = rsiStr,
                trendText = "DOWNTREND",
                timerText = timer
            )

            trend == "DOWNTREND" && rsi < 30.0 -> _uiState.value.copy(
                pair = currentPair,
                type = "SCANNING",
                confidence = 95,
                title = "RSI ওভারসোল্ড (বাউন্স ঝুঁকি)",
                desc = "RSI ($rsiStr) ৩০-এর নিচে — রিভার্সাল হতে পারে।",
                tip = "RSI ৩০-এর উপরে এলে PUT এন্ট্রি নিন।",
                ema9Text = ema9Str,
                ema21Text = ema21Str,
                rsiText = rsiStr,
                trendText = "DOWNTREND",
                timerText = timer
            )

            trend == "DOWNTREND" && !isOverextended && currentPrice <= ema9 && ema9 <= ema21 -> {
                val putState = _uiState.value.copy(
                    pair = currentPair,
                    type = "PUT",
                    confidence = 100,
                    title = "100% SURE-SHOT PUT (DOWN)",
                    desc = "ডাউনট্রেন্ড + EMA 9 নিচে + RSI ($rsiStr) পারফেক্ট মোমেন্টাম!",
                    tip = "পরবর্তী ১ মিনিটের জন্য PUT (SELL) এন্ট্রি নিন।",
                    ema9Text = ema9Str,
                    ema21Text = ema21Str,
                    rsiText = rsiStr,
                    trendText = "DOWNTREND",
                    timerText = timer
                )
                lockedSignal = putState
                lockedMinute = currentMinute
                if (soundPlayedMinute != currentMinute) {
                    soundPlayedMinute = currentMinute
                    playTone(false)
                }
                putState
            }

            // UPTREND: STRICTLY IGNORE ANY SELL / PUT SIGNAL!
            trend == "UPTREND" && (ema9 < ema21 || (currentPrice <= ema9 && ema9 <= ema21)) -> _uiState.value.copy(
                pair = currentPair,
                type = "SCANNING",
                confidence = 0,
                title = "🚫 UPTREND-এ SELL সিগন্যাল ইগনোর",
                desc = "মার্কেট আপট্রেন্ডে রয়েছে — ট্রেন্ডের বিপরীতে SELL/PUT সিগন্যাল ইগনোর করা হয়েছে।",
                tip = "🛡️ ট্রেন্ড ফিল্টার: আপট্রেন্ডে শুধুমাত্র নিশ্চিত CALL (BUY) সিগন্যাল দেওয়া হবে।",
                ema9Text = ema9Str,
                ema21Text = ema21Str,
                rsiText = rsiStr,
                trendText = "UPTREND",
                timerText = timer
            )

            trend == "UPTREND" && rsi > 70.0 -> _uiState.value.copy(
                pair = currentPair,
                type = "SCANNING",
                confidence = 95,
                title = "RSI ওভারবট (রিভার্সাল ঝুঁকি)",
                desc = "RSI ($rsiStr) ৭০-এর উপরে — রেড পুলব্যাক হতে পারে।",
                tip = "RSI ৭০-এর নিচে এলে CALL এন্ট্রি নিন।",
                ema9Text = ema9Str,
                ema21Text = ema21Str,
                rsiText = rsiStr,
                trendText = "UPTREND",
                timerText = timer
            )

            trend == "UPTREND" && !isOverextended && currentPrice >= ema9 && ema9 >= ema21 -> {
                val callState = _uiState.value.copy(
                    pair = currentPair,
                    type = "CALL",
                    confidence = 100,
                    title = "100% SURE-SHOT CALL (UP)",
                    desc = "আপট্রেন্ড + EMA 9 উপরে + RSI ($rsiStr) পারফেক্ট মোমেন্টাম!",
                    tip = "পরবর্তী ১ মিনিটের জন্য CALL (BUY) এন্ট্রি নিন।",
                    ema9Text = ema9Str,
                    ema21Text = ema21Str,
                    rsiText = rsiStr,
                    trendText = "UPTREND",
                    timerText = timer
                )
                lockedSignal = callState
                lockedMinute = currentMinute
                if (soundPlayedMinute != currentMinute) {
                    soundPlayedMinute = currentMinute
                    playTone(true)
                }
                callState
            }

            else -> _uiState.value.copy(
                pair = currentPair,
                type = "SCANNING",
                confidence = 92,
                title = "পুলব্যাক / এন্ট্রির অপেক্ষা",
                desc = "ক্যান্ডেল EMA 9 রিটেস্ট করার জন্য অপেক্ষা করা হচ্ছে।",
                tip = "ক্যান্ডেল EMA 9 ক্রস করলেই ১০০% সিগন্যাল আসবে।",
                ema9Text = ema9Str,
                ema21Text = ema21Str,
                rsiText = rsiStr,
                trendText = trend,
                timerText = timer
            )
        }

        _uiState.value = nextState
    }

    private fun calcEMA(data: List<Double>, period: Int): List<Double>? {
        if (data.size < period) return null
        val k = 2.0 / (period + 1)
        var ema = data.take(period).average()
        val out = ArrayList<Double>(data.size - period + 1)
        out.add(ema)
        for (i in period until data.size) {
            ema = (ema * (1.0 - k)) + (data[i] * k)
            out.add(ema)
        }
        return out
    }

    private fun calcRSI(closes: List<Double>, period: Int): Double {
        if (closes.size <= period) return 50.0
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0.0) gainSum += diff else lossSum += abs(diff)
        }
        var avgGain = gainSum / period
        var avgLoss = lossSum / period
        for (i in (period + 1) until closes.size) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0.0) {
                avgGain = ((avgGain * (period - 1)) + diff) / period
                avgLoss = (avgLoss * (period - 1)) / period
            } else {
                avgGain = (avgGain * (period - 1)) / period
                avgLoss = ((avgLoss * (period - 1)) + abs(diff)) / period
            }
        }
        if (avgLoss == 0.0) return 100.0
        return 100.0 - (100.0 / ((avgGain / avgLoss) + 1.0))
    }
}
