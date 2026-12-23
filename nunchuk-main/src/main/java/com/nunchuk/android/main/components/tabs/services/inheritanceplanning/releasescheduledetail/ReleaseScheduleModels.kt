/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2022, 2023 Nunchuk                                       *
 *                                                                        *
 * This program is free software; you can redistribute it and/or          *
 * modify it under the terms of the GNU General Public License            *
 * as published by the Free Software Foundation; either version 3         *
 * of the License, or (at your option) any later version.                 *
 *                                                                        *
 * This program is distributed in the hope that it will be useful,        *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of         *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the          *
 * GNU General Public License for more details.                           *
 *                                                                        *
 * You should have received a copy of the GNU General Public License      *
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.  *
 *                                                                        *
 **************************************************************************/

package com.nunchuk.android.main.components.tabs.services.inheritanceplanning.releasescheduledetail

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.LocalDate
import java.util.Calendar
import java.util.TimeZone
import androidx.annotation.StringRes
import com.nunchuk.android.main.R

@Parcelize
data class ReleaseScheduleDate(
    val month: Int,
    val day: Int,
    val year: Int,
) : Parcelable {
    fun display(): String = "%02d/%02d/%04d".format(month, day, year)

    fun isAfter(other: ReleaseScheduleDate): Boolean = toLocalDate().isAfter(other.toLocalDate())

    fun isBefore(other: ReleaseScheduleDate): Boolean = toLocalDate().isBefore(other.toLocalDate())

    private fun toLocalDate(): LocalDate = LocalDate.of(year, month, day)

    fun plusYears(years: Int): ReleaseScheduleDate = copy(year = year + years)

    fun plus(
        frequency: ReleaseInstallmentFrequency,
        repeatEvery: Int,
        times: Int,
    ): ReleaseScheduleDate {
        val safeRepeatEvery = repeatEvery.coerceAtLeast(1).toLong()
        val safeTimes = times.coerceAtLeast(0)
        // Step one interval at a time (iterative) instead of multiplying the interval out, so calendar
        // clamping compounds the way the backend expects: 2026-01-31 +1mo -> 02-28, +1mo -> 03-28
        // (not 2026-01-31 +2mo -> 03-31).
        var date = LocalDate.of(year, month, day)
        repeat(safeTimes) {
            date = when (frequency) {
                ReleaseInstallmentFrequency.DAILY -> date.plusDays(safeRepeatEvery)
                ReleaseInstallmentFrequency.WEEKLY -> date.plusWeeks(safeRepeatEvery)
                ReleaseInstallmentFrequency.MONTHLY -> date.plusMonths(safeRepeatEvery)
                ReleaseInstallmentFrequency.ANNUALLY -> date.plusYears(safeRepeatEvery)
            }
        }
        return ReleaseScheduleDate(
            month = date.monthValue,
            day = date.dayOfMonth,
            year = date.year
        )
    }
}

enum class ReleaseInstallmentFrequency(
) {
    DAILY,
    WEEKLY,
    MONTHLY,
    ANNUALLY,
}

@Parcelize
data class ReleaseScheduleTime(
    val hour: Int,
    val minute: Int,
) : Parcelable {
    fun display(): String = "%02d:%02d".format(hour, minute)
}

data class ReleaseInstallmentConfig(
    val installmentPercent: Int,
    val repeatEvery: Int = 1,
    val frequency: ReleaseInstallmentFrequency = ReleaseInstallmentFrequency.ANNUALLY,
) {
    fun installmentCount(totalAllocationPercent: Int): Int {
        if (installmentPercent <= 0 || totalAllocationPercent <= 0) return 0
        val fullInstallmentCount = totalAllocationPercent / installmentPercent
        val remainder = totalAllocationPercent % installmentPercent
        return fullInstallmentCount + if (remainder > 0) 1 else 0
    }
}

data class ReleaseScheduleInstallmentLine(
    val order: Int,
    val availablePercent: Int,
    val availableBy: ReleaseScheduleDate,
) {
    /** Resource id of the ordinal pattern (e.g. "%1$dst") matching [order]. */
    @get:StringRes
    val orderLabelRes: Int
        get() = when (order % 100) {
            11, 12, 13 -> R.string.nc_main_ordinal_th
            else -> when (order % 10) {
                1 -> R.string.nc_main_ordinal_st
                2 -> R.string.nc_main_ordinal_nd
                3 -> R.string.nc_main_ordinal_rd
                else -> R.string.nc_main_ordinal_th
            }
        }
}

