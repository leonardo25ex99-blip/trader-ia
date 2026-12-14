package com.leonardo.traderia

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PendingAction(val id: String, val name: String, val input: JSONObject, val description: String)
data class AgentStep(val texts: List<String>, val pending: PendingAction?)

/**
 * Asistente de chat con herramientas. Las consultas se ejecutan solas;
 * compras, ventas y cancelaciones se detienen y esperan tu confirmación.
 */
class AiAgent(
    private val ctx: Context,
    private val prefs: Prefs,
    private val b: BinanceClient,
    private val alerts: AlertStore
) {
    private var history = JSONArray()
    private val queue = ArrayDeque<JSONObject>()
    private var results = JSONArray()
    private var pending: PendingAction? = null

    @Synchronized
    fun reset() {
        history = JSONArray()
        queue.clear()
        results = JSONArray()
        pending = null
    }

    @Synchronized
    fun send(text: String): AgentStep {
        val texts = mutableListOf<String>()
        return safe(texts) {
            if (pending != null) reset()
            history.put(JSONObject().put("role", "user").put("content", text))
            loop(texts)
        }
    }

    @Synchronized
    fun resolve(approved: Boolean): AgentStep {
        val texts = mutableListOf<String>()
        return safe(texts) {
            val p = pending ?: return@safe AgentStep(emptyList(), null)
            pending = null
            val out = if (approved) {
                try {
                    executeAction(p.name, p.input).also { texts.add("✅ $it") }
                } catch (e: Exception) {
                    texts.add("❌ ${e.message}")
                    "ERROR: ${e.message}"
                }
            } else {
                "El usuario RECHAZÓ esta acción; no se ejecutó."
            }
            results.put(toolResult(p.id, out))
            drain(texts) ?: run {
                history.put(JSONObject().put("role", "user").put("content", results))
                loop(texts)
            }
        }
    }

    private fun safe(texts: MutableList<String>, block: () -> AgentStep): AgentStep = try {
        block()
    } catch (e: Exception) {
        reset()
        AgentStep(texts + "⚠️ ${e.message}\n(Se reinició la conversación)", null)
    }

    private fun loop(texts: MutableList<String>): AgentStep {
        repeat(10) {
            val resp = Claude.call(prefs, system(), history, TOOLS)
            val content = resp.getJSONArray("content")
            history.put(JSONObject().put("role", "assistant").put("content", content))
            queue.clear()
            results = JSONArray()
            for (i in 0 until content.length()) {
                val blk = content.getJSONObject(i)
                when (blk.optString("type")) {
                    "text" -> blk.optString("text").trim().takeIf { it.isNotEmpty() }?.let { texts.add(it) }
                    "tool_use" -> queue.addLast(blk)
                }
            }
            if (queue.isEmpty()) return AgentStep(texts, null)
            drain(texts)?.let { return it }
            history.put(JSONObject().put("role", "user").put("content", results))
        }
        texts.add("(Me detuve: demasiados pasos seguidos)")
        return AgentStep(texts, null)
    }

    /** Ejecuta herramientas de consulta; si encuentra una operación, se pausa para confirmar. */
    private fun drain(texts: MutableList<String>): AgentStep? {
        while (queue.isNotEmpty()) {
            val tu = queue.removeFirst()
            val name = tu.getString("name")
            val id = tu.getString("id")
            val input = tu.optJSONObject("input") ?: JSONObject()
            if (name == "place_order" || name == "cancel_order") {
                val pa = PendingAction(id, name, input, describe(name, input))
                pending = pa
                return AgentStep(texts, pa)
            }
            val out = try {
                executeRead(name, input)
            } catch (e: Exception) {
                "ERROR: ${e.message}"
            }
            results.put(toolResult(id, out))
        }
        return null
    }

    private fun toolResult(id: String, content: String) =
        JSONObject().put("type", "tool_result").put("tool_use_id", id).put("content", content)

    private fun JSONObject.num(k: String): Double? =
        if (has(k) && !isNull(k)) optDouble(k).takeIf { !it.isNaN() && it > 0 } else null

    private fun executeRead(name: String, i: JSONObject): String = when (name) {
        "get_prices" -> {
            val arr = i.optJSONArray("symbols") ?: JSONArray()
            JSONArray((0 until arr.length()).map { idx ->
                val t = b.ticker(normalize(arr.getString(idx)))
                JSONObject().put("symbol", t.symbol).put("precio", fmt(t.price)).put("cambio_24h_pct", fmt(t.changePct))
            }).toString()
        }
        "get_balances" -> JSONArray(b.balances().map {
            JSONObject().put("asset", it.asset).put("libre", fmt(it.free)).put("bloqueado", fmt(it.locked))
        }).toString()
        "get_open_orders" -> {
            val sym = i.optString("symbol").takeIf { it.isNotBlank() }?.let { normalize(it) }
            JSONArray(b.openOrders(sym).map { o ->
                JSONObject().put("symbol", o.symbol).put("order_id", o.orderId).put("side", o.side)
                    .put("tipo", o.type).put("precio", fmt(o.price)).put("cantidad", fmt(o.origQty))
                    .put("ejecutado", fmt(o.executedQty))
            }).toString()
        }
        "get_market_summary" -> Market.summary(
            b, normalize(i.getString("symbol")), i.optString("interval").ifBlank { "1h" }
        ).toString()
        "create_alert" -> {
            val a = alerts.add(normalize(i.getString("symbol")), i.optString("condition") != "below", i.getDouble("price"))
            Scheduler.update(ctx)
            "Alerta creada: ${a.symbol} ${if (a.above) "≥" else "≤"} ${fmt(a.price)} (se revisa cada ~15 min con precio real)"
        }
        "list_alerts" -> JSONArray(alerts.all().map {
            JSONObject().put("symbol", it.symbol).put("condicion", if (it.above) "arriba de" else "debajo de").put("precio", fmt(it.price))
        }).toString()
        "get_bot_status" -> JSONObject()
            .put("activo", prefs.botEnabled)
            .put("estrategia", prefs.botStrategy)
            .put("par", prefs.botSymbol)
            .put("maximo_por_operacion", fmt(prefs.botMaxUsdt))
            .put("maximo_operaciones_dia", prefs.botMaxTradesDay)
            .put("operaciones_hoy", prefs.botTradesToday)
            .put("historial", JSONArray(BotLog.read(prefs).take(10)))
            .toString()
        else -> "Herramienta desconocida: $name"
    }

    private fun executeAction(name: String, i: JSONObject): String = when (name) {
        "place_order" -> b.placeOrder(
            normalize(i.getString("symbol")), i.getString("side"), i.optString("type").ifBlank { "MARKET" },
            i.num("usdt_amount"), i.num("quantity"), i.num("price")
        )
        "cancel_order" -> b.cancel(normalize(i.getString("symbol")), i.getLong("order_id"))
        else -> "Acción desconocida"
    }

    private fun describe(name: String, i: JSONObject): String {
        val mode = if (prefs.testnet) "🧪 TESTNET (dinero de prueba)" else "💰 DINERO REAL"
        val sym = normalize(i.optString("symbol"))
        if (name == "cancel_order") return "$mode\n\nCancelar la orden #${i.optLong("order_id")} de $sym"
        val side = if (i.optString("side").uppercase() == "BUY") "COMPRAR" else "VENDER"
        val limit = i.optString("type").uppercase() == "LIMIT"
        val parts = mutableListOf<String>()
        i.num("usdt_amount")?.let { parts += "Monto: ${fmt(it)} USDT" }
        i.num("quantity")?.let { parts += "Cantidad: ${fmt(it)}" }
        i.num("price")?.let { parts += "Precio límite: ${fmt(it)}" }
        return "$mode\n\n$side $sym ${if (limit) "con orden límite" else "a precio de mercado"}\n${parts.joinToString("\n")}"
    }

    private fun system(): String {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val mode = if (prefs.testnet) "TESTNET (dinero de prueba)" else "REAL (dinero real)"
        return """
Eres el asistente de trading de la app "Trader IA", conectada por API a la cuenta Spot de Binance del usuario.
Modo actual: $mode. Fecha y hora local: $now.
Reglas:
- Responde en español de México, breve y claro (se lee en un celular).
- Escribe en texto plano: NO uses Markdown (nada de **, #, ni tablas). Para listas usa "• ".
- Usa las herramientas para obtener precios, saldos, órdenes y análisis; nunca inventes cifras.
- Los pares se escriben como BTCUSDT. Si el usuario dice "BTC" o "bitcoin", usa BTCUSDT.
- Para comprar, vender o cancelar usa place_order o cancel_order. La app le pedirá confirmación al usuario; si la rechaza, no insistas.
- En compras a mercado usa usdt_amount. En ventas usa quantity (o usdt_amount si el usuario habla en dólares).
- Si falta un dato importante (monto, par), pregunta antes de proponer la orden.
- Puedes analizar con datos (medias, RSI, rango), pero aclara que no es asesoría financiera y que no hay garantías.
- La configuración del bot se cambia en la pestaña Bot; puedes consultar su estado con get_bot_status.
""".trim()
    }

    companion object {
        private val TOOLS = JSONArray(
            """
[
 {"name":"get_prices","description":"Precio actual y cambio de 24 h de uno o varios pares.",
  "input_schema":{"type":"object","properties":{"symbols":{"type":"array","items":{"type":"string"},"description":"Pares, ej. [\"BTCUSDT\",\"ETHUSDT\"]"}},"required":["symbols"]}},
 {"name":"get_balances","description":"Saldos de la cuenta Spot (libre y bloqueado).",
  "input_schema":{"type":"object","properties":{}}},
 {"name":"get_open_orders","description":"Órdenes abiertas, opcionalmente de un par.",
  "input_schema":{"type":"object","properties":{"symbol":{"type":"string"}}}},
 {"name":"get_market_summary","description":"Análisis técnico de un par: precio, máximo/mínimo, SMA20, SMA50, RSI14 y últimos cierres.",
  "input_schema":{"type":"object","properties":{"symbol":{"type":"string"},"interval":{"type":"string","enum":["15m","1h","4h","1d"]}},"required":["symbol"]}},
 {"name":"place_order","description":"Crea una orden de compra o venta. El usuario debe confirmarla en la app antes de enviarse.",
  "input_schema":{"type":"object","properties":{
    "symbol":{"type":"string"},
    "side":{"type":"string","enum":["BUY","SELL"]},
    "type":{"type":"string","enum":["MARKET","LIMIT"]},
    "usdt_amount":{"type":"number","description":"Monto en la moneda de cotización (ej. USDT)"},
    "quantity":{"type":"number","description":"Cantidad del activo base (ej. BTC)"},
    "price":{"type":"number","description":"Precio límite (solo LIMIT)"}},
   "required":["symbol","side","type"]}},
 {"name":"cancel_order","description":"Cancela una orden abierta. Requiere confirmación del usuario.",
  "input_schema":{"type":"object","properties":{"symbol":{"type":"string"},"order_id":{"type":"integer"}},"required":["symbol","order_id"]}},
 {"name":"create_alert","description":"Crea una alerta de precio que notifica al celular.",
  "input_schema":{"type":"object","properties":{"symbol":{"type":"string"},"condition":{"type":"string","enum":["above","below"]},"price":{"type":"number"}},"required":["symbol","condition","price"]}},
 {"name":"list_alerts","description":"Lista las alertas de precio activas.",
  "input_schema":{"type":"object","properties":{}}},
 {"name":"get_bot_status","description":"Estado, configuración e historial reciente del bot automático.",
  "input_schema":{"type":"object","properties":{}}}
]
"""
        )
    }
}
