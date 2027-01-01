package io.github.hackoilll000.trbflow

import io.github.hackoilll000.trbflow.core.safety.SensitivePackageGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitivePackageGuardTest {

    @Test
    fun `hard-blocks known banking, UPI, password vault, and lock-screen packages`() {
        assertTrue(SensitivePackageGuard.isBlocked("com.phonepe.app").blocked)
        assertTrue(SensitivePackageGuard.isBlocked("net.one97.paytm").blocked)
        assertTrue(SensitivePackageGuard.isBlocked("com.google.android.apps.nbu.paisa.user").blocked)
        assertTrue(SensitivePackageGuard.isBlocked("com.sbi.lotusintouch").blocked)
        assertTrue(SensitivePackageGuard.isBlocked("com.x8bit.bitwarden").blocked)
        assertTrue(SensitivePackageGuard.isBlocked("com.android.keyguard").blocked)
        assertTrue(SensitivePackageGuard.isBlocked("com.example.mybank.app").blocked)
        assertTrue(SensitivePackageGuard.isBlocked("com.launcher", windowTitle = "Lock Screen").blocked)
    }

    @Test
    fun `allows normal productivity and system settings packages`() {
        assertFalse(SensitivePackageGuard.isBlocked("com.android.settings").blocked)
        assertFalse(SensitivePackageGuard.isBlocked("com.google.android.deskclock").blocked)
        assertFalse(SensitivePackageGuard.isBlocked("io.github.hackoilll000.trbflow").blocked)
    }

    @Test
    fun `flags irreversible actions for Human-in-the-Loop confirmation`() {
        assertTrue(SensitivePackageGuard.requiresHumanConfirmation("tapById", "Send Message"))
        assertTrue(SensitivePackageGuard.requiresHumanConfirmation("tapCoord", "Delete Account"))
        assertTrue(SensitivePackageGuard.requiresHumanConfirmation("tapById", "Confirm Order"))
        assertFalse(SensitivePackageGuard.requiresHumanConfirmation("tapById", "Open Wi-Fi Settings"))
    }
}
