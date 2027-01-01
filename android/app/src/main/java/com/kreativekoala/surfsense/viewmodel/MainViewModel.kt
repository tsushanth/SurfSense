package com.kreativekoala.surfsense.viewmodel

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import java.util.Locale
import com.kreativekoala.surfsense.R
import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.kreativekoala.surfsense.ApiClient
import com.kreativekoala.surfsense.AppCategoryRequest
import com.kreativekoala.surfsense.Config
import com.kreativekoala.surfsense.InitiateLinkingRequest
import com.kreativekoala.surfsense.LocalStorage
import com.kreativekoala.surfsense.UsageSummaryWorker
import com.kreativekoala.surfsense.history.HistoryRepository
import com.kreativekoala.surfsense.history.PrefsPastDayCache
import com.kreativekoala.surfsense.history.fromUsageRepository
import com.kreativekoala.surfsense.identity.Identity
import com.kreativekoala.surfsense.insights.CsvExport
import com.kreativekoala.surfsense.insights.DailyGoal
import com.kreativekoala.surfsense.insights.DeviceToday
import com.kreativekoala.surfsense.insights.ExportRows
import com.kreativekoala.surfsense.insights.TodayModel
import com.kreativekoala.surfsense.insights.WeekModel
import com.kreativekoala.surfsense.insights.WeekView
import com.kreativekoala.surfsense.net.ErrorMessages
import com.kreativekoala.surfsense.repository.UsageRepository
import com.kreativekoala.surfsense.usage.AppUsage
import com.kreativekoala.surfsense.usage.CategoryMapper
import com.kreativekoala.surfsense.usage.CategoryOverrides
import com.kreativekoala.surfsense.usage.UsageAccess
import com.kreativekoala.surfsense.usage.UsageAccessPolicy
import com.kreativekoala.surfsense.usage.AccessRefusal
import com.kreativekoala.surfsense.usage.UsageAccessReports
import com.kreativekoala.surfsense.UsageAccessRefusedRequest
import com.kreativekoala.surfsense.BuildConfig
import com.kreativekoala.surfsense.FailureReporter
import com.kreativekoala.surfsense.FailureReports
import com.kreativekoala.surfsense.feedback.Trail
import android.content.Context
import android.os.Build
import com.kreativekoala.surfsense.usage.UsageCollector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

data class CategoryUsageUi(
    val category: String,
    val seconds: Int,
    val color: String
)

data class DeviceUsageUi(
    val totalTime: String,
    val categories: List<CategoryUsageUi>,
    val mostUsedCategory: String,
    val mostUsedTime: String
)

data class LinkedDeviceUi(
    val id: String,
    val name: String,
    val type: String,
    val usage: DeviceUsageUi
)

/**
 * What the last export attempt ended with; the UI turns each into a sentence. [Busy] is a load failure caused by
 * the backend rate limit (HTTP 429), where waiting a minute helps.
 */
enum class ExportOutcome { Saved, NothingToExport, LoadFailed, Busy, SaveFailed }

/**
 * Settings export. [csv] and [fileName] are set once the data is ready; [pickerRequested] asks the UI to open the
 * system "save as" screen once, and the file is written when the user picks a place.
 */
data class ExportState(
    val preparing: Boolean = false,
    val csv: String? = null,
    val fileName: String? = null,
    val pickerRequested: Boolean = false,
    val outcome: ExportOutcome? = null,
)

/** Week screen state. [view] stays from the last successful load while a reload runs. */
data class WeekState(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val view: WeekView? = null,
    /** Distinct days (any device) that failed to load, capped at the 14 days in view. */
    val failedDays: Int = 0,
)

