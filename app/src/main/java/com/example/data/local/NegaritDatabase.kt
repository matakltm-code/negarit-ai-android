package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.model.CommandStatus
import com.example.model.OfflineNoteRecord
import com.example.model.VoiceCommandRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Entity(tableName = "voice_commands")
data class VoiceCommandEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transcriptAmharic: String,
    val englishSummary: String,
    val intentType: String,
    val targetLabel: String,
    val status: String,
    val tierUsed: Int,
    val latencyMs: Int,
    val safetyGateTriggered: Boolean,
    val auditSource: String = "VOICE_HUB",
    val timestampMillis: Long
)

@Entity(tableName = "local_notes")
data class LocalNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val content: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

@Dao
interface VoiceCommandDao {
    @Query("SELECT * FROM voice_commands ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<VoiceCommandEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: VoiceCommandEntity): Long

    @Query("UPDATE voice_commands SET transcriptAmharic = :transcript, status = :status, englishSummary = :summary, auditSource = :auditSource, timestampMillis = :timestamp WHERE id = :id")
    suspend fun updateCommand(
        id: Long,
        transcript: String,
        summary: String,
        status: String,
        auditSource: String,
        timestamp: Long
    )

    @Query("UPDATE voice_commands SET status = :status, auditSource = :auditSource, timestampMillis = :timestamp WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, auditSource: String, timestamp: Long)

    @Query("DELETE FROM voice_commands")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM voice_commands")
    suspend fun count(): Int
}

@Dao
interface LocalNoteDao {
    @Query("SELECT * FROM local_notes ORDER BY timestampMillis DESC")
    fun observeNotes(): Flow<List<LocalNoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: LocalNoteEntity): Long

    @Query("UPDATE local_notes SET content = :content, timestampMillis = :timestamp WHERE id = :id")
    suspend fun update(id: Long, content: String, timestamp: Long)

    @Query("DELETE FROM local_notes WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM local_notes")
    suspend fun clearAll()
}

@Database(
    entities = [VoiceCommandEntity::class, LocalNoteEntity::class],
    version = 2,
    exportSchema = false
)
abstract class NegaritDatabase : RoomDatabase() {
    abstract fun voiceCommandDao(): VoiceCommandDao
    abstract fun localNoteDao(): LocalNoteDao

    companion object {
        @Volatile
        private var INSTANCE: NegaritDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE voice_commands ADD COLUMN auditSource TEXT NOT NULL DEFAULT 'VOICE_HUB'"
                )
            }
        }

        fun getInstance(context: Context): NegaritDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(appContext: Context): NegaritDatabase {
            val dbRef = arrayOfNulls<NegaritDatabase>(1)
            val db = Room.databaseBuilder(
                appContext,
                NegaritDatabase::class.java,
                "negarit_offline.db"
            )
                .addMigrations(MIGRATION_1_2)
                .addCallback(object : Callback() {
                    override fun onCreate(sqliteDb: SupportSQLiteDatabase) {
                        super.onCreate(sqliteDb)
                        CoroutineScope(Dispatchers.IO).launch {
                            dbRef[0]?.let {
                                seedInitialHistory(it.voiceCommandDao())
                                seedInitialNotes(it.localNoteDao())
                            }
                        }
                    }
                })
                .build()
            dbRef[0] = db
            return db
        }

        private suspend fun seedInitialHistory(dao: VoiceCommandDao) {
            if (dao.count() > 0) return
            val now = System.currentTimeMillis()
            val seeds = listOf(
                VoiceCommandEntity(
                    transcriptAmharic = "ለአበበ ደውል",
                    englishSummary = "Call Abebe • Dialer Intent",
                    intentType = "DIAL_CONTACT",
                    targetLabel = "Abebe (+251 911 234 567)",
                    status = CommandStatus.EXECUTED.name,
                    tierUsed = 1,
                    latencyMs = 12,
                    safetyGateTriggered = false,
                    auditSource = "VOICE_HUB",
                    timestampMillis = now - 35 * 60_000L
                ),
                VoiceCommandEntity(
                    transcriptAmharic = "መልዕክት ለኤልሳ ላክ፡ ሰላም ነው",
                    englishSummary = "Draft SMS to Elsa",
                    intentType = "SEND_SMS",
                    targetLabel = "Elsa",
                    status = CommandStatus.PENDING.name,
                    tierUsed = 1,
                    latencyMs = 14,
                    safetyGateTriggered = false,
                    auditSource = "QUICK_INTENT",
                    timestampMillis = now - 95 * 60_000L
                ),
                VoiceCommandEntity(
                    transcriptAmharic = "ቴሌብር ክፈት",
                    englishSummary = "Open Telebirr • Blocked by Safety Gate",
                    intentType = "LAUNCH_APP",
                    targetLabel = "cn.tydic.ethiopay",
                    status = CommandStatus.BLOCKED.name,
                    tierUsed = 1,
                    latencyMs = 11,
                    safetyGateTriggered = true,
                    auditSource = "SAFETY_GATE",
                    timestampMillis = now - 16 * 3_600_000L
                ),
                VoiceCommandEntity(
                    transcriptAmharic = "ማንቂያ ሰዓት 12፡30 አድርግ",
                    englishSummary = "Set Alarm for 6:30 AM (12:30 LT)",
                    intentType = "SET_ALARM",
                    targetLabel = "6:30 AM (12:30 LT)",
                    status = CommandStatus.EXECUTED.name,
                    tierUsed = 1,
                    latencyMs = 10,
                    safetyGateTriggered = false,
                    auditSource = "VOICE_HUB",
                    timestampMillis = now - 22 * 3_600_000L
                )
            )
            seeds.forEach { dao.insert(it) }
        }

        private suspend fun seedInitialNotes(noteDao: LocalNoteDao) {
            noteDao.insert(
                LocalNoteEntity(
                    content = "ስብሰባ አለኝ — ነገ 3፡00 ጠዋት (9:00 AM)",
                    timestampMillis = System.currentTimeMillis() - 4 * 3_600_000L
                )
            )
        }
    }
}

