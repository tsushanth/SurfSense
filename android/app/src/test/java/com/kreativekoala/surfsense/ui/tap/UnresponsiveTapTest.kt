package com.kreativekoala.surfsense.ui.tap

import com.kreativekoala.surfsense.insights.WeekModel
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Audit 2026-12-29: every tap ends in navigation, a state change, progress or a message. */
class UnresponsiveTapTest {
    private val src = File("src/main/java/com/kreativekoala/surfsense")
    private fun read(path: String) = File(src, path).readText()

    /** Empty content: a week with no usage has no share text, and the Share tap then says so instead of doing nothing. */
    @Test fun shareWithNoWeekDataShowsAMessage() {
        val empty = WeekModel.build(emptyList(), "2026-12-29")
        assertNull(WeekModel.shareText(empty, summary = { _, _ -> "x" }, change = { "y" }))
        assertTrue(read("ui/screens/WeekScreen.kt").contains("R.string.week_share_nothing"))
    }

    @Test fun exportWithNoSavePickerSaysSo() {
        assertTrue(read("ui/screens/SettingsScreen.kt").contains("R.string.export_no_picker"))
    }

    @Test fun linksNeverFailSilently() {
        val settings = read("ui/screens/SettingsScreen.kt")
        assertTrue(Regex("""catch \(_: Exception\) \{\s*android\.widget\.Toast\.makeText\(context, R\.string\.tap_no_browser""").containsMatchIn(settings))
    }

    /** A refused notification permission leaves the switch off: the person is told why (no dialog after "don't ask again"). */
    @Test fun refusedNotificationsAnswer() {
        assertTrue(read("ui/screens/SettingsScreen.kt").contains("R.string.notif_permission_denied"))
        assertTrue(read("ui/screens/WeeklyOfferCard.kt").contains("R.string.notif_permission_denied"))
    }
}
