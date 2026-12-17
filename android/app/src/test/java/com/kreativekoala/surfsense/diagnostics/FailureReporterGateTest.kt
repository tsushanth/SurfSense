package com.kreativekoala.surfsense.diagnostics

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FailureReporterGateTest {

    /** Records every call an inactive reporter must not make. */
    private class TrackingContext : ContextWrapper(null) {
        val touched = mutableListOf<String>()
        val prefs = FakePrefs()
        override fun getApplicationContext(): Context { touched.add("applicationContext"); return this }
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences { touched.add("prefs:$name"); return prefs }
    }

    private class FakePrefs : SharedPreferences {
        val values = mutableMapOf<String, String?>()
        private val editor = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = apply { values[key] = value }
            override fun remove(key: String) = apply { values.remove(key) }
            override fun commit() = true
            override fun apply() {}
            override fun putStringSet(key: String, v: MutableSet<String>?) = this
            override fun putInt(key: String, v: Int) = this
            override fun putLong(key: String, v: Long) = this
            override fun putFloat(key: String, v: Float) = this
            override fun putBoolean(key: String, v: Boolean) = this
            override fun clear() = this
        }
        override fun getString(key: String, default: String?) = values[key] ?: default
        override fun edit() = editor
        override fun getAll() = values.toMutableMap<String, Any?>()
        override fun getStringSet(key: String, default: MutableSet<String>?) = default
        override fun getInt(key: String, default: Int) = default
        override fun getLong(key: String, default: Long) = default
        override fun getFloat(key: String, default: Float) = default
        override fun getBoolean(key: String, default: Boolean) = default
        override fun contains(key: String) = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    private var originalHandler: Thread.UncaughtExceptionHandler? = null
    private val transport = FakeTransport()
    private val keysUsed = mutableListOf<String>()

    @Before
    fun setUp() {
        originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        FailureReporter.replaceEngineForTest(null)
    }

    @After
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(originalHandler)
        FailureReporter.replaceEngineForTest(null)
    }

    /** Starts the real Android wrapper as it would on a real phone, but with a fake network. */
    private fun initOnARealPhone(context: Context, key: String, debugBuild: Boolean) =
        FailureReporter.init(context, key, "10.2.2", debugBuild, testEnvironment = { false }) {
            keysUsed.add(it)
            transport
        }

    private fun assertInert(key: String, debugBuild: Boolean) {
        val context = TrackingContext()
        initOnARealPhone(context, key, debugBuild)
        assertSame("no crash handler may be installed", originalHandler, Thread.getDefaultUncaughtExceptionHandler())
        assertEquals("the context must not be touched", emptyList<String>(), context.touched)
        FailureReporter.failure(ReportFlow.USAGE_SYNC, reason = ReportReason.EXCEPTION) // no-op, must not throw
        assertEquals(emptyList<String>(), keysUsed)
        assertEquals(emptyList<String>(), transport.bodies)
    }

    @Test
    fun withoutAKeyTheReporterIsCompletelyInactive() {
        assertInert(key = "", debugBuild = false)
        assertInert(key = "  \n", debugBuild = false)
    }

    @Test
    fun aDebugBuildNeverReports() = assertInert(key = "a-key", debugBuild = true)

    @Test
    fun withAKeyOnARealPhoneTheCrashHandlerIsInstalled() {
        val context = TrackingContext()
        initOnARealPhone(context, " a-key ", debugBuild = false)
        assertNotSame(originalHandler, Thread.getDefaultUncaughtExceptionHandler())
        assertEquals(listOf("a-key"), keysUsed)
        assertTrue(context.touched.contains("prefs:failure_reporter"))
    }

    @Test
    fun aTestRunnerNeverReportsEvenWithAKeyInAReleaseBuild() {
        // The shipped environment check: JUnit is on the classpath here, which is one of its signals.
        val context = TrackingContext()
        FailureReporter.init(context, "a-key", "10.2.2", false)
        assertSame(originalHandler, Thread.getDefaultUncaughtExceptionHandler())
        assertEquals(emptyList<String>(), context.touched)
    }

    @Test
    fun theGateNeedsAKeyAReleaseBuildAndARealDevice() {
        assertTrue(ReportGate.allows("a-key", debugBuild = false) { false })
        assertFalse(ReportGate.allows("", debugBuild = false) { false })
        assertFalse(ReportGate.allows("   ", debugBuild = false) { false })
        assertFalse(ReportGate.allows("a-key", debugBuild = true) { false })
        assertFalse(ReportGate.allows("a-key", debugBuild = false) { true })
        // The environment is not even inspected without a key.
        assertFalse(ReportGate.allows("", debugBuild = false) { error("must not be asked") })
    }
}
