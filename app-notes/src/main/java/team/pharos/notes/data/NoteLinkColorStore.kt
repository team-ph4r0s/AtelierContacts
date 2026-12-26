package team.pharos.notes.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import team.pharos.notes.core.DEFAULT_LINK_TAG_COLORS
import team.pharos.notes.core.NoteEdgeStyle
import team.pharos.notes.core.NoteLinkColorMode
import team.pharos.notes.core.NoteLinkColorState
import team.pharos.notes.core.normalizeLinkTag
import team.pharos.notes.core.sanitizeRelationLabel

/**
 * Persists graph edge styles, per-tag colors, and color mode in SharedPreferences,
 * exposing a reactive [StateFlow] and a bounded pure-Kotlin JSON snapshot codec.
 */
class NoteLinkColorStore internal constructor(
    private val prefs: SharedPreferences,
) {
    private val lock = Any()
    private val _state = MutableStateFlow(readStateFromPrefs())
    val state: StateFlow<NoteLinkColorState> = _state.asStateFlow()

    fun currentState(): NoteLinkColorState = _state.value

    fun reloadFromPrefs() {
        val loaded = synchronized(lock) { readStateFromPrefs() }
        _state.value = loaded
    }

    fun setMode(mode: NoteLinkColorMode) {
        updateState { current ->
            if (current.mode == mode) current else current.copy(mode = mode)
        }
    }

    fun setEdgeStyle(edgeKey: String, colorArgb: Int, relationLabel: String) {
        val trimmedKey = edgeKey.trim()
        if (trimmedKey.isEmpty() || trimmedKey.length > MAX_KEY_LENGTH) return
        val cleanLabel = sanitizeRelationLabel(relationLabel)
        val style = NoteEdgeStyle(colorArgb = colorArgb, relationLabel = cleanLabel)
        updateState { current ->
            val nextEdges = LinkedHashMap(current.edgeStyles)
            if (style.isEmpty) {
                nextEdges.remove(trimmedKey)
            } else {
                if (trimmedKey !in nextEdges && nextEdges.size >= MAX_EDGE_STYLES) {
                    return@updateState current
                }
                nextEdges[trimmedKey] = style
            }
            current.copy(edgeStyles = nextEdges)
        }
    }

    fun resetEdgeStyle(vararg edgeKeys: String) {
        val targets = edgeKeys.mapNotNull { it.trim().takeIf(String::isNotEmpty) }.toSet()
        if (targets.isEmpty()) return
        updateState { current ->
            if (targets.none { it in current.edgeStyles }) {
                current
            } else {
                current.copy(edgeStyles = current.edgeStyles.filterKeys { it !in targets })
            }
        }
    }

    fun setTagColor(tag: String, colorArgb: Int) {
        val normalized = normalizeLinkTag(tag)
        if (normalized.isEmpty() || normalized.length > MAX_TAG_LENGTH) return
        updateState { current ->
            val nextTags = LinkedHashMap(current.tagColors)
            if (colorArgb == 0) {
                nextTags.remove(normalized)
            } else {
                if (normalized !in nextTags && nextTags.size >= MAX_TAG_COLORS) {
                    return@updateState current
                }
                nextTags[normalized] = colorArgb
            }
            current.copy(tagColors = nextTags)
        }
    }

    fun resetTagColor(tag: String) {
        val normalized = normalizeLinkTag(tag)
        if (normalized.isEmpty()) return
        updateState { current ->
            if (normalized !in current.tagColors) {
                current
            } else {
                current.copy(tagColors = current.tagColors.filterKeys { it != normalized })
            }
        }
    }

    /**
     * Applies default colors for known suite tags (`contact`, `call`, `sms`, `event`)
     * only when the user has not already assigned a custom color to that tag.
     */
    fun ensureDefaultTagColors(tags: Collection<String>) {
        if (tags.isEmpty()) return
        updateState { current ->
            var nextTags: LinkedHashMap<String, Int>? = null
            for (raw in tags) {
                val normalized = normalizeLinkTag(raw)
                val defaultColor = DEFAULT_LINK_TAG_COLORS[normalized] ?: continue
                if (normalized in current.tagColors) continue
                if (nextTags == null) {
                    nextTags = LinkedHashMap(current.tagColors)
                }
                if (nextTags.size < MAX_TAG_COLORS) {
                    nextTags[normalized] = defaultColor
                }
            }
            if (nextTags == null) current else current.copy(tagColors = nextTags)
        }
    }

    fun exportSnapshotJson(): String {
        val snapshot = synchronized(lock) { _state.value }
        return if (snapshot.isDefault) "" else encodeSnapshotJson(snapshot)
    }

    fun importSnapshotJson(json: String): Boolean {
        val parsed = decodeSnapshotJson(json) ?: return false
        synchronized(lock) {
            persistStateLocked(parsed)
            _state.value = parsed
        }
        return true
    }

    private fun updateState(transform: (NoteLinkColorState) -> NoteLinkColorState) {
        val updated = synchronized(lock) {
            val current = _state.value
            val next = transform(current)
            if (next != current) {
                persistStateLocked(next)
                _state.value = next
            }
            next
        }
        if (_state.value != updated) {
            _state.value = updated
        }
    }

    private fun readStateFromPrefs(): NoteLinkColorState {
        val raw = prefs.getString(KEY_SNAPSHOT_JSON, null)
        if (!raw.isNullOrBlank()) {
            decodeSnapshotJson(raw)?.let { return it }
        }
        val mode = NoteLinkColorMode.fromNameOrDefault(prefs.getString(KEY_MODE, null))
        return NoteLinkColorState(mode = mode)
    }

    private fun persistStateLocked(state: NoteLinkColorState) {
        val encoded = if (state.isDefault) "" else encodeSnapshotJson(state)
        prefs.edit {
            putString(KEY_MODE, state.mode.name)
            if (encoded.isEmpty()) {
                remove(KEY_SNAPSHOT_JSON)
            } else {
                putString(KEY_SNAPSHOT_JSON, encoded)
            }
        }
    }

    companion object {
        const val PREFS_NAME: String = "pharos_notes_link_colors"
        const val MAX_SNAPSHOT_JSON_BYTES: Int = 64 * 1024

        private const val KEY_MODE: String = "color_mode"
        private const val KEY_SNAPSHOT_JSON: String = "snapshot_json"
        private const val MAX_EDGE_STYLES: Int = 1_000
        private const val MAX_TAG_COLORS: Int = 200
        private const val MAX_KEY_LENGTH: Int = 512
        private const val MAX_TAG_LENGTH: Int = 96

        @Volatile
        private var instance: NoteLinkColorStore? = null

        fun getInstance(context: Context): NoteLinkColorStore {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: NoteLinkColorStore(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ).also { instance = it }
            }
        }

        internal fun encodeSnapshotJson(state: NoteLinkColorState): String {
            val sb = StringBuilder(256)
            sb.append("{\"v\":1,\"mode\":")
            appendJsonString(sb, state.mode.name)
            sb.append(",\"edges\":{")
            val sortedEdges = state.edgeStyles.entries
                .filter { (key, style) ->
                    key.isNotBlank() && key.length <= MAX_KEY_LENGTH && !style.isEmpty
                }
                .sortedBy { it.key }
                .take(MAX_EDGE_STYLES)
            sortedEdges.forEachIndexed { index, (key, style) ->
                if (index > 0) sb.append(',')
                appendJsonString(sb, key)
                sb.append(":{\"c\":")
                sb.append(style.colorArgb)
                if (style.relationLabel.isNotBlank()) {
                    sb.append(",\"l\":")
                    appendJsonString(sb, sanitizeRelationLabel(style.relationLabel))
                }
                sb.append('}')
            }
            sb.append("},\"tags\":{")
            val sortedTags = state.tagColors.entries
                .filter { (tag, color) ->
                    val normalized = normalizeLinkTag(tag)
                    normalized.isNotEmpty() && normalized.length <= MAX_TAG_LENGTH && color != 0
                }
                .sortedBy { it.key }
                .take(MAX_TAG_COLORS)
            sortedTags.forEachIndexed { index, (tag, color) ->
                if (index > 0) sb.append(',')
                appendJsonString(sb, normalizeLinkTag(tag))
                sb.append(':')
                sb.append(color)
            }
            sb.append("}}")
            val result = sb.toString()
            return if (result.toByteArray(StandardCharsets.UTF_8).size <= MAX_SNAPSHOT_JSON_BYTES) {
                result
            } else {
                ""
            }
        }

        internal fun decodeSnapshotJson(json: String): NoteLinkColorState? {
            if (json.isBlank()) return null
            if (json.toByteArray(StandardCharsets.UTF_8).size > MAX_SNAPSHOT_JSON_BYTES) return null
            val parser = BoundedJsonParser(json)
            return try {
                val root = parser.parseObject()
                if (!parser.isAtEnd()) return null
                val version = root["v"] as? Long ?: 1L
                if (version != 1L) return null
                val mode = NoteLinkColorMode.fromNameOrDefault(root["mode"] as? String)

                val edgeStyles = LinkedHashMap<String, NoteEdgeStyle>()
                val rawEdges = root["edges"]
                if (rawEdges is Map<*, *>) {
                    for ((k, v) in rawEdges) {
                        if (edgeStyles.size >= MAX_EDGE_STYLES) break
                        val key = (k as? String)?.trim()?.takeIf {
                            it.isNotEmpty() && it.length <= MAX_KEY_LENGTH
                        } ?: continue
                        val obj = v as? Map<*, *> ?: continue
                        val colorLong = obj["c"] as? Long ?: 0L
                        val colorArgb = colorLong.toInt()
                        val label = sanitizeRelationLabel((obj["l"] as? String).orEmpty())
                        val style = NoteEdgeStyle(colorArgb = colorArgb, relationLabel = label)
                        if (!style.isEmpty) {
                            edgeStyles[key] = style
                        }
                    }
                }

                val tagColors = LinkedHashMap<String, Int>()
                val rawTags = root["tags"]
                if (rawTags is Map<*, *>) {
                    for ((k, v) in rawTags) {
                        if (tagColors.size >= MAX_TAG_COLORS) break
                        val rawTag = k as? String ?: continue
                        val tag = normalizeLinkTag(rawTag).takeIf {
                            it.isNotEmpty() && it.length <= MAX_TAG_LENGTH
                        } ?: continue
                        val colorLong = v as? Long ?: continue
                        val colorArgb = colorLong.toInt()
                        if (colorArgb != 0) {
                            tagColors[tag] = colorArgb
                        }
                    }
                }

                NoteLinkColorState(
                    mode = mode,
                    edgeStyles = edgeStyles,
                    tagColors = tagColors,
                )
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        private fun appendJsonString(out: StringBuilder, value: String) {
            out.append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> out.append("\\\"")
                    '\\' -> out.append("\\\\")
                    '\b' -> out.append("\\b")
                    '\u000C' -> out.append("\\f")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    else -> if (ch < ' ') {
                        out.append("\\u")
                        out.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        out.append(ch)
                    }
                }
            }
            out.append('"')
        }
    }
}

