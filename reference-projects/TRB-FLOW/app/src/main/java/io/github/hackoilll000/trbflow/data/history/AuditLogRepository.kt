package io.github.hackoilll000.trbflow.data.history

import io.github.hackoilll000.trbflow.core.database.AuditLogDao
import io.github.hackoilll000.trbflow.core.database.AuditLogEntity
import kotlinx.coroutines.flow.Flow

class AuditLogRepository(private val dao: AuditLogDao) {
    val recentLogs: Flow<List<AuditLogEntity>> = dao.observeRecent()

    suspend fun logStep(
        taskId: String,
        mode: String,
        packageName: String,
        screenSummary: String,
        actionTaken: String,
        passed: Boolean,
        detail: String,
    ) {
        dao.insert(
            AuditLogEntity(
                taskId = taskId,
                timestampMs = System.currentTimeMillis(),
                mode = mode,
                packageName = packageName.ifBlank { "unknown" },
                screenSummary = screenSummary.take(240),
                actionTaken = actionTaken.take(180),
                passed = passed,
                detail = detail.take(240),
            )
        )
    }

    suspend fun clearAll() = dao.clearAll()
}
