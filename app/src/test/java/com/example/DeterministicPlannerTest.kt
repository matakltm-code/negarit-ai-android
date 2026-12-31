package com.example

import com.example.engine.DeterministicPlanner
import com.example.engine.EthiopianTimeConverter
import com.example.model.ActionPlan
import com.example.model.SafetyPolicy
import com.example.model.UserPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeterministicPlannerTest {

    @Test
    fun normalize_stripsZeroWidthGeezPunctuationAndCollapsesWhitespace() {
        val raw = " \tለአበበ\u200B   ደውል።፣\n "
        assertEquals("ለአበበ ደውል", DeterministicPlanner.normalize(raw))
    }

    @Test
    fun foldGeezHomophones_normalizesAllFourAmharicHomophoneFamilies() {
        // ሐ/ኀ -> ሀ, ሠ -> ሰ, ዐ -> አ, ፀ -> ጸ
        assertEquals("ሀሁሂሃሄህሆ", DeterministicPlanner.foldGeezHomophones("ሐሑሒሓሔሕሖ"))
        assertEquals("ሀሁሂሃሄህሆ", DeterministicPlanner.foldGeezHomophones("ኀኁኂኃኄኅኆ"))
        assertEquals("ሰሱሲሳሴስሶ", DeterministicPlanner.foldGeezHomophones("ሠሡሢሣሤሥሦ"))
        assertEquals("አኡኢኣኤእኦ", DeterministicPlanner.foldGeezHomophones("ዐዑዒዓዔዕዖ"))
        assertEquals("ጸጹጺጻጼጽጾ", DeterministicPlanner.foldGeezHomophones("ፀፁፂፃፄፅፆ"))
    }

    @Test
    fun parseOrNull_matchesContactsAndKeywordsAcrossGeezHomophones() {
        // ዐበበ uses ዐ instead of አ
        val callHomophone = DeterministicPlanner.parseOrNull("ለዐበበ ደውል")
        assertTrue(callHomophone is ActionPlan.DialIntent)
        callHomophone as ActionPlan.DialIntent
        assertEquals("Abebe", callHomophone.contactName)
        assertEquals("+251911234567", callHomophone.phoneNumber)

        // ሠላም uses ሠ instead of ሰ, ከሰዓት uses ዓ instead of አ
        val alarmEveningHomophone = DeterministicPlanner.extractAlarmTime("ማንቂያ ሠዓት 2፡15 ከሰዓት")
        assertEquals(20, alarmEveningHomophone.hour24)
        assertEquals(15, alarmEveningHomophone.minute)
    }

    @Test
    fun convertEthiopicNumerals_convertsUnitsTensAndCompounds() {
        assertEquals("1", DeterministicPlanner.convertEthiopicNumerals("፩"))
        assertEquals("12:30", DeterministicPlanner.convertEthiopicNumerals("፲፪:፴"))
        assertEquals("3:45", DeterministicPlanner.convertEthiopicNumerals("፫:፵፭"))
        assertEquals("99", DeterministicPlanner.convertEthiopicNumerals("፺፱"))
    }

    @Test
    fun parseOrNull_handlesEthiopicNumeralsInAlarmCommands() {
        val dawn = DeterministicPlanner.parseOrNull("ማንቂያ ሰዓት ፲፪፡፴ አድርግ")
        assertTrue(dawn is ActionPlan.AlarmIntent)
        dawn as ActionPlan.AlarmIntent
        assertEquals(6, dawn.hour24)
        assertEquals(30, dawn.minute)

        val evening = DeterministicPlanner.parseOrNull("ማንቂያ ሰዓት ፫፡፲፭ ማታ")
        assertTrue(evening is ActionPlan.AlarmIntent)
        evening as ActionPlan.AlarmIntent
        assertEquals(21, evening.hour24)
        assertEquals(15, evening.minute)
    }

    @Test
    fun parseOrNull_handlesAmharicEnglishCodeSwitching() {
        val callMixed = DeterministicPlanner.parseOrNull("Abebe call አድርግ please")
        assertTrue(callMixed is ActionPlan.DialIntent)
        callMixed as ActionPlan.DialIntent
        assertEquals("Abebe", callMixed.contactName)

        val smsMixed = DeterministicPlanner.parseOrNull("Send SMS to ኤልሳ: ደርሻለሁ bro")
        assertTrue(smsMixed is ActionPlan.SmsDraftIntent)
        smsMixed as ActionPlan.SmsDraftIntent
        assertEquals("Elsa", smsMixed.contactName)
        assertEquals("ደርሻለሁ bro", smsMixed.body)

        val torchMixed = DeterministicPlanner.parseOrNull("ፍላሽ off አድርግ")
        assertTrue(torchMixed is ActionPlan.TorchToggle)
        assertFalse((torchMixed as ActionPlan.TorchToggle).turnOn)

        val openTelebirrMixed = DeterministicPlanner.parseOrNull("Please open ቴሌብር")
        assertTrue(openTelebirrMixed is ActionPlan.LaunchAppIntent)
        openTelebirrMixed as ActionPlan.LaunchAppIntent
        assertEquals("cn.tydic.ethiopay", openTelebirrMixed.packageName)
        assertTrue(openTelebirrMixed.safetyGateTriggered)

        val noteMixed = DeterministicPlanner.parseOrNull("Quick note: ዳቦ መግዛት")
        assertTrue(noteMixed is ActionPlan.SaveNote)
        assertEquals("ዳቦ መግዛት", (noteMixed as ActionPlan.SaveNote).noteText)
    }

    @Test
    fun extractAlarmTime_handlesMalformedColonsSpacingAndDefaults() {
        val spaced = DeterministicPlanner.extractAlarmTime("Set alarm 7 : 05   pm")
        assertEquals(19, spaced.hour24)
        assertEquals(5, spaced.minute)

        val geezColonSpaced = DeterministicPlanner.extractAlarmTime("ማንቂያ 1 ፡ 45 ማታ")
        assertEquals(19, geezColonSpaced.hour24)
        assertEquals(45, geezColonSpaced.minute)

        // Missing time falls back safely to 12:30 LT (6:30 AM)
        val fallback = DeterministicPlanner.extractAlarmTime("ማንቂያ አድርግ")
        assertEquals(6, fallback.hour24)
        assertEquals(30, fallback.minute)

        // Out-of-range minutes clamp safely
        val clamped = EthiopianTimeConverter.ethiopianTo24Hour(12, 99, isEveningOrNight = false)
        assertEquals(59, clamped.minute)
    }

    @Test
    fun parseOrNull_handlesEmptyNoisyAndSensitiveInputsFailClosed() {
        assertNull(DeterministicPlanner.parseOrNull(""))
        assertNull(DeterministicPlanner.parseOrNull("   \u200B።፣   "))
        assertNull(DeterministicPlanner.parseOrNull("??? ### !!!"))

        // Sensitive banking / USSD / secret keywords stay fail-closed even with noise
        val prefs = UserPreferences(blockBankingAppsEnabled = true, alwaysAskEnabled = false)
        val ussdNoisy = DeterministicPlanner.parseOrNull("  *804#\u200B። ")
        assertNotNull(ussdNoisy)
        assertTrue(SafetyPolicy.isHardBlocked(ussdNoisy!!, prefs))

        val otpFallback = DeterministicPlanner.parse("ምንድነው OTP pin code?")
        assertTrue(otpFallback is ActionPlan.LaunchAppIntent)
        assertTrue((otpFallback as ActionPlan.LaunchAppIntent).safetyGateTriggered)
        assertTrue(SafetyPolicy.isHardBlocked(otpFallback, prefs))

        // Unknown benign transcript returns null from Tier 1 and falls back to Tier 2 SaveNote
        val unknown = "ነገ የአየር ሁኔታ ምን ይመስላል"
        assertNull(DeterministicPlanner.parseOrNull(unknown))
        val fallbackNote = DeterministicPlanner.parse(unknown, fallbackTier = 2)
        assertTrue(fallbackNote is ActionPlan.SaveNote)
        assertEquals(2, fallbackNote.tier)
    }
}