data class ReleaseScheduleStage(
    val id: Int,
    val stageNumber: Int,
    val allocationPercent: Int,
    val firstWithdrawalDate: ReleaseScheduleDate,
    val firstWithdrawalTime: ReleaseScheduleTime = ReleaseScheduleTime(hour = 0, minute = 0),
    val timeZoneId: String = TimeZone.getDefault().id,
    val installmentConfig: ReleaseInstallmentConfig,
    val isExpanded: Boolean = false,
) {
    val installmentCount: Int
        get() = installmentConfig.installmentCount(allocationPercent)

    fun buildInstallmentLines(baseAllocatedPercent: Int = 0): List<ReleaseScheduleInstallmentLine> {
        val installmentPercent = installmentConfig.installmentPercent
        if (installmentPercent <= 0 || allocationPercent <= 0) return emptyList()

        val fullInstallmentCount = allocationPercent / installmentPercent
        val remainder = allocationPercent % installmentPercent
        val totalInstallmentCount = fullInstallmentCount + if (remainder > 0) 1 else 0

        return (1..totalInstallmentCount).map { order ->
            val releasedInStage = if (order <= fullInstallmentCount) {
                installmentPercent * order
            } else {
                allocationPercent
            }
            ReleaseScheduleInstallmentLine(
                order = order,
                availablePercent = baseAllocatedPercent + releasedInStage,
                availableBy = firstWithdrawalDate.plus(
                    frequency = installmentConfig.frequency,
                    repeatEvery = installmentConfig.repeatEvery,
                    times = order - 1,
                )
            )
        }
    }

    fun finalWithdrawalDate(baseAllocatedPercent: Int = 0): ReleaseScheduleDate {
        return buildInstallmentLines(baseAllocatedPercent).lastOrNull()?.availableBy
            ?: firstWithdrawalDate
    }
}

data class ReleaseScheduleAllocationSegment(
    val stageNumber: Int,
    val allocationPercent: Int,
    val firstWithdrawalDate: ReleaseScheduleDate,
    val startPercent: Int,
    val endPercent: Int,
)

