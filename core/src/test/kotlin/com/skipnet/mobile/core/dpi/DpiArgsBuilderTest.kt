package com.skipnet.mobile.core.dpi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DpiArgsBuilderTest {

    @Test
    fun `built args always bind loopback and requested port`() {
        val args = DpiArgsBuilder.build(DpiPreset.SOFT, port = 12345).getOrThrow()
        val i = args.indexOf("-i")
        val p = args.indexOf("-p")
        assertEquals("127.0.0.1", args[i + 1])
        assertEquals("12345", args[p + 1])
    }

    @Test
    fun `preset args are included`() {
        val args = DpiArgsBuilder.build(DpiPreset.BALANCED, port = 1080).getOrThrow()
        assertTrue(args.contains("--split"))
        assertTrue(args.contains("--disorder"))
        assertTrue(args.contains("--fake"))
        assertTrue(args.contains("--ttl"))
    }

    @Test
    fun `custom args replace preset args`() {
        val args = DpiArgsBuilder.build(
            preset = DpiPreset.SOFT,
            customArgs = listOf("--split", "2"),
            useCustomArgs = true,
            port = 1080,
        ).getOrThrow()
        assertTrue(args.contains("2"))
        assertTrue(!args.contains("--disorder"))
    }

    @Test
    fun `invalid port is rejected`() {
        assertTrue(DpiArgsBuilder.build(DpiPreset.SOFT, port = 0).isFailure)
        assertTrue(DpiArgsBuilder.build(DpiPreset.SOFT, port = 70000).isFailure)
    }

    @Test
    fun `forbidden listener and daemon flags are rejected`() {
        for (flag in listOf("-i", "--ip", "-p", "--port", "-D", "--daemon", "-P", "--protect-path")) {
            val result = DpiArgsBuilder.build(
                preset = DpiPreset.SOFT,
                customArgs = listOf(flag, "0.0.0.0"),
                useCustomArgs = true,
                port = 1080,
            )
            assertTrue(result.isFailure, "expected $flag to be rejected")
        }
    }

    @Test
    fun `forbidden flags inside inline values are rejected`() {
        for (flag in listOf("--ip=0.0.0.0", "--port=1080", "--daemon=true")) {
            val result = DpiArgsBuilder.build(
                preset = DpiPreset.SOFT,
                customArgs = listOf(flag),
                useCustomArgs = true,
                port = 1080,
            )
            assertTrue(result.isFailure, "expected $flag to be rejected")
        }
    }

    @Test
    fun `file based options are rejected`() {
        for (args in listOf(
            listOf("--fake-data", "/etc/passwd"),
            listOf("--hosts", "hosts.txt"),
            listOf("--ipset", "C:\\secret.txt"),
            listOf("--fake-data=../x"),
        )) {
            val result = DpiArgsBuilder.build(
                preset = DpiPreset.SOFT,
                customArgs = args,
                useCustomArgs = true,
                port = 1080,
            )
            assertTrue(result.isFailure, "expected $args to be rejected")
        }
    }

    @Test
    fun `short options with equals are rejected`() {
        for (token in listOf("-H=:/x", "-l=:/x", "-j=:/x", "-s=1")) {
            val result = DpiArgsBuilder.build(
                preset = DpiPreset.SOFT,
                customArgs = listOf(token),
                useCustomArgs = true,
                port = 1080,
            )
            assertTrue(result.isFailure, "expected $token to be rejected")
        }
    }

    @Test
    fun `all sensitive flags are rejected`() {
        for (flag in listOf(
            "-I", "--conn-ip", "-n", "--fake-sni",
            "-E", "--transparent", "-C", "--connect-to",
        )) {
            val result = DpiArgsBuilder.build(
                preset = DpiPreset.SOFT,
                customArgs = listOf(flag, "1"),
                useCustomArgs = true,
                port = 1080,
            )
            assertTrue(result.isFailure, "expected $flag to be rejected")
        }
    }

    @Test
    fun `negative numeric values are accepted`() {
        val result = DpiArgsBuilder.build(
            preset = DpiPreset.SOFT,
            customArgs = listOf("--fake", "-1"),
            useCustomArgs = true,
            port = 1080,
        )
        assertTrue(result.isSuccess)
    }

    @Test
    fun `negative file values are still rejected`() {
        val result = DpiArgsBuilder.build(
            preset = DpiPreset.SOFT,
            customArgs = listOf("-H", "-1file"),
            useCustomArgs = true,
            port = 1080,
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun `all preset position arguments are valid for byedpi`() {
        // Mirrors parse_offset(): offset[:repeats[:skip]][+flag1[flag2]]
        val grammar = Regex("""^-?\d+(:\d+){0,2}(\+[shn][emrs]?)?$""")
        for (preset in DpiPreset.entries) {
            preset.args.forEachIndexed { index, token ->
                if (token in setOf("--split", "--disorder", "--fake")) {
                    val value = preset.args[index + 1]
                    assertTrue(
                        grammar.matches(value),
                        "invalid position '$value' in ${preset.id}",
                    )
                }
            }
        }
    }

    @Test
    fun `inline fake data is allowed`() {
        val result = DpiArgsBuilder.build(
            preset = DpiPreset.SOFT,
            customArgs = listOf("--fake-data", ":\\x16\\x03\\x01hello"),
            useCustomArgs = true,
            port = 1080,
        )
        assertTrue(result.isSuccess)
    }

    @Test
    fun `unknown flags are rejected`() {
        val result = DpiArgsBuilder.build(
            preset = DpiPreset.SOFT,
            customArgs = listOf("--totally-unknown", "1"),
            useCustomArgs = true,
            port = 1080,
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun `empty custom list is rejected`() {
        val result = DpiArgsBuilder.build(
            preset = DpiPreset.SOFT,
            customArgs = emptyList(),
            useCustomArgs = true,
            port = 1080,
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun `too many arguments are rejected`() {
        val result = DpiArgsBuilder.build(
            preset = DpiPreset.SOFT,
            customArgs = List(100) { "1" },
            useCustomArgs = true,
            port = 1080,
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun `control characters are rejected`() {
        val result = DpiArgsBuilder.build(
            preset = DpiPreset.SOFT,
            customArgs = listOf("--split", "1\n--daemon"),
            useCustomArgs = true,
            port = 1080,
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun `preset lookup falls back to default`() {
        assertEquals(DpiPreset.default, DpiPreset.fromId("unknown"))
        assertEquals(DpiPreset.AGGRESSIVE, DpiPreset.fromId("aggressive"))
    }
}
