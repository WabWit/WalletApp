package com.pesobudget.app.data.repository

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The current local date together with the time zone it was read in. */
data class Today(val date: LocalDate, val zone: ZoneId)

/** The one source of "now", so tests can fix it. */
class TimeSource(
    private val clock: () -> Instant = { Instant.now() },
    private val zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
) {
    fun nowMillis(): Long = clock().toEpochMilli()

    fun zone(): ZoneId = zoneProvider()

    fun today(): Today = zone().let { Today(clock().atZone(it).toLocalDate(), it) }

    /** Emits again after local midnight or a time zone change. */
    fun todayFlow(): Flow<Today> = flow {
        while (true) {
            emit(today())
            delay(REFRESH_MILLIS)
        }
    }.distinctUntilChanged()

    /** The current moment, again every few seconds, for what runs "until now". */
    fun nowFlow(): Flow<Long> = flow {
        while (true) {
            emit(nowMillis())
            delay(REFRESH_MILLIS)
        }
    }

    private companion object {
        const val REFRESH_MILLIS = 15_000L
    }
}
