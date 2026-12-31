package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.HistoryRepository
import com.example.data.local.NegaritDatabase
import com.example.model.CommandStatus
import com.example.model.VoiceCommandRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NegaritDatabaseTest {

    private lateinit var context: Context
    private lateinit var db: NegaritDatabase
    private lateinit var repository: HistoryRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NegaritDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = HistoryRepository(
            commandDao = db.voiceCommandDao(),
            noteDao = db.localNoteDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun migration_1_to_2_addsAuditSourceDefaultAndPreservesRows() = runTest {
        val dbName = "negarit_migration_test.db"
        context.deleteDatabase(dbName)

        // Create a real v1 SQLite database manually without auditSource
        val v1Callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(sqliteDb: SupportSQLiteDatabase) {
                sqliteDb.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `voice_commands` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `transcriptAmharic` TEXT NOT NULL,
                        `englishSummary` TEXT NOT NULL,
                        `intentType` TEXT NOT NULL,
                        `targetLabel` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `tierUsed` INTEGER NOT NULL,
                        `latencyMs` INTEGER NOT NULL,
                        `safetyGateTriggered` INTEGER NOT NULL,
                        `timestampMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                sqliteDb.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_notes` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `content` TEXT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                sqliteDb.execSQL(
                    """
                    INSERT INTO `voice_commands`
                    (`transcriptAmharic`, `englishSummary`, `intentType`, `targetLabel`, `status`, `tierUsed`, `latencyMs`, `safetyGateTriggered`, `timestampMillis`)
                    VALUES ('ለአበበ ደውል', 'Call Abebe', 'DIAL_CONTACT', 'Abebe', 'EXECUTED', 1, 12, 0, 1700000000000)
                    """.trimIndent()
                )
            }

            override fun onUpgrade(sqliteDb: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(v1Callback)
                .build()
        )
        helper.writableDatabase.close()

        val migratedDb = Room.databaseBuilder(context, NegaritDatabase::class.java, dbName)
            .addMigrations(NegaritDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            val rows = migratedDb.voiceCommandDao().observeAll().first()
            assertEquals(1, rows.size)
            assertEquals("ለአበበ ደውል", rows[0].transcriptAmharic)
            assertEquals("VOICE_HUB", rows[0].auditSource)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun commandCrud_andUpdateAndClearAll() = runTest {
        val id1 = repository.logCommand(
            VoiceCommandRecord(
                transcriptAmharic = "ለአበበ ደውል",
                englishSummary = "Call Abebe",
                intentType = "DIAL_CONTACT",
                targetLabel = "Abebe",
                status = CommandStatus.EXECUTED,
                tierUsed = 1,
                latencyMs = 11,
                safetyGateTriggered = false,
                auditSource = "VOICE_HUB",
                timestampMillis = 1000L
            )
        )
        val id2 = repository.logCommand(
            VoiceCommandRecord(
                transcriptAmharic = "ቴሌብር ክፈት",
                englishSummary = "Open Telebirr",
                intentType = "LAUNCH_APP",
                targetLabel = "cn.tydic.ethiopay",
                status = CommandStatus.BLOCKED,
                tierUsed = 1,
                latencyMs = 9,
                safetyGateTriggered = true,
                auditSource = "SAFETY_GATE",
                timestampMillis = 2000L
            )
        )

        var commands = repository.commands.first()
        assertEquals(2, commands.size)
        // Sorted DESC by timestampMillis
        assertEquals(id2, commands[0].id)
        assertEquals(CommandStatus.BLOCKED, commands[0].status)

        repository.updateAndRerun(
            id = id1,
            newTranscript = "ለኤልሳ ደውል",
            newSummary = "Call Elsa",
            newStatus = CommandStatus.PENDING,
            auditSource = "HISTORY_EDIT"
        )
        commands = repository.commands.first()
        val edited = commands.first { it.id == id1 }
        assertEquals("ለኤልሳ ደውል", edited.transcriptAmharic)
        assertEquals(CommandStatus.PENDING, edited.status)
        assertEquals("HISTORY_EDIT", edited.auditSource)

        repository.updateStatus(id1, CommandStatus.ABORTED, auditSource = "HISTORY_RETRY")
        assertEquals(CommandStatus.ABORTED, repository.commands.first().first { it.id == id1 }.status)

        repository.clearAll()
        assertTrue(repository.commands.first().isEmpty())
    }

    @Test
    fun noteCrud_andClearAll() = runTest {
        val noteId = repository.saveOfflineNote("  ስብሰባ ነገ 3፡00  ")
        var notes = repository.notes.first()
        assertEquals(1, notes.size)
        assertEquals("ስብሰባ ነገ 3፡00", notes[0].content)

        repository.updateOfflineNote(noteId, "  የተሻሻለ ማስታወሻ  ")
        notes = repository.notes.first()
        assertEquals("የተሻሻለ ማስታወሻ", notes[0].content)

        repository.deleteOfflineNote(noteId)
        assertTrue(repository.notes.first().isEmpty())

        repository.saveOfflineNote("Note A")
        repository.saveOfflineNote("Note B")
        assertEquals(2, repository.notes.first().size)
        repository.clearAll()
        assertTrue(repository.notes.first().isEmpty())
    }
}
