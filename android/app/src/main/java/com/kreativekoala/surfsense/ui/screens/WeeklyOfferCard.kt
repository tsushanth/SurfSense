package com.kreativekoala.surfsense.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kreativekoala.surfsense.R
import com.kreativekoala.surfsense.notify.NotifEvents
import com.kreativekoala.surfsense.notify.WeeklySummaryNotifier
import com.kreativekoala.surfsense.notify.WeeklySummaryPrefs
import com.kreativekoala.surfsense.notify.WeeklySummaryRules

/**
 * "Get a weekly summary?" offer, shown once on the Week screen when it first shows a week with data. "Turn on" asks for
 * the Android 13+ notification permission (the only place besides the Settings switch that asks); "Not now" closes it for good.
 */
@Composable
fun WeeklyOfferCard(weekHasData: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { WeeklySummaryPrefs(context) }
    var visible by remember { mutableStateOf(WeeklySummaryRules.shouldOffer(prefs.offerDone, prefs.enabled, true)) }

    fun close(enabled: Boolean) {
        prefs.offerDone = true
        if (enabled) {
            prefs.enabled = true
            NotifEvents.setting(true)
        }
        visible = false
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        NotifEvents.permission(granted, "week_offer")
        close(enabled = granted)
        if (!granted) android.widget.Toast.makeText(context, com.kreativekoala.surfsense.R.string.notif_permission_denied, android.widget.Toast.LENGTH_LONG).show()
    }

    if (!visible || !weekHasData) return
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.notif_weekly_offer_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.notif_weekly_offer_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    if (WeeklySummaryNotifier.needsRuntimePermission(context)) {
                        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else close(enabled = true)
                }) { Text(stringResource(R.string.notif_weekly_offer_yes)) }
                TextButton(onClick = { close(enabled = false) }) { Text(stringResource(R.string.usage_access_not_now)) }
            }
        }
    }
}
