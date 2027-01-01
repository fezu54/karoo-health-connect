package org.happycode.karoo.health_connect.adapters.healthconnect

import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Power
import androidx.health.connect.client.units.Velocity
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import kotlin.time.toKotlinInstant
import org.happycode.karoo.health_connect.domain.gateway.HealthConnectGateway
import org.happycode.karoo.health_connect.domain.model.Ride
import org.happycode.karoo.health_connect.domain.model.SyncPreferences

class AndroidHealthConnectGateway(
    private val healthConnectClient: HealthConnectClient,
    private val availabilityChecker: () -> Boolean = { true },
) : HealthConnectGateway {

    private val seriesChunker = SeriesChunker()
    private val routeSimplifier = ExerciseRouteSimplifier()
    private val distanceChunker = DistanceRecordChunker()

    override suspend fun isAvailable(): Boolean = availabilityChecker()

    override suspend fun upsertRide(ride: Ride, preferences: SyncPreferences) {
        val route = when {
            preferences.syncRoute && ride.metrics.route.isNotEmpty() -> createExerciseRoute(ride)
            else -> null
        }

        insertSessionRecord(ride, route)
        insertOptionalMetrics(ride, preferences)
    }

    private suspend fun insertSessionRecord(ride: Ride, route: ExerciseRoute?) {
        val sessionRecord = buildSessionRecord(ride, route)
        runCatching {
            healthConnectClient.insertRecords(listOf(sessionRecord))
        }.onFailure { error ->
            if ((route != null) && (error is SecurityException)) {
                Log.w(TAG, "Failed to insert session with route, retrying without route: ${error.message}")
                val fallbackRecord = buildSessionRecord(ride, null)
                healthConnectClient.insertRecords(listOf(fallbackRecord))
            } else {
                throw error
            }
        }
    }

    private fun buildSessionRecord(ride: Ride, route: ExerciseRoute?): ExerciseSessionRecord =
        ExerciseSessionRecord(
            startTime = ride.startTime,
            startZoneOffset = ride.zoneOffset,
            endTime = ride.endTime,
            endZoneOffset = ride.zoneOffset,
            exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
            title = ride.title,
            exerciseRoute = route,
            metadata = buildMetadata("karoo_session_${ride.id.value}"),
        )

    private suspend fun insertOptionalMetrics(ride: Ride, preferences: SyncPreferences) {
        insertSummaryMetrics(ride, preferences)
        insertSeriesMetrics(ride, preferences)
    }

    private suspend fun insertSummaryMetrics(ride: Ride, preferences: SyncPreferences) {
        insertDistanceMetrics(ride)

        if (preferences.syncCalories) {
            insertCalorieMetrics(ride)
        }

        if (preferences.syncElevation) {
            ride.metrics.totalElevationGainMeters?.takeIf { it > 0.0 }?.let { elevationGain ->
                insertMetricSafe(
                    ElevationGainedRecord(
                        startTime = ride.startTime,
                        startZoneOffset = ride.zoneOffset,
                        endTime = ride.endTime,
                        endZoneOffset = ride.zoneOffset,
                        elevation = Length.meters(elevationGain),
                        metadata = buildMetadata("karoo_elev_${ride.id.value}"),
                    ),
                    "elevation",
                )
            }
        }
    }

    private suspend fun insertSeriesMetrics(ride: Ride, preferences: SyncPreferences) {
        if (preferences.syncHeartRate) {
            insertChunkedSeries(
                ride,
                samples = ride.metrics.heartRates,
                baseRecordId = "karoo_hr_${ride.id.value}",
                metricName = "heart rate",
                timestampSelector = { it.timestamp.toKotlinInstant() },
            ) { chunk, recordMetadata ->
                HeartRateRecord(
                    startTime = chunk.startTime.toJavaInstant(),
                    startZoneOffset = ride.zoneOffset,
                    endTime = chunk.endTime.toJavaInstant(),
                    endZoneOffset = ride.zoneOffset,
                    samples = chunk.samples.map { (timestamp, bpm) ->
                        HeartRateRecord.Sample(timestamp, bpm.toLong())
                    },
                    metadata = recordMetadata,
                )
            }
        }

        if (preferences.syncPower) {
            insertChunkedSeries(
                ride,
                samples = ride.metrics.powers,
                baseRecordId = "karoo_pwr_${ride.id.value}",
                metricName = "power",
                timestampSelector = { it.timestamp.toKotlinInstant() },
            ) { chunk, recordMetadata ->
                PowerRecord(
                    startTime = chunk.startTime.toJavaInstant(),
                    startZoneOffset = ride.zoneOffset,
                    endTime = chunk.endTime.toJavaInstant(),
                    endZoneOffset = ride.zoneOffset,
                    samples = chunk.samples.map { (timestamp, watts) ->
                        PowerRecord.Sample(timestamp, Power.watts(watts.toDouble()))
                    },
                    metadata = recordMetadata,
                )
            }
        }

        if (preferences.syncCadence) {
            insertChunkedSeries(
                ride,
                samples = ride.metrics.cadences,
                baseRecordId = "karoo_cad_${ride.id.value}",
                metricName = "cadence",
                timestampSelector = { it.timestamp.toKotlinInstant() },
            ) { chunk, recordMetadata ->
                CyclingPedalingCadenceRecord(
                    startTime = chunk.startTime.toJavaInstant(),
                    startZoneOffset = ride.zoneOffset,
                    endTime = chunk.endTime.toJavaInstant(),
                    endZoneOffset = ride.zoneOffset,
                    samples = chunk.samples.map { (timestamp, rpm) ->
                        CyclingPedalingCadenceRecord.Sample(timestamp, rpm.toDouble())
                    },
                    metadata = recordMetadata,
                )
            }
        }

        if (preferences.syncSpeed) {
            insertChunkedSeries(
                ride,
                samples = ride.metrics.speeds,
                baseRecordId = "karoo_spd_${ride.id.value}",
                metricName = "speed",
                timestampSelector = { it.timestamp.toKotlinInstant() },
            ) { chunk, recordMetadata ->
                SpeedRecord(
                    startTime = chunk.startTime.toJavaInstant(),
                    startZoneOffset = ride.zoneOffset,
                    endTime = chunk.endTime.toJavaInstant(),
                    endZoneOffset = ride.zoneOffset,
                    samples = chunk.samples.map { (timestamp, speed) ->
                        SpeedRecord.Sample(timestamp, Velocity.metersPerSecond(speed))
                    },
                    metadata = recordMetadata,
                )
            }
        }
    }

    private suspend fun <T, R : Record> insertChunkedSeries(
        ride: Ride,
        samples: List<T>,
        baseRecordId: String,
        metricName: String,
        timestampSelector: (T) -> Instant,
        recordFactory: (SeriesChunk<T>, Metadata) -> R,
    ) {
        val records = seriesChunker
            .chunk(samples, ride.startTime.toKotlinInstant(), ride.endTime.toKotlinInstant(), timestampSelector)
            .mapIndexed { chunkIndex, chunk ->
                val recordId = if (chunkIndex == 0) baseRecordId else "${baseRecordId}_$chunkIndex"
                recordFactory(chunk, buildMetadata(recordId))
            }

        if (records.isNotEmpty()) {
            insertMetricRecordsSafe(records, metricName)
        }
    }

    private suspend fun insertCalorieMetrics(ride: Ride) {
        ride.metrics.totalCalories?.takeIf { it > 0 }?.let { calories ->
            val burnedEnergy = Energy.kilocalories(calories.toDouble())
            insertMetricSafe(
                TotalCaloriesBurnedRecord(
                    startTime = ride.startTime,
                    startZoneOffset = ride.zoneOffset,
                    endTime = ride.endTime,
                    endZoneOffset = ride.zoneOffset,
                    energy = burnedEnergy,
                    metadata = buildMetadata("karoo_cal_${ride.id.value}"),
                ),
                "calories",
            )
            insertMetricSafe(
                ActiveCaloriesBurnedRecord(
                    startTime = ride.startTime,
                    startZoneOffset = ride.zoneOffset,
                    endTime = ride.endTime,
                    endZoneOffset = ride.zoneOffset,
                    energy = burnedEnergy,
                    metadata = buildMetadata("karoo_active_cal_${ride.id.value}"),
                ),
                "active calories",
            )
        }
    }

    private suspend fun insertDistanceMetrics(ride: Ride) {
        val baseRecordId = "karoo_dist_${ride.id.value}"
        val records = distanceChunker
            .chunk(
                samples = ride.metrics.distances,
                totalDistanceMeters = ride.metrics.totalDistanceMeters,
                rideStartTime = ride.startTime.toKotlinInstant(),
                rideEndTime = ride.endTime.toKotlinInstant(),
            )
            .mapIndexed { chunkIndex, chunk ->
                val recordId = if (chunkIndex == 0) baseRecordId else "${baseRecordId}_$chunkIndex"
                DistanceRecord(
                    startTime = chunk.startTime.toJavaInstant(),
                    startZoneOffset = ride.zoneOffset,
                    endTime = chunk.endTime.toJavaInstant(),
                    endZoneOffset = ride.zoneOffset,
                    distance = Length.meters(chunk.distanceMeters),
                    metadata = buildMetadata(recordId),
                )
            }

        if (records.isNotEmpty()) {
            insertMetricRecordsSafe(records, "distance", MAX_DISTANCE_RECORDS_PER_BATCH)
        }
    }

    private suspend fun insertMetricRecordsSafe(
        records: List<Record>,
        metricName: String,
        maxBatchSize: Int = MAX_RECORDS_PER_BATCH,
    ) {
        for (batch in records.chunked(maxBatchSize)) {
            val result = runCatching {
                healthConnectClient.insertRecords(batch)
            }
            val error = result.exceptionOrNull() ?: continue
            if (error is CancellationException) {
                throw error
            }
            Log.w(TAG, "Failed to insert $metricName record batch: ${error.message}")
            if (error is SecurityException) {
                return
            }
        }
    }

    private suspend fun insertMetricSafe(record: Record, metricName: String) {
        insertMetricRecordsSafe(listOf(record), metricName)
    }

    private fun createExerciseRoute(ride: Ride): ExerciseRoute? {
        val distinctPoints = ride.metrics.route
            .asSequence()
            .filter { (timestamp) -> (timestamp in (ride.startTime..ride.endTime)) }
            .distinctBy { (timestamp) -> timestamp }
            .sortedBy { (timestamp) -> timestamp }
            .toList()

        if (distinctPoints.isEmpty()) {
            return null
        }

        val simplifiedLocations = routeSimplifier
            .simplify(distinctPoints)
            .map { (timestamp, latitude, longitude, altitudeMeters) ->
                ExerciseRoute.Location(
                    time = timestamp,
                    latitude = latitude,
                    longitude = longitude,
                    altitude = altitudeMeters?.let { Length.meters(it) },
                )
            }

        return ExerciseRoute(route = simplifiedLocations)
    }

    private fun buildMetadata(recordId: String): Metadata =
        Metadata.activelyRecorded(
            device = KAROO_DEVICE,
            clientRecordId = recordId,
            clientRecordVersion = CLIENT_RECORD_VERSION,
        )

    companion object {
        private const val TAG = "HealthConnectGateway"
        private const val CLIENT_RECORD_VERSION = 2L
        private const val MAX_RECORDS_PER_BATCH = 5
        private const val MAX_DISTANCE_RECORDS_PER_BATCH = 100
        private val KAROO_DEVICE = Device(
            type = Device.TYPE_FITNESS_BAND,
            manufacturer = "Hammerhead",
            model = "Karoo",
        )
    }
}
