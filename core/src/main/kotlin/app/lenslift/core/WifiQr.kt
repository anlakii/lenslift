package app.lenslift.core

/** Wi-Fi connection details read from the QR code a camera shows. */
data class WifiCredentials(val ssid: String, val password: String, val camera: String = "")

/**
 * Parses the QR code a Sony camera shows on its Send to Smartphone screen,
 * e.g. `W01:S:AbCd;P:xxxxxxxx;C:ILCE-6600;M:0123456789AB;`, where the SSID
 * is DIRECT-AbCd:ILCE-6600. The standard `WIFI:S:…;T:WPA;P:…;;` format is
 * accepted too. Returns null for anything else.
 */
fun parseWifiQr(text: String): WifiCredentials? {
    val t = text.trim()
    return when {
        Regex("^W\\d\\d:", RegexOption.IGNORE_CASE).containsMatchIn(t) -> {
            val f = fields(t.substring(4))
            val s = f["S"]?.takeIf { it.isNotEmpty() } ?: return null
            val cam = f["C"] ?: ""
            val ssid = when {
                s.startsWith("DIRECT-", ignoreCase = true) -> s
                cam.isNotEmpty() -> "DIRECT-$s:$cam"
                else -> "DIRECT-$s"
            }
            WifiCredentials(ssid, f["P"] ?: "", cam)
        }
        t.startsWith("WIFI:", ignoreCase = true) -> {
            val f = fields(t.substring(5))
            val s = f["S"]?.takeIf { it.isNotEmpty() } ?: return null
            WifiCredentials(s, f["P"] ?: "")
        }
        else -> null
    }
}

/** `K:value;K:value;` with backslash escapes, as in Wi-Fi QR codes. */
private fun fields(s: String): Map<String, String> {
    val out = HashMap<String, String>()
    var key: String? = null
    val cur = StringBuilder()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        when {
            c == '\\' && i + 1 < s.length -> { cur.append(s[i + 1]); i++ }
            c == ':' && key == null -> { key = cur.toString().uppercase(); cur.clear() }
            c == ';' -> {
                if (key != null) out.putIfAbsent(key, cur.toString())
                key = null
                cur.clear()
            }
            else -> cur.append(c)
        }
        i++
    }
    if (key != null) out.putIfAbsent(key, cur.toString())
    return out
}