data class MainUiState(
    val isLoading: Boolean = false,
    val error: String? = null,
    val thisDeviceUsage: DeviceUsageUi? = null,
    val linkedDevices: List<LinkedDeviceUi> = emptyList(),
    val unifiedUsage: DeviceUsageUi? = null,
    val isLinking: Boolean = false,
    val linkingSuccess: Boolean = false,
    val linkingError: String? = null,
    val generatedCode: String? = null,
    val isGeneratingCode: Boolean = false,
    val deviceId: String = "",
    val deviceName: String = "",
    /** This device first, then linked devices; devices that have not synced today have empty maps. */
    val todayByDevice: List<DeviceToday> = emptyList(),
    /** True once the first refresh finished (with or without errors), so the UI can tell "loading" from "empty". */
    val todayLoaded: Boolean = false,
    /** null = All devices, else a device id from [todayByDevice]. */
    val scope: String? = null,
    val week: WeekState = WeekState(),
    /** Top apps on this phone today, longest first. */
    val appsToday: List<AppUsage> = emptyList(),
    /** Server category per package; a package missing here has an unknown category (lookup failed or pending). */
    val appCategories: Map<String, String> = emptyMap(),
    val categoryOverrides: Map<String, String> = emptyMap(),
    val usageAccessGranted: Boolean = false,
    /** The user came back from the settings page (or it did not open) and access is still off. */
    val usageAccessStillOff: Boolean = false,
    val export: ExportState = ExportState(),
    /** Daily screen-time goal in minutes; 0 = no goal. */
    val dailyGoalMinutes: Int = 0,
    /** Unlocks on this phone today; null below Android 9, without Usage Access, or when reading failed. */
    val unlocksToday: Int? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = UsageRepository.getInstance(application)
    private val localStorage = LocalStorage.getInstance(application)
    private val apiService by lazy { ApiClient.create() }
    private val overrides by lazy { CategoryOverrides(CategoryOverrides.SharedPrefsStore(application)) }
    private val pastDays by lazy { PrefsPastDayCache(application) }
    private val dailyGoal by lazy { DailyGoal.PrefsStore(application) }
    private val usageAccessPolicy by lazy { UsageAccessPolicy(UsageAccessPolicy.PrefsStore(application)) }
    private val accessReports by lazy {
        UsageAccessReports(UsageAccessReports.PrefsStore(application)) { reason ->
            Identity.registrar().ensureRegistered() && apiService.reportUsageAccessRefused(
                UsageAccessRefusedRequest(
                    reason, "${Build.MANUFACTURER} ${Build.MODEL}", Build.VERSION.RELEASE.orEmpty(), BuildConfig.VERSION_NAME,
                    testLab = if (FailureReporter.isTestLab(application)) true else null,
                )
            ).isSuccessful
        }
    }
    private val history by lazy {
        HistoryRepository(fromUsageRepository(repository), pastDays) { repository.getTodayDate() }
    }
    private var weekJob: Job? = null
    private var appsJob: Job? = null
    private var exportJob: Job? = null
    /** The newest refresh; starting another cancels it so an older snapshot never lands last. */
    private var refreshJob: Job? = null
    /** When the last refresh started (elapsedRealtime, 0 = never) and which local day it was for. */
    private var lastRefreshAt = 0L
    private var lastRefreshDay: String? = null

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    fun initialize() {
        val context = getApplication<Application>()
        val deviceId = Identity.identity().clientId
        val deviceName = Identity.deviceName(context)

        // Read the permission now so Today does not flash an "access is off" notice before the first check.
        _uiState.value = _uiState.value.copy(
            deviceId = deviceId,
            deviceName = deviceName,
            usageAccessGranted = UsageAccess.isGranted(context),
            dailyGoalMinutes = dailyGoal.load(),
        )

        viewModelScope.launch {
            registerDevice()
            // Registration may have replaced a burned id; use the current one.
            _uiState.value = _uiState.value.copy(deviceId = Identity.identity().clientId)
            refreshData()
        }
    }

    private suspend fun registerDevice() {
        try {
            Identity.registrar().ensureRegistered()
        } catch (e: Exception) {
            Timber.e(e, "Device registration failed")
            FailureReports.report("Register device", e)
        }
    }

    fun refreshData(extraError: String? = null) {
        refreshJob?.cancel()
        lastRefreshAt = SystemClock.elapsedRealtime()
        lastRefreshDay = repository.getTodayDate()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val startedAt = SystemClock.elapsedRealtime()
            var linkedError: Throwable? = null
            try {
                val deviceId = Identity.identity().clientId
                val today = repository.getTodayDate()
                val allUsage = mutableMapOf<String, Map<String, Int>>()
                val devices = mutableListOf<LinkedDeviceUi>()

                // Fetch this device usage
                val selfResult = repository.getSummaryHistory(deviceId, today)
                val selfSummary = selfResult.getOrNull()
                    ?.firstOrNull { it.timestamp.startsWith(today) }
                    ?.summary

                val selfToday = DeviceToday(
                    id = deviceId,
                    name = _uiState.value.deviceName,
                    type = Config.CLIENT_TYPE,
                    isThisDevice = true,
                    byCategory = selfSummary ?: emptyMap(),
                )
                val linkedToday = mutableListOf<DeviceToday>()

                val thisDeviceUsage = selfSummary?.takeIf { it.isNotEmpty() }?.let {
                    allUsage[deviceId] = it
                    buildDeviceUsage(it)
                }

                // Fetch linked devices
                val linkedResult = repository.getLinkedClients(deviceId)
                val clients = linkedResult.getOrNull()?.data?.clients
                    ?.distinctBy { it.clientId }
                    ?.filter { it.clientId != deviceId }
                    ?: emptyList()

                for (client in clients) {
                    val summaryResult = repository.getSummaryHistory(client.clientId, today)
                    if (linkedError == null) linkedError = summaryResult.exceptionOrNull()
                    val summary = summaryResult.getOrNull()
                        ?.firstOrNull { it.timestamp.startsWith(today) }
                        ?.summary ?: emptyMap()

                    if (summary.isNotEmpty()) {
                        allUsage[client.clientId] = summary
                    }

                    linkedToday.add(DeviceToday(client.clientId, client.clientName, client.clientType, false, summary))
                    devices.add(
                        LinkedDeviceUi(
                            id = client.clientId,
                            name = client.clientName,
                            type = client.clientType,
                            usage = buildDeviceUsage(summary)
                        )
                    )
                }

                // Build unified usage from linked devices only (exclude this device)
                val linkedUsage = allUsage.filterKeys { it != deviceId }
                val unifiedUsage = if (linkedUsage.isNotEmpty()) {
                    val merged = mutableMapOf<String, Int>()
                    linkedUsage.values.forEach { summary ->
                        summary.forEach { (cat, secs) ->
                            merged[cat] = (merged[cat] ?: 0) + secs
                        }
                    }
                    buildDeviceUsage(merged)
                } else null

                // Save aggregated usage to history for trends
                if (allUsage.isNotEmpty()) {
                    val aggregatedMinutes = mutableMapOf<String, Int>()
                    allUsage.values.forEach { summary ->
                        summary.forEach { (cat, secs) ->
                            aggregatedMinutes[cat] = (aggregatedMinutes[cat] ?: 0) + secs / 60
                        }
                    }
                    localStorage.saveUsageHistory(
                        LocalStorage.DailyUsage(
                            date = today,
                            totalMinutes = aggregatedMinutes.values.sum(),
                            byCategory = aggregatedMinutes
                        )
                    )
                }

                val firstError = selfResult.exceptionOrNull() ?: linkedResult.exceptionOrNull()
                val todayByDevice = TodayModel.orderDevices(selfToday, linkedToday)
                val waited = SystemClock.elapsedRealtime() - startedAt
                when {
                    firstError != null -> Trail.failed(Trail.TODAY_LOAD, waited, firstError)
                    // A linked device's usage that failed to load shows as no usage: say so on the trail.
                    linkedError != null -> Trail.failed(Trail.TODAY_LOAD, waited, "linked:" + Trail.code(linkedError))
                    else -> Trail.ok(Trail.TODAY_LOAD, waited)
                }

                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = firstError?.let { ErrorMessages.from(getApplication(), it) } ?: extraError,
                    thisDeviceUsage = thisDeviceUsage,
                    linkedDevices = devices,
                    unifiedUsage = unifiedUsage,
                    todayByDevice = todayByDevice,
                    todayLoaded = true,
                    scope = TodayModel.resolveScope(todayByDevice, _uiState.value.scope),
                )
            } catch (e: CancellationException) {
                // A newer refresh replaced this one; it owns isLoading. If nothing replaced it (scope cleared),
                // do not leave the spinner on.
                if (refreshJob === coroutineContext[Job]) _uiState.update { it.copy(isLoading = false) }
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error refreshing data")
                FailureReports.report("Load Today", e)
                Trail.failed(Trail.TODAY_LOAD, SystemClock.elapsedRealtime() - startedAt, e)
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    todayLoaded = true,
                    error = ErrorMessages.from(getApplication(), e)
                )
            }
        }
        refreshJob = job
        job.start()
    }

    /**
     * The app came back to the foreground. Refreshes Today (and Week, if it has been loaded) when the last refresh
     * is over a minute old or the local date changed, so the morning after does not show yesterday as "today".
     * Does nothing before the first refresh (initialize() starts that one).
     */
    fun onAppResumed() {
        if (lastRefreshAt == 0L) return
        val stale = SystemClock.elapsedRealtime() - lastRefreshAt > RESUME_REFRESH_AFTER_MS
        val dayChanged = repository.getTodayDate() != lastRefreshDay
        if (!stale && !dayChanged) return
        refreshData()
        if (_uiState.value.week.loaded) loadWeek()
    }

    /**
     * Called on every resume (including coming back from the Usage Access settings page). Keeps the "access is on"
     * flag current, and when access has just changed from missing to granted, syncs once and reloads the app list.
     * Nothing else runs, so ordinary resumes stay cheap.
     */
    fun refreshUsageAccess() {
        val granted = UsageAccess.isGranted(getApplication<Application>())
        val justGranted = usageAccessPolicy.onChecked(granted)
        val gaveUp = usageAccessPolicy.cameBackWithoutAccess(granted)
        if (_uiState.value.usageAccessGranted != granted) {
            _uiState.update {
                it.copy(usageAccessGranted = granted, appsToday = if (granted) it.appsToday else emptyList())
            }
        }
        _uiState.update { it.copy(usageAccessStillOff = !granted && (gaveUp || it.usageAccessStillOff)) }
        if (gaveUp) accessReports.record(AccessRefusal.RETURNED_WITHOUT_ACCESS)
        sendAccessReports()
        if (justGranted) {
            syncNow()
        }
    }

    /** Every "Allow usage access" button: opens the settings page and notes the visit. */
    fun openUsageAccess(context: Context) {
        usageAccessPolicy.openingSettings()
        if (UsageAccess.openSettings(context)) return
        usageAccessPolicy.settingsNotOpened()
        _uiState.update { it.copy(usageAccessStillOff = true) }
        accessReports.record(AccessRefusal.SETTINGS_UNAVAILABLE)
        sendAccessReports()
    }

    /** "Not now" on the first-run dialog, or the dialog dismissed. */
    fun declineUsageAccess() {
        accessReports.record(AccessRefusal.NOT_NOW)
        sendAccessReports()
    }

    private fun sendAccessReports() {
        viewModelScope.launch(Dispatchers.IO) { accessReports.flush() }
    }

    fun linkDevice(code: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLinking = true, linkingError = null, linkingSuccess = false
            )
            val startedAt = SystemClock.elapsedRealtime()
            val result = repository.linkDevice(Identity.identity().clientId, code)
            val waited = SystemClock.elapsedRealtime() - startedAt
            if (result.isSuccess) Trail.ok(Trail.LINK_DEVICE, waited) else Trail.failed(Trail.LINK_DEVICE, waited, result.exceptionOrNull())
            if (result.isSuccess) {
                _uiState.value = _uiState.value.copy(isLinking = false, linkingSuccess = true)
                refreshData()
            } else {
                _uiState.value = _uiState.value.copy(
                    isLinking = false,
                    linkingError = result.exceptionOrNull()?.let { ErrorMessages.from(getApplication(), it) } ?: getApplication<Application>().getString(R.string.error_failed_link_device)
                )
            }
        }
    }

    fun unlinkDevice(targetDeviceId: String, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            val result = repository.unlinkDevice(Identity.identity().clientId, targetDeviceId)
            onComplete(result.isSuccess)
            if (result.isSuccess) {
                // An in-flight refresh read the linked list before the unlink and would bring the device back.
                if (refreshJob?.isActive == true) refreshData()
                _uiState.update { s ->
                    val today = s.todayByDevice.filter { it.id != targetDeviceId }
                    s.copy(
                        linkedDevices = s.linkedDevices.filter { it.id != targetDeviceId },
                        todayByDevice = today,
                        scope = TodayModel.resolveScope(today, s.scope),
                    )
                }
            }
        }
    }

    fun generateLinkCode() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isGeneratingCode = true, generatedCode = null)
            try {
                val response = apiService.initiateLinking(
                    InitiateLinkingRequest(Identity.identity().clientId)
                )
                if (response.isSuccessful && response.body()?.success == true) {
                    _uiState.value = _uiState.value.copy(
                        isGeneratingCode = false,
                        generatedCode = response.body()?.code
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isGeneratingCode = false, error = getApplication<Application>().getString(R.string.error_failed_generate_code)
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isGeneratingCode = false, error = getApplication<Application>().getString(R.string.error_failed_generate_code)
                )
            }
        }
    }

    fun clearLinkingState() {
        _uiState.value = _uiState.value.copy(
            linkingSuccess = false, linkingError = null, generatedCode = null
        )
    }

    fun syncNow() {
        val context = getApplication<Application>()
        val syncRequest = OneTimeWorkRequestBuilder<UsageSummaryWorker>()
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .build()

        val workManager = WorkManager.getInstance(context)
        // Unique work: two quick override picks queue one sync after the other instead of running two workers
        // that can submit out of order (the older override set landing last).
        workManager.enqueueUniqueWork(SYNC_NOW_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, syncRequest)

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            val startedAt = SystemClock.elapsedRealtime()
            val finished = withTimeoutOrNull(SYNC_TIMEOUT_MS) {
                workManager.getWorkInfoByIdFlow(syncRequest.id).first { it != null && it.state.isFinished }
            }
            val waited = SystemClock.elapsedRealtime() - startedAt
            when (finished?.state) {
                null -> Trail.failed(Trail.SYNC, waited, "timeout")
                WorkInfo.State.SUCCEEDED -> Trail.ok(Trail.SYNC, waited)
                WorkInfo.State.FAILED -> Trail.failed(Trail.SYNC, waited, "worker_failed")
                else -> Trail.cancelled(Trail.SYNC, waited)
            }
            val syncError = if (finished?.state == WorkInfo.State.FAILED) {
                "Couldn't sync. Check that Usage Access is allowed and you are online."
            } else null
            refreshData(extraError = syncError)
            loadApps()
            if (_uiState.value.week.loaded) loadWeek()
        }
    }

    /** null shows every device combined; an unknown id also falls back to all devices. */
    fun selectScope(id: String?) {
        _uiState.update { it.copy(scope = TodayModel.resolveScope(it.todayByDevice, id)) }
        if (id != null) com.kreativekoala.surfsense.feedback.FeatureCounters.use(com.kreativekoala.surfsense.feedback.FeatureCounters.SCOPE_SELECTED)
    }

    /** This week vs last week, all devices combined (this device + linked), 14 days of history. */
    fun loadWeek() {
        weekJob?.cancel()
        weekJob = viewModelScope.launch {
            _uiState.update { it.copy(week = it.week.copy(loading = true)) }
            val startedAt = SystemClock.elapsedRealtime()
            val devices = historyDevices()
            val today = repository.getTodayDate()
            val week = try {
                val (rows, failed) = withContext(Dispatchers.IO) { history.load(devices, WEEK_HISTORY_DAYS) }
                WeekState(loaded = true, view = WeekModel.build(rows, today), failedDays = failed.coerceAtMost(WEEK_HISTORY_DAYS))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Week load failed")
                _uiState.value.week.copy(loading = false, loaded = true, failedDays = WEEK_HISTORY_DAYS)
            }
            _uiState.update { it.copy(week = week) }
            Trail.week(SystemClock.elapsedRealtime() - startedAt, week.failedDays, WEEK_HISTORY_DAYS)
            com.kreativekoala.surfsense.feedback.FeatureCounters.use(
                com.kreativekoala.surfsense.feedback.FeatureCounters.forWeekLoad(week.failedDays)
            )
        }
    }

    /** This device then linked devices as (id, name), for history loads. Falls back to the last known list when offline. */
    private suspend fun historyDevices(): List<Pair<String, String>> {
        val selfId = Identity.identity().clientId
        val linked = repository.getLinkedClients(selfId).getOrNull()?.data?.clients
            ?.filter { it.clientId != selfId }
            ?.distinctBy { it.clientId }
            ?.map { it.clientId to it.clientName }
            ?: _uiState.value.todayByDevice.filter { !it.isThisDevice }.map { it.id to it.name }
        return listOf(selfId to _uiState.value.deviceName) + linked
    }

    /**
     * Loads the last [EXPORT_DAYS] days for this device and linked devices and builds the CSV. Nothing is exported
     * when some days failed to load (a silently partial file would look complete) or when there is no data.
     */
    fun prepareExport() {
        if (exportJob?.isActive == true) return
        exportJob = viewModelScope.launch {
            _uiState.update { it.copy(export = ExportState(preparing = true)) }
            val next = try {
                val devices = historyDevices()
                val load = withContext(Dispatchers.IO) { history.loadDetailed(devices, EXPORT_DAYS) }
                val exportRows = ExportRows.from(load.rows)
                when {
                    load.failedDays > 0 && load.rateLimited -> ExportState(outcome = ExportOutcome.Busy)
                    load.failedDays > 0 -> ExportState(outcome = ExportOutcome.LoadFailed)
                    exportRows.isEmpty() -> ExportState(outcome = ExportOutcome.NothingToExport)
                    else -> ExportState(
                        csv = CsvExport.build(exportRows),
                        fileName = ExportRows.fileName(repository.getTodayDate()),
                        pickerRequested = true,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Export load failed")
                FailureReports.report("Export load", e)
                ExportState(outcome = ExportOutcome.LoadFailed)
            }
            _uiState.update { it.copy(export = next) }
        }
    }

    /** The UI opened the save screen; do not open it again on recomposition or rotation. */
    fun exportPickerShown() {
        _uiState.update { it.copy(export = it.export.copy(pickerRequested = false)) }
    }

    /** Writes the prepared CSV to [uri] (from the save screen). A null [uri] means the user backed out. */
    fun writeExport(uri: Uri?) {
        val csv = _uiState.value.export.csv
        if (uri == null || csv == null) {
            _uiState.update { it.copy(export = ExportState()) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(export = it.export.copy(preparing = true)) }
            val ok = withContext(Dispatchers.IO) {
                try {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?: return@withContext false
                    out.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
                    true
                } catch (e: Exception) {
                    Timber.e(e, "Export write failed")
                    FailureReports.report("Export save", e, network = false)
                    false
                }
            }
            _uiState.update {
                it.copy(export = ExportState(outcome = if (ok) ExportOutcome.Saved else ExportOutcome.SaveFailed))
            }
            if (ok) com.kreativekoala.surfsense.feedback.FeatureCounters.use(com.kreativekoala.surfsense.feedback.FeatureCounters.EXPORT_SAVED)
        }
    }

    fun clearExportOutcome() {
        _uiState.update { it.copy(export = it.export.copy(outcome = null)) }
    }

    /** Reads saved category overrides without touching usage or the network (for Settings). */
    fun loadOverrides() {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { overrides.all() }
            _uiState.update { it.copy(categoryOverrides = saved) }
        }
    }

    /** Top apps on this phone today, with their category from overrides, then the server. */
    fun loadApps() {
        appsJob?.cancel()
        appsJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val granted = UsageAccess.isGranted(app)
            val (apps, saved, unlocks) = withContext(Dispatchers.IO) {
                val list = if (granted) {
                    try {
                        UsageCollector(app).todayApps().take(APPS_SHOWN)
                    } catch (e: Exception) {
                        Timber.e(e, "Reading app usage failed")
                        FailureReports.report("Read app usage", e)
                        emptyList()
                    }
                } else emptyList()
                val unlockCount = if (granted) {
                    try {
                        UsageCollector(app).unlocksToday()
                    } catch (e: Exception) {
                        Timber.e(e, "Reading unlocks failed")
                        null
                    }
                } else null
                Triple(list, overrides.all(), unlockCount)
            }
            _uiState.update {
                it.copy(usageAccessGranted = granted, appsToday = apps, categoryOverrides = saved, unlocksToday = unlocks)
            }

            val known = _uiState.value.appCategories
            val missing = apps.map { it.packageName }.filter { it !in known }
            if (missing.isEmpty()) return@launch
            val mapper = CategoryMapper { apiService.getAppCategoryMapping(AppCategoryRequest(it)) }
            val outcome = try {
                mapper.map(missing)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Category lookup failed")
                null
            }
            // Same rule as the sync: a package the server does not know counts as "Other".
            if (outcome is CategoryMapper.Outcome.Mapped) {
                val answered = missing.associateWith { outcome.categories[it] ?: "Other" }
                _uiState.update { it.copy(appCategories = it.appCategories + answered) }
            }
        }
    }

    /** null or blank [category] resets [pkg] to the automatic category. Then syncs once so totals follow. */
    fun setCategoryOverride(pkg: String, category: String?) {
        if (category.isNullOrBlank()) overrides.remove(pkg) else overrides.set(pkg, category)
        com.kreativekoala.surfsense.feedback.FeatureCounters.use(com.kreativekoala.surfsense.feedback.FeatureCounters.CATEGORY_SET)
        _uiState.update { it.copy(categoryOverrides = overrides.all()) }
        syncNow()
    }

    /** 0 turns the goal off. */
    fun setDailyGoal(minutes: Int) {
        dailyGoal.save(minutes)
        com.kreativekoala.surfsense.feedback.FeatureCounters.use(com.kreativekoala.surfsense.feedback.FeatureCounters.GOAL_SET)
        _uiState.update { it.copy(dailyGoalMinutes = minutes.coerceAtLeast(0)) }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun getUsageHistory(days: Int): List<LocalStorage.DailyUsage> {
        return localStorage.getUsageHistory(days)
    }

    /** Deletes everything this phone stores about usage: cached summaries, cached past days, category overrides and the daily goal. */
    fun resetAllData() {
        localStorage.clearAllCache()
        pastDays.clear()
        dailyGoal.clear()
        overrides.all().keys.forEach { overrides.remove(it) }
        _uiState.value = MainUiState(
            deviceId = _uiState.value.deviceId,
            deviceName = _uiState.value.deviceName
        )
        refreshData()
    }

    private fun buildDeviceUsage(summary: Map<String, Int>): DeviceUsageUi {
        val totalSeconds = summary.values.sum()
        val categories = summary.entries
            .sortedByDescending { it.value }
            .map { (cat, secs) ->
                CategoryUsageUi(category = cat, seconds = secs, color = categoryColor(cat))
            }
        val mostUsed = categories.firstOrNull()
        return DeviceUsageUi(
            totalTime = formatSeconds(totalSeconds),
            categories = categories,
            mostUsedCategory = mostUsed?.category ?: "None",
            mostUsedTime = formatSeconds(mostUsed?.seconds ?: 0)
        )
    }

    companion object {
        private const val SYNC_TIMEOUT_MS = 60_000L
        private const val WEEK_HISTORY_DAYS = 14
        private const val APPS_SHOWN = 15
        private const val EXPORT_DAYS = 30
        private const val RESUME_REFRESH_AFTER_MS = 60_000L
        private const val SYNC_NOW_WORK = "surfsense-sync-now"

        /**
         * Hours and minutes in the app language with the platform's unit format (ICU MeasureFormat). A zero part is left out.
         * English keeps the narrow form it always had ("3h 15m"). Other languages use the short form, because the narrow
         * one falls back to Latin "h"/"m" in several of them (Japanese "3h15m", Persian "۳h ۱۵m"): German "3 Std., 15 Min.",
         * Japanese "3 時間 15 分", Russian "3 ч 15 мин", Arabic "٣ س و١٥ د".
         */
        fun formatSeconds(totalSeconds: Int, locale: Locale = Locale.getDefault()): String {
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val parts = buildList {
                if (hours > 0) add(Measure(hours, MeasureUnit.HOUR))
                if (minutes > 0 || hours == 0) add(Measure(minutes, MeasureUnit.MINUTE))
            }
            return durationFormat(locale).formatMeasures(*parts.toTypedArray())
        }

        /** "<1m" in the app language: under a minute of use, which must not read as zero. */
        fun formatUnderAMinute(locale: Locale = Locale.getDefault()): String =
            "<" + durationFormat(locale).formatMeasures(Measure(1, MeasureUnit.MINUTE))

        private fun durationFormat(locale: Locale): MeasureFormat = MeasureFormat.getInstance(
            ULocale.forLocale(locale),
            if (locale.language == "en") MeasureFormat.FormatWidth.NARROW else MeasureFormat.FormatWidth.SHORT,
        )

        fun categoryColor(category: String): String {
            return when (category.lowercase()) {
                "social", "social media" -> "blue"
                "productivity", "work/productivity" -> "green"
                "entertainment" -> "purple"
                "news" -> "orange"
                "education" -> "cyan"
                "finance" -> "green"
                "health" -> "pink"
                "shopping" -> "yellow"
                "travel" -> "indigo"
                "food" -> "red"
                else -> "gray"
            }
        }
    }
}
