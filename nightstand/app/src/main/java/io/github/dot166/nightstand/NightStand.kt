package io.github.dot166.nightstand

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.icu.text.DateFormat
import android.text.format.DateFormat.is24HourFormat
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon as ComposeIcon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.toColorInt
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.launcher3.nexus.bottombar.lawnchair.util.broadcastReceiverFlow
import io.github.dot166.jlib.app.CalendarModel
import io.github.dot166.jlib.compose.JLibAppTheme
import io.github.dot166.nightstand.Utils.get12ModeFormat
import io.github.dot166.nightstand.Utils.get24ModeFormat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

// TODO: Rewrite in compose
class NightStand : DreamServiceCompat() {
    private val mStartPositionUpdater: ViewTreeObserver.OnPreDrawListener = StartPositionUpdater()
    private var mPositionUpdater: MoveScreensaverRunnable? = null
    private var mContentView: View? = null
    private var mSaverView: ComposeView? = null
    private val mCalendarModel: CalendarModel = CalendarModel(this)
    val prefs by nightStandPreferenceStore
    val clockColorRefresh = MutableStateFlow(0)

    override fun onCreate() {
        Log.i("NightStand", "NightStand created")
        setTheme(io.github.dot166.jlib.R.style.Theme_DeviceDefault_DayNight_NoActionBar)
        super.onCreate()
    }

