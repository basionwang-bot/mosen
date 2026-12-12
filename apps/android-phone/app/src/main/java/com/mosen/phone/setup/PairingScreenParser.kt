package com.mosen.phone.setup

/**
 * Pure-Kotlin parser extracting the 6-digit Wireless Debugging pairing code and optional pairing
 * port from Android System Settings dialog text nodes.
 */
data class PairingDialogReading(
    val code: String?,
    val port: Int?,
    val looksLikePairingDialog: Boolean,
)

object PairingScreenParser {
    private val SIX_DIGITS = Regex("""(?<!\d)(\d{6})(?!\d)""")
    private val IPV4_PORT = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}:(\d{4,5})\b""")
    private val IPV6_PORT = Regex("""\]:(\d{4,5})\b""")

    private val dialogKeywords = listOf(
        "pairing code",
        "wi-fi pairing code",
        "pair with device",
        "配对码",
        "配對碼",
        "WLAN 配对码",
        "使用配对码",
        "IP 地址和端口",
        "IP address & port",
    )

    fun parse(texts: List<String>): PairingDialogReading {
        val cleaned = texts.map { it.trim() }.filter { it.isNotEmpty() }
        val looksLikeDialog = cleaned.any { line ->
            dialogKeywords.any { kw -> line.contains(kw, ignoreCase = true) }
        }
        if (!looksLikeDialog) {
            return PairingDialogReading(code = null, port = null, looksLikePairingDialog = false)
        }

        var foundPort: Int? = null
        for (line in cleaned) {
            val portStr = IPV4_PORT.find(line)?.groupValues?.getOrNull(1)
                ?: IPV6_PORT.find(line)?.groupValues?.getOrNull(1)
            val parsed = portStr?.toIntOrNull()?.takeIf { it in 1024..65535 }
            if (parsed != null) {
                foundPort = parsed
                break
            }
        }

        // Prefer standalone 6-digit text nodes (Android puts the code in its own large TextView).
        var foundCode: String? = cleaned.firstOrNull { line ->
            val compact = line.replace(" ", "").replace("-", "")
            compact.length == 6 && compact.all { it.isDigit() }
        }?.replace(" ", "")?.replace("-", "")

        if (foundCode == null) {
            for (line in cleaned) {
                // Skip IP:port lines so port numbers or octets are never mistaken for the code.
                if (IPV4_PORT.containsMatchIn(line) || IPV6_PORT.containsMatchIn(line)) continue
                val m = SIX_DIGITS.find(line)
                if (m != null) {
                    foundCode = m.groupValues[1]
                    break
                }
            }
        }

        return PairingDialogReading(
            code = foundCode,
            port = foundPort,
            looksLikePairingDialog = true,
        )
    }
}
