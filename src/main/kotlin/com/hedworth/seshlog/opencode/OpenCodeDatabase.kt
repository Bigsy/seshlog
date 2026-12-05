package com.hedworth.seshlog.opencode

import com.hedworth.seshlog.claude.TranscriptParser
import com.hedworth.seshlog.claude.TranscriptTextExtractor
import com.hedworth.seshlog.copy.CopyContent
import com.hedworth.seshlog.model.Activity
import com.hedworth.seshlog.model.ConversationEntry
import com.hedworth.seshlog.model.ConversationLimits
import com.hedworth.seshlog.model.ConversationMessage
import com.hedworth.seshlog.model.Role
import java.nio.file.Path
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Instant
import org.sqlite.JDBC
import org.sqlite.SQLiteConfig

/**
 * Read-only access to opencode's SQLite database (`<data>/opencode.db`, WAL mode). Owns the JDBC
 * URL and every SQL statement so the provider stays readable and the queries are testable against
 * a fixture database.
 *
 * OpenCode 1 uses session/message/part. OpenCode 2 uses session_v2/session_message and keeps
 * assistant content inline or in session_part. A migrated database can contain both schemas.
 *
 * Connections are opened per call and closed: opencode may replace the file on upgrade, and WAL
 * mode lets a reader coexist with opencode writing. The database is never opened with
 * `immutable=1`, which would skip locking and risk inconsistent reads from a live file.
 */
class OpenCodeDatabase(private val file: Path) {

    data class SessionRow(
        val id: String,
        val directory: String,
        val title: String,
        val timeCreated: Long,
        val timeUpdated: Long,
        val v2Activity: ActivityState?,
    )

    /** Real prompts of a session: how many, and the first one reduced to a title line. */
    data class PromptStats(val promptCount: Int, val promptTitle: String?)

    /** Where the agent stands after its most recent message. */
    data class ActivityState(val activity: Activity, val since: Instant?) {
        companion object { val UNKNOWN = ActivityState(Activity.UNKNOWN, null) }
    }

    /** Run [block] against a fresh read-only connection, then close it. SQL errors propagate. */
    fun <T> read(block: (Connection) -> T): T {
        val config = SQLiteConfig().apply {
            setReadOnly(true)
            setBusyTimeout(BUSY_TIMEOUT_MS)
        }
        // Instantiated directly rather than through DriverManager: plugin classloaders do not
        // reliably surface ServiceLoader-registered drivers.
        val connection = JDBC.createConnection("jdbc:sqlite:$file", config.toProperties())
            ?: throw SQLException("Not a SQLite JDBC URL for $file")
        return connection.use {
            // Keep schema detection and row reads in one WAL snapshot.
            it.autoCommit = false
            block(it)
        }
    }

    /** Top-level sessions (children with a `parent_id` are subagents, hidden like Claude sidechains). */
    fun sessions(conn: Connection, includeArchived: Boolean): List<SessionRow> {
        val hasV2 = hasTable(conn, "session_v2")
        val conditions = "parent_id IS NULL" + if (includeArchived) "" else " AND time_archived IS NULL"
        val columns = "id, directory, title, time_created, time_updated"
        val queries = buildList {
            if (!hasV2 || hasTable(conn, "session")) {
                val legacyOnly = if (hasV2) " AND NOT EXISTS (SELECT 1 FROM session_v2 WHERE id = session.id)" else ""
                add("SELECT $columns, 1, NULL, NULL, NULL, NULL FROM session WHERE $conditions$legacyOnly")
            }
            if (hasV2) {
                val busy = conn.createStatement().use { st ->
                    st.executeQuery("SELECT 1 FROM pragma_table_info('session_v2') WHERE name = 'time_busy'").use {
                        if (it.next()) "time_busy" else "NULL"
                    }
                }
                add("SELECT $columns, 2, time_suspended, $busy, time_idle, idle_outcome FROM session_v2 WHERE $conditions")
            }
        }
        conn.createStatement().use { st ->
            st.executeQuery(queries.joinToString(" UNION ALL ")).use { rs ->
                val rows = ArrayList<SessionRow>()
                while (rs.next()) {
                    rows += SessionRow(
                        id = rs.getString(1) ?: continue,
                        directory = rs.getString(2) ?: "",
                        title = rs.getString(3) ?: "",
                        timeCreated = rs.getLong(4),
                        timeUpdated = rs.getLong(5),
                        v2Activity = if (rs.getInt(6) == 2) v2Activity(rs) else null,
                    )
                }
                return rows
            }
        }
    }

