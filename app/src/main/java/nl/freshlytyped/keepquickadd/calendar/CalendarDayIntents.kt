package nl.freshlytyped.keepquickadd.calendar

import android.content.Intent
import android.provider.CalendarContract

object CalendarDayIntents {

    fun viewDayIntent(dayStartMillis: Long): Intent =
        Intent(Intent.ACTION_VIEW)
            .setData(
                CalendarContract.CONTENT_URI.buildUpon()
                    .appendPath("time")
                    .appendPath(dayStartMillis.toString())
                    .build()
            )
}
