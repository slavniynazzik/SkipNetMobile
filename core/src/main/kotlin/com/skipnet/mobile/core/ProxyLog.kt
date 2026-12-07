package com.skipnet.mobile.core

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

fun interface ProxyLog {
    fun log(level: LogLevel, message: String)
}

internal fun ProxyLog.debug(message: String) = log(LogLevel.DEBUG, message)
internal fun ProxyLog.info(message: String) = log(LogLevel.INFO, message)
internal fun ProxyLog.warn(message: String) = log(LogLevel.WARN, message)
internal fun ProxyLog.error(message: String) = log(LogLevel.ERROR, message)
