package com.skipnet.mobile

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.skipnet.mobile.core.EngineState
import com.skipnet.mobile.core.EngineStatus
import com.skipnet.mobile.core.LogLevel
import com.skipnet.mobile.core.ProxyConfig
import com.skipnet.mobile.core.ProxyEngine
import com.skipnet.mobile.core.ProxyLog
import com.skipnet.mobile.core.StatsSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom

data class LogEntry(
    val time: Long,
    val level: LogLevel,
    val message: String,
)

/**
 * Single source of truth shared by the Activity and the foreground Service.
 * The service owns the actual lifetime; this object only owns the engine.
 */
object ProxyController {
    private const val PREFS = "skipnet_prefs"
    private const val KEY_SECRET = "secret"
    private const val KEY_PORT = "port"
    private const val KEY_CF = "fallback_cf"
    private const val KEY_TCP = "fallback_tcp"
    private const val KEY_DEBUG = "debug_logs"
    private const val KEY_CF_DOMAINS = "cf_domains"
    private const val MAX_LOGS = 400

    private lateinit var prefs: SharedPreferences
    private var initialized = false
    private val logLock = Any()

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _stats = MutableStateFlow(StatsSnapshot())
    val stats: StateFlow<StatsSnapshot> = _stats.asStateFlow()

    private val _startedAt = MutableStateFlow<Long?>(null)
    val startedAt: StateFlow<Long?> = _startedAt.asStateFlow()

    private var engine: ProxyEngine? = null
    private var appContext: Context? = null

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_SECRET, null) == null) {
            prefs.edit().putString(KEY_SECRET, randomSecret()).apply()
        }
        if (!prefs.contains(KEY_PORT)) prefs.edit().putInt(KEY_PORT, 1443).apply()
        if (!prefs.contains(KEY_CF)) prefs.edit().putBoolean(KEY_CF, true).apply()
        if (!prefs.contains(KEY_TCP)) prefs.edit().putBoolean(KEY_TCP, true).apply()
        initialized = true
        addLog(LogLevel.INFO, "SkipNetMobile готов. Откройте настройки или запустите прокси.")
    }

    fun currentConfig(): ProxyConfig {
        checkInitialized()
        val port = prefs.getInt(KEY_PORT, 1443).let { if (it in 1..65535) it else 1443 }
        val secret = prefs.getString(KEY_SECRET, null) ?: randomSecret().also {
            prefs.edit().putString(KEY_SECRET, it).apply()
        }
        val domains = parseDomains(prefs.getString(KEY_CF_DOMAINS, "") ?: "")
        return ProxyConfig(
            port = port,
            secretHex = secret,
            fallbackCf = prefs.getBoolean(KEY_CF, true),
            fallbackTcp = prefs.getBoolean(KEY_TCP, true),
            cfDomains = domains.ifEmpty { ProxyConfig.DEFAULT_CF_DOMAINS },
            debugLogs = prefs.getBoolean(KEY_DEBUG, false),
        )
    }

    fun telegramLink(): String = currentConfig().telegramLink()

    fun cfDomainsText(): String {
        checkInitialized()
        return prefs.getString(KEY_CF_DOMAINS, "") ?: ""
    }

    @Synchronized
    fun startProxy(): Boolean {
        checkInitialized()
        if (engine != null) return true
        val config = currentConfig()
        val logger = ProxyLog { level, message ->
            if (level != LogLevel.DEBUG || config.debugLogs) {
                addLog(level, message)
            }
        }
        val listener = object : ProxyEngine.Listener {
            override fun onState(status: EngineStatus) {
                _status.value = status
            }
        }
        val newEngine = ProxyEngine(config, logger, listener)
        engine = newEngine
        val ok = newEngine.start()
        if (!ok) {
            engine = null
            _stats.value = StatsSnapshot()
            _startedAt.value = null
        } else {
            _startedAt.value = System.currentTimeMillis()
        }
        return ok
    }

    @Synchronized
    fun stopProxy() {
        val current = engine
        engine = null
        current?.stop()
        _stats.value = StatsSnapshot()
        _startedAt.value = null
        _status.value = EngineStatus(EngineState.STOPPED, "Прокси остановлен")
    }

    fun isRunning(): Boolean = engine != null

    fun refreshStats() {
        _stats.value = engine?.statsSnapshot() ?: StatsSnapshot()
    }

    fun updateConfig(
        port: Int,
        fallbackCf: Boolean,
        fallbackTcp: Boolean,
        debugLogs: Boolean,
        cfDomainsText: String,
    ): Result<Unit> {
        checkInitialized()
        if (port !in 1..65535) {
            return Result.failure(IllegalArgumentException("Порт должен быть от 1 до 65535"))
        }
        val domains = parseDomains(cfDomainsText)
        prefs.edit()
            .putInt(KEY_PORT, port)
            .putBoolean(KEY_CF, fallbackCf)
            .putBoolean(KEY_TCP, fallbackTcp)
            .putBoolean(KEY_DEBUG, debugLogs)
            .putString(KEY_CF_DOMAINS, domains.joinToString(","))
            .apply()
        addLog(LogLevel.INFO, "Настройки сохранены")
        return if (isRunning()) {
            stopProxy()
            if (startProxy()) Result.success(Unit)
            else Result.failure(IllegalStateException("Настройки сохранены, но прокси не запустился"))
        } else {
            Result.success(Unit)
        }
    }

    @Synchronized
    fun regenerateSecret(): String {
        checkInitialized()
        val secret = randomSecret()
        prefs.edit().putString(KEY_SECRET, secret).apply()
        addLog(LogLevel.INFO, "Секрет обновлён. Переподключите Telegram.")
        if (isRunning()) {
            stopProxy()
            startProxy()
        }
        return secret
    }

    fun clearLogs() {
        synchronized(logLock) {
            _logs.value = emptyList()
        }
    }

    private fun addLog(level: LogLevel, message: String) {
        val entry = LogEntry(System.currentTimeMillis(), level, message)
        synchronized(logLock) {
            _logs.value = (_logs.value + entry).takeLast(MAX_LOGS)
        }
        when (level) {
            LogLevel.ERROR -> Log.e("SkipNetMobile", message)
            LogLevel.WARN -> Log.w("SkipNetMobile", message)
            LogLevel.DEBUG -> Log.d("SkipNetMobile", message)
            LogLevel.INFO -> Log.i("SkipNetMobile", message)
        }
    }

    private fun checkInitialized() {
        if (!initialized) {
            val ctx = appContext
            if (ctx != null) init(ctx) else error("ProxyController is not initialized")
        }
    }

    private fun randomSecret(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun parseDomains(text: String): List<String> {
        return text
            .split(',', '\n', ';', ' ')
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .distinct()
    }
}