data class ReleaseScheduleUiState(
    val stages: List<ReleaseScheduleStage> = defaultStages(),
) {
    val totalAllocatedPercent: Int
        get() = stages.sumOf { it.allocationPercent }

    val isOverAllocated: Boolean
        get() = totalAllocatedPercent > 100

    val summaryScalePercent: Int
        get() = if (isOverAllocated) {
            totalAllocatedPercent.coerceAtLeast(100)
        } else {
            100
        }

    val remainingSummaryPercent: Int
        get() = (summaryScalePercent - allocationSegments.sumOf { it.allocationPercent })
            .coerceAtLeast(0)

    val allocationSegments: List<ReleaseScheduleAllocationSegment>
        get() {
            var runningPercent = 0
            return stages.mapNotNull { stage ->
                val startPercent = runningPercent.coerceAtLeast(0)
                val segmentPercent = stage.allocationPercent.coerceAtLeast(0)
                runningPercent += segmentPercent
                if (segmentPercent <= 0) {
                    null
                } else {
                    ReleaseScheduleAllocationSegment(
                        stageNumber = stage.stageNumber,
                        allocationPercent = segmentPercent,
                        firstWithdrawalDate = stage.firstWithdrawalDate,
                        startPercent = startPercent,
                        endPercent = startPercent + segmentPercent,
                    )
                }
            }
        }

    fun allocatedBeforeStage(stageId: Int): Int {
        var total = 0
        stages.forEach { stage ->
            if (stage.id == stageId) return total.coerceAtLeast(0)
            total += stage.allocationPercent
        }
        return total.coerceAtLeast(0)
    }

    fun getStage(stageId: Int): ReleaseScheduleStage? {
        return stages.firstOrNull { it.id == stageId }
    }

    fun updateStage(updatedStage: ReleaseScheduleStage): ReleaseScheduleUiState {
        return copy(
            stages = stages.map { stage ->
                if (stage.id == updatedStage.id) updatedStage else stage
            }
        )
    }

    fun deleteStage(stageId: Int): ReleaseScheduleUiState {
        val remainingStages = stages.filterNot { it.id == stageId }
        if (remainingStages.size == stages.size) return this
        return copy(
            stages = remainingStages.mapIndexed { index, stage ->
                stage.copy(stageNumber = index + 1)
            }
        )
    }

    fun toggleExpand(stageId: Int): ReleaseScheduleUiState {
        return copy(
            stages = stages.map { stage ->
                if (stage.id == stageId) {
                    stage.copy(isExpanded = !stage.isExpanded)
                } else {
                    stage
                }
            }
        )
    }

    fun addStage(): ReleaseScheduleUiState {
        return appendStage(buildNewStage())
    }

    fun appendStage(newStage: ReleaseScheduleStage): ReleaseScheduleUiState {
        return copy(stages = stages + newStage)
    }

    fun previousStageDate(stageNumber: Int): ReleaseScheduleDate? {
        if (stageNumber <= 1) return null
        return stages.firstOrNull { it.stageNumber == stageNumber - 1 }?.firstWithdrawalDate
    }

    fun previousStageFinalDate(stageNumber: Int): ReleaseScheduleDate? {
        if (stageNumber <= 1) return null
        val previousStage = stages.firstOrNull { it.stageNumber == stageNumber - 1 } ?: return null
        return previousStage.finalWithdrawalDate()
    }

    fun nextStageDate(stageNumber: Int): ReleaseScheduleDate? {
        return stages.firstOrNull { it.stageNumber == stageNumber + 1 }?.firstWithdrawalDate
    }

    fun buildNewStage(): ReleaseScheduleStage {
        val nextStageNumber = (stages.maxOfOrNull { it.stageNumber } ?: 0) + 1
        val previousStage = stages.maxByOrNull { it.stageNumber }
        val firstWithdrawalDate = if (previousStage == null) {
            defaultFirstWithdrawalDate()
        } else {
            val previousFinalDate = previousStage.finalWithdrawalDate()
            previousFinalDate.plus(
                frequency = previousStage.installmentConfig.frequency,
                repeatEvery = previousStage.installmentConfig.repeatEvery,
                times = 1,
            )
        }
        return ReleaseScheduleStage(
            id = (stages.maxOfOrNull { it.id } ?: 0) + 1,
            stageNumber = nextStageNumber,
            allocationPercent = 0,
            firstWithdrawalDate = firstWithdrawalDate,
            installmentConfig = ReleaseInstallmentConfig(
                installmentPercent = 5,
                repeatEvery = 1,
                frequency = ReleaseInstallmentFrequency.ANNUALLY,
            ),
            isExpanded = false,
        )
    }

    companion object {
        fun defaultStages(): List<ReleaseScheduleStage> {
            return listOf(
                ReleaseScheduleStage(
                    id = 1,
                    stageNumber = 1,
                    allocationPercent = 100,
                    firstWithdrawalDate = defaultFirstWithdrawalDate(),
                    installmentConfig = ReleaseInstallmentConfig(
                        installmentPercent = 5,
                        repeatEvery = 1,
                        frequency = ReleaseInstallmentFrequency.ANNUALLY,
                    ),
                    isExpanded = false,
                )
            )
        }

        fun largeDataPreviewStages(): List<ReleaseScheduleStage> {
            return listOf(
                ReleaseScheduleStage(
                    id = 1,
                    stageNumber = 1,
                    allocationPercent = 20,
                    firstWithdrawalDate = ReleaseScheduleDate(month = 5, day = 29, year = 2028),
                    installmentConfig = ReleaseInstallmentConfig(
                        installmentPercent = 5,
                        repeatEvery = 1,
                        frequency = ReleaseInstallmentFrequency.ANNUALLY,
                    ),
                    isExpanded = true,
                ),
                ReleaseScheduleStage(
                    id = 2,
                    stageNumber = 2,
                    allocationPercent = 60,
                    firstWithdrawalDate = ReleaseScheduleDate(month = 5, day = 29, year = 2032),
                    installmentConfig = ReleaseInstallmentConfig(
                        installmentPercent = 10,
                        repeatEvery = 2,
                        frequency = ReleaseInstallmentFrequency.ANNUALLY,
                    ),
                    isExpanded = true,
                ),
                ReleaseScheduleStage(
                    id = 3,
                    stageNumber = 3,
                    allocationPercent = 20,
                    firstWithdrawalDate = ReleaseScheduleDate(month = 5, day = 29, year = 2045),
                    installmentConfig = ReleaseInstallmentConfig(
                        installmentPercent = 10,
                        repeatEvery = 1,
                        frequency = ReleaseInstallmentFrequency.ANNUALLY,
                    ),
                    isExpanded = true,
                )
            )
        }

        fun errorPreviewStages(): List<ReleaseScheduleStage> {
            return listOf(
                ReleaseScheduleStage(
                    id = 1,
                    stageNumber = 1,
                    allocationPercent = 100,
                    firstWithdrawalDate = ReleaseScheduleDate(month = 5, day = 29, year = 2028),
                    installmentConfig = ReleaseInstallmentConfig(
                        installmentPercent = 5,
                        repeatEvery = 1,
                        frequency = ReleaseInstallmentFrequency.ANNUALLY,
                    ),
                    isExpanded = false,
                ),
                ReleaseScheduleStage(
                    id = 2,
                    stageNumber = 2,
                    allocationPercent = 80,
                    firstWithdrawalDate = ReleaseScheduleDate(month = 5, day = 29, year = 2032),
                    installmentConfig = ReleaseInstallmentConfig(
                        installmentPercent = 10,
                        repeatEvery = 2,
                        frequency = ReleaseInstallmentFrequency.ANNUALLY,
                    ),
                    isExpanded = false,
                )
            )
        }
    }
}

