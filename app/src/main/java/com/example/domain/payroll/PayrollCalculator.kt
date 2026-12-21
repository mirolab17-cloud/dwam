package com.example.domain.payroll

import com.example.domain.model.Adjustment
import com.example.domain.model.GlobalSettings
import com.example.domain.model.PayConfig
import com.example.domain.model.Person
import com.example.domain.model.SessionFlag
import com.example.domain.model.WorkSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

data class PersonPayrollSummary(
    val person: Person,
    val totalMinutes: Int,
    val totalHours: Double,
    val attendanceDays: Int,
    val avgDailyHours: Double,
    val effectiveHourlyRate: Double,
    val grossPay: Double,
    val advances: Double,
    val deductions: Double,
    val bonuses: Double,
    val netPay: Double,
    val hasPayConfig: Boolean
)

object PayrollCalculator {

    fun roundMinutes(minutes: Int, roundingMinutes: Int): Int {
        if (minutes <= 0) return 0
        return when (roundingMinutes) {
            5 -> ((minutes + 2) / 5) * 5
            15 -> ((minutes + 7) / 15) * 15
            else -> minutes
        }
    }

    /**
     * Computes how many minutes of [session] fall within [rangeStartMillis, rangeEndMillis],
     * respecting global.overnightMode ("start_day" vs "split") and excluding visit/uncounted.
     */
    fun countedMinutesInRange(
        session: WorkSession,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        roundingMinutes: Int,
        overnightMode: String,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<Int, Set<LocalDate>> {
        if (SessionFlag.VISIT in session.flags || SessionFlag.UNCOUNTED in session.flags) {
            return 0 to emptySet()
        }
        val startMs = session.startAt?.toDate()?.time ?: return 0 to emptySet()
        val endMs = session.endAt?.toDate()?.time ?: System.currentTimeMillis()
        if (endMs <= startMs) return 0 to emptySet()

        if (overnightMode == "split") {
            val overlapStart = maxOf(startMs, rangeStartMillis)
            val overlapEnd = minOf(endMs, rangeEndMillis)
            if (overlapEnd <= overlapStart) return 0 to emptySet()
            val rawMinutes = ((overlapEnd - overlapStart) / 60_000L).toInt()
            val rounded = roundMinutes(rawMinutes, roundingMinutes)
            val days = collectDaysBetween(overlapStart, overlapEnd, zoneId)
            return rounded to days
        } else {
            // "start_day": whole session attributed to start day
            if (startMs !in rangeStartMillis until rangeEndMillis) {
                return 0 to emptySet()
            }
            val rawMinutes = if (session.endAt != null && session.durationMinutes > 0) {
                session.durationMinutes
            } else {
                ((endMs - startMs) / 60_000L).toInt()
            }
            val rounded = roundMinutes(rawMinutes, roundingMinutes)
            val startDate = Instant.ofEpochMilli(startMs).atZone(zoneId).toLocalDate()
            return rounded to setOf(startDate)
        }
    }

    private fun collectDaysBetween(startMs: Long, endMs: Long, zoneId: ZoneId): Set<LocalDate> {
        val result = mutableSetOf<LocalDate>()
        var current = Instant.ofEpochMilli(startMs).atZone(zoneId).toLocalDate()
        val end = Instant.ofEpochMilli(endMs - 1).atZone(zoneId).toLocalDate()
        while (!current.isAfter(end)) {
            result.add(current)
            current = current.plusDays(1)
        }
        return result
    }

    fun calculateEffectiveHourlyRate(payConfig: PayConfig?): Double {
        if (payConfig == null || payConfig.mode.isBlank()) return 0.0
        return when (payConfig.mode) {
            "hourly" -> payConfig.hourlyRate.coerceAtLeast(0.0)
            "fixed" -> {
                if (payConfig.expectedHours > 0.0) {
                    (payConfig.fixedAmount / payConfig.expectedHours).coerceAtLeast(0.0)
                } else {
                    0.0
                }
            }
            else -> 0.0
        }
    }

    fun summarizePerson(
        person: Person,
        sessions: List<WorkSession>,
        adjustments: List<Adjustment>,
        global: GlobalSettings,
        rangeStartMillis: Long,
        rangeEndMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): PersonPayrollSummary {
        val rounding = person.payConfig?.roundingMinutes ?: global.roundingMinutes
        var totalMinutes = 0
        val daysSet = mutableSetOf<LocalDate>()

        sessions.filter { it.personId == person.id }.forEach { session ->
            val (mins, days) = countedMinutesInRange(
                session = session,
                rangeStartMillis = rangeStartMillis,
                rangeEndMillis = rangeEndMillis,
                roundingMinutes = rounding,
                overnightMode = global.overnightMode,
                zoneId = zoneId
            )
            totalMinutes += mins
            daysSet.addAll(days)
        }

        val totalHours = (totalMinutes / 60.0 * 100.0).roundToInt() / 100.0
        val attendanceDays = daysSet.size
        val avgDaily = if (attendanceDays > 0) {
            ((totalHours / attendanceDays) * 100.0).roundToInt() / 100.0
        } else 0.0

        val payConfig = person.payConfig
        val hasPay = payConfig != null && payConfig.mode.isNotBlank() &&
            (payConfig.hourlyRate > 0.0 || payConfig.fixedAmount > 0.0)
        val rate = calculateEffectiveHourlyRate(payConfig)
        val gross = ((totalMinutes / 60.0) * rate * 100.0).roundToInt() / 100.0

        val periodAdjustments = adjustments.filter { adj ->
            adj.personId == person.id &&
                (adj.date?.toDate()?.time ?: 0L) in rangeStartMillis until rangeEndMillis
        }
        val advances = periodAdjustments.filter { it.type == "advance" }.sumOf { it.amount }
        val deductions = periodAdjustments.filter { it.type == "deduction" }.sumOf { it.amount }
        val bonuses = periodAdjustments.filter { it.type == "bonus" }.sumOf { it.amount }
        val net = ((gross - advances - deductions + bonuses) * 100.0).roundToInt() / 100.0

        return PersonPayrollSummary(
            person = person,
            totalMinutes = totalMinutes,
            totalHours = totalHours,
            attendanceDays = attendanceDays,
            avgDailyHours = avgDaily,
            effectiveHourlyRate = (rate * 100.0).roundToInt() / 100.0,
            grossPay = gross,
            advances = advances,
            deductions = deductions,
            bonuses = bonuses,
            netPay = net,
            hasPayConfig = hasPay
        )
    }

    fun formatMinutesArabic(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return "${h}س ${m}د"
    }

    fun periodBoundsMillis(
        periodKey: String,
        customStartDate: LocalDate? = null,
        customEndDate: LocalDate? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<Long, Long> {
        val today = LocalDate.now(zoneId)
        val (startDate, endExclusive) = when (periodKey) {
            "today" -> today to today.plusDays(1)
            "week" -> {
                // Week starting Saturday or Monday; use last 7 days or start of week
                val start = today.minusDays(6)
                start to today.plusDays(1)
            }
            "month" -> today.withDayOfMonth(1) to today.plusDays(1)
            "prev_month" -> {
                val prev = today.minusMonths(1)
                prev.withDayOfMonth(1) to today.withDayOfMonth(1)
            }
            "custom" -> {
                val s = customStartDate ?: today.withDayOfMonth(1)
                val e = (customEndDate ?: today).let { if (it.isBefore(s)) s else it }
                s to e.plusDays(1)
            }
            else -> today.withDayOfMonth(1) to today.plusDays(1)
        }
        val startMs = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = endExclusive.atStartOfDay(zoneId).toInstant().toEpochMilli()
        return startMs to endMs
    }

    fun countDaysInclusive(startMillis: Long, endMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): Long {
        val s = Instant.ofEpochMilli(startMillis).atZone(zoneId).toLocalDate()
        val e = Instant.ofEpochMilli(endMillis - 1).atZone(zoneId).toLocalDate()
        return ChronoUnit.DAYS.between(s, e) + 1
    }
}
