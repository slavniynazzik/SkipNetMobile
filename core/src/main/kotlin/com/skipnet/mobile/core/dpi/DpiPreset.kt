package com.skipnet.mobile.core.dpi

/**
 * Built-in bypass profiles. Arguments are passed to `ciadpi` (byedpi) as a
 * plain list, never through a shell.
 *
 * Only well-known, non-destructive desync primitives are used. File based
 * options and listener overrides are applied by the app itself, not by the
 * profile.
 */
enum class DpiPreset(
    val id: String,
    val title: String,
    val description: String,
    val args: List<String>,
) {
    SOFT(
        id = "soft",
        title = "Мягкий",
        description = "Делит TLS ClientHello и меняет порядок сегментов. Минимум вмешательства.",
        args = listOf(
            "--split", "1",
            "--disorder", "1",
        ),
    ),
    BALANCED(
        id = "balanced",
        title = "Сбалансированный",
        description = "Split + disorder + fake-пакет с коротким TTL. Подходит большинству операторов.",
        args = listOf(
            "--split", "1",
            "--disorder", "1",
            "--fake", "1",
            "--ttl", "8",
            "--fake-offset", "1",
        ),
    ),
    AGGRESSIVE(
        id = "aggressive",
        title = "Агрессивный",
        description = "Усиленный split, fake-пакет с рандомизированным TLS и fake UDP.",
        args = listOf(
            "--split", "1+ne",
            "--disorder", "1+ne",
            "--fake", "1",
            "--ttl", "6",
            "--fake-offset", "1",
            "--fake-tls-mod", "rand",
            "--udp-fake", "1",
        ),
    ),
    ;

    companion object {
        val default: DpiPreset = BALANCED

        fun fromId(id: String?): DpiPreset = entries.firstOrNull { it.id == id } ?: default
    }
}
