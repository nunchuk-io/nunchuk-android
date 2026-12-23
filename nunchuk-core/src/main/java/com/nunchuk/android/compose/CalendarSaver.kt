package com.nunchuk.android.compose

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import java.util.Calendar
import java.util.TimeZone

/** Saves a [Calendar] as its epoch millis plus time zone id, for `rememberSaveable(stateSaver = CalendarSaver)`. */
val CalendarSaver: Saver<Calendar, Any> = listSaver(
    save = { listOf(it.timeInMillis, it.timeZone.id) },
    restore = {
        Calendar.getInstance(TimeZone.getTimeZone(it[1] as String)).apply {
            timeInMillis = it[0] as Long
        }
    },
)
