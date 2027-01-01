package io.github.hackoilll000.trbflow.core.safety

data class PackageBlockResult(
    val blocked: Boolean,
    val category: String = "",
    val reason: String = "",
)

/**
 * Mandatory security guardrail that hard-blocks automated UI reading, OCR, or tapping
 * inside banking, UPI/payment, password manager, and system lock-screen packages.
 */
object SensitivePackageGuard {

    private val exactBlockedPackages: Map<String, String> = mapOf(
        // UPI & Digital Wallets
        "com.phonepe.app" to "UPI / Payments",
        "net.one97.paytm" to "UPI / Payments",
        "com.google.android.apps.nbu.paisa.user" to "UPI / Payments",
        "in.org.npci.upiapp" to "UPI / Payments",
        "com.dreamplug.androidapp" to "UPI / Payments",
        "com.mobikwik_new" to "UPI / Payments",
        "com.freecharge.android" to "UPI / Payments",
        "in.amazon.mShop.android.shopping" to "Shopping / Pay",
        // Major Banking Apps
        "com.sbi.lotusintouch" to "Banking",
        "com.csam.icici.bank.imobile" to "Banking",
        "com.snapwork.hdfc" to "Banking",
        "com.axis.mobile" to "Banking",
        "com.msf.kbank.mobile" to "Banking",
        "com.bankofbaroda.mconnect" to "Banking",
        "com.chase.sig.android" to "Banking",
        "com.wf.wellsfargomobile" to "Banking",
        "com.infonow.bofa" to "Banking",
        "com.paypal.android.p2pmobile" to "Payments",
        // Password Managers & 2FA Vaults
        "com.x8bit.bitwarden" to "Password Manager",
        "com.keepassdroid" to "Password Manager",
        "keepass2android.keepass2android" to "Password Manager",
        "com.agilebits.onepassword" to "Password Manager",
        "com.lastpass.lpandroid" to "Password Manager",
        "com.dashlane" to "Password Manager",
        "com.proton.android.pass" to "Password Manager",
        "com.google.android.apps.authenticator2" to "2FA Authenticator",
        "com.authy.authy" to "2FA Authenticator",
        // System Lock-Screen, Keyguard & Credential Prompts
        "com.android.keyguard" to "System Lock Screen",
        "com.android.systemui.keyguard" to "System Lock Screen",
        "com.samsung.android.biometrics.app.setting" to "System Biometrics",
        "com.google.android.gms.auth" to "Credential Prompt",
    )

    private val bankingTokens = listOf(
        "bank", "banking", "sbi", "hdfc", "icici", "axis", "kotak", "citibank", "hsbc",
    )
    private val upiPaymentTokens = listOf(
        "upi", "bhim", "phonepe", "paytm", "gpay", "razorpay", "paypal", "venmo", "cashapp", "wallet",
    )
    private val vaultTokens = listOf(
        "bitwarden", "keepass", "1password", "onepassword", "lastpass", "dashlane", "password", "authenticator", "keyguard",
    )
    private val irreversibleActionTokens = listOf(
        "send", "sms", "email", "message", "delete", "remove", "uninstall", "erase",
        "submit", "checkout", "pay", "transfer", "confirm order", "post", "publish",
    )

    fun isBlocked(packageName: String, windowTitle: String = ""): PackageBlockResult {
        val pkg = packageName.trim().lowercase()
        val title = windowTitle.trim().lowercase()
        if (pkg.isEmpty() && title.isEmpty()) return PackageBlockResult(blocked = false)

        exactBlockedPackages[pkg]?.let { category ->
            return PackageBlockResult(
                blocked = true,
                category = category,
                reason = "Hard-blocked sensitive package ($category): $pkg",
            )
        }

        val combined = "$pkg $title"
        if (pkg.contains("keyguard") || title.contains("lock screen") || title.contains("enter pin")) {
            return PackageBlockResult(
                blocked = true,
                category = "System Lock Screen",
                reason = "Hard-blocked lock screen / PIN prompt.",
            )
        }
        if (vaultTokens.any { tokenMatches(combined, it) }) {
            return PackageBlockResult(
                blocked = true,
                category = "Password Manager / Vault",
                reason = "Hard-blocked password manager or 2FA vault ($pkg).",
            )
        }
        if (upiPaymentTokens.any { tokenMatches(combined, it) }) {
            return PackageBlockResult(
                blocked = true,
                category = "UPI / Payment",
                reason = "Hard-blocked UPI / payment app ($pkg).",
            )
        }
        if (bankingTokens.any { tokenMatches(combined, it) }) {
            return PackageBlockResult(
                blocked = true,
                category = "Banking",
                reason = "Hard-blocked banking app ($pkg).",
            )
        }

        return PackageBlockResult(blocked = false)
    }

    fun requiresHumanConfirmation(actionName: String, targetText: String): Boolean {
        val combined = "$actionName $targetText".lowercase()
        return irreversibleActionTokens.any { tok ->
            Regex("""\b${Regex.escape(tok)}\b""").containsMatchIn(combined)
        }
    }

    fun allHardBlockedPackages(): List<Pair<String, String>> =
        exactBlockedPackages.entries.map { it.key to it.value }

    private fun tokenMatches(haystack: String, token: String): Boolean {
        if ((token.length >= 5 || token == "bank") && haystack.contains(token)) return true
        return Regex("""(^|[^a-z0-9])${Regex.escape(token)}([^a-z0-9]|$)""").containsMatchIn(haystack)
    }
}
