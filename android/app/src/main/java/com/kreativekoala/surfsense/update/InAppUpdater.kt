package com.kreativekoala.surfsense.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.snackbar.Snackbar
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.kreativekoala.surfsense.R
import timber.log.Timber

/**
 * Offers a FLEXIBLE Google Play in-app update (background download, then an "Update ready / Restart" snackbar).
 * Create it in Activity.onCreate (it registers an ActivityResultLauncher), then forward [onResume], [onPause] and [onDestroy].
 *
 * Every failure (no Play, no network, a changed Play API, a missing window) is logged and swallowed: this class must
 * never crash the app or block the screen. [canInterrupt] lets the host veto a prompt at a bad moment.
 */
class InAppUpdater(
    private val activity: ComponentActivity,
    private val canInterrupt: () -> Boolean = { true },
) {
    private val manager: AppUpdateManager? = try {
        AppUpdateManagerFactory.create(activity)
    } catch (t: Throwable) {
        Timber.w(t, "In-app update unavailable")
        null
    }
    private val prefs = activity.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var snackbar: Snackbar? = null
    private var listenerRegistered = false

    private val launcher: ActivityResultLauncher<IntentSenderRequest> =
        activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            Timber.d("In-app update flow ended with resultCode=%d", result.resultCode)
        }

    private val installListener = InstallStateUpdatedListener { state ->
        try {
            if (state.installStatus() == InstallStatus.DOWNLOADED) showUpdateReady()
        } catch (t: Throwable) {
            Timber.w(t, "In-app update listener failed")
        }
    }

    fun onResume() {
        val m = manager ?: return
        try {
            registerListener(m)
            m.appUpdateInfo
                .addOnSuccessListener { info -> safely { handle(m, info) } }
                .addOnFailureListener { Timber.d(it, "In-app update check failed") }
        } catch (t: Throwable) {
            Timber.w(t, "In-app update check could not start")
        }
    }

    fun onPause() = unregisterListener()

    fun onDestroy() {
        unregisterListener()
        snackbar?.dismiss()
        snackbar = null
    }

    private fun handle(m: AppUpdateManager, info: AppUpdateInfo) {
        if (activity.isFinishing || activity.isDestroyed) return
        // A finished download is shown again whenever the user comes back (the snackbar is not persisted).
        if (info.installStatus() == InstallStatus.DOWNLOADED) {
            showUpdateReady()
            return
        }
        if (info.installStatus() == InstallStatus.DOWNLOADING || info.installStatus() == InstallStatus.PENDING) return

        val immediate = ALLOW_IMMEDIATE_FOR_HIGH_PRIORITY && info.updatePriority() >= IMMEDIATE_MIN_PRIORITY &&
            info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
        val type = if (immediate) AppUpdateType.IMMEDIATE else AppUpdateType.FLEXIBLE
        val versionCode = info.availableVersionCode()
        val now = System.currentTimeMillis()
        val show = UpdatePromptPolicy.shouldPrompt(
            installerIsPlay = installedByPlay(),
            updateAvailable = info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE,
            flexibleAllowed = info.isUpdateTypeAllowed(type),
            stalenessDays = info.clientVersionStalenessDays(),
            versionCode = versionCode,
            lastPromptedVersion = prefs.getInt(KEY_VERSION, 0),
            lastPromptedAtMillis = prefs.getLong(KEY_AT, 0L),
            nowMillis = now,
            canInterrupt = canInterrupt,
        )
        if (!show) return
        // Record before starting so a crash or a quick re-resume cannot prompt twice for the same version.
        prefs.edit().putInt(KEY_VERSION, versionCode).putLong(KEY_AT, now).apply()
        val started = m.startUpdateFlowForResult(info, launcher, AppUpdateOptions.newBuilder(type).build())
        Timber.d("In-app update flow started=%s type=%d versionCode=%d", started, type, versionCode)
    }

    private fun installedByPlay(): Boolean = try {
        val pm = activity.packageManager
        val installer = if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(activity.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            pm.getInstallerPackageName(activity.packageName)
        }
        installer == UpdatePromptPolicy.PLAY_INSTALLER
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    private fun showUpdateReady() {
        val m = manager ?: return
        if (snackbar?.isShownOrQueued == true) return
        val root: View = activity.findViewById(android.R.id.content) ?: return
        snackbar = Snackbar.make(root, R.string.update_ready, Snackbar.LENGTH_INDEFINITE)
            .setAction(R.string.update_restart) { safely { m.completeUpdate() } }
            .also { it.show() }
    }

    private fun registerListener(m: AppUpdateManager) {
        if (listenerRegistered) return
        m.registerListener(installListener)
        listenerRegistered = true
    }

    private fun unregisterListener() {
        if (!listenerRegistered) return
        listenerRegistered = false
        safely { manager?.unregisterListener(installListener) }
    }

    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            Timber.w(t, "In-app update step failed")
        }
    }

    companion object {
        /** Off by default. When true, an update with priority >= [IMMEDIATE_MIN_PRIORITY] uses the blocking IMMEDIATE flow. */
        const val ALLOW_IMMEDIATE_FOR_HIGH_PRIORITY = false
        const val IMMEDIATE_MIN_PRIORITY = 4
        private const val PREFS = "surfsense_in_app_update"
        private const val KEY_VERSION = "last_prompted_version"
        private const val KEY_AT = "last_prompted_at"
    }
}
