package com.skipnet.mobile.dpi

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.skipnet.mobile.LogEntry
import com.skipnet.mobile.LogSource
import com.skipnet.mobile.core.EngineState
import com.skipnet.mobile.core.EngineStatus
import com.skipnet.mobile.core.LogLevel
import com.skipnet.mobile.core.dpi.DpiArgsBuilder
import com.skipnet.mobile.core.dpi.DpiPreset
import com.skipnet.mobile.core.dpi.DpiStatsSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import android.util.Log

/**
 * Shared state for the DPI-VPN mode. Independent from [com.skipnet.mobile.ProxyController]:
 * the Telegram MTProto proxy and DPI-VPN can run at the same time.
 */
object DpiController {
    private const val PREFS = "skipnet_dpi_prefs"
    private const val KEY_PRESET = "preset"
    private const val KEY_CUSTOM_ARGS = "custom_args"
    private const val KEY_USE_CUSTOM = "use_custom"
    private const val KEY_DEBUG = "debug"
    const val MAX_LOGS = 400

    private lateinit var prefs: SharedPreferences
    @Volatile private var initialized = false
    private val logLock = Any()

    private val _status = MutableStateFlow(EngineStatus(EngineState.STOPPED, "DPI-VPN выключен"))
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _stats = MutableStateFlow(DpiStatsSnapshot())
    val stats: StateFlow<DpiStatsSnapshot> = _stats.asStateFlow()

    private val _startedAt = MutableStateFlow<Long?>(null)
    val startedAt: StateFlow<Long?> = _startedAt.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_PRESET)) {
            prefs.edit().putString(KEY_PRESET, DpiPreset.default.id).apply()
        }
        initialized = true
    }

    fun preset(): DpiPreset {
        checkInitialized()
        return DpiPreset.fromId(prefs.getString(KEY_PRESET, DpiPreset.default.id))
    }

    fun customArgsText(): String {
        checkInitialized()
        return prefs.getString(KEY_CUSTOM_ARGS, "") ?: ""
    }

    fun useCustomArgs(): Boolean {
        checkInitialized()
        return prefs.getBoolean(KEY_USE_CUSTOM, false)
    }

    fun debugLogs(): Boolean {
        checkInitialized()
        return prefs.getBoolean(KEY_DEBUG, false)
    }

    fun customArgs(): List<String> = customArgsText()
        .split('\n', ' ')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    fun buildArgs(port: Int): Result<List<String>> {
        checkInitialized()
        return DpiArgsBuilder.build(
            preset = preset(),
            customArgs = customArgs(),
            useCustomArgs = useCustomArgs(),
            port = port,
            debug = debugLogs(),
        )
    }

    fun saveProfile(
        preset: DpiPreset,
        customArgsText: String,
        useCustomArgs: Boolean,
        debugLogs: Boolean,
    ): Result<Unit> {
        checkInitialized()
        val tokens = customArgsText.split('\n', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (useCustomArgs) {
            val check = DpiArgsBuilder.validate(tokens)
            if (check.isFailure) {
                return Result.failure(check.exceptionOrNull() ?: IllegalArgumentException("Некорректные аргументы"))
            }
        }
        prefs.edit()
            .putString(KEY_PRESET, preset.id)
            .putString(KEY_CUSTOM_ARGS, tokens.joinToString("\n"))
            .putBoolean(KEY_USE_CUSTOM, useCustomArgs)
            .putBoolean(KEY_DEBUG, debugLogs)
            .apply()
        addLog(LogLevel.INFO, "Профиль DPI сохранён: ${preset.title}")
        return Result.success(Unit)
    }

    fun startService(context: Context) {
        init(context)
        val intent = Intent(context, DpiVpnService::class.java)
            .setAction(DpiVpnService.ACTION_START)
        context.startForegroundService(intent)
    }

    fun stopService(context: Context) {
        val intent = Intent(context, DpiVpnService::class.java)
            .setAction(DpiVpnService.ACTION_STOP)
        runCatching { context.startService(intent) }
    }

    fun isRunning(): Boolean {
        val state = _status.value.state
        return state == EngineState.RUNNING || state == EngineState.STARTING
    }

    fun refreshStats() {
        _stats.value = HevTunnel.stats()
    }

    fun setStatus(state: EngineState, detail: String) {
        _status.value = EngineStatus(state, detail)
        if (state == EngineState.RUNNING) {
            if (_startedAt.value == null) _startedAt.value = System.currentTimeMillis()
        } else if (state == EngineState.STOPPED || state == EngineState.ERROR) {
            _startedAt.value = null
            if (state == EngineState.STOPPED) _stats.value = DpiStatsSnapshot()
        }
    }

    fun addLog(level: LogLevel, message: String) {
        val entry = LogEntry(System.currentTimeMillis(), level, message, LogSource.DPI)
        synchronized(logLock) {
            _logs.value = (_logs.value + entry).takeLast(MAX_LOGS)
        }
        when (level) {
            LogLevel.ERROR -> Log.e("SkipNetDPI", message)
            LogLevel.WARN -> Log.w("SkipNetDPI", message)
            LogLevel.DEBUG -> Log.d("SkipNetDPI", message)
            LogLevel.INFO -> Log.i("SkipNetDPI", message)
        }
    }

    fun clearLogs() {
        synchronized(logLock) {
            _logs.value = emptyList()
        }
    }

    private fun checkInitialized() {
        if (!initialized) error("DpiController is not initialized")
    }
}
