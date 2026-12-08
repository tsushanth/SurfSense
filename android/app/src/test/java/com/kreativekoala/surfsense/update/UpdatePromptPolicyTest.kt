package com.kreativekoala.surfsense.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePromptPolicyTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    private fun decide(
        installerIsPlay: Boolean = true,
        updateAvailable: Boolean = true,
        flexibleAllowed: Boolean = true,
        stalenessDays: Int? = 3,
        versionCode: Int = 20,
        lastPromptedVersion: Int = 0,
        lastPromptedAtMillis: Long = 0L,
        nowMillis: Long = now,
        canInterrupt: () -> Boolean = { true },
    ) = UpdatePromptPolicy.shouldPrompt(
        installerIsPlay, updateAvailable, flexibleAllowed, stalenessDays, versionCode,
        lastPromptedVersion, lastPromptedAtMillis, nowMillis, canInterrupt,
    )

    @Test fun promptsWhenEveryRuleIsMet() = assertTrue(decide())

    @Test fun notFromPlay() = assertFalse(decide(installerIsPlay = false))

    @Test fun noUpdateAvailable() = assertFalse(decide(updateAvailable = false))

    @Test fun flexibleNotAllowed() = assertFalse(decide(flexibleAllowed = false))

    @Test fun unknownStalenessIsFine() = assertTrue(decide(stalenessDays = null))

    @Test fun freshReleaseWaits() {
        assertFalse(decide(stalenessDays = 0))
        assertFalse(decide(stalenessDays = 1))
    }

    @Test fun twoDaysOldIsEnough() = assertTrue(decide(stalenessDays = 2))

    @Test fun samePromptInsideSevenDaysIsSuppressed() {
        assertFalse(decide(lastPromptedVersion = 20, lastPromptedAtMillis = now - 6 * day))
        assertFalse(decide(lastPromptedVersion = 20, lastPromptedAtMillis = now))
    }

    @Test fun samePromptAfterSevenDaysIsAllowedAgain() {
        assertTrue(decide(lastPromptedVersion = 20, lastPromptedAtMillis = now - 7 * day))
        assertTrue(decide(lastPromptedVersion = 20, lastPromptedAtMillis = now - 30 * day))
    }

    @Test fun newerVersionPromptsEvenInsideTheWindow() =
        assertTrue(decide(versionCode = 21, lastPromptedVersion = 20, lastPromptedAtMillis = now - day))

    @Test fun clockMovedBackStaysSuppressed() =
        assertFalse(decide(lastPromptedVersion = 20, lastPromptedAtMillis = now + day))

    @Test fun badMomentBlocks() = assertFalse(decide(canInterrupt = { false }))

    @Test fun canInterruptIsNotAskedWhenAnotherRuleAlreadyFailed() {
        var asked = false
        decide(installerIsPlay = false, canInterrupt = { asked = true; true })
        assertFalse(asked)
    }

    @Test fun canInterruptDefaultsToTrue() = assertTrue(
        UpdatePromptPolicy.shouldPrompt(true, true, true, 5, 20, 0, 0L, now)
    )
}
