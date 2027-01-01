package io.github.hackoilll000.trbflow.core.automation

import android.content.Context
import android.content.Intent
import android.provider.Settings
import io.github.hackoilll000.trbflow.core.a2a.A2aJsonRpcRouter
import io.github.hackoilll000.trbflow.core.a2a.A2aTaskState
import io.github.hackoilll000.trbflow.core.llm.EmbeddedLlamaCppProvider
import io.github.hackoilll000.trbflow.core.llm.JSON_ACTION_GBNF_GRAMMAR
import io.github.hackoilll000.trbflow.core.llm.LlmCompletionRequest
import io.github.hackoilll000.trbflow.core.llm.LocalLlmBackend
import io.github.hackoilll000.trbflow.core.llm.LocalLlmMetrics
import io.github.hackoilll000.trbflow.core.llm.LocalLlmProvider
import io.github.hackoilll000.trbflow.core.llm.LocalOpenAiBridgeProvider
import io.github.hackoilll000.trbflow.core.logging.SanitizedLogger
import io.github.hackoilll000.trbflow.core.model.AgentCommand
import io.github.hackoilll000.trbflow.core.model.CommandType
import io.github.hackoilll000.trbflow.core.model.ExecutionConfirmationRequest
import io.github.hackoilll000.trbflow.core.model.ExecutionMode
import io.github.hackoilll000.trbflow.core.model.RiskLevel
import io.github.hackoilll000.trbflow.core.model.SafetyDecision
import io.github.hackoilll000.trbflow.core.model.SessionState
import io.github.hackoilll000.trbflow.core.model.TaskEvent
import io.github.hackoilll000.trbflow.core.safety.SensitivePackageGuard
import io.github.hackoilll000.trbflow.data.history.AuditLogRepository
import io.github.hackoilll000.trbflow.data.history.TaskRepository
import io.github.hackoilll000.trbflow.data.preferences.AppSettings
import io.github.hackoilll000.trbflow.domain.agent.AndroidInteractionEngine
import io.github.hackoilll000.trbflow.domain.decision.DecisionEngine
import io.github.hackoilll000.trbflow.platform.applications.InstalledAppsHelper
import io.github.hackoilll000.trbflow.platform.files.MobileFileCreator
import io.github.hackoilll000.trbflow.platform.overlay.AgentCursorOverlay
import io.github.hackoilll000.trbflow.platform.screen_capture.ScreenCaptureService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

enum class ArtemisExecutionMode(
    val wireName: String,
    val displayName: String,
    val shortLabel: String,
    val description: String,
) {
    FLASH(
        wireName = "flash",
        displayName = "Flash Mode",
        shortLabel = "FLASH",
        description = "Fast single-step ARTEMIS loop for direct taps, launches, and quick routines.",
    ),
    PRO(
        wireName = "pro",
        displayName = "Pro Mode (ADK)",
        shortLabel = "PRO ADK",
        description = "3-stage Planner → Executor → Verifier state machine with compressed step history.",
    );

    companion object {
        fun fromWire(raw: String): ArtemisExecutionMode =
            entries.firstOrNull { it.wireName.equals(raw, ignoreCase = true) } ?: FLASH
    }
}

enum class AdkStage(val label: String) {
    IDLE("Ready"),
    PLANNER("Planning..."),
    EXECUTOR("Tapping..."),
    VERIFIER("Verifying..."),
    AWAITING_APPROVAL("Awaiting Approval"),
    STOPPED("STOPPED"),
}

data class ArtemisUiState(
    val sessionState: SessionState = SessionState.IDLE,
    val adkStage: AdkStage = AdkStage.IDLE,
    val artemisMode: ArtemisExecutionMode = ArtemisExecutionMode.FLASH,
    val activeGoal: String = "",
    val activeBackendLabel: String = "Backend A • Local",
    val statusBanner: String = "JARVIS ready — 100% offline",
    val overlayPillStatus: String = "Ready",
    val plannerStepsPreview: List<String> = emptyList(),
    val compressedHistory: String = "",
    val currentStepIndex: Int = 0,
    val totalPlannedSteps: Int = 0,
    val pendingConfirmation: ExecutionConfirmationRequest? = null,
    val pendingSummary: String = "",
    val events: List<TaskEvent> = emptyList(),
    val llmMetrics: LocalLlmMetrics = LocalLlmMetrics(),
    val isEmergencyStopped: Boolean = false,
)

/**
 * Dual-mode ARTEMIS + ADK autonomous execution engine:
 * - Flash Mode: Fast single-step observe -> act loop.
 * - Pro Mode: Planner -> Executor -> Verifier state machine with compressed step history.
 * - Enforces [SensitivePackageGuard], Human-in-the-Loop confirmation, and instant Emergency Stop.
 * - Logs every step into local Room SQLite via [AuditLogRepository].
 */
