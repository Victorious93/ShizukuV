package ai.victorious.bridge.harness

/**
 * Parses the harness argument box: one `key=value` per line.
 *
 * Values are **strings by default**, because the service rejects a number where it expects a string
 * (`settings.put value=1` must stay `"1"`). Prefixes choose another type explicitly:
 *
 * | Prefix            | Becomes                                              |
 * |-------------------|------------------------------------------------------|
 * | `#123`            | `Long`                                               |
 * | `?true`/`?false`  | `Boolean`                                            |
 * | `@utf8:text`      | `ByteArray` of the UTF-8 text                        |
 * | `@hex:0aff`       | `ByteArray` from hex digits                          |
 * | `@fill:A:2048`    | `ByteArray` of 2048 bytes, each `A` (for size limits)|
 *
 * Inside a plain string value the literal text `\u0000` becomes a NUL character, so path-hardening
 * tests can send one. Blank lines are ignored; a later duplicate key wins.
 */
object ArgParser {
    /** Matches the SDK's `BundleCodec.MAX_BYTES`; larger values would be dropped before they reach the service. */
    const val MAX_FILL_BYTES = 2 * 1024 * 1024

    sealed class Result {
        data class Ok(val args: Map<String, Any>) : Result()
        data class Error(val message: String) : Result()
    }

    fun parse(text: String): Result {
        val out = LinkedHashMap<String, Any>()
        for ((index, raw) in text.lines().withIndex()) {
            val line = raw.trimEnd('\r')
            if (line.isBlank()) continue
            val eq = line.indexOf('=')
            if (eq <= 0) return Result.Error("line ${index + 1}: expected key=value")
            val key = line.substring(0, eq).trim()
            if (key.isEmpty() || key.any { it.isWhitespace() }) return Result.Error("line ${index + 1}: bad key")
            val value = parseValue(line.substring(eq + 1)) ?: return Result.Error("line ${index + 1}: bad value for '$key'")
            out[key] = value
        }
        return Result.Ok(out)
    }

    private fun parseValue(v: String): Any? = when {
        v.startsWith("#") -> v.substring(1).trim().toLongOrNull()
        v.startsWith("?") -> when (v.substring(1).trim()) { "true" -> true; "false" -> false; else -> null }
        v.startsWith("@utf8:") -> v.substring(6).toByteArray(Charsets.UTF_8)
        v.startsWith("@hex:") -> hex(v.substring(5).trim())
        v.startsWith("@fill:") -> fill(v.substring(6))
        else -> v.replace("\\u0000", "\u0000")
    }

    private fun hex(s: String): ByteArray? {
        if (s.length % 2 != 0 || s.any { Character.digit(it, 16) < 0 }) return null
        return ByteArray(s.length / 2) { ((Character.digit(s[it * 2], 16) shl 4) or Character.digit(s[it * 2 + 1], 16)).toByte() }
    }

    private fun fill(s: String): ByteArray? {
        val parts = s.split(':')
        if (parts.size != 2 || parts[0].length != 1) return null
        val n = parts[1].trim().toIntOrNull() ?: return null
        if (n < 0 || n > MAX_FILL_BYTES) return null
        return ByteArray(n) { parts[0][0].code.toByte() }
    }

    /** Roots field: split on newlines or commas, trim, drop blanks. */
    fun parseRoots(text: String): List<String> =
        text.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }
}