    private fun v2Activity(rs: ResultSet): ActivityState {
        val claim = rs.getLong(7).takeUnless { rs.wasNull() }
        val busy = rs.getLong(8).takeUnless { rs.wasNull() }
        val idle = rs.getLong(9).takeUnless { rs.wasNull() }
        val started = listOfNotNull(claim, busy).maxOrNull()
        return when {
            started != null && (idle == null || started > idle) ->
                ActivityState(Activity.WORKING, Instant.ofEpochMilli(started))
            idle != null -> ActivityState(
                if (rs.getString(10) == "interrupted") Activity.INTERRUPTED else Activity.WAITING,
                Instant.ofEpochMilli(idle),
            )
            else -> ActivityState.UNKNOWN
        }
    }

    private fun hasTable(conn: Connection, name: String): Boolean =
        conn.prepareStatement("SELECT 1 FROM sqlite_schema WHERE type = 'table' AND name = ?").use { st ->
            st.setString(1, name)
            st.executeQuery().use { it.next() }
        }

    private fun usesV2(conn: Connection, sessionId: String): Boolean =
        hasTable(conn, "session_v2") &&
            (!hasTable(conn, "session") ||
                conn.prepareStatement("SELECT 1 FROM session_v2 WHERE id = ?").use { st ->
                    st.setString(1, sessionId)
                    st.executeQuery().use { it.next() }
                })

    /**
     * Present both V2 storage forms as ordered parts. Split assistant parts precede any inline
     * content appended by older builds. Only user and assistant messages enter this view.
     */
    private fun v2Parts(conn: Connection): String {
        val split = if (hasTable(conn, "session_part")) """
            UNION ALL
            SELECT m.id, m.type, m.time_created, m.seq, 0, p.ordinal, p.data
            FROM messages m JOIN session_part p ON p.message_id = m.id AND p.session_id = m.session_id
            WHERE m.type = 'assistant' AND json_valid(p.data)
        """.trimIndent() else ""
        return """
            WITH messages AS (
                SELECT id, session_id, type, seq, time_created, CASE WHEN json_valid(data) THEN data END AS data
                FROM session_message WHERE session_id = ? AND type IN ('user', 'assistant')
            ),
            parts(message_id, role, time_created, seq, section, ordinal, data) AS (
                SELECT id, type, time_created, seq, 0, 0,
                       json_object('type', 'text', 'text', json_extract(data, '$.text'))
                FROM messages WHERE type = 'user' AND json_type(data, '$.text') = 'text'
                $split
                UNION ALL
                SELECT m.id, m.type, m.time_created, m.seq, 1, item.key, item.value
                FROM messages m JOIN json_each(m.data, '$.content') item
                WHERE m.type = 'assistant' AND json_type(m.data, '$.content') = 'array' AND item.type = 'object'
            )
        """.trimIndent()
    }

