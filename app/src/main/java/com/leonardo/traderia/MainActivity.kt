package com.leonardo.traderia

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

private val Gold = Color(0xFFF0B90B)
private val Up = Color(0xFF0ECB81)
private val Down = Color(0xFFF6465D)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Gold, onPrimary = Color.Black,
                    secondary = Gold, onSecondary = Color.Black,
                    background = Color(0xFF0B0E11), surface = Color(0xFF0B0E11),
                    surfaceVariant = Color(0xFF1E2329), surfaceContainer = Color(0xFF181A20),
                    surfaceContainerHighest = Color(0xFF1E2329), secondaryContainer = Color(0xFF3A3215)
                )
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App() }
            }
        }
    }
}

@Composable
fun App(vm: MainVM = viewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    LaunchedEffect(vm.toast) {
        vm.toast?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_LONG).show()
            vm.toast = null
        }
    }
    val tabs = listOf(
        "Inicio" to Icons.Filled.Home,
        "Chat IA" to Icons.Filled.Face,
        "Alertas" to Icons.Filled.Notifications,
        "Bot" to Icons.Filled.Build,
        "Ajustes" to Icons.Filled.Settings
    )
    Scaffold(bottomBar = {
        NavigationBar {
            tabs.forEachIndexed { i, (label, icon) ->
                NavigationBarItem(
                    selected = tab == i, onClick = { tab = i },
                    icon = { Icon(icon, contentDescription = label) },
                    label = { Text(label) }
                )
            }
        }
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> HomeScreen(vm)
                1 -> ChatScreen(vm)
                2 -> AlertsScreen(vm)
                3 -> BotScreen(vm)
                else -> SettingsScreen(vm)
            }
        }
    }
}

// ---------------- Componentes comunes ----------------

