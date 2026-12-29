package com.kreativekoala.surfsense.usage

import android.os.Build
import androidx.annotation.StringRes
import com.kreativekoala.surfsense.R

/**
 * Extra "where to find the switch" line for phone makers whose Usage Access page is hard to find (Xiaomi 17T and
 * Galaxy A04s users came back from Settings without it, Dec 2026; Samsung keeps Special access behind the ⋮ menu). null on
 * every other phone, so nothing changes there.
 */
object MakerSteps {
    enum class Family { XIAOMI, OPPO, SAMSUNG }

    private val XIAOMI = setOf("xiaomi", "redmi", "poco")
    private val OPPO = setOf("realme", "oppo", "oneplus")

    fun family(manufacturer: String?, brand: String?): Family? {
        val names = listOfNotNull(manufacturer, brand).map { it.trim().lowercase() }
        return when {
            names.any { it in XIAOMI } -> Family.XIAOMI
            names.any { it in OPPO } -> Family.OPPO
            names.any { it == "samsung" } -> Family.SAMSUNG
            else -> null
        }
    }

    @StringRes
    fun stepsRes(family: Family?): Int? = when (family) {
        Family.XIAOMI -> R.string.usage_access_steps_xiaomi
        Family.OPPO -> R.string.usage_access_steps_oppo
        Family.SAMSUNG -> R.string.usage_access_steps_samsung
        null -> null
    }

    @StringRes
    fun forThisPhone(): Int? = stepsRes(family(Build.MANUFACTURER, Build.BRAND))
}
