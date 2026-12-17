package com.kreativekoala.surfsense.identity

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.kreativekoala.surfsense.diagnostics.FailureReporter
import com.kreativekoala.surfsense.diagnostics.ReportFlow

/** Process-wide wiring for the install identity. Call [init] from Application.onCreate. */
object Identity {
    @Volatile private var identity: DeviceIdentity? = null
    @Volatile private var registrar: DeviceRegistrar? = null

    fun init(context: Context) {
        synchronized(this) {
            if (identity != null) return
            val app = context.applicationContext
            // Remove the dead pre-upgrade prefs file (different name from the identity file).
            try { app.deleteSharedPreferences("surfsense_secure") } catch (_: Exception) { }
            val id = DeviceIdentity(AndroidSecretStore(app))
            identity = id
            registrar = DeviceRegistrar(
                id,
                { deviceName(app) },
                onProblem = { reason, status ->
                    FailureReporter.failure(
                        ReportFlow.DEVICE_REGISTER,
                        reason = reason,
                        context = status?.let { mapOf("status" to it.toString()) }.orEmpty(),
                    )
                },
            ) { request ->
                com.kreativekoala.surfsense.ApiClient.createForRegistration().registerClient(request)
            }
        }
    }

    fun identity(): DeviceIdentity = checkNotNull(identity) { "Identity.init() was not called" }
    fun registrar(): DeviceRegistrar = checkNotNull(registrar) { "Identity.init() was not called" }

    fun deviceName(context: Context): String =
        Settings.Global.getString(context.contentResolver, "device_name")
            ?.takeIf { it.isNotBlank() }
            ?: "${Build.MANUFACTURER} ${Build.MODEL}"
}
