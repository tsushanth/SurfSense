package com.kreativekoala.surfsense

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Reports backend 5xx responses. Deliberately ignores 4xx (auth/validation noise) and
 * IOExceptions (a user with no signal is not an app failure). Path only, never the query.
 * SurfSense: the path goes through [FailureReports.redactedPath], so the device id in client/{id} never leaves the phone.
 */
class FailureReporterInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code >= 500) {
            val url = chain.request().url
            FailureReporter.backendError(
                flow = "${chain.request().method} ${FailureReports.redactedPath(url.pathSegments)}",
                message = "HTTP ${response.code} from ${url.host}", // i18n-ok: report text, never shown
            )
        }
        return response
    }
}
