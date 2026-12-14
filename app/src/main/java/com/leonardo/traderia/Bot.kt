package com.leonardo.traderia

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

object Market {
    /** Resumen técnico de un par: precio, rango, medias y RSI. */
    fun summary(b: BinanceClient, symbol: String, interval: String = "1h"): JSONObject {
        val k = b.klines(symbol, interval, 100)
        if (k.isEmpty()) throw BinanceException("Sin datos para $symbol")
        val c = k.map { it.close }
        val last = c.last()
        val recent = k.takeLast(24)
        return JSONObject()
            .put("symbol", symbol.uppercase())
            .put("intervalo", interval)
            .put("precio", fmt(last))
            .put("cambio_ultimas_24_velas_pct", fmt((last / recent.first().open - 1) * 100))
            .put("maximo_24_velas", fmt(recent.maxOf { it.high }))
            .put("minimo_24_velas", fmt(recent.minOf { it.low }))
            .put("sma20", sma(c, 20)?.let { fmt(it) } ?: "-")
            .put("sma50", sma(c, 50)?.let { fmt(it) } ?: "-")
            .put("rsi14", rsi(c, 14)?.let { fmt(it) } ?: "-")
            .put("ultimos_12_cierres", JSONArray(c.takeLast(12).map { fmt(it) }))
    }
}

/** Bot automático con límites de seguridad (máximo por operación y por día). */
object Bot {
    data class Decision(val action: String, val usdt: Double, val reason: String)

    @Synchronized
    fun run(ctx: Context): String {
        val p = Prefs.get(ctx)
        val msg = try {
            step(ctx, p, BinanceClient(p))
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
        BotLog.add(p, "[${modeLabel(p)}] $msg")
        return msg
    }

    private fun step(ctx: Context, p: Prefs, b: BinanceClient): String {
        val today = LocalDate.now().toString()
        if (p.botDay != today) {
            p.botDay = today
            p.botTradesToday = 0
        }
        if (p.botTradesToday >= p.botMaxTradesDay) {
            return "Límite de ${p.botMaxTradesDay} operaciones de hoy alcanzado; en espera"
        }
        val sym = normalize(p.botSymbol)
        val d = when (p.botStrategy) {
            "DCA" -> dca(p)
            "IA" -> ia(p, b, sym)
            else -> smaCross(p, b, sym)
        }
        if (d.action == "HOLD") return "$sym: sin operación — ${d.reason}"

        val inf = b.info(sym)
        val price = b.price(sym)
        val amount = min(if (d.usdt > 0) d.usdt else p.botMaxUsdt, p.botMaxUsdt)
        val result = if (d.action == "BUY") {
            val free = b.free(inf.quote)
            if (free < amount) return "$sym: quería comprar ${fmt(amount)} ${inf.quote} pero solo tienes ${fmt(free)}"
            b.placeOrder(sym, "BUY", "MARKET", amount, null, null)
        } else {
            val free = b.free(inf.base)
            val qty = min(free, amount / price)
            if (qty * price < max(inf.minNotional, 1.0)) return "$sym: señal de venta pero no tienes suficiente ${inf.base}"
            b.placeOrder(sym, "SELL", "MARKET", null, qty, null)
        }
        p.botTradesToday = p.botTradesToday + 1
        if (d.action == "BUY" && p.botStrategy == "DCA") p.botLastDca = System.currentTimeMillis()
        Notifier.notify(
            ctx,
            "🤖 Bot ${modeLabel(p)}: ${if (d.action == "BUY") "COMPRA" else "VENTA"} $sym",
            "${d.reason}\n$result"
        )
        return "${d.reason} → $result"
    }

    private fun dca(p: Prefs): Decision {
        val due = p.botLastDca + p.botDcaHours * 3_600_000L
        val now = System.currentTimeMillis()
        return if (now >= due) {
            Decision("BUY", p.botMaxUsdt, "Compra programada (DCA cada ${p.botDcaHours} h)")
        } else {
            Decision("HOLD", 0.0, "próxima compra DCA en ${(due - now) / 60_000} min")
        }
    }

    private fun smaCross(p: Prefs, b: BinanceClient, sym: String): Decision {
        val f = p.botSmaFast
        val s = p.botSmaSlow
        if (f >= s) return Decision("HOLD", 0.0, "la media rápida debe ser menor que la lenta")
        // Solo velas cerradas: se descarta la vela en curso
        val k = b.klines(sym, p.botInterval, s + 5).dropLast(1)
        val c = k.map { it.close }
        val fNow = sma(c, f, c.size)
        val sNow = sma(c, s, c.size)
        val fPrev = sma(c, f, c.size - 1)
        val sPrev = sma(c, s, c.size - 1)
        if (fNow == null || sNow == null || fPrev == null || sPrev == null) {
            return Decision("HOLD", 0.0, "datos insuficientes")
        }
        val candle = k.last().openTime
        val crossUp = fPrev <= sPrev && fNow > sNow
        val crossDown = fPrev >= sPrev && fNow < sNow
        if ((crossUp || crossDown) && candle == p.botLastCandle) {
            return Decision("HOLD", 0.0, "la señal de esta vela ya se ejecutó")
        }
        return when {
            crossUp -> {
                p.botLastCandle = candle
                Decision("BUY", p.botMaxUsdt, "Cruce alcista SMA$f/SMA$s (${p.botInterval})")
            }
            crossDown -> {
                p.botLastCandle = candle
                Decision("SELL", p.botMaxUsdt, "Cruce bajista SMA$f/SMA$s (${p.botInterval})")
            }
            else -> Decision("HOLD", 0.0, "sin cruce (SMA$f ${fmt(fNow)} vs SMA$s ${fmt(sNow)})")
        }
    }

    private fun ia(p: Prefs, b: BinanceClient, sym: String): Decision {
        val inf = b.info(sym)
        val bals = b.balances()
        val data = JSONObject()
            .put("mercado", Market.summary(b, sym, p.botInterval))
            .put("saldo_libre_${inf.quote}", fmt(bals.firstOrNull { it.asset == inf.quote }?.free ?: 0.0))
            .put("saldo_libre_${inf.base}", fmt(bals.firstOrNull { it.asset == inf.base }?.free ?: 0.0))
            .put("maximo_por_operacion_${inf.quote}", fmt(p.botMaxUsdt))
            .put("historial_reciente_del_bot", JSONArray(BotLog.read(p).take(5)))
        val system = "Eres un bot de trading spot prudente que protege el capital. Analiza los datos y decide UNA acción. " +
            "Responde SOLO con JSON, sin texto extra: " +
            "{\"action\":\"BUY|SELL|HOLD\",\"amount\":<monto en ${inf.quote}, máximo ${fmt(p.botMaxUsdt)}>,\"reason\":\"explicación breve en español\"}. " +
            "Si no hay una señal clara, responde HOLD. No vendas lo que no hay en saldo."
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", data.toString()))
        val text = Claude.text(Claude.call(p, system, msgs, null, 400))
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return Decision("HOLD", 0.0, "la IA no dio una respuesta válida")
        val j = JSONObject(text.substring(start, end + 1))
        val action = j.optString("action", "HOLD").uppercase()
        val amt = j.optDouble("amount", p.botMaxUsdt).let { if (it.isNaN() || it <= 0) p.botMaxUsdt else it }
        return Decision(
            if (action == "BUY" || action == "SELL") action else "HOLD",
            amt,
            "IA: " + j.optString("reason", "sin explicación")
        )
    }
}