    @SuppressLint("FlowOperatorInvokedInComposition")
    override fun onAttachedToWindow() {
        Log.i("NightStand", "NightStand attached to window")
        super.onAttachedToWindow()

        setContentView(R.layout.saver)

        mContentView = findViewById(R.id.saver_container)
        mSaverView = mContentView!!.findViewById(R.id.content)
        mCalendarModel.startPolling()
        val mediaFlow = callbackFlow {
            val mediaListener = MediaListener(this@NightStand) {
                trySend(getMediaInfo(it))
            }
            mediaListener.onResume()
            awaitClose { mediaListener.onPause() }
        }
        mSaverView!!.setContentCompat {
            JLibAppTheme {
                val events by mCalendarModel.events.collectAsStateWithLifecycle()
                val mediaInfo by mediaFlow.collectAsStateWithLifecycle(null)
                val nightModeEnabled by prefs.nightMode.screensaverNightMode.asFlow()
                    .collectAsStateWithLifecycle()
                val nightModeDnd by prefs.nightMode.screensaverNightModeDnd.asFlow()
                    .collectAsStateWithLifecycle()
                val dayColor by prefs.clock.screensaverClockColor.asFlow()
                    .collectAsStateWithLifecycle()
                val nightColor by prefs.nightMode.screensaverClockNightModeColor.asFlow()
                    .collectAsStateWithLifecycle()
                val brightness by prefs.nightMode.screensaverNightModeBrightness.asFlow()
                    .collectAsStateWithLifecycle()
                val colorRefresh by clockColorRefresh.collectAsStateWithLifecycle()
                val contentColor = remember(
                    nightModeEnabled,
                    nightModeDnd,
                    dayColor,
                    nightColor,
                    brightness,
                    colorRefresh,
                ) {
                    var dim = nightModeEnabled
                    if (nightModeDnd) {
                        val mNotificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                        // 0 = INTERRUPTION_FILTER_UNKNOWN
                        // 1 = INTERRUPTION_FILTER_ALL (all notifications pass)
                        // 2 = INTERRUPTION_FILTER_PRIORITY
                        // 3 = INTERRUPTION_FILTER_NONE (no notification passes)
                        // 4 = INTERRUPTION_FILTER_ALARMS
                        dim = mNotificationManager.currentInterruptionFilter > 1
                    }
                    var colorFilter: String = dayColor.value
                    if (dim) {
                        // The alpha channel should range from 16 (10 hex) to 192 (C0 hex).
                        val alpha = String.format("%02X", 16 + (176 * brightness / 100))
                        colorFilter = nightColor.value
                        colorFilter = "#$alpha$colorFilter"
                    } else {
                        colorFilter = "#C0$colorFilter"
                    }
                    Color(colorFilter.toColorInt())
                }
                val timeChangedBroadcastFilter = IntentFilter()
                timeChangedBroadcastFilter.addAction(Intent.ACTION_TIME_CHANGED)
                timeChangedBroadcastFilter.addAction(Intent.ACTION_DATE_CHANGED)
                timeChangedBroadcastFilter.addAction(Intent.ACTION_TIMEZONE_CHANGED)
                val date by broadcastReceiverFlow(LocalContext.current, timeChangedBroadcastFilter, true).map {
                    val l = Locale.getDefault()
                    val datePattern = android.text.format.DateFormat.getBestDateTimePattern(
                        l,
                        getString(R.string.abbrev_wday_month_day_no_year)
                    )
                    val descriptionPattern = android.text.format.DateFormat.getBestDateTimePattern(
                        l,
                        getString(R.string.full_wday_month_day_no_year)
                    )
                    val now = Date()
                    Pair(
                        SimpleDateFormat(datePattern, l).format(now),
                        SimpleDateFormat(descriptionPattern, l).format(now)
                    )
                }.collectAsStateWithLifecycle(Pair("null", "null"))
                val alarm by broadcastReceiverFlow(
                    LocalContext.current,
                    IntentFilter(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED),
                    true
                ).map {
                    val am = getSystemService(ALARM_SERVICE) as AlarmManager
                    val info = am.nextAlarmClock
                    if (info != null) {
                        val triggerTime = info.triggerTime
                        val alarmTime = Calendar.getInstance()
                        alarmTime.setTimeInMillis(triggerTime)
                        val skeleton = if (is24HourFormat(this)) "EHm" else "Ehma"
                        val pattern =
                            android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
                        android.text.format.DateFormat.format(pattern, alarmTime) as String?
                    } else {
                        null
                    }
                }.collectAsStateWithLifecycle(null)
                CompositionLocalProvider(LocalContentColor provides contentColor) {
                    Column {
                        Clock()

                        Row {
                            Text(
                                text = date.first,
                                modifier = Modifier.semantics {
                                    contentDescription = date.second
                                }
                            )
                            if (alarm != null) {
                                val ctx = LocalContext.current
                                val description = stringResource(R.string.next_alarm_description, alarm!!)
                                val iconBitmap =
                                    Icon.createWithResource(ctx, R.drawable.alarm_24px).loadDrawable(ctx)?.toBitmap()
                                        ?.asImageBitmap()
                                if (iconBitmap != null) {
                                    ComposeIcon(
                                        bitmap = iconBitmap,
                                        contentDescription = description,
                                    )
                                }
                                Text(
                                    text = alarm!!,
                                    modifier = Modifier.semantics {
                                        contentDescription = description
                                    }
                                )
                            }
                        }

                        if (events.isEmpty()) {
                            Text(
                                text = stringResource(R.string.no_events_found_in_android_system)
                            )
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(events, key = { it.id }) { event ->
                                    Text(event.asString())
                                }
                            }
                        }

                        mediaInfo?.let { info ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val ctx = LocalContext.current
                                val iconBitmap = remember(info.icon) {
                                    info.icon.loadDrawable(ctx)?.toBitmap()?.asImageBitmap()
                                }
                                if (iconBitmap != null) {
                                    ComposeIcon(
                                        bitmap = iconBitmap,
                                        contentDescription = null,
                                    )
                                }
                                Text(
                                    text = info.title.toString()
                                )
                            }
                            Text(
                                text = info.subtitle.toString()
                            )
                        }
                    }
                }
            }
        }

        isScreenBright = false

        mPositionUpdater = MoveScreensaverRunnable(mContentView!!, mSaverView!!, this)

        // We want the screen saver to exit upon user interaction.
        isInteractive = false
        isFullscreen = true
        startPositionUpdater()
    }

    @Composable
    private fun CalendarModel.Event.asString(): String {
        val cal = Calendar.getInstance().apply {
            timeInMillis = start.toEpochMilli()
        }

        val endCal = Calendar.getInstance().apply {
            timeInMillis = end.toEpochMilli()
        }

        val fmt = SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(LocalLocale.current.platformLocale, "HH:mm:ss dd-MM-yyyy"), LocalLocale.current.platformLocale)
        val durationStr: String = if (allDay && cal.get(Calendar.DAY_OF_YEAR)+1 == endCal.get(Calendar.DAY_OF_YEAR) && (cal.get(Calendar.YEAR) == endCal.get(Calendar.YEAR) || cal.get(Calendar.YEAR)+1 == endCal.get(Calendar.YEAR))) {
            stringResource(R.string.all_day)
        } else {
            stringResource(R.string.until, fmt.format(endCal.time))
        }
        return stringResource(
            R.string.event_str_main,
            title,
            fmt.format(cal.time),
            durationStr
        )
    }

    @Composable
    fun Clock() {
        val currentTimeMillis = remember {
            mutableLongStateOf(System.currentTimeMillis())
        }

        LaunchedEffect(key1 = currentTimeMillis) {
            while (true) {
                delay(250.milliseconds)
                currentTimeMillis.longValue = System.currentTimeMillis()
            }
        }

        val boldText by prefs.clock.screensaverBoldText.asFlow().collectAsStateWithLifecycle()
        val fontWeight = remember(boldText) {
            if (boldText) FontWeight.Bold else FontWeight.Thin
        }
        val showAmPm by prefs.clock.screensaverShowAmPm.asFlow().collectAsStateWithLifecycle()
        val ctx = LocalContext.current
        val format = remember(showAmPm) {
            when {
                is24HourFormat(ctx) -> get24ModeFormat(true)
                else -> get12ModeFormat(
                    0.4f,  /* amPmRatio */true, boldText,
                    showAmPm
                )
            }
        }

        Text(
            text = DateFormat.getInstanceForSkeleton(format.toString(), LocalLocale.current.platformLocale)
                .format(currentTimeMillis.longValue),
            modifier = Modifier.padding(0.dp, 8.dp),
            fontSize = 88.sp,
            fontWeight = fontWeight,
        )
    }

    data class MediaInfo(val title: CharSequence, val subtitle: CharSequence, val icon: Icon)

    fun getMediaInfo(media: MediaListener): MediaInfo? {
        val tracking = media.tracking ?: return null
        val title = tracking.info.title ?: return null

        val sbn = tracking.sbn
        val icon = sbn.notification.smallIcon ?: Icon.createWithResource(this, R.drawable.ic_music_note)

        val mediaInfo = tracking.info
        val subtitle = mediaInfo.artist?.takeIf { it.isNotEmpty() }
            ?: sbn?.getAppName(this)
            ?: getAppName(tracking.packageName)
        return MediaInfo(
            icon = icon,
            title = title,
            subtitle = subtitle,
        )
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
    }

    override fun onDetachedFromWindow() {
        Log.i("NightStand", "NightStand detached from window")
        super.onDetachedFromWindow()
        stopPositionUpdater()
        mCalendarModel.stopPolling()
    }

    override fun onDreamingStopped() {
        Log.i("NightStand", "NightStand finished")
        super.onDreamingStopped()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        Log.i("NightStand", "NightStand configuration changed")
        super.onConfigurationChanged(newConfig)

        startPositionUpdater()
    }

    /**
     * The [.mContentView] will be drawn shortly. When that draw occurs, the position updater
     * callback will also be executed to choose a random position for the time display as well as
     * schedule future callbacks to move the time display each minute.
     */
    private fun startPositionUpdater() {
        if (mContentView != null) {
            mContentView!!.getViewTreeObserver().addOnPreDrawListener(mStartPositionUpdater)
        }
    }

    /**
     * This activity is no longer in the foreground; position callbacks should be removed.
     */
    private fun stopPositionUpdater() {
        if (mContentView != null) {
            mContentView!!.getViewTreeObserver().removeOnPreDrawListener(mStartPositionUpdater)
        }
        mPositionUpdater!!.stop()
    }

    private inner class StartPositionUpdater : ViewTreeObserver.OnPreDrawListener {
        /**
         * This callback occurs after initial layout has completed. It is an appropriate place to
         * select a random position for [.mMainClockView] and schedule future callbacks to update
         * its position.
         *
         * @return `true` to continue with the drawing pass
         */
        override fun onPreDraw(): Boolean {
            if (mContentView!!.getViewTreeObserver().isAlive) {
                // (Re)start the periodic position updater.
                mPositionUpdater!!.start()

                // This listener must now be removed to avoid starting the position updater again.
                mContentView!!.getViewTreeObserver().removeOnPreDrawListener(mStartPositionUpdater)
            }
            return true
        }
    }
}