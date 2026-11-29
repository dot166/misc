package io.github.dot166.nightstand

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.os.Looper
import android.text.Spannable
import android.text.SpannableString
import android.text.format.DateFormat
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.View
import dev.patrickgold.jetpref.datastore.runtime.initAndroid
import kotlinx.coroutines.runBlocking
import java.util.Locale

object Utils {
    @JvmStatic
    fun enforceMainLooper() {
        if (Looper.getMainLooper() != Looper.myLooper()) {
            throw IllegalAccessError("May only call from main thread.")
        }
    }

    /**
     * @param amPmRatio      a value between 0 and 1 that is the ratio of the relative size of the
     * am/pm string to the time string
     * @param includeSeconds whether or not to include seconds in the time string
     * @param amPmBolded     whether or not to bold the AM/PM
     * @param amPmDisplayed  whether or not to show the AM/PM
     * @return format string for 12 hours mode time, not including seconds
     */
    fun get12ModeFormat(
        amPmRatio: Float, includeSeconds: Boolean,
        amPmBolded: Boolean, amPmDisplayed: Boolean
    ): CharSequence {
        var pattern = DateFormat.getBestDateTimePattern(
            Locale.getDefault(),
            if (includeSeconds) "hmsa" else "hma"
        )
        if (amPmRatio <= 0 || !amPmDisplayed) {
            pattern = pattern.replace("a".toRegex(), "").trim { it <= ' ' }
        }

        // Replace spaces with "Hair Space"
        pattern = pattern.replace(" ".toRegex(), "\u200A")
        // Build a spannable so that the am/pm will be formatted
        val amPmPos = pattern.indexOf('a')
        if (amPmPos == -1) {
            return pattern
        }

        val sp: Spannable = SpannableString(pattern)
        sp.setSpan(
            RelativeSizeSpan(amPmRatio), amPmPos, amPmPos + 1,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        sp.setSpan(
            StyleSpan(if (amPmBolded) Typeface.BOLD else Typeface.NORMAL), amPmPos,
            amPmPos + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        sp.setSpan(
            TypefaceSpan("sans-serif"), amPmPos, amPmPos + 1,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )

        return sp
    }

    fun get24ModeFormat(includeSeconds: Boolean): CharSequence {
        return DateFormat.getBestDateTimePattern(
            Locale.getDefault(),
            if (includeSeconds) "Hms" else "Hm"
        )
    }

    /** The model from which timed callbacks originate.  */
    private var mPeriodicCallbackModel: PeriodicCallbackModel? = null

    fun init(ctx: Context) {
        val dp = ctx.createDeviceProtectedStorageContext()
        runBlocking {
            nightStandPreferenceStore.initAndroid(dp, NightStandPreferenceModel.NAME) // this sometimes is not done initializing before the screensaver loads, causing a race condition
        }
        mPeriodicCallbackModel = PeriodicCallbackModel(dp)
    }

    /**
     * @param runnable to be called every minute
     * @param offset an offset applied to the minute to control when the callback occurs
     */
    @JvmStatic
    fun addMinuteCallback(runnable: Runnable, offset: Long) {
        enforceMainLooper()
        mPeriodicCallbackModel!!.addMinuteCallback(runnable, offset)
    }

    /**
     * @param runnable to no longer be called periodically
     */
    @JvmStatic
    fun removePeriodicCallback(runnable: Runnable?) {
        enforceMainLooper()
        mPeriodicCallbackModel!!.removePeriodicCallback(runnable)
    }

    @JvmStatic
    fun getScaleAnimator(view: View?, vararg values: Float): ValueAnimator {
        return ObjectAnimator.ofPropertyValuesHolder(
            view,
            PropertyValuesHolder.ofFloat(View.SCALE_X, *values),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, *values)
        )
    }

    @JvmStatic
    fun getAlphaAnimator(view: View?, vararg values: Float): ValueAnimator? {
        return ObjectAnimator.ofFloat(view, View.ALPHA, *values)
    }
}