private fun defaultFirstWithdrawalDate(): ReleaseScheduleDate {
    val calendar = Calendar.getInstance().apply {
        add(Calendar.YEAR, 2)
    }
    return ReleaseScheduleDate(
        month = calendar.get(Calendar.MONTH) + 1,
        day = calendar.get(Calendar.DAY_OF_MONTH),
        year = calendar.get(Calendar.YEAR),
    )
}

fun ReleaseScheduleUiState.withTimezone(
    newZoneId: String,
    fallbackZoneId: String,
): ReleaseScheduleUiState {
    if (stages.isEmpty()) return this
    return copy(
        stages = stages.map { stage ->
            stage.withTimezone(
                newZoneId = newZoneId,
                fallbackZoneId = fallbackZoneId,
            )
        }
    )
}

fun ReleaseScheduleStage.withTimezone(
    newZoneId: String,
    fallbackZoneId: String,
): ReleaseScheduleStage {
    val sourceZoneId = stageZoneIdOrFallback(fallbackZoneId).toSafeZoneId()
    val targetZoneId = newZoneId.toSafeZoneId()
    if (sourceZoneId.id == targetZoneId.id) {
        return copy(timeZoneId = targetZoneId.id)
    }

    val instant = LocalDateTime.of(
        firstWithdrawalDate.year,
        firstWithdrawalDate.month,
        firstWithdrawalDate.day,
        firstWithdrawalTime.hour,
        firstWithdrawalTime.minute,
    ).atZone(sourceZoneId).toInstant()
    val targetDateTime = instant.atZone(targetZoneId)
    return copy(
        firstWithdrawalDate = ReleaseScheduleDate(
            month = targetDateTime.monthValue,
            day = targetDateTime.dayOfMonth,
            year = targetDateTime.year,
        ),
        firstWithdrawalTime = ReleaseScheduleTime(
            hour = targetDateTime.hour,
            minute = targetDateTime.minute,
        ),
        timeZoneId = targetZoneId.id,
    )
}

private fun ReleaseScheduleStage.stageZoneIdOrFallback(fallbackZoneId: String): String {
    return timeZoneId.ifBlank { fallbackZoneId.ifBlank { TimeZone.getDefault().id } }
}

private fun String.toSafeZoneId(): ZoneId {
    return runCatching {
        if (isBlank()) ZoneId.systemDefault() else ZoneId.of(this)
    }.getOrDefault(ZoneId.systemDefault())
}
