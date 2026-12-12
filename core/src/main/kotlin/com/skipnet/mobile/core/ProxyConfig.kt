package com.skipnet.mobile.core

/**
 * Immutable configuration for the local MTProto -> WebSocket bridge.
 *
 * The defaults intentionally mirror the desktop tg-ws-proxy v1.12.0 defaults
 * where they make sense on Android.
 */
data class ProxyConfig(
    val host: String = "127.0.0.1",
    val port: Int = 1443,
    val secretHex: String,
    val dcRedirects: Map<Int, String> = DEFAULT_DC_REDIRECTS,
    val fallbackCf: Boolean = true,
    val fallbackTcp: Boolean = true,
    val cfDomains: List<String> = DEFAULT_CF_DOMAINS,
    val cfWorkerDomains: List<String> = emptyList(),
    val poolSize: Int = 4,
    val connectTimeoutMs: Int = 10_000,
    val debugLogs: Boolean = false,
) {
    init {
        require(host.isNotBlank()) { "host must not be blank" }
        require(port in 1..65535) { "port must be in 1..65535" }
        require(secretHex.length == 32 && secretHex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            "secret must be exactly 32 hex characters"
        }
        require(connectTimeoutMs in 1_000..60_000) { "connectTimeoutMs must be in 1000..60000" }
        require(poolSize in 0..16) { "poolSize must be in 0..16" }
    }

    fun secretBytes(): ByteArray = secretHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    fun endpoint(): String = "$host:$port"

    fun telegramLink(): String = "tg://proxy?server=$host&port=$port&secret=dd${secretHex.lowercase()}"

    /** Same link with the secret redacted, safe for logs and screenshots. */
    fun telegramLinkMasked(): String =
        "tg://proxy?server=$host&port=$port&secret=dd${secretHex.take(4).lowercase()}…"

    companion object {
        val DEFAULT_DC_REDIRECTS: Map<Int, String> = mapOf(
            2 to "149.154.167.220",
            4 to "149.154.167.220",
        )

        val DC_DEFAULT_IPS: Map<Int, String> = mapOf(
            1 to "149.154.175.50",
            2 to "149.154.167.51",
            3 to "149.154.175.100",
            4 to "149.154.167.91",
            5 to "149.154.171.5",
            203 to "91.105.192.100",
        )

        val DEFAULT_CF_DOMAINS: List<String> = CfDomains.decoded()

        /**
         * Secrets from earlier `tg://proxy` links that Telegram may still have
         * stored. Accepted in addition to the configured one so a stale link
         * does not cause an endless handshake-error loop.
         */
        val LEGACY_SECRETS: List<String> = listOf(
            "3e07c1a8042881c12e882cd32c1a7a80",
        )
    }
}