    /** User messages with at least one non-blank text part, in order; the first one becomes the prompt title. */
    fun promptStats(conn: Connection, sessionId: String, v2: Boolean = usesV2(conn, sessionId)): PromptStats {
        val sql = if (v2) """
            SELECT id, type, time_created, json_extract(data, '$.text')
            FROM session_message
            WHERE session_id = ? AND type = 'user'
              AND CASE WHEN json_valid(data) THEN json_type(data, '$.text') END = 'text'
            ORDER BY seq
        """.trimIndent() else """
            SELECT m.id, json_extract(m.data, '$.role'), m.time_created, json_extract(p.data, '$.text')
            FROM message m JOIN part p ON p.message_id = m.id
            WHERE m.session_id = ?
              AND json_extract(m.data, '$.role') = 'user'
              AND json_extract(p.data, '$.type') = 'text'
              AND ifnull(json_extract(p.data, '$.synthetic'), 0) = 0
            ORDER BY m.time_created, m.id, p.id
        """.trimIndent()
        conn.prepareStatement(sql).use { st ->
            st.setString(1, sessionId)
            st.executeQuery().use { rs ->
                val prompts = fold(rs)
                return PromptStats(prompts.size, prompts.firstOrNull()?.let { TranscriptParser.promptToTitle(it.text) })
            }
        }
    }

    /**
     * The newest message decides: a user message or an assistant message without `time.completed`
     * means opencode is still working, as does an assistant step that ended in `tool-calls`. A
     * completed assistant message otherwise ends the turn — by `stop`, by an error, or by the user
     * aborting it (`error.name` = `MessageAbortedError`).
     */
    fun activity(conn: Connection, sessionId: String): ActivityState {
        val sql = """
            SELECT json_extract(data, '$.role'), json_extract(data, '$.time.completed'),
                   json_extract(data, '$.finish'), json_extract(data, '$.error.name'), time_created
            FROM message
            WHERE session_id = ?
            ORDER BY time_created DESC, id DESC
            LIMIT 1
        """.trimIndent()
        conn.prepareStatement(sql).use { st ->
            st.setString(1, sessionId)
            st.executeQuery().use { rs ->
                if (!rs.next()) return ActivityState.UNKNOWN
                val role = rs.getString(1)
                val completed = rs.getLong(2).takeIf { !rs.wasNull() }
                val finish = rs.getString(3)
                val error = rs.getString(4)
                val created = Instant.ofEpochMilli(rs.getLong(5))
                return when (role) {
                    "user" -> ActivityState(Activity.WORKING, created)
                    "assistant" -> when {
                        completed == null -> ActivityState(Activity.WORKING, created)
                        error != null && error.contains("Abort") -> ActivityState(Activity.INTERRUPTED, Instant.ofEpochMilli(completed))
                        error == null && finish == "tool-calls" -> ActivityState(Activity.WORKING, Instant.ofEpochMilli(completed))
                        else -> ActivityState(Activity.WAITING, Instant.ofEpochMilli(completed))
                    }
                    else -> ActivityState.UNKNOWN
                }
            }
        }
    }

    /** Every visible message text of the session, one string per message, oldest first. */
    fun conversationText(conn: Connection, sessionId: String): List<String> =
        conversationMessages(conn, sessionId, TranscriptTextExtractor.MAX_CHARS_PER_TRANSCRIPT).map { it.text }

    fun conversationMessages(conn: Connection, sessionId: String, maxChars: Int = Int.MAX_VALUE): List<ConversationMessage> {
        val sql = if (usesV2(conn, sessionId)) """
            ${v2Parts(conn)}
            SELECT message_id, role, time_created, json_extract(data, '$.text')
            FROM parts WHERE $V2_TEXT
            ORDER BY seq, section, ordinal
        """.trimIndent() else """
            SELECT m.id, json_extract(m.data, '$.role'), m.time_created, json_extract(p.data, '$.text')
            FROM message m JOIN part p ON p.message_id = m.id
            WHERE m.session_id = ?
              AND json_extract(p.data, '$.type') = 'text'
              AND ifnull(json_extract(p.data, '$.synthetic'), 0) = 0
            ORDER BY m.time_created, m.id, p.id
        """.trimIndent()
        conn.prepareStatement(sql).use { st ->
            st.setString(1, sessionId)
            st.executeQuery().use { rs -> return fold(rs, maxChars) }
        }
    }

