package com.kreativekoala.surfsense.ui.screens

import com.kreativekoala.surfsense.RatingMoments
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kreativekoala.surfsense.R
import com.kreativekoala.surfsense.history.DeviceDay
import com.kreativekoala.surfsense.insights.WeekDay
import com.kreativekoala.surfsense.insights.WeekModel
import com.kreativekoala.surfsense.insights.WeekView
import com.kreativekoala.surfsense.ui.components.CategoryPalette
import com.kreativekoala.surfsense.ui.components.CategoryRow
import com.kreativekoala.surfsense.ui.components.formatDuration
import com.kreativekoala.surfsense.ui.theme.SurfSenseTheme
import com.kreativekoala.surfsense.viewmodel.WeekState
import java.util.Locale
import kotlin.math.abs

/** This week (the 7 days ending today) against the 7 days before, every device combined. */
@Composable
fun WeekScreen(
    week: WeekState,
    onLoad: () -> Unit,
    modifier: Modifier = Modifier,
    dailyGoalMinutes: Int = 0,
    usageAccessGranted: Boolean = true,
    usageAccessStillOff: Boolean = false,
    onOpenUsageAccess: () -> Unit = {},
) {
    LaunchedEffect(Unit) { if (!week.loaded && !week.loading) onLoad() }
    val view = week.view
    // Selected column index; null shows the whole week. Resets when the week data reloads.
    var selected by rememberSaveable(view) { mutableStateOf<Int?>(null) }

    // Ratings: the user is looking at a real week of their own data. A newly failed day load silences the ask for a while.
    RatingMomentWhenSeen(hasData = (view?.comparison?.thisWeekSeconds ?: 0) > 0, failures = week.failedDays, placement = RatingMoments.PLACEMENT_WEEK)

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
    ) {
        // Usage access refused: say why this phone adds nothing to the week and offer the switch again, instead of a bare
        // "Nothing recorded" (the reason and the button used to be on Today only).
        if (!usageAccessGranted) item { UsageAccessNotice(usageAccessStillOff, onOpenUsageAccess) }
        if (view == null) {
            item {
                if (!week.loaded || week.loading) SkeletonLines() else FailedLine(week.failedDays, onLoad)
            }
            return@LazyColumn
        }

        item { WeekHeader(view, showSummary = week.failedDays == 0, dailyGoalMinutes) }
        // First week with data: offer the weekly summary notice once (asks for the notification permission only on "Turn on").
        if (view.comparison.thisWeekSeconds > 0) item { WeeklyOfferCard(weekHasData = true, modifier = Modifier.padding(top = 12.dp)) }
        // Hidden while some days failed to load, like the summary: partial numbers should not be shared.
        if (view.comparison.thisWeekSeconds > 0 && week.failedDays == 0) item { ShareWeekButton(view) }
        if (view.comparison.thisWeekSeconds == 0) {
            item {
                Text(
                    stringResource(R.string.week_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        } else {
            item {
                WeekColumns(
                    view.days,
                    selected,
                    onSelect = { i -> selected = if (selected == i) null else i },
                    modifier = Modifier.padding(top = 20.dp),
                )
            }
            if (view.days.any { it.lastWeekTotal != null }) {
                item {
                    Text(
                        stringResource(R.string.week_ghost_legend),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        if (week.failedDays > 0) item { FailedLine(week.failedDays, onLoad, Modifier.padding(top = 12.dp)) }

        val selectedDay = selected?.let { view.days.getOrNull(it) }
        val cats = WeekModel.categoriesFor(view, selected).entries.filter { it.value > 0 }.sortedByDescending { it.value }
        if (selectedDay != null) {
            item { Hairline(Modifier.padding(vertical = 12.dp)) }
            item {
                Text(
                    stringResource(
                        R.string.week_day_cd,
                        WeekModel.weekdayName(selectedDay.date, Locale.getDefault()),
                        formatDuration(selectedDay.total),
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
        if (cats.isNotEmpty()) {
            if (selectedDay == null) item { Hairline(Modifier.padding(vertical = 12.dp)) }
            val total = cats.sumOf { it.value }
            items(cats, key = { it.key }) { (cat, secs) ->
                Column {
                    CategoryRow(cat, secs, if (total > 0) secs.toFloat() / total else 0f)
                    // Hidden while some days failed to load: a change over partial data would mislead.
                    val delta = if (week.failedDays == 0) WeekModel.categoryDelta(view, cat, selected) else null
                    if (delta != null) {
                        Text(
                            when {
                                delta > 0 -> stringResource(R.string.week_cat_more, formatDuration(delta))
                                delta < 0 -> stringResource(R.string.week_cat_less, formatDuration(-delta))
                                else -> stringResource(R.string.week_same)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekHeader(view: WeekView, showSummary: Boolean, dailyGoalMinutes: Int) {
    val c = view.comparison
    val duration = formatDuration(c.thisWeekSeconds)
    Text(
        headlineSentence(stringResource(R.string.week_total, duration), duration),
        style = headlineStyle(),
    )
    // Hidden while some days failed to load: an average over partial data would mislead.
    val average = WeekModel.dailyAverage(view.days)
    val busiest = WeekModel.busiestDay(view.days)
    if (showSummary && average != null && busiest != null) {
        Text(
            stringResource(
                R.string.week_average_busiest,
                formatDuration(average),
                WeekModel.weekdayName(busiest.date, Locale.getDefault()),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    val withinGoal = WeekModel.daysWithinGoal(view.days, dailyGoalMinutes)
    if (showSummary && withinGoal != null) {
        Text(
            stringResource(R.string.week_goal_days, withinGoal.first, withinGoal.second),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    val delta = c.deltaPercent ?: return
    Text(
        when {
            delta > 0 -> stringResource(R.string.week_more, delta)
            delta < 0 -> stringResource(R.string.week_less, abs(delta))
            else -> stringResource(R.string.week_same)
        },
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/** Sends a one-line, aggregate-only summary of the week (no device or app names) through the system chooser. */
@Composable
private fun ShareWeekButton(view: WeekView) {
    val context = LocalContext.current
    val title = stringResource(R.string.week_share)
    TextButton(
        onClick = {
            val text = WeekModel.shareText(
                view,
                summary = { total, average ->
                    context.getString(
                        R.string.week_share_text,
                        context.getString(R.string.app_name),
                        formatDuration(total),
                        formatDuration(average),
                    )
                },
                change = { delta ->
                    when {
                        delta > 0 -> context.getString(R.string.week_more, delta)
                        delta < 0 -> context.getString(R.string.week_less, abs(delta))
                        else -> context.getString(R.string.week_same)
                    }
                },
            ) ?: run {
                // Not enough of this week to summarize yet: say so instead of the tap doing nothing.
                android.widget.Toast.makeText(context, R.string.week_share_nothing, android.widget.Toast.LENGTH_LONG).show()
                return@TextButton
            }
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            try {
                context.startActivity(Intent.createChooser(send, title))
            } catch (e: android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(context, R.string.tap_no_app, android.widget.Toast.LENGTH_LONG).show()
                return@TextButton
            }
            com.kreativekoala.surfsense.feedback.FeatureCounters.use(com.kreativekoala.surfsense.feedback.FeatureCounters.WEEK_SHARED)
        },
        modifier = Modifier.heightIn(min = 48.dp).padding(top = 4.dp),
    ) {
        Text(title)
    }
}

@Composable
private fun FailedLine(failedDays: Int, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val n = failedDays.coerceAtLeast(1)
    Column(modifier) {
        ErrorLine(LocalContext.current.resources.getQuantityString(R.plurals.week_failed, n, n))
        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.try_again))
        }
    }
}

/**
 * Seven stacked columns, oldest to today, on one scale. Behind each column a faint outline shows the same
 * weekday last week. Largest category in a column is at full strength, the rest at 55%, as in the tide line.
 */
@Composable
private fun WeekColumns(
    days: List<WeekDay>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale = WeekModel.scale(days)
    val locale = Locale.getDefault()
    val ghost = MaterialTheme.colorScheme.outline
    val track = MaterialTheme.colorScheme.surfaceVariant
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        days.forEachIndexed { index, day ->
            val isToday = index == days.lastIndex
            val isSelected = index == selected
            val name = WeekModel.weekdayName(day.date, locale)
            val description = day.lastWeekTotal?.let {
                stringResource(R.string.week_day_cd_last, name, formatDuration(day.total), formatDuration(it))
            } ?: stringResource(R.string.week_day_cd, name, formatDuration(day.total))
            val segments = day.byCategory.entries.filter { it.value > 0 }.sortedByDescending { it.value }
            val colors = segments.map { CategoryPalette.colorFor(it.key) }
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .selectable(selected = isSelected, role = Role.Button) { onSelect(index) }
                    .semantics(mergeDescendants = true) { contentDescription = description },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                ) {
                    val corner = CornerRadius(3.dp.toPx())
                    // Baseline so empty days still read as a day, not a missing column.
                    drawRect(track, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
                    if (scale <= 0) return@Canvas
                    day.lastWeekTotal?.let { last ->
                        val h = size.height * last / scale
                        if (h > 0f) {
                            val stroke = 1.dp.toPx()
                            drawRoundRect(
                                ghost.copy(alpha = 0.6f),
                                topLeft = Offset(stroke / 2, size.height - h + stroke / 2),
                                size = Size(size.width - stroke, h - stroke),
                                cornerRadius = corner,
                                style = Stroke(stroke),
                            )
                        }
                    }
                    val inset = size.width * 0.2f
                    val gap = 1.dp.toPx()
                    var bottom = size.height
                    segments.forEachIndexed { i, seg ->
                        val h = size.height * seg.value / scale
                        val drawH = (h - gap).coerceAtLeast(0f)
                        if (drawH > 0f) {
                            drawRect(
                                colors[i].copy(alpha = if (i == 0) 1f else 0.55f),
                                topLeft = Offset(inset, bottom - h + gap),
                                size = Size(size.width - 2 * inset, drawH),
                            )
                        }
                        bottom -= h
                    }
                }
                Text(
                    WeekModel.weekdayLetter(day.date, locale),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = when {
                        isSelected -> FontWeight.ExtraBold
                        isToday -> FontWeight.SemiBold
                        else -> FontWeight.Medium
                    },
                    color = if (isToday || isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

private val previewWeek = WeekState(
    loaded = true,
    view = WeekModel.build(
        (0 until 14).flatMap { i ->
            val day = com.kreativekoala.surfsense.history.dayMinus("2026-10-13", i)
            if (i == 3) emptyList() else listOf(
                DeviceDay("p", "Pixel", day, mapOf("Social Media" to 3000 + i * 300, "News" to 900)),
                DeviceDay("l", "Laptop", day, mapOf("Work/Productivity" to 7000 - i * 200)),
            )
        },
        "2026-10-13",
    ),
    failedDays = 2,
)

@Preview(name = "Week", showBackground = true, heightDp = 1000)
@Preview(name = "Week 320dp 200%", showBackground = true, widthDp = 320, fontScale = 2f, heightDp = 1800)
@Composable
private fun WeekScreenPreview() {
    SurfSenseTheme {
        WeekScreen(previewWeek, {}, Modifier.background(MaterialTheme.colorScheme.background))
    }
}

@Preview(name = "Week loading 320dp 200%", showBackground = true, widthDp = 320, fontScale = 2f)
@Composable
private fun WeekLoadingPreview() {
    SurfSenseTheme {
        WeekScreen(WeekState(loading = true), {}, Modifier.background(MaterialTheme.colorScheme.background))
    }
}
