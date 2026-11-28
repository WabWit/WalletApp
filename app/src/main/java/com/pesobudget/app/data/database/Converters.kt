package com.pesobudget.app.data.database

import androidx.room.TypeConverter
import java.time.LocalDate

/** Enums are stored by name by Room itself. Dates are stored as epoch days. */
class Converters {
    @TypeConverter
    fun dateToEpochDay(date: LocalDate): Long = date.toEpochDay()

    @TypeConverter
    fun epochDayToDate(epochDay: Long): LocalDate = LocalDate.ofEpochDay(epochDay)
}
