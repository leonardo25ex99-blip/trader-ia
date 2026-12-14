package com.leonardo.traderia

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class AlertStore(private val prefs: Prefs) {
    fun all(): List<Alert> {
        val a = runCatching { JSONArray(prefs.alertsJson) }.getOrDefault(JSONArray())
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Alert(o.getLong("id"), o.getString("symbol"), o.getBoolean("above"), o.getDouble("price"))
        }
    }

    private fun save(list: List<Alert>) {
        prefs.alertsJson = JSONArray(list.map {
            JSONObject().put("id", it.id).put("symbol", it.symbol).put("above", it.above).put("price", it.price)
        }).toString()
    }

    @Synchronized
    fun add(symbol: String, above: Boolean, price: Double): Alert {
        val a = Alert(System.nanoTime(), symbol, above, price)
        save(all() + a)
        return a
    }

    @Synchronized
    fun remove(id: Long) = save(all().filter { it.id != id })
}

object BotLog {
    fun read(p: Prefs): List<String> = runCatching {
        val a = JSONArray(p.botLog)
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(p: Prefs, msg: String) {
        val time = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
        p.botLog = JSONArray((listOf("$time · $msg") + read(p)).take(150)).toString()
    }
}

object Notifier {
    private const val CHANNEL = "trader_ia"

    @SuppressLint("MissingPermission")
    fun notify(ctx: Context, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = NotificationManagerCompat.from(ctx)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Alertas y bot", NotificationManager.IMPORTANCE_HIGH)
        )
        val pi = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify((System.currentTimeMillis() % 1_000_000).toInt(), n)
    }
}

object Scheduler {
    private const val WORK = "monitor"

    /** Activa la revisión cada 15 min si hay alertas o el bot está encendido; si no, la apaga. */
    fun update(ctx: Context) {
        val p = Prefs.get(ctx)
        val wm = WorkManager.getInstance(ctx)
        val needed = p.botEnabled || AlertStore(p).all().isNotEmpty()
        if (needed) {
            val req = PeriodicWorkRequestBuilder<MonitorWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        } else {
            wm.cancelUniqueWork(WORK)
        }
    }

    fun runNow(ctx: Context) {
        WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<MonitorWorker>().build())
    }
}

/** Corre en segundo plano: revisa alertas de precio y ejecuta un paso del bot. */
class MonitorWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val p = Prefs.get(applicationContext)
        runCatching { checkAlerts(p) }
        if (p.botEnabled) Bot.run(applicationContext)
        Result.success()
    }

    private fun checkAlerts(p: Prefs) {
        val store = AlertStore(p)
        val list = store.all()
        if (list.isEmpty()) return
        val market = BinanceClient(p, realMarketData = true)
        val prices = list.map { it.symbol }.distinct().associateWith { runCatching { market.price(it) }.getOrNull() }
        for (a in list) {
            val pr = prices[a.symbol] ?: continue
            val hit = if (a.above) pr >= a.price else pr <= a.price
            if (hit) {
                Notifier.notify(
                    applicationContext,
                    "🔔 ${a.symbol} ${if (a.above) "subió a" else "bajó a"} ${fmt(pr)}",
                    "Tu alerta era ${if (a.above) "≥" else "≤"} ${fmt(a.price)}"
                )
                store.remove(a.id)
            }
        }
    }
}