class ArtemisExecutionEngine(
    private val context: Context,
    private val embeddedProvider: EmbeddedLlamaCppProvider,
    private val bridgeProvider: LocalOpenAiBridgeProvider,
    private val locator: DynamicFirstLocator,
    private val interactionEngine: AndroidInteractionEngine,
    private val cursorOverlay: AgentCursorOverlay,
    private val appsHelper: InstalledAppsHelper,
    private val fileCreator: MobileFileCreator,
    private val auditLogRepository: AuditLogRepository,
    private val taskRepository: TaskRepository,
    private val a2aRouter: A2aJsonRpcRouter,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _state = MutableStateFlow(ArtemisUiState())
    val state: StateFlow<ArtemisUiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var confirmationDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var pauseRequested = false

    fun submitGoal(
        goal: String,
        settings: AppSettings,
        a2aTaskId: String? = null,
        modeOverride: ArtemisExecutionMode? = null,
    ) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return

        activeJob?.cancel()
        confirmationDeferred?.complete(false)
        confirmationDeferred = null
        pauseRequested = false

        val artemisMode = modeOverride ?: settings.artemisMode
        val provider = selectProvider(settings.localBackend)
        val taskId = a2aTaskId ?: "task-${UUID.randomUUID().toString().take(8)}"
        val createdMs = System.currentTimeMillis()

        JarvisAccessibilityService.setAutomationActive(true)

        _state.update {
            ArtemisUiState(
                sessionState = SessionState.THINKING,
                adkStage = AdkStage.PLANNER,
                artemisMode = artemisMode,
                activeGoal = cleanGoal,
                activeBackendLabel = provider.displayName,
                statusBanner = "Planning (${artemisMode.shortLabel})…",
                overlayPillStatus = AdkStage.PLANNER.label,
                llmMetrics = provider.metrics.value,
                events = listOf(
                    TaskEvent(
                        actor = "User",
                        summary = cleanGoal,
                        riskLevel = RiskLevel.LOW,
                    )
                ),
            )
        }

        if (a2aTaskId != null) {
            a2aRouter.updateTaskStatus(
                taskId = a2aTaskId,
                state = A2aTaskState.WORKING,
                stepCount = 0,
                summary = "Started in ${artemisMode.displayName}",
                logLine = "Planning: $cleanGoal",
            )
        }

        activeJob = scope.launch {
            var stepsExecuted = 0
            var finalStatus = "COMPLETED"
            var finalSummary = "Completed"
            val stepHistory = mutableListOf<String>()

            try {
                // Fast local routine handlers for reliable 1-tap behavior even without loaded GGUF
                if (handleBuiltInRoutineIfMatched(cleanGoal, taskId, artemisMode)) {
                    stepsExecuted = 2
                    finalSummary = _state.value.statusBanner
                } else if (artemisMode == ArtemisExecutionMode.FLASH) {
                    val outcome = runFlashLoop(
                        taskId = taskId,
                        goal = cleanGoal,
                        provider = provider,
                        settings = settings,
                        stepHistory = stepHistory,
                    )
                    stepsExecuted = outcome.steps
                    finalStatus = outcome.status
                    finalSummary = outcome.summary
                } else {
                    val outcome = runProAdkLoop(
                        taskId = taskId,
                        goal = cleanGoal,
                        provider = provider,
                        settings = settings,
                        stepHistory = stepHistory,
                    )
                    stepsExecuted = outcome.steps
                    finalStatus = outcome.status
                    finalSummary = outcome.summary
                }

                _state.update {
                    it.copy(
                        sessionState = if (finalStatus == "CANCELLED") SessionState.CANCELLED else SessionState.COMPLETED,
                        adkStage = if (finalStatus == "CANCELLED") AdkStage.STOPPED else AdkStage.IDLE,
                        statusBanner = finalSummary,
                        overlayPillStatus = if (finalStatus == "CANCELLED") "STOPPED" else "Ready",
                        compressedHistory = compressHistory(stepHistory),
                        llmMetrics = provider.metrics.value,
                    )
                }

                if (a2aTaskId != null) {
                    a2aRouter.updateTaskStatus(
                        taskId = a2aTaskId,
                        state = if (finalStatus == "CANCELLED") A2aTaskState.CANCELED else A2aTaskState.COMPLETED,
                        stepCount = stepsExecuted,
                        summary = finalSummary,
                        logLine = finalSummary,
                    )
                }
                if (settings.spokenFeedbackEnabled && finalStatus != "CANCELLED") {
                    interactionEngine.speakFeedback(finalSummary)
                }
            } catch (ce: CancellationException) {
                if (a2aTaskId != null) {
                    a2aRouter.updateTaskStatus(a2aTaskId, A2aTaskState.CANCELED, stepsExecuted, "Aborted")
                }
                throw ce
            } catch (t: Throwable) {
                finalStatus = "FAILED"
                finalSummary = t.message ?: "Execution failed"
                appendEvent("System", finalSummary, RiskLevel.MEDIUM)
                auditLogRepository.logStep(
                    taskId = taskId,
                    mode = artemisMode.shortLabel,
                    packageName = activePackageSafe(),
                    screenSummary = "Runtime exception",
                    actionTaken = "abort",
                    passed = false,
                    detail = finalSummary,
                )
                _state.update {
                    it.copy(
                        sessionState = SessionState.FAILED,
                        adkStage = AdkStage.IDLE,
                        statusBanner = finalSummary,
                        overlayPillStatus = "Error",
                    )
                }
                if (a2aTaskId != null) {
                    a2aRouter.updateTaskStatus(a2aTaskId, A2aTaskState.FAILED, stepsExecuted, finalSummary)
                }
            } finally {
                JarvisAccessibilityService.setAutomationActive(false)
                interactionEngine.clearHighlights()
                taskRepository.recordTask(
                    goal = cleanGoal,
                    mode = artemisMode.displayName,
                    providerId = provider.backend.wireName,
                    status = finalStatus,
                    summary = finalSummary,
                    createdAtMs = createdMs,
                    finishedAtMs = System.currentTimeMillis(),
                    stepCount = stepsExecuted,
                )
            }
        }
    }

    fun submitRoutine(routine: JarvisRoutine, settings: AppSettings) {
        submitGoal(
            goal = routine.naturalLanguageGoal,
            settings = settings,
            modeOverride = routine.defaultMode,
        )
    }

    fun confirmPending(approved: Boolean) {
        confirmationDeferred?.complete(approved)
    }

    fun togglePause() {
        pauseRequested = !pauseRequested
        _state.update {
            it.copy(
                sessionState = if (pauseRequested) SessionState.PAUSED else SessionState.EXECUTING,
                statusBanner = if (pauseRequested) "Paused by user" else "Resuming…",
                overlayPillStatus = if (pauseRequested) "Paused" else "Tapping...",
            )
        }
    }

    fun emergencyStop() {
        pauseRequested = false
        confirmationDeferred?.complete(false)
        confirmationDeferred = null
        JarvisAccessibilityService.setAutomationActive(false)
        activeJob?.cancel()
        scope.launch {
            interactionEngine.clearHighlights()
            interactionEngine.showLiveStatus("Emergency Kill Switch")
        }
        _state.update {
            it.copy(
                sessionState = SessionState.CANCELLED,
                adkStage = AdkStage.STOPPED,
                pendingConfirmation = null,
                isEmergencyStopped = true,
                statusBanner = "Emergency Kill Switch triggered (Volume Down / STOP).",
                overlayPillStatus = "STOPPED",
            )
        }
        appendEvent("KillSwitch", "Aborted immediately by user", RiskLevel.HIGH)
    }

    private data class LoopOutcome(
        val steps: Int,
        val status: String,
        val summary: String,
    )

    private suspend fun runFlashLoop(
        taskId: String,
        goal: String,
        provider: LocalLlmProvider,
        settings: AppSettings,
        stepHistory: MutableList<String>,
    ): LoopOutcome {
        val maxSteps = settings.maxStepsPerTask.coerceIn(1, 16)
        val ax = JarvisAccessibilityService.currentInstance
        val providerReady = provider.isReady()

        if (!providerReady) {
            // Fast offline deterministic execution via DecisionEngine + ARTEMIS locator
            val obs = interactionEngine.observeCurrentScreen()
            val blocked = SensitivePackageGuard.isBlocked(obs.activePackage)
            if (blocked.blocked) {
                appendEvent("Guardrail", blocked.reason, RiskLevel.BLOCKED)
                auditLogRepository.logStep(taskId, "FLASH", obs.activePackage, obs.summaryText, "block", false, blocked.reason)
                return LoopOutcome(0, "CANCELLED", blocked.reason)
            }
            val plan = DecisionEngine.buildOfflineFallbackPlan(goal, obs)
            _state.update { it.copy(totalPlannedSteps = plan.commands.size) }
            var executed = 0
            for ((idx, cmd) in plan.commands.take(maxSteps).withIndex()) {
                waitIfPaused()
                _state.update {
                    it.copy(
                        sessionState = SessionState.EXECUTING,
                        adkStage = AdkStage.EXECUTOR,
                        currentStepIndex = idx + 1,
                        statusBanner = "Step ${idx + 1}/${plan.commands.size}: ${cmd.type.wireVerb}",
                        overlayPillStatus = "Tapping...",
                    )
                }
                val decision = evaluateLegacySafety(cmd, obs.activePackage, settings)
                if (!decision.allowed) {
                    appendEvent("Guardrail", decision.reason, RiskLevel.BLOCKED)
                    auditLogRepository.logStep(taskId, "FLASH", obs.activePackage, obs.summaryText, cmd.rawLine, false, decision.reason)
                    continue
                }
                if (decision.requiresConfirmation) {
                    val approved = requestUserApproval(cmd, decision, "Confirm: ${decision.reason}")
                    if (!approved) {
                        auditLogRepository.logStep(taskId, "FLASH", obs.activePackage, obs.summaryText, cmd.rawLine, false, "Denied by user")
                        return LoopOutcome(executed, "CANCELLED", "Cancelled at human confirmation step")
                    }
                }
                val result = interactionEngine.executeCommand(cmd, settings.executionMode)
                executed++
                stepHistory.add("${cmd.type.wireVerb} -> ${result.message}")
                appendEvent("Flash", result.message, decision.riskLevel, cmd.rawLine)
                auditLogRepository.logStep(taskId, "FLASH", obs.activePackage, obs.summaryText, cmd.rawLine, result.success, result.message)
                if (cmd.type == CommandType.DONE) break
            }
            return LoopOutcome(executed, "COMPLETED", stepHistory.lastOrNull() ?: "Flash run finished")
        }

        // Real LLM-driven ARTEMIS Flash single-step loop
        var executed = 0
        for (stepIdx in 1..maxSteps) {
            waitIfPaused()
            val pkg = activePackageSafe()
            val block = SensitivePackageGuard.isBlocked(pkg)
            if (block.blocked) {
                appendEvent("Guardrail", block.reason, RiskLevel.BLOCKED)
                auditLogRepository.logStep(taskId, "FLASH", pkg, "Blocked package", "halt", false, block.reason)
                return LoopOutcome(executed, "CANCELLED", block.reason)
            }

            val pruned = ax?.capturePrunedTree() ?: PrunedUiTree(emptyList(), "", 0, 0)
            val ocrLines = if (pruned.nodes.size < 3) {
                ScreenCaptureService.instance?.captureBitmap()?.let { bmp ->
                    try {
                        locator.extractAllOcrLines(bmp)
                    } finally {
                        bmp.recycle()
                    }
                }.orEmpty()
            } else emptyList()

            _state.update {
                it.copy(
                    sessionState = SessionState.THINKING,
                    adkStage = AdkStage.PLANNER,
                    currentStepIndex = stepIdx,
                    statusBanner = "Flash step $stepIdx: deciding…",
                    overlayPillStatus = "Planning...",
                )
            }

            val sysPrompt = buildArtemisSystemPrompt()
            val userPrompt = buildFlashUserPrompt(goal, pkg, pruned, ocrLines, compressHistory(stepHistory))
            val rawOut = collectLlmOutput(provider, sysPrompt, userPrompt, settings)
            _state.update { it.copy(llmMetrics = provider.metrics.value) }

            val parsed = JsonActionParser.parse(rawOut).getOrNull()
            val action = parsed?.actions?.firstOrNull()
            if (action == null) {
                // Graceful offline fallback if model produced malformed JSON
                val obs = interactionEngine.observeCurrentScreen()
                val fallback = DecisionEngine.buildOfflineFallbackPlan(goal, obs).commands.firstOrNull()
                if (fallback != null) {
                    val res = interactionEngine.executeCommand(fallback, settings.executionMode)
                    executed++
                    stepHistory.add("fallback:${fallback.type.wireVerb} -> ${res.message}")
                    appendEvent("FlashFallback", res.message, RiskLevel.LOW)
                    auditLogRepository.logStep(taskId, "FLASH", pkg, pruned.promptText.take(120), fallback.rawLine, res.success, res.message)
                }
                break
            }

            if (action is JarvisAction.Done) {
                appendEvent("Flash", action.summary, RiskLevel.LOW)
                auditLogRepository.logStep(taskId, "FLASH", pkg, pruned.promptText.take(120), "done", true, action.summary)
                return LoopOutcome(executed, "COMPLETED", action.summary)
            }

            val ok = executeJarvisActionWithGuards(taskId, "FLASH", pkg, pruned, action, settings, stepHistory)
            if (!ok.allowed) {
                return LoopOutcome(executed, "CANCELLED", ok.summary)
            }
            executed++
            delay(380L)
        }
        return LoopOutcome(executed, "COMPLETED", stepHistory.lastOrNull() ?: "Flash loop completed")
    }

    private suspend fun runProAdkLoop(
        taskId: String,
        goal: String,
        provider: LocalLlmProvider,
        settings: AppSettings,
        stepHistory: MutableList<String>,
    ): LoopOutcome {
        val ax = JarvisAccessibilityService.currentInstance
        val providerReady = provider.isReady()

        // Stage 1: ADK Planner
        _state.update {
            it.copy(
                sessionState = SessionState.THINKING,
                adkStage = AdkStage.PLANNER,
                statusBanner = "ADK Planner: decomposing sub-goals…",
                overlayPillStatus = AdkStage.PLANNER.label,
            )
        }

        val initialPkg = activePackageSafe()
        val initialTree = ax?.capturePrunedTree() ?: PrunedUiTree(emptyList(), "", 0, 0)
        val subGoals = if (providerReady) {
            val plannerPrompt = """
                Decompose the user's Android goal into 2 to 5 concise sequential sub-goals.
                Return JSON: {"steps": ["step 1", "step 2", ...]}
                Goal: $goal
                Active app: $initialPkg
                Visible UI (${initialTree.estimatedTokens} tokens):
                ${initialTree.promptText}
            """.trimIndent()
            val out = collectLlmOutput(provider, "You are the ADK Planner. Output JSON with a 'steps' array.", plannerPrompt, settings)
            parseStepsJson(out).ifEmpty { listOf(goal) }
        } else {
            DecisionEngine.buildOfflineFallbackPlan(goal, interactionEngine.observeCurrentScreen())
                .commands
                .map { "${it.type.wireVerb}: ${it.rawLine}" }
                .ifEmpty { listOf(goal) }
        }

        _state.update {
            it.copy(
                plannerStepsPreview = subGoals,
                totalPlannedSteps = subGoals.size,
            )
        }
        appendEvent("ADK Planner", "Planned ${subGoals.size} sub-goal(s)", RiskLevel.LOW)

        if (!providerReady) {
            // Execute offline plan cleanly through Executor + Verifier stages
            val obs = interactionEngine.observeCurrentScreen()
            val plan = DecisionEngine.buildOfflineFallbackPlan(goal, obs)
            var executed = 0
            for ((idx, cmd) in plan.commands.take(settings.maxStepsPerTask.coerceAtLeast(1)).withIndex()) {
                waitIfPaused()
                val pkg = activePackageSafe()
                val block = SensitivePackageGuard.isBlocked(pkg)
                if (block.blocked) {
                    appendEvent("Guardrail", block.reason, RiskLevel.BLOCKED)
                    return LoopOutcome(executed, "CANCELLED", block.reason)
                }

                // Executor
                _state.update {
                    it.copy(
                        sessionState = SessionState.EXECUTING,
                        adkStage = AdkStage.EXECUTOR,
                        currentStepIndex = idx + 1,
                        statusBanner = "ADK Executor (${idx + 1}/${plan.commands.size}): ${cmd.type.wireVerb}",
                        overlayPillStatus = AdkStage.EXECUTOR.label,
                    )
                }
                val decision = evaluateLegacySafety(cmd, pkg, settings)
                if (!decision.allowed) {
                    appendEvent("Guardrail", decision.reason, RiskLevel.BLOCKED)
                    continue
                }
                if (decision.requiresConfirmation) {
                    val approved = requestUserApproval(cmd, decision, "ADK Guardrail: ${decision.reason}")
                    if (!approved) return LoopOutcome(executed, "CANCELLED", "Denied by user")
                }
                val res = interactionEngine.executeCommand(cmd, settings.executionMode)
                executed++

                // Verifier
                _state.update {
                    it.copy(
                        adkStage = AdkStage.VERIFIER,
                        statusBanner = "ADK Verifier: confirming ${cmd.type.wireVerb}",
                        overlayPillStatus = AdkStage.VERIFIER.label,
                    )
                }
                stepHistory.add("${cmd.type.wireVerb} -> ${res.message}")
                appendEvent("ADK Verifier", if (res.success) "Verified: ${res.message}" else "Note: ${res.message}", decision.riskLevel)
                auditLogRepository.logStep(taskId, "PRO_ADK", pkg, obs.summaryText, cmd.rawLine, res.success, res.message)
                delay(220L)
            }
            return LoopOutcome(executed, "COMPLETED", stepHistory.lastOrNull() ?: "ADK Pro workflow verified")
        }

        // Stage 2 & 3: ADK Executor -> Verifier loop per sub-goal
        var executed = 0
        for ((idx, subGoal) in subGoals.withIndex()) {
            waitIfPaused()
            val beforePkg = activePackageSafe()
            val block = SensitivePackageGuard.isBlocked(beforePkg)
            if (block.blocked) {
                appendEvent("Guardrail", block.reason, RiskLevel.BLOCKED)
                auditLogRepository.logStep(taskId, "PRO_ADK", beforePkg, "Blocked package", "halt", false, block.reason)
                return LoopOutcome(executed, "CANCELLED", block.reason)
            }

            val beforeTree = ax?.capturePrunedTree() ?: PrunedUiTree(emptyList(), "", 0, 0)
            _state.update {
                it.copy(
                    sessionState = SessionState.EXECUTING,
                    adkStage = AdkStage.EXECUTOR,
                    currentStepIndex = idx + 1,
                    statusBanner = "ADK Executor (${idx + 1}/${subGoals.size}): $subGoal",
                    overlayPillStatus = AdkStage.EXECUTOR.label,
                )
            }

            val execUserPrompt = """
                Overall Goal: $goal
                Current Sub-Goal (${idx + 1}/${subGoals.size}): $subGoal
                Compressed History: ${compressHistory(stepHistory)}
                Current Package: $beforePkg
                UI Tree (${beforeTree.estimatedTokens} tokens):
                ${beforeTree.promptText}
            """.trimIndent()
            val execOut = collectLlmOutput(provider, buildArtemisSystemPrompt(), execUserPrompt, settings)
            _state.update { it.copy(llmMetrics = provider.metrics.value) }

            val parsed = JsonActionParser.parse(execOut).getOrNull()
            val action = parsed?.actions?.firstOrNull() ?: continue
            if (action is JarvisAction.Done) {
                appendEvent("ADK Verifier", action.summary, RiskLevel.LOW)
                return LoopOutcome(executed, "COMPLETED", action.summary)
            }

            val execOutcome = executeJarvisActionWithGuards(taskId, "PRO_ADK", beforePkg, beforeTree, action, settings, stepHistory)
            if (!execOutcome.allowed) {
                return LoopOutcome(executed, "CANCELLED", execOutcome.summary)
            }
            executed++
            delay(450L)

            // Stage 3: ADK Verifier
            _state.update {
                it.copy(
                    adkStage = AdkStage.VERIFIER,
                    statusBanner = "ADK Verifier: checking screen delta…",
                    overlayPillStatus = AdkStage.VERIFIER.label,
                )
            }
            val afterPkg = activePackageSafe()
            val afterTree = ax?.capturePrunedTree() ?: PrunedUiTree(emptyList(), "", 0, 0)
            val screenChanged = afterPkg != beforePkg || afterTree.promptText != beforeTree.promptText
            val verifySummary = if (screenChanged) {
                "Verified state transition ($beforePkg → $afterPkg)"
            } else {
                "Completed action on $afterPkg (no screen tree transition yet)"
            }
            stepHistory.add("${action.wireName}: $verifySummary")
            appendEvent("ADK Verifier", verifySummary, RiskLevel.LOW)
            _state.update { it.copy(compressedHistory = compressHistory(stepHistory)) }
        }

        return LoopOutcome(executed, "COMPLETED", stepHistory.lastOrNull() ?: "ADK Pro workflow verified")
    }

    private data class ActionOutcome(val allowed: Boolean, val summary: String)

    private suspend fun executeJarvisActionWithGuards(
        taskId: String,
        modeLabel: String,
        activePkg: String,
        tree: PrunedUiTree,
        action: JarvisAction,
        settings: AppSettings,
        stepHistory: MutableList<String>,
    ): ActionOutcome {
        val ax = JarvisAccessibilityService.currentInstance
        val actionDesc = describeAction(action, tree)
        if (action is JarvisAction.OpenApp) {
            val block = SensitivePackageGuard.isBlocked(action.packageName)
            if (block.blocked) {
                appendEvent("Guardrail", block.reason, RiskLevel.BLOCKED)
                auditLogRepository.logStep(taskId, modeLabel, activePkg, "openApp(${action.packageName})", action.wireName, false, block.reason)
                return ActionOutcome(false, block.reason)
            }
        }

        if (settings.actionConfirmBeforeSensitives &&
            SensitivePackageGuard.requiresHumanConfirmation(action.wireName, actionDesc)
        ) {
            val cmd = AgentCommand(
                index = stepHistory.size + 1,
                type = CommandType.TAP,
                rawLine = actionDesc,
                args = mapOf("label" to actionDesc),
            )
            val decision = SafetyDecision(
                allowed = true,
                requiresConfirmation = true,
                riskLevel = RiskLevel.HIGH,
                reason = "Irreversible or external action requires explicit approval",
            )
            val approved = requestUserApproval(cmd, decision, "Approve action: $actionDesc")
            if (!approved) {
                auditLogRepository.logStep(taskId, modeLabel, activePkg, actionDesc, action.wireName, false, "Cancelled by human")
                return ActionOutcome(false, "Cancelled at Human-in-the-Loop confirmation")
            }
        }

        val ok: Boolean
        val detail: String
        when (action) {
            is JarvisAction.TapById -> {
                val match = locator.locateTarget(
                    tree = tree,
                    targetQuery = "",
                    nodeId = action.nodeId,
                    screenBitmap = ScreenCaptureService.instance?.captureBitmap(),
                )
                when (match) {
                    is LocatorMatch.AccessibilityNodeMatch -> {
                        cursorOverlay.pulseClick(500, 500, match.node.text.ifBlank { "Tap #${action.nodeId}" })
                        ok = ax?.tapById(match.node.id) == true
                        detail = "Tapped node [${match.node.id}] ${match.node.text}"
                    }
                    is LocatorMatch.OcrCoordinateMatch -> {
                        ok = ax?.tapCoord(match.pixelX, match.pixelY) == true
                        detail = "OCR fallback tapped '${match.matchedText}' at (${match.pixelX},${match.pixelY})"
                    }
                    else -> {
                        ok = ax?.tapById(action.nodeId) == true
                        detail = if (ok) "Tapped node #${action.nodeId}" else "Node #${action.nodeId} not found"
                    }
                }
            }
            is JarvisAction.TapCoord -> {
                val ocr = if (action.label.isNotBlank() && ax != null) {
                    val bmp = ScreenCaptureService.instance?.captureBitmap()
                    if (bmp != null) {
                        try {
                            locator.findViaOfflineOcr(bmp, action.label)
                        } finally {
                            bmp.recycle()
                        }
                    } else null
                } else null
                if (ocr != null) {
                    ok = ax?.tapCoord(ocr.pixelX, ocr.pixelY) == true
                    detail = "OCR matched '${ocr.matchedText}' at (${ocr.pixelX},${ocr.pixelY})"
                } else {
                    ok = ax?.tapCoord(action.x, action.y) == true
                    detail = "Tapped coordinates (${action.x},${action.y})"
                }
            }
            is JarvisAction.TypeText -> {
                ok = ax?.typeText(action.nodeId.takeIf { it > 0 }, action.text) == true
                detail = if (ok) "Typed '${action.text.take(24)}'" else "No editable field found"
            }
            is JarvisAction.Swipe -> {
                ok = ax?.swipe(action.direction) == true
                detail = "Swiped ${action.direction}"
            }
            is JarvisAction.Scroll -> {
                ok = ax?.scroll(action.direction) == true
                detail = "Scrolled ${action.direction}"
            }
            JarvisAction.PressBack -> {
                ok = ax?.pressBack() == true
                detail = "Pressed Back"
            }
            JarvisAction.PressHome -> {
                ok = ax?.pressHome() == true
                detail = "Pressed Home"
            }
            is JarvisAction.OpenApp -> {
                ok = appsHelper.launchBestMatch(action.packageName).isSuccess || ax?.openApp(action.packageName) == true
                detail = if (ok) "Opened ${action.packageName}" else "Unable to open ${action.packageName}"
            }
            is JarvisAction.Wait -> {
                delay(action.ms)
                ok = true
                detail = "Waited ${action.ms}ms"
            }
            is JarvisAction.Done -> {
                ok = true
                detail = action.summary
            }
        }

        stepHistory.add("${action.wireName} -> $detail")
        appendEvent("Executor", detail, RiskLevel.MEDIUM, actionDesc)
        auditLogRepository.logStep(taskId, modeLabel, activePkg, tree.promptText.take(120), actionDesc, ok, detail)
        return ActionOutcome(true, detail)
    }

    private suspend fun handleBuiltInRoutineIfMatched(
        goal: String,
        taskId: String,
        mode: ArtemisExecutionMode,
    ): Boolean {
        val low = goal.lowercase()
        return when {
            low.contains("morning focus") -> {
                _state.update {
                    it.copy(
                        sessionState = SessionState.EXECUTING,
                        adkStage = AdkStage.EXECUTOR,
                        statusBanner = "Running Morning Focus Mode…",
                        overlayPillStatus = "Tapping...",
                    )
                }
                val saved = fileCreator.createDocument(
                    "morning_focus.txt",
                    "JARVIS Morning Focus Checklist\n1. Enable Do Not Disturb\n2. Deep Work Block (90m)\n3. Review Priority Tasks\n",
                )
                val dndOpened = runCatching {
                    context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
                val msg = buildString {
                    append("Morning Focus Mode ready: ")
                    append(saved.getOrNull()?.displayPath ?: "checklist generated")
                    if (dndOpened) append(" • Opened Sound/DND settings")
                }
                appendEvent("Routine", msg, RiskLevel.LOW)
                auditLogRepository.logStep(taskId, mode.shortLabel, context.packageName, "Routine: Morning Focus", "focus_setup", true, msg)
                _state.update { it.copy(statusBanner = msg) }
                true
            }
            low.contains("autoqa") || low.contains("check app crashes") -> {
                _state.update {
                    it.copy(
                        sessionState = SessionState.EXECUTING,
                        adkStage = AdkStage.VERIFIER,
                        statusBanner = "AutoQA: Inspecting UI tree & OCR…",
                        overlayPillStatus = "Verifying...",
                    )
                }
                val ax = JarvisAccessibilityService.currentInstance
                val pkg = activePackageSafe()
                val tree = ax?.capturePrunedTree()
                val crashTokens = listOf("isn't responding", "keeps stopping", "has stopped", "fatal exception", "crash")
                val uiText = tree?.promptText.orEmpty().lowercase()
                val ocrText = ScreenCaptureService.instance?.captureBitmap()?.let { bmp ->
                    try {
                        locator.extractAllOcrLines(bmp).joinToString(" ").lowercase()
                    } finally {
                        bmp.recycle()
                    }
                }.orEmpty()
                val matchedCrash = crashTokens.firstOrNull { uiText.contains(it) || ocrText.contains(it) }
                val passed = matchedCrash == null
                val summary = if (passed) {
                    "AutoQA PASS on $pkg (${tree?.nodes?.size ?: 0} pruned nodes, no crash/ANR detected)"
                } else {
                    "AutoQA ALERT on $pkg: detected '$matchedCrash'"
                }
                appendEvent("AutoQA", summary, if (passed) RiskLevel.LOW else RiskLevel.HIGH)
                auditLogRepository.logStep(taskId, "PRO_ADK", pkg, "Nodes=${tree?.nodes?.size ?: 0}", "auto_qa_check", passed, summary)
                _state.update { it.copy(statusBanner = summary) }
                true
            }
            low.contains("clear junk") || low.contains("toggle dnd") -> {
                _state.update {
                    it.copy(
                        sessionState = SessionState.EXECUTING,
                        adkStage = AdkStage.EXECUTOR,
                        statusBanner = "Opening Storage & DND controls…",
                        overlayPillStatus = "Tapping...",
                    )
                }
                val storageOpened = runCatching {
                    context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
                val summary = if (storageOpened) {
                    "Opened Android Storage Manager for cache cleanup & ready for DND toggle."
                } else {
                    appsHelper.launchBestMatch("settings")
                    "Opened System Settings for storage & DND controls."
                }
                appendEvent("Routine", summary, RiskLevel.LOW)
                auditLogRepository.logStep(taskId, mode.shortLabel, context.packageName, "Storage + DND", "open_storage_dnd", true, summary)
                _state.update { it.copy(statusBanner = summary) }
                true
            }
            else -> false
        }
    }

    private suspend fun collectLlmOutput(
        provider: LocalLlmProvider,
        systemPrompt: String,
        userPrompt: String,
        settings: AppSettings,
    ): String {
        val sb = StringBuilder()
        runCatching {
            provider.streamGenerate(
                LlmCompletionRequest(
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    maxTokens = 360,
                    temperature = 0.1f,
                    grammar = JSON_ACTION_GBNF_GRAMMAR,
                    modelName = settings.localBridgeModel.ifBlank { settings.selectedModelName },
                    reuseKvCachePrefix = true,
                )
            ).collect { ev ->
                if (ev.textDelta.isNotEmpty()) sb.append(ev.textDelta)
                if (ev.error != null) SanitizedLogger.w("ArtemisEngine", "LLM note: ${ev.error}")
            }
        }
        return sb.toString()
    }

    private fun parseStepsJson(raw: String): List<String> = runCatching {
        val cleaned = JsonActionParser.stripMarkdownFences(raw)
        val start = cleaned.indexOf('{')
        if (start < 0) return@runCatching emptyList()
        val obj = JSONObject(cleaned.substring(start))
        val arr = obj.optJSONArray("steps") ?: return@runCatching emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }.take(6)
    }.getOrDefault(emptyList())

    private suspend fun requestUserApproval(
        command: AgentCommand,
        decision: SafetyDecision,
        banner: String,
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        confirmationDeferred = deferred
        _state.update {
            it.copy(
                sessionState = SessionState.AWAITING_CONFIRMATION,
                adkStage = AdkStage.AWAITING_APPROVAL,
                pendingConfirmation = ExecutionConfirmationRequest(command, decision),
                pendingSummary = banner,
                statusBanner = banner,
                overlayPillStatus = AdkStage.AWAITING_APPROVAL.label,
            )
        }
        val approved = deferred.await()
        confirmationDeferred = null
        _state.update { it.copy(pendingConfirmation = null, pendingSummary = "") }
        return approved
    }

    private fun evaluateLegacySafety(
        cmd: AgentCommand,
        activePackage: String,
        settings: AppSettings,
    ): SafetyDecision {
        val text = "${cmd.type.wireVerb} ${cmd.rawLine} ${cmd.args.values.joinToString(" ")}"
        val block = SensitivePackageGuard.isBlocked(activePackage)
        if (block.blocked) {
            return SafetyDecision(false, false, RiskLevel.BLOCKED, block.reason)
        }
        val needsConfirm = settings.actionConfirmBeforeSensitives &&
            SensitivePackageGuard.requiresHumanConfirmation(cmd.type.wireVerb, text)
        return SafetyDecision(
            allowed = true,
            requiresConfirmation = needsConfirm,
            riskLevel = if (needsConfirm) RiskLevel.HIGH else RiskLevel.MEDIUM,
            reason = if (needsConfirm) "Irreversible action paused for approval" else "Authorized",
        )
    }

    private suspend fun waitIfPaused() {
        while (pauseRequested) {
            delay(180L)
        }
    }

    private fun selectProvider(backend: LocalLlmBackend): LocalLlmProvider = when (backend) {
        LocalLlmBackend.EMBEDDED_LLAMA_CPP -> embeddedProvider
        LocalLlmBackend.LOCAL_OPENAI_BRIDGE -> bridgeProvider
    }

    private fun activePackageSafe(): String =
        JarvisAccessibilityService.currentInstance?.activePackageName().orEmpty().ifBlank { context.packageName }

    private fun compressHistory(history: List<String>): String =
        if (history.isEmpty()) "none" else history.takeLast(4).joinToString(" | ").take(280)

    private fun describeAction(action: JarvisAction, tree: PrunedUiTree): String = when (action) {
        is JarvisAction.TapById -> {
            val label = tree.nodes.firstOrNull { it.id == action.nodeId }?.text.orEmpty()
            "tapById(${action.nodeId}${if (label.isNotBlank()) " '$label'" else ""})"
        }
        is JarvisAction.TapCoord -> "tapCoord(${action.x},${action.y} ${action.label})".trim()
        is JarvisAction.TypeText -> "typeText(${action.nodeId}, '${action.text.take(24)}')"
        is JarvisAction.Swipe -> "swipe(${action.direction})"
        is JarvisAction.Scroll -> "scroll(${action.direction})"
        JarvisAction.PressBack -> "pressBack()"
        JarvisAction.PressHome -> "pressHome()"
        is JarvisAction.OpenApp -> "openApp(${action.packageName})"
        is JarvisAction.Wait -> "wait(${action.ms})"
        is JarvisAction.Done -> "done(${action.summary})"
    }

    private fun buildArtemisSystemPrompt(): String = """
        You are JARVIS Phone OS, an offline autonomous Android agent using ARTEMIS compact UI trees.
        Respond strictly with a single JSON object (no markdown):
        {"thought":"short reason","action":"tapById|tapCoord|typeText|swipe|scroll|pressBack|pressHome|openApp|wait|done","nodeId":1,"x":540,"y":960,"text":"","dir":"up","packageName":"","summary":""}
        Available actions: tapById, tapCoord, typeText, swipe, scroll, pressBack, pressHome, openApp, wait, done.
    """.trimIndent()

    private fun buildFlashUserPrompt(
        goal: String,
        pkg: String,
        tree: PrunedUiTree,
        ocrLines: List<String>,
        history: String,
    ): String = buildString {
        append("Goal: ").append(goal).append('\n')
        append("Package: ").append(pkg).append('\n')
        append("History: ").append(history).append('\n')
        append("UI Tree (~").append(tree.estimatedTokens).append(" tokens):\n")
        append(tree.promptText.ifBlank { "(empty tree)" }).append('\n')
        if (ocrLines.isNotEmpty()) {
            append("Offline OCR lines: ").append(ocrLines.joinToString(" | ")).append('\n')
        }
    }

    private fun appendEvent(actor: String, summary: String, riskLevel: RiskLevel, raw: String = "") {
        _state.update { st ->
            st.copy(
                events = (st.events + TaskEvent(
                    actor = actor,
                    summary = summary,
                    riskLevel = riskLevel,
                    rawCommand = raw,
                )).takeLast(80),
            )
        }
    }
}