private class BoundedJsonParser(private val input: String) {
    private var pos = 0

    fun isAtEnd(): Boolean {
        skipWhitespace()
        return pos >= input.length
    }

    fun parseObject(): Map<String, Any?> {
        skipWhitespace()
        expect('{')
        val result = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (peek() == '}') {
            pos++
            return result
        }
        while (true) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            expect(':')
            skipWhitespace()
            val value = parseValue(depth = 1)
            result[key] = value
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return result
                }
                else -> throw IllegalArgumentException("Expected ',' or '}'")
            }
        }
    }

    private fun parseValue(depth: Int): Any? {
        if (depth > MAX_DEPTH) throw IllegalArgumentException("JSON too deeply nested")
        return when (peek()) {
            '{' -> parseObjectAtDepth(depth)
            '"' -> parseString()
            '-', in '0'..'9' -> parseLong()
            't' -> parseLiteral("true", true)
            'f' -> parseLiteral("false", false)
            'n' -> parseLiteral("null", null)
            else -> throw IllegalArgumentException("Unexpected JSON token")
        }
    }

    private fun parseObjectAtDepth(depth: Int): Map<String, Any?> {
        expect('{')
        val result = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (peek() == '}') {
            pos++
            return result
        }
        while (true) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            expect(':')
            skipWhitespace()
            result[key] = parseValue(depth + 1)
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return result
                }
                else -> throw IllegalArgumentException("Expected ',' or '}'")
            }
        }
    }

    private fun parseString(): String {
        expect('"')
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            if (ch == '"') return sb.toString()
            if (ch == '\\') {
                if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
                val esc = input[pos++]
                when (esc) {
                    '"', '\\', '/' -> sb.append(esc)
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (pos + 4 > input.length) throw IllegalArgumentException("Invalid unicode escape")
                        val hex = input.substring(pos, pos + 4)
                        val code = hex.toIntOrNull(16)
                            ?: throw IllegalArgumentException("Invalid unicode escape")
                        sb.append(code.toChar())
                        pos += 4
                    }
                    else -> throw IllegalArgumentException("Invalid escape character")
                }
            } else {
                sb.append(ch)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun parseLong(): Long {
        val start = pos
        if (peek() == '-') pos++
        val digitsStart = pos
        while (pos < input.length && input[pos] in '0'..'9') {
            pos++
        }
        if (pos == digitsStart) throw IllegalArgumentException("Invalid integer")
        return input.substring(start, pos).toLongOrNull()
            ?: throw IllegalArgumentException("Integer out of range")
    }

    private fun parseLiteral(literal: String, value: Any?): Any? {
        if (!input.startsWith(literal, startIndex = pos)) {
            throw IllegalArgumentException("Unexpected literal")
        }
        pos += literal.length
        return value
    }

    private fun expect(expected: Char) {
        if (peek() != expected) throw IllegalArgumentException("Expected '$expected'")
        pos++
    }

    private fun peek(): Char = if (pos < input.length) input[pos] else '\u0000'

    private fun skipWhitespace() {
        while (pos < input.length) {
            when (input[pos]) {
                ' ', '\t', '\r', '\n' -> pos++
                else -> return
            }
        }
    }

    private companion object {
        const val MAX_DEPTH = 4
    }
}
