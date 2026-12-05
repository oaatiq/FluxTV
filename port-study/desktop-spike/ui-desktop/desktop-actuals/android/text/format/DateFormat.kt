package android.text.format

import android.content.Context
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/** Desktop stand-in for the two calls FluxTV's clock makes: the system's time format, and a localized date. */
object DateFormat {
    @JvmStatic fun getTimeFormat(context: Context?): java.text.DateFormat =
        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, Locale.getDefault())
    // Java 19+ builds a localized pattern from a skeleton, as Android's does.
    @JvmStatic fun getBestDateTimePattern(locale: Locale, skeleton: String): String =
        DateTimeFormatterBuilder.getLocalizedDateTimePattern(skeleton, IsoChronology.INSTANCE, locale)
}