@Composable
fun ModeBadge(testnet: Boolean) {
    Surface(color = if (testnet) Color(0xFF2E7D32) else Color(0xFFC62828), shape = RoundedCornerShape(50)) {
        Text(
            if (testnet) "TESTNET" else "REAL",
            Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun Header(title: String, testnet: Boolean, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
        ModeBadge(testnet)
        actions()
    }
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit,
    number: Boolean = false, secret: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth()
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier,
        label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None
    )
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Screen(content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

@Composable
fun Confirm(title: String, text: String, okText: String, onOk: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { Button(onClick = onOk) { Text(okText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

// ---------------- Inicio ----------------

@Composable
fun HomeScreen(vm: MainVM) {
    LaunchedEffect(Unit) { vm.refreshHome() }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var sym by rememberSaveable { mutableStateOf("BTCUSDT") }
    var amt by rememberSaveable { mutableStateOf("10") }

    Screen {
        item {
            Header("Trader IA", vm.testnet) {
                IconButton(onClick = { vm.refreshHome() }) { Icon(Icons.Filled.Refresh, "Actualizar") }
            }
        }
        if (vm.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        vm.homeError?.let { e -> item { Text(e, color = Down, style = MaterialTheme.typography.bodySmall) } }

        item {
            Section("Precios (mercado real, 24 h)") {
                if (vm.tickers.isEmpty()) Hint("Cargando…")
                vm.tickers.forEach { t ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(t.symbol, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        Text(fmt(t.price))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            (if (t.changePct >= 0) "+" else "") + "%.2f%%".format(t.changePct),
                            color = if (t.changePct >= 0) Up else Down,
                            modifier = Modifier.widthIn(min = 64.dp)
                        )
                    }
                }
            }
        }

        item {
            Section("Mis saldos (${vm.modeLabel})") {
                when {
                    !vm.binance.hasKeys -> Hint("Agrega tu API Key de Binance en Ajustes para ver tus saldos.")
                    vm.balances.isEmpty() -> Hint("Sin saldos para mostrar.")
                    else -> vm.balances.forEach { b ->
                        Row(Modifier.fillMaxWidth()) {
                            Text(b.asset, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Text(fmt(b.free) + if (b.locked > 0) "  (+${fmt(b.locked)} en órdenes)" else "")
                        }
                    }
                }
            }
        }

        item {
            Section("Operación rápida a mercado") {
                Field("Par (ej. BTCUSDT)", sym, { sym = it.uppercase() })
                Field("Monto en USDT", amt, { amt = it }, number = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val action: () -> Unit = { vm.quickTrade(sym, "BUY", amt) }
                            confirm = Pair("Comprar $amt USDT de ${normalize(sym)} a mercado", action)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Up, contentColor = Color.Black)
                    ) { Text("Comprar") }
                    Button(
                        onClick = {
                            val action: () -> Unit = { vm.quickTrade(sym, "SELL", amt) }
                            confirm = Pair("Vender el equivalente a $amt USDT de ${normalize(sym)} a mercado", action)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Down, contentColor = Color.White)
                    ) { Text("Vender") }
                }
            }
        }

        item {
            Section("Órdenes abiertas") {
                if (vm.orders.isEmpty()) Hint("No tienes órdenes abiertas.")
                vm.orders.forEach { o ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${if (o.side == "BUY") "Compra" else "Venta"} ${o.symbol}",
                                color = if (o.side == "BUY") Up else Down, fontWeight = FontWeight.SemiBold
                            )
                            Hint("${o.type} · ${fmt(o.origQty)} a ${fmt(o.price)} · ejecutado ${fmt(o.executedQty)}")
                        }
                        TextButton(onClick = {
                            val action: () -> Unit = { vm.cancelOrder(o) }
                            confirm = Pair("Cancelar la orden #${o.orderId} de ${o.symbol}", action)
                        }) { Text("Cancelar") }
                    }
                }
            }
        }
    }

    confirm?.let { (text, action) ->
        Confirm(
            title = "Confirmar (${vm.modeLabel})",
            text = text + if (!vm.testnet) "\n\n⚠️ Se usará dinero REAL." else "",
            okText = "Sí, ejecutar",
            onOk = { action(); confirm = null },
            onDismiss = { confirm = null }
        )
    }
}

// ---------------- Chat IA ----------------

@Composable
fun ChatScreen(vm: MainVM) {
    var input by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val total = vm.chat.size + if (vm.thinking) 1 else 0
    LaunchedEffect(total) { if (total > 0) list.animateScrollToItem(total - 1) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(12.dp)) {
            Header("Asistente IA", vm.testnet) {
                TextButton(onClick = { vm.newChat() }, enabled = !vm.thinking) { Text("Nuevo") }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            state = list,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (vm.chat.isEmpty()) item {
                Hint(
                    "Pídeme cosas como:\n" +
                        "• ¿Cuánto tengo en mi cuenta?\n" +
                        "• Analiza BTC en 4 horas\n" +
                        "• Compra 15 USDT de ETH\n" +
                        "• Pon una venta límite de SOL a 250\n" +
                        "• Avísame si BTC baja de 90000\n" +
                        "• ¿Cómo va el bot?\n\n" +
                        "Antes de cualquier compra, venta o cancelación te pediré confirmación."
                )
            }
            items(vm.chat) { m -> Bubble(m) }
            if (vm.thinking) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Hint("Pensando…")
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Escribe una instrucción…") },
                maxLines = 4
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    vm.sendChat(input.trim())
                    input = ""
                },
                enabled = input.isNotBlank() && !vm.thinking && vm.pending == null
            ) { Text("Enviar") }
        }
    }

    vm.pending?.let { p ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(if (p.name == "cancel_order") "¿Cancelar esta orden?" else "¿Ejecutar esta operación?") },
            text = { Text(p.description) },
            confirmButton = { Button(onClick = { vm.resolvePending(true) }) { Text("Ejecutar") } },
            dismissButton = { TextButton(onClick = { vm.resolvePending(false) }) { Text("Rechazar") } }
        )
    }
}

@Composable
fun Bubble(m: ChatMsg) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (m.fromUser) Gold else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            SelectionContainer {
                Text(
                    m.text.replace("**", "").replace("__", "").replace(Regex("(?m)^#{1,6}\\s*"), ""),
                    Modifier.padding(10.dp),
                    color = if (m.fromUser) Color.Black else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

// ---------------- Alertas ----------------

@Composable
fun AlertsScreen(vm: MainVM) {
    var sym by rememberSaveable { mutableStateOf("BTCUSDT") }
    var price by rememberSaveable { mutableStateOf("") }
    var above by rememberSaveable { mutableStateOf(true) }

    Screen {
        item { Header("Alertas de precio", vm.testnet) }
        item {
            Section("Nueva alerta") {
                Field("Par (ej. BTCUSDT)", sym, { sym = it.uppercase() })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = above, onClick = { above = true }, label = { Text("Sube a…") })
                    FilterChip(selected = !above, onClick = { above = false }, label = { Text("Baja a…") })
                }
                Field("Precio", price, { price = it }, number = true)
                Button(onClick = { vm.addAlert(sym, above, price); price = "" }, modifier = Modifier.fillMaxWidth()) {
                    Text("Agregar alerta")
                }
                Hint("Se revisan cada ~15 minutos en segundo plano con el precio real y te llega una notificación. Cada alerta se borra al dispararse.")
            }
        }
        if (vm.alerts.isEmpty()) item { Hint("No tienes alertas activas.") }
        items(vm.alerts, key = { it.id }) { a ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${a.symbol}  ${if (a.above) "≥" else "≤"}  ${fmt(a.price)}",
                        Modifier.weight(1f), fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = { vm.removeAlert(a.id) }) { Text("Quitar") }
                }
            }
        }
        item {
            OutlinedButton(onClick = { vm.checkNow() }, modifier = Modifier.fillMaxWidth()) { Text("Revisar ahora") }
        }
    }
}

