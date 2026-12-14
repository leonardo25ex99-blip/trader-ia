package com.leonardo.traderia

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class BinanceException(msg: String) : Exception(msg)

/**
 * Cliente de la API oficial Spot de Binance.
 * @param realMarketData si es true, los datos públicos (precios) siempre vienen del mercado real,
 * aunque la app esté en testnet (útil para Inicio y alertas).
 */
class BinanceClient(private val prefs: Prefs, private val realMarketData: Boolean = false) {

    private val http = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()
    private val tradeBase: String
        get() = if (prefs.testnet) TESTNET else REAL
    private val marketBase: String
        get() = if (realMarketData) REAL else tradeBase

    private var offset = 0L
    private var syncedBase: String? = null
    private val infoCache = HashMap<String, SymbolInfo>()

    val hasKeys: Boolean
        get() = prefs.apiKey.isNotBlank() && prefs.apiSecret.isNotBlank()

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun query(p: Map<String, String>) = p.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }

    private fun exec(req: Request): String {
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = runCatching { JSONObject(body).optString("msg", body) }.getOrDefault(body)
                throw BinanceException("Binance (${r.code}): $msg")
            }
            return body
        }
    }

    private fun publicGet(path: String, p: Map<String, String> = emptyMap(), base: String = marketBase): String {
        val q = query(p)
        val url = base + path + (if (q.isEmpty()) "" else "?$q")
        return exec(Request.Builder().url(url).get().build())
    }

    @Synchronized
    private fun signed(method: String, path: String, p: Map<String, String> = emptyMap()): String {
        if (!hasKeys) throw BinanceException("Configura tu API Key y Secret de Binance en Ajustes")
        val base = tradeBase
        if (syncedBase != base) {
            val server = JSONObject(publicGet("/api/v3/time", base = base)).getLong("serverTime")
            offset = server - System.currentTimeMillis()
            syncedBase = base
        }
        val all = LinkedHashMap<String, String>(p)
        all["recvWindow"] = "10000"
        all["timestamp"] = (System.currentTimeMillis() + offset).toString()
        val q = query(all)
        val url = "$base$path?$q&signature=${hmac(q)}"
        val b = Request.Builder().url(url).header("X-MBX-APIKEY", prefs.apiKey.trim())
        when (method) {
            "POST" -> b.post("".toRequestBody(null))
            "DELETE" -> b.delete()
            else -> b.get()
        }
        return exec(b.build())
    }

    private fun hmac(data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(prefs.apiSecret.trim().toByteArray(), "HmacSHA256"))
        return mac.doFinal(data.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    // ---------- Datos de mercado ----------

    fun ticker(symbol: String): Ticker {
        val o = JSONObject(publicGet("/api/v3/ticker/24hr", mapOf("symbol" to symbol.uppercase())))
        return Ticker(
            o.getString("symbol"),
            o.getString("lastPrice").toDouble(),
            o.getString("priceChangePercent").toDouble()
        )
    }

    fun price(symbol: String): Double =
        JSONObject(publicGet("/api/v3/ticker/price", mapOf("symbol" to symbol.uppercase())))
            .getString("price").toDouble()

    fun klines(symbol: String, interval: String, limit: Int): List<Kline> {
        val a = JSONArray(
            publicGet(
                "/api/v3/klines",
                mapOf("symbol" to symbol.uppercase(), "interval" to interval, "limit" to limit.toString())
            )
        )
        return (0 until a.length()).map { i ->
            val k = a.getJSONArray(i)
            Kline(
                k.getLong(0), k.getString(1).toDouble(), k.getString(2).toDouble(),
                k.getString(3).toDouble(), k.getString(4).toDouble(), k.getString(5).toDouble()
            )
        }
    }

    fun info(symbol: String): SymbolInfo {
        val s = symbol.uppercase()
        val cacheKey = "$tradeBase|$s"
        infoCache[cacheKey]?.let { return it }
        val arr = JSONObject(publicGet("/api/v3/exchangeInfo", mapOf("symbol" to s), base = tradeBase))
            .getJSONArray("symbols")
        if (arr.length() == 0) throw BinanceException("El par $s no existe")
        val o = arr.getJSONObject(0)
        var step = "0.00000001"
        var tick = "0.00000001"
        var minNotional = 0.0
        val f = o.getJSONArray("filters")
        for (i in 0 until f.length()) {
            val x = f.getJSONObject(i)
            when (x.getString("filterType")) {
                "LOT_SIZE" -> step = x.getString("stepSize")
                "PRICE_FILTER" -> tick = x.getString("tickSize")
                "NOTIONAL", "MIN_NOTIONAL" -> minNotional = x.optString("minNotional", "0").toDoubleOrNull() ?: 0.0
            }
        }
        val info = SymbolInfo(s, o.getString("baseAsset"), o.getString("quoteAsset"), step, tick, minNotional)
        infoCache[cacheKey] = info
        return info
    }

    // ---------- Cuenta ----------

    fun balances(): List<Balance> {
        val a = JSONObject(signed("GET", "/api/v3/account", mapOf("omitZeroBalances" to "true")))
            .getJSONArray("balances")
        return (0 until a.length()).map {
            val b = a.getJSONObject(it)
            Balance(b.getString("asset"), b.getString("free").toDouble(), b.getString("locked").toDouble())
        }.filter { it.free + it.locked > 0 }.sortedBy { it.asset }
    }

    fun free(asset: String): Double = balances().firstOrNull { it.asset == asset }?.free ?: 0.0

    fun openOrders(symbol: String? = null): List<OrderInfo> {
        val p = if (symbol.isNullOrBlank()) emptyMap() else mapOf("symbol" to symbol.uppercase())
        val a = JSONArray(signed("GET", "/api/v3/openOrders", p))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            OrderInfo(
                o.getString("symbol"), o.getLong("orderId"), o.getString("side"), o.getString("type"),
                o.getString("price").toDouble(), o.getString("origQty").toDouble(), o.getString("executedQty").toDouble()
            )
        }
    }

    fun cancel(symbol: String, orderId: Long): String {
        val o = JSONObject(
            signed("DELETE", "/api/v3/order", mapOf("symbol" to symbol.uppercase(), "orderId" to orderId.toString()))
        )
        return "Orden #${o.optLong("orderId")} de ${o.optString("symbol")} cancelada"
    }

    /**
     * MARKET BUY con [usdt] usa quoteOrderQty (gastas exactamente ese monto).
     * MARKET SELL usa [quantity] o convierte [usdt] a cantidad con el precio actual.
     * LIMIT necesita [price] y [quantity] o [usdt].
     */
    fun placeOrder(symbol: String, side: String, type: String, usdt: Double?, quantity: Double?, price: Double?): String {
        val s = symbol.uppercase()
        val sd = side.uppercase()
        val tp = type.uppercase()
        if (sd != "BUY" && sd != "SELL") throw BinanceException("Lado inválido: $side")
        val inf = info(s)
        val p = linkedMapOf("symbol" to s, "side" to sd, "type" to tp, "newOrderRespType" to "FULL")
        when (tp) {
            "MARKET" -> {
                if (sd == "BUY" && usdt != null && usdt > 0) {
                    p["quoteOrderQty"] = roundDown(usdt, "0.00000001")
                } else {
                    val q = quantity ?: usdt?.let { it / price(s) }
                        ?: throw BinanceException("Falta la cantidad o el monto")
                    p["quantity"] = roundDown(q, inf.stepSize)
                }
            }
            "LIMIT" -> {
                val pr = price ?: throw BinanceException("Una orden LIMIT necesita precio")
                val q = quantity ?: usdt?.let { it / pr } ?: throw BinanceException("Falta la cantidad o el monto")
                p["timeInForce"] = "GTC"
                p["quantity"] = roundDown(q, inf.stepSize)
                p["price"] = roundDown(pr, inf.tickSize)
            }
            else -> throw BinanceException("Tipo de orden no soportado: $tp (usa MARKET o LIMIT)")
        }
        p["quantity"]?.let {
            if ((it.toDoubleOrNull() ?: 0.0) <= 0.0) throw BinanceException("La cantidad es demasiado pequeña para $s")
        }
        val o = JSONObject(signed("POST", "/api/v3/order", p))
        val exec = o.optString("executedQty", "0").toDoubleOrNull() ?: 0.0
        val quote = o.optString("cummulativeQuoteQty", "0").toDoubleOrNull() ?: 0.0
        return buildString {
            append("Orden #${o.optLong("orderId")} ${if (sd == "BUY") "COMPRA" else "VENTA"} $s: ${o.optString("status")}")
            if (exec > 0) {
                append(" — ${fmt(exec)} ${inf.base} por ${fmt(quote)} ${inf.quote} (precio prom. ${fmt(quote / exec)})")
            } else {
                append(" — cantidad ${p["quantity"] ?: "-"} a ${p["price"] ?: "mercado"}")
            }
        }
    }

    companion object {
        const val REAL = "https://api.binance.com"
        const val TESTNET = "https://testnet.binance.vision"
    }
}
