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
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.model.CommandStatus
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

    @Query("UPDATE voice_commands SET transcriptAmharic = :transcript, status = :status, englishSummary = :summary, timestampMillis = :timestamp WHERE id = :id")
    suspend fun updateCommand(id: Long, transcript: String, summary: String, status: String, timestamp: Long)

    @Query("UPDATE voice_commands SET status = :status, timestampMillis = :timestamp WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, timestamp: Long)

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

    @Query("DELETE FROM local_notes")
    suspend fun clearAll()
}

@Database(
    entities = [VoiceCommandEntity::class, LocalNoteEntity::class],
    version = 1,
    exportSchema = false
)
abstract class NegaritDatabase : RoomDatabase() {
    abstract fun voiceCommandDao(): VoiceCommandDao
    abstract fun localNoteDao(): LocalNoteDao

    companion object {
        @Volatile
        private var INSTANCE: NegaritDatabase? = null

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
                .addCallback(object : Callback() {
                    override fun onCreate(sqliteDb: SupportSQLiteDatabase) {
                        super.onCreate(sqliteDb)
                        CoroutineScope(Dispatchers.IO).launch {
                            dbRef[0]?.let { seedInitialHistory(it.voiceCommandDao()) }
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
                    timestampMillis = now - 95 * 60_000L
                ),
                VoiceCommandEntity(
                    transcriptAmharic = "ቴሌብር ክፈት",
                    englishSummary = "Open Telebirr • Blocked by Safety Gate",
                    intentType = "LAUNCH_APP",
                    targetLabel = "cn.tydic.ethiopay",
                    status = CommandStatus.ABORTED.name,
                    tierUsed = 1,
                    latencyMs = 11,
                    safetyGateTriggered = true,
                    timestampMillis = now - 16 * 3_600_000L
                ),
                VoiceCommandEntity(
                    transcriptAmharic = "ማንቂያ ሰዓት 12፡30 አድርግ",
                    englishSummary = "Set Alarm for 6:30 AM",
                    intentType = "SET_ALARM",
                    targetLabel = "6:30 AM (12:30 LT)",
                    status = CommandStatus.EXECUTED.name,
                    tierUsed = 1,
                    latencyMs = 10,
                    safetyGateTriggered = false,
                    timestampMillis = now - 22 * 3_600_000L
                )
            )
            seeds.forEach { dao.insert(it) }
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
                timestampMillis = entity.timestampMillis
            )
        }
    }

    val notes: Flow<List<LocalNoteEntity>> = noteDao.observeNotes()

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
                timestampMillis = record.timestampMillis
            )
        )
    }

    suspend fun updateAndRerun(id: Long, newTranscript: String, newSummary: String, newStatus: CommandStatus) {
        commandDao.updateCommand(
            id = id,
            transcript = newTranscript,
            summary = newSummary,
            status = newStatus.name,
            timestamp = System.currentTimeMillis()
        )
    }

    suspend fun updateStatus(id: Long, status: CommandStatus) {
        commandDao.updateStatus(id, status.name, System.currentTimeMillis())
    }

    suspend fun saveOfflineNote(text: String) {
        noteDao.insert(LocalNoteEntity(content = text))
    }

    suspend fun clearAll() {
        commandDao.clearAll()
        noteDao.clearAll()
    }
}