    /** Raw parts are bounded before JDBC materializes them. Malformed rows are skipped individually. */
    fun conversationEntries(conn: Connection, sessionId: String): List<ConversationEntry> {
        val out = ConversationLimits.Collector()
        val sql = if (usesV2(conn, sessionId)) """
            ${v2Parts(conn)}
            SELECT message_id, role, time_created, message_id || ':' || section || ':' || ordinal, length(data),
                   CASE WHEN length(data) <= ${ConversationLimits.RECORD_CHARS} THEN data END
            FROM parts ORDER BY seq, section, ordinal
        """.trimIndent() else """
            SELECT m.id, CASE WHEN json_valid(m.data) THEN json_extract(m.data, '$.role') END,
                   m.time_created, p.id, length(p.data),
                   CASE WHEN length(p.data) <= ${ConversationLimits.RECORD_CHARS} THEN p.data END
            FROM message m JOIN part p ON p.message_id = m.id
            WHERE m.session_id = ?
            ORDER BY m.time_created, m.id, p.id
        """.trimIndent()
        conn.prepareStatement(sql).use { st ->
            st.setString(1, sessionId)
            st.executeQuery().use { rs ->
                var sourceChars = 0L
                while (rs.next()) {
                    sourceChars += rs.getLong(5)
                    if (out.full || sourceChars > ConversationLimits.SOURCE_CHARS) {
                        out.limited = true; break
                    }
                    val raw = rs.getString(6)
                    if (raw == null) { out.limited = true; continue }
                    val role = roleOf(rs.getString(2)) ?: continue
                    OpenCodeConversationEntries.parse(raw, rs.getString(4), role, Instant.ofEpochMilli(rs.getLong(3))).forEach(out::add)
                }
            }
        }
        return out.finish()
    }

    /** Newest assistant first, with complete text parts and bounded JDBC allocation. */
    fun lastAssistantMessage(conn: Connection, sessionId: String): CopyContent {
        val sql = if (usesV2(conn, sessionId)) """
            ${v2Parts(conn)}
            SELECT message_id, length(data), CASE WHEN length(data) <= 8388608 THEN data END
            FROM parts WHERE role = 'assistant' AND $V2_TEXT
            ORDER BY seq DESC, section, ordinal
        """.trimIndent() else """
            SELECT m.id, length(p.data),
                   CASE WHEN length(p.data) <= 8388608 THEN p.data END
            FROM message m JOIN part p ON p.message_id = m.id AND p.session_id = m.session_id
            WHERE m.session_id = ?
              AND CASE WHEN json_valid(m.data) THEN json_extract(m.data, '$.role') END = 'assistant'
            ORDER BY m.time_created DESC, m.id DESC, p.id
        """.trimIndent()
        conn.prepareStatement(sql).use { st ->
            st.setString(1, sessionId)
            st.executeQuery().use { rs ->
                var id: String? = null
                var scanned = 0L
                val parts = arrayListOf<String>()
                while (rs.next()) {
                    if (id != rs.getString(1)) {
                        if (parts.isNotEmpty()) return CopyContent.Found(parts.joinToString("\n"))
                        id = rs.getString(1)
                    }
                    scanned += rs.getLong(2)
                    val raw = rs.getString(3)
                    if (raw == null || scanned > 128L * 1024 * 1024)
                        return CopyContent.Failed("Session content exceeds the copy limit.")
                    val obj = TranscriptParser.parseObject(raw) ?: continue
                    fun string(key: String) = obj.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                    if (string("type") != "text" || obj.get("synthetic")?.toString() == "true") continue
                    string("text")?.takeIf(String::isNotBlank)?.let(parts::add)
                }
                return if (parts.isEmpty()) CopyContent.Absent()
                    else CopyContent.Found(parts.joinToString("\n"))
            }
        }
    }

