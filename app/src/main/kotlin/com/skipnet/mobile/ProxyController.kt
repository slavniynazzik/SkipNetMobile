package com.skipnet.mobile

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import com.skipnet.mobile.core.CfDomainUpdater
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
import java.io.IOException
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogSource {
    TELEGRAM,
    DPI,
}

data class LogEntry(
    val time: Long,
    val level: LogLevel,
    val message: String,
    val source: LogSource = LogSource.TELEGRAM,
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
    private const val KEY_POOL = "ws_pool"
    private const val KEY_DEBUG = "debug_logs"
    private const val KEY_CF_DOMAINS = "cf_domains"
    private const val KEY_CF_WORKER = "cf_worker_domains"
    private const val KEY_CF_AUTO = "cf_domains_auto"
    private const val KEY_CF_AUTO_AT = "cf_domains_updated_at"
    const val MAX_LOGS = 400

    /** Upstream refreshes its domain list hourly; daily is enough for us. */
    private const val DOMAIN_REFRESH_INTERVAL_MS = 24L * 60L * 60L * 1_000L
    private const val DOMAIN_FETCH_TIMEOUT_MS = 5_000

    private lateinit var prefs: SharedPreferences
    @Volatile private var initialized = false
    private val logLock = Any()

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _stats = MutableStateFlow(StatsSnapshot())
    val stats: StateFlow<StatsSnapshot> = _stats.asStateFlow()

    private val _startedAt = MutableStateFlow<Long?>(null)
    val startedAt: StateFlow<Long?> = _startedAt.asStateFlow()

    @Volatile private var engine: ProxyEngine? = null
    private var appContext: Context? = null
    private val domainRefreshLock = Any()
    private var domainRefreshRunning = false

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
        if (!prefs.contains(KEY_POOL)) prefs.edit().putBoolean(KEY_POOL, true).apply()
        initialized = true
        addLog(LogLevel.INFO, "SkipNetMobile готов. Откройте настройки или запустите прокси.")
    }

    fun currentConfig(): ProxyConfig {
        checkInitialized()
        val port = prefs.getInt(KEY_PORT, 1443).let { if (it in 1..65535) it else 1443 }
        val secret = prefs.getString(KEY_SECRET, null) ?: randomSecret().also {
            prefs.edit().putString(KEY_SECRET, it).apply()
        }
        return ProxyConfig(
            port = port,
            secretHex = secret,
            fallbackCf = prefs.getBoolean(KEY_CF, true),
            fallbackTcp = prefs.getBoolean(KEY_TCP, true),
            cfDomains = mergedCfDomains(),
            cfWorkerDomains = cfWorkerDomains(),
            poolSize = if (prefs.getBoolean(KEY_POOL, true)) 4 else 0,
            debugLogs = prefs.getBoolean(KEY_DEBUG, false),
        )
    }

    fun cfDomainsText(): String {
        checkInitialized()
        return prefs.getString(KEY_CF_DOMAINS, "") ?: ""
    }

    fun cfWorkerDomainsText(): String {
        checkInitialized()
        return prefs.getString(KEY_CF_WORKER, "") ?: ""
    }

    private fun cfWorkerDomains(): List<String> =
        parseDomains(prefs.getString(KEY_CF_WORKER, "") ?: "")

    /** Human-readable state of the auto-updated domain list for the settings UI. */
    fun cfDomainsSummary(): String {
        checkInitialized()
        val cached = parseDomains(prefs.getString(KEY_CF_AUTO, "") ?: "")
        if (cached.isEmpty()) {
            return "Встроенный список · ${ProxyConfig.DEFAULT_CF_DOMAINS.size} доменов"
        }
        val updatedAt = prefs.getLong(KEY_CF_AUTO_AT, 0L)
        val whenText = if (updatedAt > 0) {
            SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(updatedAt))
        } else {
            "—"
        }
        return "GitHub · ${cached.size} доменов · обновлено $whenText"
    }

    /**
     * Downloads the current upstream domain list in the background, caches it,
     * and applies it to the running engine without dropping live connections.
     * [onDone] is invoked on a background thread.
     */
    fun refreshCfDomains(onDone: ((Result<Int>) -> Unit)? = null) {
        checkInitialized()
        synchronized(domainRefreshLock) {
            if (domainRefreshRunning) {
                onDone?.invoke(Result.failure(IllegalStateException("Обновление уже идёт")))
                return
            }
            domainRefreshRunning = true
        }
        Thread({
            var result: Result<Int>? = null
            try {
                val fetched = CfDomainUpdater.fetch(DOMAIN_FETCH_TIMEOUT_MS)
                if (fetched == null) {
                    addLog(LogLevel.WARN, "CF-домены: GitHub недоступен, используется кэш")
                    result = Result.failure(IOException("Не удалось получить список доменов"))
                } else {
                    prefs.edit()
                        .putString(KEY_CF_AUTO, fetched.joinToString(","))
                        .putLong(KEY_CF_AUTO_AT, System.currentTimeMillis())
                        .apply()
                    val merged = mergedCfDomains()
                    val runningEngine = engine
                    if (runningEngine != null) {
                        runningEngine.updateCfDomains(merged)
                    } else {
                        addLog(LogLevel.INFO, "CF-домены обновлены: ${merged.size} шт. (применятся при запуске)")
                    }
                    result = Result.success(fetched.size)
                }
            } catch (t: Throwable) {
                addLog(LogLevel.WARN, "CF-домены: ${t.message ?: t.javaClass.simpleName}")
                result = Result.failure(t)
            } finally {
                synchronized(domainRefreshLock) { domainRefreshRunning = false }
                onDone?.invoke(result ?: Result.failure(IOException("Не удалось получить список доменов")))
            }
        }, "skipnet-cf-domains").apply { isDaemon = true }.start()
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
            if (config.fallbackCf) maybeAutoRefreshDomains()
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

    fun currentStats(): StatsSnapshot = engine?.statsSnapshot() ?: StatsSnapshot()

    fun refreshStats() {
        _stats.value = currentStats()
    }

    fun updateConfig(
        port: Int,
        fallbackCf: Boolean,
        fallbackTcp: Boolean,
        debugLogs: Boolean,
        cfDomainsText: String,
        cfWorkerText: String = "",
        poolEnabled: Boolean = true,
    ): Result<Unit> {
        checkInitialized()
        if (port !in 1..65535) {
            return Result.failure(IllegalArgumentException("Порт должен быть от 1 до 65535"))
        }
        val domains = parseDomains(cfDomainsText)
        val workers = parseDomains(cfWorkerText)
        prefs.edit()
            .putInt(KEY_PORT, port)
            .putBoolean(KEY_CF, fallbackCf)
            .putBoolean(KEY_TCP, fallbackTcp)
            .putBoolean(KEY_POOL, poolEnabled)
            .putBoolean(KEY_DEBUG, debugLogs)
            .putString(KEY_CF_DOMAINS, domains.joinToString(","))
            .putString(KEY_CF_WORKER, workers.joinToString(","))
            .apply()
        addLog(LogLevel.INFO, "Настройки сохранены")
        if (!isRunning()) return Result.success(Unit)
        stopProxy()
        val started = startProxy()
        refreshServiceNotification()
        return if (started) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("Настройки сохранены, но прокси не запустился"))
        }
    }

    @Synchronized
    fun regenerateSecret(): String {
        checkInitialized()
        val secret = randomSecret()
        prefs.edit().putString(KEY_SECRET, secret).apply()
        addLog(LogLevel.INFO, "Секрет обновлён. Переподключите Telegram.")
        val wasRunning = isRunning()
        if (wasRunning) {
            stopProxy()
            startProxy()
            refreshServiceNotification()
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

    private fun mergedCfDomains(): List<String> {
        val custom = parseDomains(prefs.getString(KEY_CF_DOMAINS, "") ?: "")
        val cached = parseDomains(prefs.getString(KEY_CF_AUTO, "") ?: "")
        // A successful GitHub refresh replaces the embedded seed list entirely,
        // so stale/dead domains do not accumulate. Custom domains always win.
        val base = if (cached.isEmpty()) ProxyConfig.DEFAULT_CF_DOMAINS else cached
        return (custom + base).distinct()
    }

    private fun maybeAutoRefreshDomains() {
        val age = System.currentTimeMillis() - prefs.getLong(KEY_CF_AUTO_AT, 0L)
        if (age >= DOMAIN_REFRESH_INTERVAL_MS) refreshCfDomains()
    }

    /** Keeps the foreground notification in sync after a config-driven restart. */
    private fun refreshServiceNotification() {
        val context = appContext ?: return
        try {
            context.startService(
                Intent(context, ProxyService::class.java).setAction(ProxyService.ACTION_REFRESH),
            )
        } catch (_: Exception) {
        }
    }

    private fun parseDomains(text: String): List<String> {
        return text
            .split(',', '\n', ';', ' ')
            .map { it.trim().lowercase() }
            .filter { DOMAIN_RE.matches(it) }
            .distinct()
    }

    private val DOMAIN_RE =
        Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")
}
