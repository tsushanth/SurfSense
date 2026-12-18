package com.kreativekoala.surfsense.update

/**
 * Pure decision for the Google Play in-app update prompt. No Android types, so every rule is covered by JVM tests.
 *
 * The prompt is offered only when ALL of these hold:
 *  - the app was installed by Google Play (in-app updates do not work for any other installer);
 *  - Play reports an update and allows the update type we would start;
 *  - the update has been available for at least [MIN_STALENESS_DAYS] days (null = Play did not say, which counts as fine);
 *  - we have not already prompted for this version code within [REPROMPT_WINDOW_MILLIS];
 *  - the app says it is a good moment ([canInterrupt]).
 */
object UpdatePromptPolicy {
    const val PLAY_INSTALLER = "com.android.vending"
    const val MIN_STALENESS_DAYS = 2
    const val REPROMPT_WINDOW_MILLIS = 7L * 24 * 60 * 60 * 1000

    /** [lastPromptedVersion] is 0 when we never prompted. */
    fun shouldPrompt(
        installerIsPlay: Boolean,
        updateAvailable: Boolean,
        flexibleAllowed: Boolean,
        stalenessDays: Int?,
        versionCode: Int,
        lastPromptedVersion: Int,
        lastPromptedAtMillis: Long,
        nowMillis: Long,
        canInterrupt: () -> Boolean = { true },
    ): Boolean {
        if (!installerIsPlay) return false
        if (!updateAvailable || !flexibleAllowed) return false
        if (stalenessDays != null && stalenessDays < MIN_STALENESS_DAYS) return false
        // A clock that moved backwards gives a negative elapsed time; treat that as "still inside the window".
        if (lastPromptedVersion == versionCode && nowMillis - lastPromptedAtMillis < REPROMPT_WINDOW_MILLIS) return false
        return canInterrupt()
    }
}
