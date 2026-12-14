package com.leonardo.traderia

import java.math.BigDecimal
import java.math.RoundingMode

data class Ticker(val symbol: String, val price: Double, val changePct: Double)
data class Balance(val asset: String, val free: Double, val locked: Double)
data class OrderInfo(
    val symbol: String, val orderId: Long, val side: String, val type: String,
    val price: Double, val origQty: Double, val executedQty: Double
)
data class Kline(val openTime: Long, val open: Double, val high: Double, val low: Double, val close: Double, val volume: Double)
data class SymbolInfo(val symbol: String, val base: String, val quote: String, val stepSize: String, val tickSize: String, val minNotional: Double)
data class Alert(val id: Long, val symbol: String, val above: Boolean, val price: Double)
data class ChatMsg(val fromUser: Boolean, val text: String)

/** Formatea números sin notación científica y con decimales razonables. */
fun fmt(v: Double): String {
    if (v.isNaN() || v.isInfinite()) return "-"
    val a = kotlin.math.abs(v)
    val scale = when {
        a >= 1000 -> 2
        a >= 1 -> 4
        else -> 8
    }
    return BigDecimal(v).setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
}

/** Redondea hacia abajo al múltiplo de [step] (stepSize / tickSize de Binance). */
fun roundDown(v: Double, step: String): String {
    val st = BigDecimal(step).stripTrailingZeros()
    val value = BigDecimal(v.toString())
    if (st.signum() == 0) return value.stripTrailingZeros().toPlainString()
    return value.divide(st, 0, RoundingMode.DOWN).multiply(st).stripTrailingZeros().toPlainString()
}

/** "btc" -> "BTCUSDT", "eth/usdt" -> "ETHUSDT". */
fun normalize(s: String): String {
    val u = s.uppercase().trim().replace("/", "").replace("-", "").replace(" ", "")
    if (u.isEmpty()) return ""
    val quotes = listOf("USDT", "USDC", "FDUSD", "BTC", "ETH", "BNB", "MXN", "EUR", "TRY", "BRL")
    return if (u.length <= 5 && quotes.none { u.endsWith(it) && u != it }) u + "USDT" else u
}

fun modeLabel(p: Prefs) = if (p.testnet) "TESTNET" else "REAL"

fun sma(v: List<Double>, n: Int, end: Int = v.size): Double? =
    if (n <= 0 || end < n || end > v.size) null else v.subList(end - n, end).average()

fun rsi(v: List<Double>, n: Int = 14): Double? {
    if (v.size <= n) return null
    var gain = 0.0
    var loss = 0.0
    for (i in v.size - n until v.size) {
        val d = v[i] - v[i - 1]
        if (d > 0) gain += d else loss -= d
    }
    if (loss == 0.0) return 100.0
    val rs = gain / loss
    return 100 - 100 / (1 + rs)
}
