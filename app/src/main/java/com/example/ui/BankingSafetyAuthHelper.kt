package com.example.ui

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

sealed interface BankingAuthResult {
    data object Authenticated : BankingAuthResult
    data class Denied(val reason: String) : BankingAuthResult
}

/**
 * Fail-closed biometric / device-credential gate required before disabling
 * `Block Banking Apps from Voice Control`. Never disables protection if cancelled or unavailable.
 */
object BankingSafetyAuthHelper {

    private fun allowedAuthenticators(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
    }

    fun canAuthenticate(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(allowedAuthenticators()) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun authenticateToDisableBankingBlock(
        activity: FragmentActivity,
        onResult: (BankingAuthResult) -> Unit
    ) {
        val manager = BiometricManager.from(activity)
        val status = manager.canAuthenticate(allowedAuthenticators())
        if (status != BiometricManager.BIOMETRIC_SUCCESS) {
            val message = when (status) {
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
                    "Set up a screen lock or biometric first to change banking protection."
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                    "Biometric / device credential verification unavailable — banking safety remains ON."
                else -> "Device verification unavailable — banking safety remains ON."
            }
            onResult(BankingAuthResult.Denied(message))
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onResult(BankingAuthResult.Authenticated)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onResult(
                    BankingAuthResult.Denied(
                        "Verification cancelled — banking safety remains ON ($errString)."
                    )
                )
            }

            override fun onAuthenticationFailed() {
                // Keep prompt open until user succeeds or cancels.
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Verify to Disable Banking Safety")
            .setSubtitle("Confirms you want to turn off Telebirr, CBE, USSD & OTP voice blocking")
            .setAllowedAuthenticators(allowedAuthenticators())
            .build()

        runCatching {
            prompt.authenticate(promptInfo)
        }.onFailure { err ->
            onResult(
                BankingAuthResult.Denied(
                    "Authentication error (${err.message ?: "unknown"}) — banking safety remains ON."
                )
            )
        }
    }
}