// ---------------- Bot ----------------

@Composable
fun BotScreen(vm: MainVM) {
    val p = vm.prefs
    LaunchedEffect(Unit) { vm.refreshBot() }
    var strategy by rememberSaveable { mutableStateOf(p.botStrategy) }
    var symbol by rememberSaveable { mutableStateOf(p.botSymbol) }
    var maxUsdt by rememberSaveable { mutableStateOf(fmt(p.botMaxUsdt)) }
    var maxTrades by rememberSaveable { mutableStateOf(p.botMaxTradesDay.toString()) }
    var dcaHours by rememberSaveable { mutableStateOf(p.botDcaHours.toString()) }
    var fast by rememberSaveable { mutableStateOf(p.botSmaFast.toString()) }
    var slow by rememberSaveable { mutableStateOf(p.botSmaSlow.toString()) }
    var interval by rememberSaveable { mutableStateOf(p.botInterval) }
    var askEnable by remember { mutableStateOf(false) }

    Screen {
        item { Header("Bot automático", vm.testnet) }
        item {
            Section("Estado") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (vm.botEnabled) "🟢 Activo (revisa cada ~15 min)" else "⚪ Apagado",
                        Modifier.weight(1f), fontWeight = FontWeight.SemiBold
                    )
                    Switch(
                        checked = vm.botEnabled,
                        onCheckedChange = { on -> if (on) askEnable = true else vm.changeBotEnabled(false) }
                    )
                }
                Hint("Operaciones hoy: ${vm.botTradesToday} de ${p.botMaxTradesDay} · Estrategia guardada: ${p.botStrategy} en ${p.botSymbol}")
            }
        }
        item {
            Section("Estrategia") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("SMA" to "Cruce de medias", "DCA" to "Compra periódica", "IA" to "Decide la IA").forEach { (k, l) ->
                        FilterChip(selected = strategy == k, onClick = { strategy = k }, label = { Text(l) })
                    }
                }
                Hint(
                    when (strategy) {
                        "DCA" -> "Compra un monto fijo cada cierto número de horas, sin importar el precio. La primera compra ocurre en la siguiente revisión."
                        "IA" -> "En cada revisión (~15 min) Claude analiza precio, medias, RSI y tus saldos, y decide comprar, vender o esperar dentro de tus límites. Cada revisión consume tu saldo de la API de IA."
                        else -> "Compra cuando la media rápida cruza hacia arriba a la lenta y vende cuando cruza hacia abajo. Solo usa velas cerradas."
                    }
                )
                Field("Par", symbol, { symbol = it.uppercase() })
                Field("Máximo por operación (USDT)", maxUsdt, { maxUsdt = it }, number = true)
                Field("Máximo de operaciones por día", maxTrades, { maxTrades = it }, number = true)
                when (strategy) {
                    "DCA" -> Field("Comprar cada (horas)", dcaHours, { dcaHours = it }, number = true)
                    "SMA" -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Field("Media rápida", fast, { fast = it }, number = true, modifier = Modifier.weight(1f))
                            Field("Media lenta", slow, { slow = it }, number = true, modifier = Modifier.weight(1f))
                        }
                        Field("Temporalidad (${MainVM.INTERVALS.joinToString(", ")})", interval, { interval = it.lowercase() })
                    }
                    else -> Field("Temporalidad que analiza la IA", interval, { interval = it.lowercase() })
                }
                Button(
                    onClick = { vm.saveBot(strategy, symbol, maxUsdt, maxTrades, dcaHours, fast, slow, interval) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Guardar configuración") }
                OutlinedButton(
                    onClick = { vm.runBotNow() }, enabled = !vm.botRunning, modifier = Modifier.fillMaxWidth()
                ) { Text(if (vm.botRunning) "Ejecutando…" else "Ejecutar una revisión ahora") }
                Hint("Guarda antes de ejecutar. \"Ejecutar ahora\" puede comprar o vender de verdad si hay señal.")
            }
        }
        item { Text("Historial", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        if (vm.botLog.isEmpty()) item { Hint("Sin actividad todavía.") }
        items(vm.botLog) { line ->
            Text(line, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(Modifier.padding(top = 6.dp))
        }
    }

    if (askEnable) {
        Confirm(
            title = "¿Activar el bot?",
            text = "Operará solo en " +
                (if (vm.testnet) "TESTNET (dinero de prueba)" else "tu cuenta REAL, con dinero real") +
                ", con la estrategia ${p.botStrategy} en ${p.botSymbol}, máximo ${fmt(p.botMaxUsdt)} USDT por operación y " +
                "${p.botMaxTradesDay} operaciones al día.\n\nNinguna estrategia garantiza ganancias. Puedes apagarlo cuando quieras.",
            okText = "Activar",
            onOk = { vm.changeBotEnabled(true); askEnable = false },
            onDismiss = { askEnable = false }
        )
    }
}

// ---------------- Ajustes ----------------

@Composable
fun SettingsScreen(vm: MainVM) {
    val p = vm.prefs
    var key by rememberSaveable { mutableStateOf(p.apiKey) }
    var secret by rememberSaveable { mutableStateOf(p.apiSecret) }
    var aiKey by rememberSaveable { mutableStateOf(p.aiKey) }
    var model by rememberSaveable { mutableStateOf(p.aiModel) }
    var watch by rememberSaveable { mutableStateOf(p.watchlist) }
    var askReal by remember { mutableStateOf(false) }

    Screen {
        item { Header("Ajustes", vm.testnet) }
        item {
            Section("Modo") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (vm.testnet) "Testnet (dinero de prueba)" else "REAL (dinero real)",
                            fontWeight = FontWeight.SemiBold, color = if (vm.testnet) Up else Down
                        )
                        Hint("Activa el interruptor para usar tu cuenta real. Las llaves de testnet y las reales son distintas.")
                    }
                    Switch(
                        checked = !vm.testnet,
                        onCheckedChange = { real -> if (real) askReal = true else vm.changeTestnet(true) }
                    )
                }
            }
        }
        item {
            Section("Binance API") {
                Hint(
                    "Cuenta real: Binance → Perfil → Gestión de API → Crear API. Activa solo \"Lectura\" y \"Trading Spot y de margen\" (sin margen). NUNCA actives retiros.\n" +
                        "Pruebas: crea llaves en testnet.binance.vision (inicias sesión con GitHub)."
                )
                Field("API Key", key, { key = it.trim() })
                Field("Secret Key", secret, { secret = it.trim() }, secret = true)
            }
        }
        item {
            Section("Inteligencia artificial (Claude)") {
                Hint("Crea tu API key en console.anthropic.com. Se cobra según el uso; el chat y la estrategia IA del bot la usan.")
                Field("API key de Anthropic", aiKey, { aiKey = it.trim() }, secret = true)
                Field("Modelo", model, { model = it.trim() })
            }
        }
        item {
            Section("Pares en Inicio") {
                Field("Separados por coma", watch, { watch = it.uppercase() })
            }
        }
        item {
            Button(onClick = { vm.saveSettings(key, secret, aiKey, model, watch) }, modifier = Modifier.fillMaxWidth()) {
                Text("Guardar")
            }
        }
        item {
            OutlinedButton(onClick = { vm.testConnection() }, modifier = Modifier.fillMaxWidth()) {
                Text("Probar conexión (guarda primero)")
            }
        }
        item {
            Hint("Las llaves se guardan cifradas solo en este teléfono. Esta app no es asesoría financiera: operar criptomonedas implica riesgo de pérdida.")
        }
    }

    if (askReal) {
        Confirm(
            title = "¿Usar dinero REAL?",
            text = "El chat, las operaciones rápidas y el bot trabajarán con los fondos reales de tu cuenta. " +
                "Revisa que tu API Key NO tenga permiso de retiros. El bot se apagará al cambiar de modo.",
            okText = "Cambiar a REAL",
            onOk = { vm.changeTestnet(false); askReal = false },
            onDismiss = { askReal = false }
        )
    }
}
