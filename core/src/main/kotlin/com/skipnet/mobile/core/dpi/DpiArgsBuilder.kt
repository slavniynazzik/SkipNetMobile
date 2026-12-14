package com.skipnet.mobile.core.dpi

/**
 * Builds a safe command line for `ciadpi`.
 *
 * Security invariants:
 *  - the listener is always bound to loopback on a port chosen by the app;
 *  - daemon, transparent, pid-file, cache-dump and file-reading options are
 *    rejected;
 *  - arguments are returned as a list and must be passed to ProcessBuilder
 *    without a shell.
 */
object DpiArgsBuilder {
    const val LISTEN_ADDRESS = "127.0.0.1"
    const val MAX_ARGS = 64
    const val MAX_ARG_LENGTH = 160

    /** Options that change where or how the process runs; never user supplied. */
    private val FORBIDDEN_FLAGS = setOf(
        "-D", "--daemon",
        "-w", "--pidfile",
        "-i", "--ip",
        "-p", "--port",
        "-E", "--transparent",
        "-P", "--protect-path",
        "-y", "--cache-dump",
        "-C", "--connect-to",
        "-B", "--copy",
        "-S", "--md5sig",
        "-I", "--conn-ip",
        "-n", "--fake-sni",
        "-h", "--help",
        "-v", "--version",
    )

    /** Options whose value may be a file path. Inline `:data` is still allowed. */
    private val FILE_VALUE_FLAGS = setOf(
        "-l", "--fake-data",
        "-H", "--hosts",
        "-j", "--ipset",
    )

    private val KNOWN_FLAGS = setOf(
        "-s", "--split",
        "-d", "--disorder",
        "-o", "--oob",
        "-q", "--disoob",
        "-f", "--fake",
        "-t", "--ttl",
        "-O", "--fake-offset",
        "-Q", "--fake-tls-mod",
        "-e", "--oob-data",
        "-l", "--fake-data",
        "-H", "--hosts",
        "-j", "--ipset",
        "-M", "--mod-http",
        "-r", "--tlsrec",
        "-m", "--tlsminor",
        "-a", "--udp-fake",
        "-Y", "--drop-sack",
        "-N", "--no-domain",
        "-U", "--no-udp",
        "-X", "--no-ipv6",
        "-G", "--http-connect",
        "-F", "--tfo",
        "-A", "--auto",
        "-L", "--auto-mode",
        "-u", "--cache-ttl",
        "-T", "--timeout",
        "-K", "--proto",
        "-V", "--pf",
        "-R", "--round",
        "-x", "--debug",
        "-b", "--buf-size",
        "-c", "--max-conn",
        "-g", "--def-ttl",
        "-Z", "--wait-send",
        "-W", "--await-int",
    )

    fun build(
        preset: DpiPreset,
        customArgs: List<String> = emptyList(),
        useCustomArgs: Boolean = false,
        port: Int,
        debug: Boolean = false,
    ): Result<List<String>> {
        if (port !in 1..65535) {
            return Result.failure(IllegalArgumentException("Порт должен быть от 1 до 65535"))
        }

        val desync = if (useCustomArgs) {
            validate(customArgs).getOrElse { return Result.failure(it) }
        } else {
            validate(preset.args).getOrElse { return Result.failure(it) }
        }

        val args = buildList {
            add("-i")
            add(LISTEN_ADDRESS)
            add("-p")
            add(port.toString())
            add("-x")
            add(if (debug) "1" else "0")
            addAll(desync)
        }
        if (args.size > MAX_ARGS) {
            return Result.failure(IllegalArgumentException("Слишком много аргументов"))
        }
        return Result.success(args)
    }

    /** Validates a token list without adding listener options. */
    fun validate(args: List<String>): Result<List<String>> {
        if (args.isEmpty()) {
            return Result.failure(IllegalArgumentException("Список аргументов пуст"))
        }
        if (args.size > MAX_ARGS) {
            return Result.failure(IllegalArgumentException("Слишком много аргументов (максимум $MAX_ARGS)"))
        }

        var i = 0
        while (i < args.size) {
            val raw = args[i]
            if (raw.isEmpty()) {
                return Result.failure(IllegalArgumentException("Пустой аргумент"))
            }
            if (raw.length > MAX_ARG_LENGTH) {
                return Result.failure(IllegalArgumentException("Аргумент слишком длинный: ${raw.take(24)}…"))
            }
            if (raw.any { it == '\u0000' || it == '\r' || it == '\n' }) {
                return Result.failure(IllegalArgumentException("Недопустимые символы в аргументах"))
            }

            if (!raw.startsWith("-")) {
                i++
                continue
            }

            // Negative numbers (for example `--fake -1`) are option values, not
            // flags. Only accept them directly after a known flag, and never for
            // file-value flags, which require inline ':data'.
            if (raw.length > 1 && raw[1].isDigit()) {
                if (i == 0) {
                    return Result.failure(IllegalArgumentException("Значение без флага: $raw"))
                }
                val previous = args[i - 1].substringBefore('=')
                if (previous in FILE_VALUE_FLAGS) {
                    return Result.failure(
                        IllegalArgumentException("Флаг $previous принимает только inline-данные через ':'")
                    )
                }
                if (previous !in KNOWN_FLAGS) {
                    return Result.failure(IllegalArgumentException("Неизвестный флаг: $raw"))
                }
                i++
                continue
            }

            val isLong = raw.startsWith("--")
            // getopt only treats '=' as a separator for long options. For a
            // short option the whole remainder is the value, so `-H=:/x`
            // would reach the process as "=:/x" instead of ":data".
            if (!isLong && raw.contains('=')) {
                return Result.failure(
                    IllegalArgumentException("Короткие флаги не принимают '='; используйте ':данные'")
                )
            }

            val flag = raw.substringBefore('=')
            val inlineValue = if (raw.contains('=')) raw.substringAfter('=') else null

            if (flag in FORBIDDEN_FLAGS) {
                return Result.failure(IllegalArgumentException("Флаг $flag запрещён: приложение задаёт его само"))
            }
            if (flag !in KNOWN_FLAGS) {
                return Result.failure(IllegalArgumentException("Неизвестный флаг: $flag"))
            }

            if (flag in FILE_VALUE_FLAGS) {
                val value = inlineValue ?: args.getOrNull(i + 1)
                if (value == null) {
                    return Result.failure(IllegalArgumentException("Флаг $flag требует значение"))
                }
                if (!value.startsWith(":")) {
                    return Result.failure(
                        IllegalArgumentException("Флаг $flag принимает только inline-данные через ':'")
                    )
                }
            }

            // Skip an inline value, otherwise let the next token be the value.
            i++
        }
        return Result.success(args)
    }

    /** Short human readable summary used in logs. */
    fun describe(args: List<String>): String = args.joinToString(" ")
}
