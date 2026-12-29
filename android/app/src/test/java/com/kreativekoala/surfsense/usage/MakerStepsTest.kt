package com.kreativekoala.surfsense.usage

import com.kreativekoala.surfsense.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MakerStepsTest {
    @Test
    fun xiaomiFamily() {
        assertEquals(MakerSteps.Family.XIAOMI, MakerSteps.family("Xiaomi", "Xiaomi"))
        assertEquals(MakerSteps.Family.XIAOMI, MakerSteps.family("Xiaomi", "Redmi"))
        assertEquals(MakerSteps.Family.XIAOMI, MakerSteps.family("Xiaomi", "POCO"))
        assertEquals(R.string.usage_access_steps_xiaomi, MakerSteps.stepsRes(MakerSteps.Family.XIAOMI))
    }

    @Test
    fun oppoFamily() {
        assertEquals(MakerSteps.Family.OPPO, MakerSteps.family("realme", "realme"))
        assertEquals(MakerSteps.Family.OPPO, MakerSteps.family("OPPO", "OPPO"))
        assertEquals(MakerSteps.Family.OPPO, MakerSteps.family("OnePlus", "OnePlus"))
        assertEquals(R.string.usage_access_steps_oppo, MakerSteps.stepsRes(MakerSteps.Family.OPPO))
    }

    @Test
    fun samsungFamily() {
        assertEquals(MakerSteps.Family.SAMSUNG, MakerSteps.family("samsung", "samsung"))
        assertEquals(R.string.usage_access_steps_samsung, MakerSteps.stepsRes(MakerSteps.Family.SAMSUNG))
    }

    @Test
    fun otherPhonesGetNothing() {
        for ((m, b) in listOf("Google" to "google", "motorola" to "motorola", "HUAWEI" to "HUAWEI")) {
            assertNull(MakerSteps.family(m, b))
        }
        assertNull(MakerSteps.family(null, null))
        assertNull(MakerSteps.stepsRes(null))
    }
}
