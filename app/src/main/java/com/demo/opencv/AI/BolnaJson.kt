package com.demo.opencv.AI

import java.util.Locale

/**
 * A small JSON reader and writer for the Bolna client. Android's org.json is stubbed out in JVM unit
 * tests, so the payloads and parsers are built on this instead; it handles the full RFC 8259 grammar.
 * Objects read as [Map] (insertion ordered), arrays as [List], numbers as [Long] or [Double].
 */
object BolnaJson {

    class ParseException(message: String) : Exception(message)

    @JvmStatic
    fun parse(text: String): Any? {
        val reader = Reader(text)
        reader.skipWhitespace()
        val value = reader.readValue()
        reader.skipWhitespace()
        if (!reader.atEnd()) throw ParseException("Trailing characters at ${reader.pos}")
        return value
    }

    /** The parsed object, or null when [text] is empty, malformed or not an object. */
    @JvmStatic
    fun parseObject(text: String?): Map<String, Any?>? {
        if (text.isNullOrBlank()) return null
        return try {
            @Suppress("UNCHECKED_CAST")
            parse(text) as? Map<String, Any?>
        } catch (e: ParseException) {
            null
        }
    }

    @JvmStatic
    fun write(value: Any?): String = StringBuilder().also { append(it, value) }.toString()

    private fun append(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is String -> quote(sb, value)
            is Boolean -> sb.append(value)
            is Double -> sb.append(if (value.isFinite()) formatDouble(value) else "null")
            is Float -> append(sb, value.toDouble())
            is Number -> sb.append(value.toLong())
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    quote(sb, k.toString())
                    sb.append(':')
                    append(sb, v)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (v in value) {
                    if (!first) sb.append(',')
                    first = false
                    append(sb, v)
                }
                sb.append(']')
            }
            is Array<*> -> append(sb, value.asList())
            else -> quote(sb, value.toString())
        }
    }

    private fun formatDouble(d: Double): String =
        if (d == Math.floor(d) && Math.abs(d) < 1e15) String.format(Locale.US, "%.1f", d) else d.toString()

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) sb.append(String.format(Locale.US, "\\u%04x", ch.code)) else sb.append(ch)
            }
        }
        sb.append('"')
    }

    private class Reader(val s: String) {
        var pos = 0

        fun atEnd() = pos >= s.length

        fun skipWhitespace() {
            while (pos < s.length && s[pos].let { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) pos++
        }

        fun readValue(): Any? {
            if (atEnd()) throw ParseException("Unexpected end of input")
            return when (val c = s[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) readNumber() else throw ParseException("Unexpected '$c' at $pos")
            }
        }

        private fun literal(word: String, value: Any?): Any? {
            if (!s.startsWith(word, pos)) throw ParseException("Expected $word at $pos")
            pos += word.length
            return value
        }

        private fun readObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            pos++ // {
            skipWhitespace()
            if (peek() == '}') { pos++; return map }
            while (true) {
                skipWhitespace()
                if (peek() != '"') throw ParseException("Expected key at $pos")
                val key = readString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                map[key] = readValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> throw ParseException("Expected , or } at $pos")
                }
            }
        }

        private fun readArray(): List<Any?> {
            val list = ArrayList<Any?>()
            pos++ // [
            skipWhitespace()
            if (peek() == ']') { pos++; return list }
            while (true) {
                skipWhitespace()
                list.add(readValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> throw ParseException("Expected , or ] at $pos")
                }
            }
        }

        private fun readString(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) break
                        when (val e = s[pos++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw ParseException("Bad unicode escape at $pos")
                                val code = s.substring(pos, pos + 4).toIntOrNull(16)
                                    ?: throw ParseException("Bad unicode escape at $pos")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw ParseException("Bad escape \\$e at $pos")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw ParseException("Unterminated string")
        }

        private fun readNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] in ".eE+-")) pos++
            val token = s.substring(start, pos)
            return if (token.any { it == '.' || it == 'e' || it == 'E' }) {
                token.toDoubleOrNull() ?: throw ParseException("Bad number $token")
            } else {
                token.toLongOrNull() ?: token.toDoubleOrNull() ?: throw ParseException("Bad number $token")
            }
        }

        private fun peek(): Char = if (pos < s.length) s[pos] else '\u0000'

        private fun expect(c: Char) {
            if (peek() != c) throw ParseException("Expected '$c' at $pos")
            pos++
        }
    }
}

/** Typed reads over a parsed JSON object. */
internal fun Map<String, Any?>.str(key: String): String? = when (val v = this[key]) {
    null -> null
    is String -> v
    is Number, is Boolean -> v.toString()
    else -> null
}

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.obj(key: String): Map<String, Any?>? = this[key] as? Map<String, Any?>

@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.list(key: String): List<Any?>? = this[key] as? List<Any?>