class HistoryRepository(
    private val commandDao: VoiceCommandDao,
    private val noteDao: LocalNoteDao
) {
    val commands: Flow<List<VoiceCommandRecord>> = commandDao.observeAll().map { entities ->
        entities.map { entity ->
            VoiceCommandRecord(
                id = entity.id,
                transcriptAmharic = entity.transcriptAmharic,
                englishSummary = entity.englishSummary,
                intentType = entity.intentType,
                targetLabel = entity.targetLabel,
                status = runCatching { CommandStatus.valueOf(entity.status) }.getOrDefault(CommandStatus.EXECUTED),
                tierUsed = entity.tierUsed,
                latencyMs = entity.latencyMs,
                safetyGateTriggered = entity.safetyGateTriggered,
                auditSource = entity.auditSource,
                timestampMillis = entity.timestampMillis
            )
        }
    }

    val notes: Flow<List<OfflineNoteRecord>> = noteDao.observeNotes().map { list ->
        list.map { OfflineNoteRecord(id = it.id, content = it.content, timestampMillis = it.timestampMillis) }
    }

    suspend fun logCommand(record: VoiceCommandRecord): Long {
        return commandDao.insert(
            VoiceCommandEntity(
                transcriptAmharic = record.transcriptAmharic,
                englishSummary = record.englishSummary,
                intentType = record.intentType,
                targetLabel = record.targetLabel,
                status = record.status.name,
                tierUsed = record.tierUsed,
                latencyMs = record.latencyMs,
                safetyGateTriggered = record.safetyGateTriggered,
                auditSource = record.auditSource,
                timestampMillis = record.timestampMillis
            )
        )
    }

    suspend fun updateAndRerun(
        id: Long,
        newTranscript: String,
        newSummary: String,
        newStatus: CommandStatus,
        auditSource: String = "HISTORY_EDIT"
    ) {
        commandDao.updateCommand(
            id = id,
            transcript = newTranscript,
            summary = newSummary,
            status = newStatus.name,
            auditSource = auditSource,
            timestamp = System.currentTimeMillis()
        )
    }

    suspend fun updateStatus(id: Long, status: CommandStatus, auditSource: String = "HISTORY_RETRY") {
        commandDao.updateStatus(id, status.name, auditSource, System.currentTimeMillis())
    }

    suspend fun saveOfflineNote(text: String): Long {
        return noteDao.insert(LocalNoteEntity(content = text.trim()))
    }

    suspend fun updateOfflineNote(id: Long, newContent: String) {
        noteDao.update(id = id, content = newContent.trim(), timestamp = System.currentTimeMillis())
    }

    suspend fun deleteOfflineNote(id: Long) {
        noteDao.deleteById(id)
    }

    suspend fun clearAll() {
        commandDao.clearAll()
        noteDao.clearAll()
    }
}
