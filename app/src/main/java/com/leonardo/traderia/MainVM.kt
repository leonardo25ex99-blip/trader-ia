package com.leonardo.traderia

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class MainVM(app: Application) : AndroidViewModel(app) {
    private val ctx: Application = app
    val prefs = Prefs.get(app)
    val binance = BinanceClient(prefs)
    private val market = BinanceClient(prefs, realMarketData = true)
    private val alertStore = AlertStore(prefs)
    private val agent = AiAgent(app, prefs, binance, alertStore)

    var testnet by mutableStateOf(prefs.testnet)
    var tickers by mutableStateOf(listOf<Ticker>())
    var balances by mutableStateOf(listOf<Balance>())
    var orders by mutableStateOf(listOf<OrderInfo>())
    var homeError by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)

    val chat = mutableStateListOf<ChatMsg>()
    var pending by mutableStateOf<PendingAction?>(null)
    var thinking by mutableStateOf(false)

    var alerts by mutableStateOf(alertStore.all())

    var botEnabled by mutableStateOf(prefs.botEnabled)
    var botLog by mutableStateOf(BotLog.read(prefs))
    var botTradesToday by mutableIntStateOf(prefs.botTradesToday)
    var botRunning by mutableStateOf(false)

    var toast by mutableStateOf<String?>(null)

    val modeLabel: String
        get() = if (testnet) "TESTNET" else "REAL"

    init {
        Scheduler.update(app)
    }

    private fun watchSymbols() = prefs.watchlist.split(",").map { normalize(it) }.filter { it.isNotBlank() }.distinct()

    // ---------- Inicio ----------

    fun refreshHome() {
        if (loading) return
        loading = true
        homeError = null
        viewModelScope.launch {
            val errors = mutableListOf<String>()
            tickers = withContext(Dispatchers.IO) {
                watchSymbols().mapNotNull { s ->
                    runCatching { market.ticker(s) }.onFailure { errors += "$s: ${it.message}" }.getOrNull()
                }
            }
            if (binance.hasKeys) {
                val r = withContext(Dispatchers.IO) { runCatching { binance.balances() to binance.openOrders() } }
                r.onSuccess {
                    balances = it.first
                    orders = it.second
                }.onFailure { errors += it.message ?: "Error al leer la cuenta" }
            }
            homeError = errors.takeIf { it.isNotEmpty() }?.joinToString("\n")
            loading = false
        }
    }

    private fun op(refresh: Boolean = true, block: () -> String) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { block() } }
            toast = r.getOrElse { "⚠️ ${it.message}" }
            if (refresh) refreshHome()
        }
    }

    fun quickTrade(symbol: String, side: String, amount: String) {
        val a = amount.replace(",", ".").toDoubleOrNull()
        val s = normalize(symbol)
        if (a == null || a <= 0 || s.isBlank()) {
            toast = "Revisa el par y el monto"
            return
        }
        op { binance.placeOrder(s, side, "MARKET", a, null, null) }
    }

    fun cancelOrder(o: OrderInfo) = op { binance.cancel(o.symbol, o.orderId) }

    // ---------- Chat IA ----------

    fun sendChat(text: String) {
        chat.add(ChatMsg(true, text))
        runAgent { agent.send(text) }
    }

    fun resolvePending(ok: Boolean) {
        pending = null
        runAgent { agent.resolve(ok) }
    }

    fun newChat() {
        if (thinking) return
        agent.reset()
        chat.clear()
        pending = null
    }

    private fun runAgent(block: () -> AgentStep) {
        thinking = true
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { block() } }
            thinking = false
            r.onSuccess { s ->
                s.texts.forEach { chat.add(ChatMsg(false, it)) }
                pending = s.pending
            }.onFailure { chat.add(ChatMsg(false, "⚠️ ${it.message}")) }
            alerts = alertStore.all()
        }
    }

    // ---------- Alertas ----------

    fun addAlert(symbol: String, above: Boolean, price: String) {
        val p = price.replace(",", ".").toDoubleOrNull()
        val s = normalize(symbol)
        if (p == null || p <= 0 || s.isBlank()) {
            toast = "Revisa el par y el precio"
            return
        }
        alertStore.add(s, above, p)
        alerts = alertStore.all()
        Scheduler.update(ctx)
        toast = "Alerta guardada: $s ${if (above) "≥" else "≤"} ${fmt(p)}"
    }

    fun removeAlert(id: Long) {
        alertStore.remove(id)
        alerts = alertStore.all()
        Scheduler.update(ctx)
    }

    fun checkNow() {
        Scheduler.runNow(ctx)
        toast = "Revisando alertas y bot…"
    }

    // ---------- Bot ----------

    fun changeBotEnabled(on: Boolean) {
        prefs.botEnabled = on
        botEnabled = on
        Scheduler.update(ctx)
        BotLog.add(prefs, if (on) "Bot ACTIVADO (${modeLabel})" else "Bot apagado")
        refreshBot()
        toast = if (on) "Bot activado: revisará cada ~15 min" else "Bot apagado"
    }

    fun saveBot(
        strategy: String, symbol: String, maxUsdt: String, maxTrades: String,
        dcaHours: String, fast: String, slow: String, interval: String
    ) {
        val mu = maxUsdt.replace(",", ".").toDoubleOrNull()
        val mt = maxTrades.toIntOrNull()
        val dh = dcaHours.toIntOrNull()
        val f = fast.toIntOrNull()
        val s = slow.toIntOrNull()
        val sym = normalize(symbol)
        val iv = interval.trim()
        when {
            sym.isBlank() -> toast = "Escribe el par (ej. BTCUSDT)"
            mu == null || mu <= 0 -> toast = "Máximo por operación inválido"
            mt == null || mt <= 0 -> toast = "Máximo de operaciones por día inválido"
            dh == null || dh <= 0 -> toast = "Horas de DCA inválidas"
            f == null || s == null || f < 2 || s <= f || s > 200 -> toast = "La media lenta debe ser mayor que la rápida (2 a 200)"
            iv !in INTERVALS -> toast = "Temporalidad inválida. Usa: ${INTERVALS.joinToString(", ")}"
            else -> {
                prefs.botStrategy = strategy
                prefs.botSymbol = sym
                prefs.botMaxUsdt = mu
                prefs.botMaxTradesDay = mt
                prefs.botDcaHours = dh
                prefs.botSmaFast = f
                prefs.botSmaSlow = s
                prefs.botInterval = iv
                toast = "Configuración del bot guardada"
            }
        }
    }

    fun runBotNow() {
        if (botRunning) return
        botRunning = true
        viewModelScope.launch {
            val m = withContext(Dispatchers.IO) { Bot.run(ctx) }
            botRunning = false
            refreshBot()
            toast = m
        }
    }

    fun refreshBot() {
        botLog = BotLog.read(prefs)
        botTradesToday = prefs.botTradesToday
        botEnabled = prefs.botEnabled
    }

    // ---------- Ajustes ----------

    fun changeTestnet(on: Boolean) {
        prefs.testnet = on
        testnet = on
        agent.reset()
        chat.clear()
        pending = null
        balances = emptyList()
        orders = emptyList()
        if (!on && prefs.botEnabled) {
            changeBotEnabled(false)
            toast = "Modo REAL activado. Apagué el bot por seguridad; enciéndelo de nuevo si quieres."
        } else {
            toast = if (on) "Modo TESTNET (dinero de prueba)" else "Modo REAL activado"
        }
        refreshHome()
    }

    fun saveSettings(key: String, secret: String, aiKey: String, model: String, watch: String) {
        prefs.apiKey = key.trim()
        prefs.apiSecret = secret.trim()
        prefs.aiKey = aiKey.trim()
        prefs.aiModel = model.trim().ifBlank { Claude.DEFAULT_MODEL }
        prefs.watchlist = watch.split(",").map { normalize(it) }.filter { it.isNotBlank() }.joinToString(",")
        agent.reset()
        toast = "Ajustes guardados"
        refreshHome()
    }

    fun testConnection() = op(refresh = false) {
        val bin = runCatching { "✅ Binance ($modeLabel): ${binance.balances().size} activos con saldo" }
            .getOrElse { "❌ Binance: ${it.message}" }
        val ai = runCatching {
            Claude.call(
                prefs, "Responde solo: OK",
                JSONArray().put(JSONObject().put("role", "user").put("content", "ping")), null, 5
            )
            "✅ IA: conectada"
        }.getOrElse { "❌ IA: ${it.message}" }
        "$bin\n$ai"
    }

    companion object {
        val INTERVALS = listOf("15m", "30m", "1h", "2h", "4h", "1d")
    }
}
