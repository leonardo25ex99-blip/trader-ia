package com.leonardo.traderia

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Ajustes guardados cifrados en el teléfono (llaves de API incluidas). */
class Prefs private constructor(ctx: Context) {

    private val sp: SharedPreferences = run {
        val key = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            ctx, "trader_ia_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun str(k: String, d: String) = object : ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): String = sp.getString(k, d) ?: d
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
            sp.edit().putString(k, value).apply()
        }
    }

    private fun bool(k: String, d: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): Boolean = sp.getBoolean(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
            sp.edit().putBoolean(k, value).apply()
        }
    }

    private fun int(k: String, d: Int) = object : ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): Int = sp.getInt(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
            sp.edit().putInt(k, value).apply()
        }
    }

    private fun long(k: String, d: Long) = object : ReadWriteProperty<Any?, Long> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): Long = sp.getLong(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Long) {
            sp.edit().putLong(k, value).apply()
        }
    }

    private fun dbl(k: String, d: Double) = object : ReadWriteProperty<Any?, Double> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): Double =
            sp.getString(k, null)?.toDoubleOrNull() ?: d
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Double) {
            sp.edit().putString(k, value.toString()).apply()
        }
    }

    // Conexión
    var apiKey by str("apiKey", "")
    var apiSecret by str("apiSecret", "")
    var testnet by bool("testnet", true)
    var aiKey by str("aiKey", "")
    var aiModel by str("aiModel", Claude.DEFAULT_MODEL)
    var watchlist by str("watchlist", "BTCUSDT,ETHUSDT,BNBUSDT,SOLUSDT")

    // Alertas
    var alertsJson by str("alerts", "[]")

    // Bot
    var botEnabled by bool("botEnabled", false)
    var botStrategy by str("botStrategy", "SMA")
    var botSymbol by str("botSymbol", "BTCUSDT")
    var botMaxUsdt by dbl("botMaxUsdt", 15.0)
    var botMaxTradesDay by int("botMaxTradesDay", 3)
    var botDcaHours by int("botDcaHours", 24)
    var botSmaFast by int("botSmaFast", 9)
    var botSmaSlow by int("botSmaSlow", 21)
    var botInterval by str("botInterval", "1h")
    var botLastCandle by long("botLastCandle", 0L)
    var botLastDca by long("botLastDca", 0L)
    var botDay by str("botDay", "")
    var botTradesToday by int("botTradesToday", 0)
    var botLog by str("botLog", "[]")

    companion object {
        @Volatile private var inst: Prefs? = null
        fun get(ctx: Context): Prefs =
            inst ?: synchronized(this) { inst ?: Prefs(ctx.applicationContext).also { inst = it } }
    }
}
