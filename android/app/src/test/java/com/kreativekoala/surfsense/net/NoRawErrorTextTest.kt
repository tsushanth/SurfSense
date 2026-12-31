package com.kreativekoala.surfsense.net

import com.kreativekoala.surfsense.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

/**
 * Load Today used to put the exception text on screen ("HTTP 500 ...", "Unable to resolve host ..."). Every failure
 * goes through ErrorMessages, which maps to the app's own strings and never carries the exception message.
 */
class NoRawErrorTextTest {
    private val vm = File("src/main/java/com/kreativekoala/surfsense/viewmodel/MainViewModel.kt").readText()

    @Test fun mainViewModelNeverShowsAnExceptionMessage() {
        assertFalse(Regex("""error\s*=\s*\w+\.message""").containsMatchIn(vm))
        assertFalse(vm.contains("\"Failed to load data\""))
        assertTrue(vm.contains("error = ErrorMessages.from(getApplication(), e)"))
    }

    @Test fun unknownFailuresMapToTheGenericStringWithoutTheirText() {
        for (t in listOf(IllegalStateException("HTTP 500 {\"error\":\"db down\"}"), RuntimeException("boom"), NullPointerException())) {
            val m = ErrorMessages.messageFor(t)
            assertEquals(R.string.error_something_wrong, m.res)
            assertTrue(m.args.isEmpty())
        }
        assertEquals(R.string.error_no_connection, ErrorMessages.messageFor(IOException("Unable to resolve host api.example")).res)
        assertTrue(ErrorMessages.messageFor(IOException("HTTP 404")).args.isEmpty())
    }
}
