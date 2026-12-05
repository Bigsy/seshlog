package com.hedworth.seshlog.opencode

import com.hedworth.seshlog.copy.CopyContent
import com.hedworth.seshlog.model.Activity
import com.hedworth.seshlog.model.EntryKind
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.sqlite.JDBC
import java.time.Instant
import java.util.Properties

class OpenCodeV2ProviderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val provider get() = OpenCodeSessionProvider({ tmp.root.toPath() }, { "opencode" })

    @Test fun readsV2SessionsAndConversationThroughProvider() {
        OpenCodeFixture.create(tmp.root.toPath(), "opencode_v2_fixture.sql")
        val provider = provider
        val sessions = provider.scan(emptyMap()).associateBy { it.id }
        assertEquals(setOf("ses_v2", "ses_c"), sessions.keys)
        assertNull(provider.scanProblem)
        val session = sessions.getValue("ses_v2")
        val prompt = "Inspect the sample project."
        val reply = "Here is the result.\nAfter checking the files.\nEnd of report."
        assertEquals(prompt, session.title)
        assertEquals(1, session.promptCount)
        assertEquals(listOf(prompt, "Found the test fixture.", reply), provider.conversationText(session))
        assertEquals(listOf("Found the test fixture.", reply), provider.lastMessages(session, 2).map { it.text })
        assertEquals(CopyContent.Found(reply), provider.lastAssistantMessage(session))
        val entries = provider.conversationEntries(session)
        assertEquals(listOf(prompt, "Found the test fixture.", "Here is the result.", "After checking the files.", "End of report."),
            entries.filter { it.kind == EntryKind.DIALOGUE }.map { it.text })
        assertEquals("call_1", entries.single { it.kind == EntryKind.TOOL_CALL }.callId)
        assertEquals("Synthetic file output.", entries.single { it.kind == EntryKind.TOOL_RESULT }.text)
        assertEquals(entries.size, entries.map { it.sourceId }.toSet().size)
        assertEquals("opencode --session ses_v2", provider.resumeCommand(session))
    }

    @Test fun v2ActivityChangesEvenWithoutTimeUpdatedChanging() {
        val db = OpenCodeFixture.create(tmp.root.toPath(), "opencode_v2_fixture.sql")
        val provider = provider
        val initial = provider.scan(emptyMap()).associateBy { it.id }
        val waiting = initial.getValue("ses_v2")
        assertEquals(Activity.WAITING, waiting.activity)
        assertEquals(Instant.ofEpochMilli(500), waiting.activitySince)
        JDBC.createConnection("jdbc:sqlite:$db", Properties()).use { conn ->
            conn.createStatement().use { sql ->
                sql.executeUpdate("UPDATE session_v2 SET time_suspended = 600, time_busy = 600 WHERE id = 'ses_v2'")
                val busy = provider.scan(initial).single { it.id == "ses_v2" }
                assertEquals(Activity.WORKING, busy.activity)
                assertEquals(Instant.ofEpochMilli(600), busy.activitySince)
                sql.executeUpdate("UPDATE session_v2 SET time_suspended = NULL, time_idle = 700, idle_outcome = 'interrupted' WHERE id = 'ses_v2'")
                val ended = provider.scan(mapOf(busy.id to busy)).single { it.id == "ses_v2" }
                assertEquals(Activity.INTERRUPTED, ended.activity)
                assertEquals(Instant.ofEpochMilli(700), ended.activitySince)
                assertEquals(waiting.lastActivityAt, ended.lastActivityAt)
            }
        }
    }

    @Test fun migratedRowsSupersedeV1EvenWithUnchangedTimestamps() {
        val root = tmp.root.toPath()
        OpenCodeFixture.create(root)
        val provider = provider
        val before = provider.scan(emptyMap()).associateBy { it.id }
        OpenCodeFixture.create(root, "opencode_v2_fixture.sql")
        val after = provider.scan(before).associateBy { it.id }
        assertEquals(setOf("ses_c", "ses_e", "ses_v2"), after.keys)
        val migrated = after.getValue("ses_c")
        assertEquals("Prompt from the migrated storage.", migrated.promptTitle)
        assertEquals(listOf(migrated.promptTitle), provider.conversationText(migrated))
        assertEquals(before.getValue("ses_c").lastActivityAt, migrated.lastActivityAt)
        assertNotEquals(provider.contentStamp(before.getValue("ses_c")), provider.contentStamp(migrated))
        val archived = OpenCodeSessionProvider({ root }, { "opencode" }, showArchived = { true })
        assertEquals("Migrated and archived", archived.scan(emptyMap()).single { it.id == "ses_a" }.title)
    }
}
