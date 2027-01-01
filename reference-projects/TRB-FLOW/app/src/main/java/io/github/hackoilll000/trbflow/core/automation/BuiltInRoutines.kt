package io.github.hackoilll000.trbflow.core.automation

enum class RoutineCategory(val label: String) {
    FOCUS("Focus"),
    QA("AutoQA"),
    SYSTEM("Maintenance"),
}

data class JarvisRoutine(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: RoutineCategory,
    val defaultMode: ArtemisExecutionMode,
    val naturalLanguageGoal: String,
    val badgeText: String,
)

object BuiltInRoutines {

    val allRoutines: List<JarvisRoutine> = listOf(
        JarvisRoutine(
            id = "morning_focus_mode",
            title = "Morning Focus Mode",
            subtitle = "Opens Sound & Do Not Disturb settings, checks schedule, and creates a daily focus checklist.",
            category = RoutineCategory.FOCUS,
            defaultMode = ArtemisExecutionMode.FLASH,
            naturalLanguageGoal = "Enable Morning Focus Mode: open sound settings and create file morning_focus.txt with Top 3 priorities for deep work",
            badgeText = "FLASH • 1-TAP",
        ),
        JarvisRoutine(
            id = "auto_qa_crash_check",
            title = "Check App Crashes (AutoQA)",
            subtitle = "Inspects active UI tree & OCR screen text for crash/ANR dialogs, logs pass/fail audit report.",
            category = RoutineCategory.QA,
            defaultMode = ArtemisExecutionMode.PRO,
            naturalLanguageGoal = "Run AutoQA crash check on current UI tree and verify no crash or not responding dialog is present",
            badgeText = "PRO • ADK QA",
        ),
        JarvisRoutine(
            id = "clear_junk_toggle_dnd",
            title = "Clear Junk & Toggle DND",
            subtitle = "Opens Android Storage Manager for safe cleanup review and launches Do Not Disturb controls.",
            category = RoutineCategory.SYSTEM,
            defaultMode = ArtemisExecutionMode.PRO,
            naturalLanguageGoal = "Clear junk cache in device storage settings and toggle Do Not Disturb",
            badgeText = "PRO • SAFE",
        ),
    )
}
