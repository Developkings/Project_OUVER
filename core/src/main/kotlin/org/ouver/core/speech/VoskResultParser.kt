package org.ouver.core.speech

/**
 * Reads the text out of the engine's JSON results, for example `{"partial" : "one two"}` or
 * `{"text" : "one two"}`. Only one string field is needed, so a full JSON library would be dead weight.
 */
object VoskResultParser {

    /** The text of a partial result, or "" when there is none. */
    fun partial(json: String): String = stringField(json, "partial")

    /** The text of a final result, or "" when there is none. */
    fun text(json: String): String = stringField(json, "text")

    /**
     * The speaker vector of a final result (`"spk" : [ … ]`), or null when there is none, it is
     * malformed, or it was made from fewer than [minFrames] frames (`"spk_frames"`): a short sentence
     * gives an unreliable vector, and no label is better than a guessed one.
     */
    fun voice(json: String, minFrames: Int): FloatArray? {
        val frames = numberField(json, "spk_frames")?.toInt() ?: return null
        if (frames < minFrames) return null
        val at = fieldValueStart(json, "spk") ?: return null
        if (json[at] != '[') return null
        val end = json.indexOf(']', at)
        if (end < 0) return null
        val parts = json.substring(at + 1, end).split(',')
        val out = FloatArray(parts.size)
        for (i in parts.indices) out[i] = parts[i].trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        return out.takeIf { it.isNotEmpty() }
    }

    /** Value of the top-level number field [key], or null. */
    private fun numberField(json: String, key: String): Double? {
        val at = fieldValueStart(json, key) ?: return null
        var end = at
        while (end < json.length && (json[end].isDigit() || json[end] in "+-.eE")) end++
        return json.substring(at, end).toDoubleOrNull()
    }

    /** Index of the first character of [key]'s value, or null when the field is missing. */
    private fun fieldValueStart(json: String, key: String): Int? {
        val token = "\"" + key + "\""
        var from = 0
        while (true) {
            val at = json.indexOf(token, from)
            if (at < 0) return null
            val i = skipSpace(json, at + token.length)
            if (i < json.length && json[i] == ':') {
                val v = skipSpace(json, i + 1)
                return if (v < json.length) v else null
            }
            from = at + token.length
        }
    }

    /** Value of the top-level string field [key], or "" if it is missing or not a string. */
    fun stringField(json: String, key: String): String {
        val token = "\"" + key + "\""
        var from = 0
        while (true) {
            val at = json.indexOf(token, from)
            if (at < 0) return ""
            var i = skipSpace(json, at + token.length)
            if (i < json.length && json[i] == ':') {
                i = skipSpace(json, i + 1)
                if (i < json.length && json[i] == '"') return readString(json, i + 1) ?: ""
                return ""
            }
            from = at + token.length
        }
    }

    private fun skipSpace(s: String, start: Int): Int {
        var i = start
        while (i < s.length && s[i].isWhitespace()) i++
        return i
    }

    /** Reads a JSON string body starting after its opening quote. Returns null if it never closes. */
    private fun readString(s: String, start: Int): String? {
        val out = StringBuilder()
        var i = start
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> return out.toString()
                c == '\\' && i + 1 < s.length -> {
                    val e = s[i + 1]
                    when (e) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'u' -> {
                            if (i + 5 >= s.length) return null
                            val code = s.substring(i + 2, i + 6).toIntOrNull(16) ?: return null
                            out.append(code.toChar())
                            i += 4
                        }
                        else -> out.append(e) // \" \\ \/
                    }
                    i += 2
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return null
    }
}
