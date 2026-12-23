package com.microfoods.app

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.microfoods.core.Days
import com.microfoods.core.WatchDay
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Period

/**
 * Reads what Samsung Health (the Galaxy Watch) puts into Health Connect: steps, sleep, workouts, resting heart rate,
 * and weight or body fat if a scale app writes them. Read only: nothing is ever written back.
 */
object Health {
    private val STEPS = HealthPermission.getReadPermission(StepsRecord::class)
    private val SLEEP = HealthPermission.getReadPermission(SleepSessionRecord::class)
    private val EXERCISE = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    private val HEART = HealthPermission.getReadPermission(RestingHeartRateRecord::class)
    private val WEIGHT = HealthPermission.getReadPermission(WeightRecord::class)
    private val FAT = HealthPermission.getReadPermission(BodyFatRecord::class)
    val PERMISSIONS: Set<String> = setOf(STEPS, SLEEP, EXERCISE, HEART, WEIGHT, FAT)

    /** Workouts that make a day a gym day (a walk or a match does not). */
    private val GYM = setOf(
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS, ExerciseSessionRecord.EXERCISE_TYPE_BOOT_CAMP,
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY,
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL,
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE, ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
    )
    private const val GYM_MINUTES = 15L

    fun available(ctx: Context): Boolean = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE

    suspend fun granted(ctx: Context): Set<String> =
        if (!available(ctx)) emptySet() else HealthConnectClient.getOrCreate(ctx).permissionController.getGrantedPermissions()

    private fun day(t: Instant): LocalDate = t.atZone(Days.IST).toLocalDate()

    /** Two apps can report the same night or workout: take the one with the most minutes, never the sum. */
    private fun <T> minutes(list: List<T>, app: (T) -> String, span: (T) -> Duration): Double =
        list.groupBy(app).maxOf { (_, v) -> v.sumOf { span(it).toMinutes() } }.toDouble()

    suspend fun read(ctx: Context, from: LocalDate, to: LocalDate): Map<LocalDate, WatchDay> {
        val ok = granted(ctx)
        if (ok.isEmpty()) return emptyMap()
        val hc = HealthConnectClient.getOrCreate(ctx)
        val start = from.atStartOfDay(Days.IST).toInstant()
        val end = minOf(to.plusDays(1).atStartOfDay(Days.IST).toInstant(), Instant.now())
        val range = TimeRangeFilter.between(start, end)
        val nums = HashMap<LocalDate, MutableMap<String, Double>>()
        fun put(d: LocalDate, k: String, v: Double) { nums.getOrPut(d) { HashMap() }[k] = v }
        val gym = HashSet<LocalDate>()
        val weight = HashMap<LocalDate, Double>()
        val fat = HashMap<LocalDate, Double>()

        if (STEPS in ok) runCatching {
            // Health Connect adds steps up without counting phone and watch twice
            hc.aggregateGroupByPeriod(
                AggregateGroupByPeriodRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(from.atStartOfDay(), to.plusDays(1).atStartOfDay()), Period.ofDays(1)),
            ).forEach { g -> g.result[StepsRecord.COUNT_TOTAL]?.let { put(g.startTime.toLocalDate(), "steps", it.toDouble()) } }
        }
        if (SLEEP in ok) runCatching {
            hc.readRecords(ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(start.minus(Duration.ofHours(12)), end))).records
                .groupBy { day(it.endTime) }.filterKeys { !it.isBefore(from) }
                .forEach { (d, l) -> put(d, "sleep_min", minutes(l, { it.metadata.dataOrigin.packageName }) { Duration.between(it.startTime, it.endTime) }) }
        }
        if (EXERCISE in ok) runCatching {
            hc.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, range)).records.groupBy { day(it.startTime) }.forEach { (d, l) ->
                put(d, "workout_min", minutes(l, { it.metadata.dataOrigin.packageName }) { Duration.between(it.startTime, it.endTime) })
                if (l.any { it.exerciseType in GYM && Duration.between(it.startTime, it.endTime).toMinutes() >= GYM_MINUTES }) gym += d
            }
        }
        if (HEART in ok) runCatching {
            hc.readRecords(ReadRecordsRequest(RestingHeartRateRecord::class, range)).records.groupBy { day(it.time) }
                .forEach { (d, l) -> put(d, "resting_hr", l.map { it.beatsPerMinute }.average()) }
        }
        if (WEIGHT in ok) runCatching {
            hc.readRecords(ReadRecordsRequest(WeightRecord::class, range)).records.sortedBy { it.time }.forEach { weight[day(it.time)] = it.weight.inKilograms }
        }
        if (FAT in ok) runCatching {
            hc.readRecords(ReadRecordsRequest(BodyFatRecord::class, range)).records.sortedBy { it.time }.forEach { fat[day(it.time)] = it.percentage.value }
        }
        return (nums.keys + gym + weight.keys + fat.keys).associateWith { d -> WatchDay(nums[d] ?: emptyMap(), d in gym, weight[d], fat[d]) }
    }
}
