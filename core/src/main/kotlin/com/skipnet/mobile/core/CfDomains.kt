package com.skipnet.mobile.core

/**
 * Decoded Cloudflare-proxied fallback domains from tg-ws-proxy v1.12.0.
 *
 * Upstream keeps a small encoded seed list and periodically refreshes it from
 * GitHub. On mobile we ship the seed list embedded so startup never depends on
 * GitHub being reachable; the settings screen can add user domains.
 *
 * This is a clean re-implementation of the decoding formula, not a copy of the
 * Android fork.
 */
internal object CfDomains {
    private const val SUFFIX = ".co.uk"

    private val SEEDS = listOf(
        "virkgj.com",
        "vmmzovy.com",
        "mkuosckvso.com",
        "zaewayzmplad.com",
        "twdmbzcm.com",
        "awzwsldi.com",
        "clngqrflngqin.com",
        "tjacxbqtj.com",
        "bxaxtxmrw.com",
        "dmohrsgmohcrwb.com",
        "vwbmtmoi.com",
        "khgrre.com",
        "ulihssf.com",
        "tmhqsdqmfpmk.com",
        "xwuwoqbm.com",
        "orgcnunpj.com",
        "zhkuldz.com",
        "zypoljnslxa.com",
        "efabnxaowuzs.com",
        "zaftuzsftqdq.com",
    )

    private val DOMAIN_RE = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    fun decoded(): List<String> = SEEDS.map(::decode) + KNOWN_GOOD

    /**
     * Parses the upstream `cfproxy-domains.txt` format: one encoded `.com`
     * entry per line, `#` comments allowed. Plain domains are accepted as-is.
     */
    fun parse(text: String): List<String> = text
        .lineSequence()
        .map { it.substringBefore('#').trim().lowercase() }
        .filter { it.isNotEmpty() }
        .mapNotNull(::decodeLine)
        .distinct()
        .toList()

    private fun decodeLine(line: String): String? {
        if (!DOMAIN_RE.matches(line)) return null
        return if (line.endsWith(".com")) decode(line) else line
    }

    /**
     * Fronting domains verified to answer `101 Switching Protocols` for the
     * `kws{dc}` subdomains. Kept as a small static set because the upstream
     * GitHub refresh list may be stale and is not reachable on blocked networks.
     */
    private val KNOWN_GOOD = listOf(
        "pclead.co.uk",
        "offshor.co.uk",
        "cakeisalie.co.uk",
    )

    private fun decode(encoded: String): String {
        if (!encoded.endsWith(".com")) return encoded
        val payload = encoded.dropLast(4)
        val alphaCount = payload.count { it.isLetter() }
        val out = StringBuilder(payload.length + SUFFIX.length)
        for (ch in payload) {
            if (!ch.isLetter()) {
                out.append(ch)
                continue
            }
            val lower = ch in 'a'..'z'
            val base = if (lower) 'a'.code else 'A'.code
            val shifted = ((ch.code - base - alphaCount) % 26 + 26) % 26
            out.append((base + shifted).toChar())
        }
        return out.append(SUFFIX).toString()
    }
}