    /** The last [count] messages that have text, oldest first. */
    fun lastMessages(conn: Connection, sessionId: String, count: Int): List<ConversationMessage> {
        if (count <= 0) return emptyList()
        val sql = if (usesV2(conn, sessionId)) """
            ${v2Parts(conn)}, text_parts AS (
                SELECT message_id, role, time_created, seq, section, ordinal, json_extract(data, '$.text') AS text
                FROM parts WHERE $V2_TEXT
            ), recent AS (
                SELECT DISTINCT seq FROM text_parts WHERE trim(text, $WHITESPACE) <> ''
                ORDER BY seq DESC LIMIT ?
            )
            SELECT message_id, role, time_created, text
            FROM text_parts JOIN recent USING (seq)
            ORDER BY seq, section, ordinal
        """.trimIndent() else """
            WITH recent AS (
                SELECT m.id AS id, m.time_created AS time_created, json_extract(m.data, '$.role') AS role
                FROM message m
                WHERE m.session_id = ?
                  AND json_extract(m.data, '$.role') IN ('user', 'assistant')
                  AND EXISTS (
                      SELECT 1 FROM part p
                      WHERE p.message_id = m.id
                        AND json_extract(p.data, '$.type') = 'text'
                        AND ifnull(json_extract(p.data, '$.synthetic'), 0) = 0
                        AND trim(json_extract(p.data, '$.text'), $WHITESPACE) <> ''
                  )
                ORDER BY m.time_created DESC, m.id DESC
                LIMIT ?
            )
            SELECT recent.id, recent.role, recent.time_created, json_extract(p.data, '$.text')
            FROM recent JOIN part p ON p.message_id = recent.id
            WHERE json_extract(p.data, '$.type') = 'text'
              AND ifnull(json_extract(p.data, '$.synthetic'), 0) = 0
            ORDER BY recent.time_created, recent.id, p.id
        """.trimIndent()
        conn.prepareStatement(sql).use { st ->
            st.setString(1, sessionId)
            st.setInt(2, count)
            st.executeQuery().use { rs -> return fold(rs) }
        }
    }

    /**
     * Folds rows `(message id, role, time_created, text)` — ordered by message — into one
     * [ConversationMessage] per message, joining its text parts. Messages with an unknown role or
     * only blank text are dropped. Stops once [maxChars] of text have been collected.
     */
    private fun fold(rs: ResultSet, maxChars: Int = Int.MAX_VALUE): List<ConversationMessage> {
        val out = ArrayList<ConversationMessage>()
        var chars = 0
        var currentId: String? = null
        var role: Role? = null
        var time = 0L
        val parts = ArrayList<String>()

        fun flush() {
            val r = role
            if (r != null && parts.isNotEmpty()) {
                val text = parts.joinToString("\n")
                out += ConversationMessage(r, text, Instant.ofEpochMilli(time))
                chars += text.length
            }
            parts.clear()
        }

        while (rs.next()) {
            val id = rs.getString(1)
            if (id != currentId) {
                flush()
                if (chars >= maxChars) break
                currentId = id
                role = roleOf(rs.getString(2))
                time = rs.getLong(3)
            }
            val text = rs.getString(4)?.takeIf { it.isNotBlank() } ?: continue
            parts += text
        }
        flush()
        return out
    }

    private fun roleOf(value: String?): Role? = when (value) {
        "user" -> Role.USER
        "assistant" -> Role.ASSISTANT
        else -> null
    }

    companion object {
        /** How long a reader waits for opencode to finish a write before the query fails. */
        private const val BUSY_TIMEOUT_MS = 2_000
        private const val V2_TEXT =
            "CASE WHEN json_valid(data) THEN json_extract(data, '$.type') = 'text' AND json_type(data, '$.text') = 'text' END"

        /**
         * Characters SQLite's `trim(X, Y)` should strip, since one-argument `trim` removes spaces
         * only. Without tabs and newlines a message whose text is just a line break would pass the
         * "has visible text" filter, take one of the requested slots, and then be dropped by
         * [fold] — leaving the preview short. [fold] stays the authority on what is blank.
         */
        private const val WHITESPACE = "' ' || char(9) || char(10) || char(13)"
    }
}
