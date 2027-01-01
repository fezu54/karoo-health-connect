package org.happycode.karoo.health_connect.adapters.healthconnect

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.response.InsertRecordsResponse
import io.kotest.core.spec.IsolationMode
import io.kotest.core.spec.style.FreeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.mockk
import java.time.Instant
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toKotlinInstant
import org.happycode.karoo.health_connect.domain.model.CadenceSample
import org.happycode.karoo.health_connect.domain.model.DistanceSample
import org.happycode.karoo.health_connect.domain.model.GpsPoint
import org.happycode.karoo.health_connect.domain.model.HeartRateSample
import org.happycode.karoo.health_connect.domain.model.PowerSample
import org.happycode.karoo.health_connect.domain.model.Ride
import org.happycode.karoo.health_connect.domain.model.RideId
import org.happycode.karoo.health_connect.domain.model.RideMetrics
import org.happycode.karoo.health_connect.domain.model.SpeedSample
import org.happycode.karoo.health_connect.domain.model.SyncPreferences

class AndroidHealthConnectGatewayTest : FreeSpec() {
    init {
        isolationMode = IsolationMode.InstancePerTest

        val client = mockk<HealthConnectClient>()
        val capturedRecords = mutableListOf<Record>()

        coEvery { client.insertRecords(any()) } answers {
            val list = firstArg<List<Record>>()
            capturedRecords.addAll(list)
            InsertRecordsResponse(emptyList())
        }

        val startTime = Instant.parse("2026-11-09T08:00:00Z")
        val endTime = startTime.plusSeconds(3600)

        val sampleRide = Ride(
            id = RideId("ride-99"),
            title = "Morning Ride",
            startTime = startTime,
            endTime = endTime,
            zoneOffset = ZoneOffset.UTC,
            metrics = RideMetrics(
                heartRates = listOf(HeartRateSample(startTime.plusSeconds(10), 140)),
                powers = listOf(PowerSample(startTime.plusSeconds(10), 200)),
                cadences = listOf(CadenceSample(startTime.plusSeconds(10), 85)),
                speeds = listOf(SpeedSample(startTime.plusSeconds(10), 8.0)),
                route = listOf(
                    GpsPoint(
                        latitude = 47.3769,
                        longitude = 8.5417,
                        altitudeMeters = 400.0,
                        timestamp = startTime.plusSeconds(10),
                    ),
                ),
                totalDistanceMeters = 25000.0,
                totalElevationGainMeters = 300.0,
                totalCalories = 600,
            ),
        )

        "should return availability from availabilityChecker when availability checked" {
            //given
            val availableGateway = AndroidHealthConnectGateway(client) { true }
            val unavailableGateway = AndroidHealthConnectGateway(client) { false }

            //when & then
            availableGateway.isAvailable() shouldBe true
            unavailableGateway.isAvailable() shouldBe false
        }

        "should map and insert all records to Health Connect when ride with full telemetry provided" {
            //given
            val gateway = AndroidHealthConnectGateway(client)
            val preferences = SyncPreferences()

            //when
            gateway.upsertRide(sampleRide, preferences)

            //then
            capturedRecords shouldHaveSize 9

            val session = capturedRecords.asSequence().filterIsInstance<ExerciseSessionRecord>().single()
            session.title shouldBe "Morning Ride"
            session.exerciseType shouldBe ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            session.metadata.clientRecordId shouldBe "karoo_session_ride-99"

            val routeData = session.exerciseRouteResult.shouldBeInstanceOf<ExerciseRouteResult.Data>()
            routeData.exerciseRoute.route shouldHaveSize 1

            val distance = capturedRecords.asSequence().filterIsInstance<DistanceRecord>().single()
            distance.metadata.clientRecordId shouldBe "karoo_dist_ride-99"
            distance.distance.inMeters shouldBe 25000.0

            val calories = capturedRecords.asSequence().filterIsInstance<TotalCaloriesBurnedRecord>().single()
            calories.metadata.clientRecordId shouldBe "karoo_cal_ride-99"
            calories.energy.inKilocalories shouldBe 600.0

            val activeCalories = capturedRecords.asSequence().filterIsInstance<ActiveCaloriesBurnedRecord>().single()
            activeCalories.metadata.clientRecordId shouldBe "karoo_active_cal_ride-99"
            activeCalories.energy.inKilocalories shouldBe 600.0

            val elevation = capturedRecords.asSequence().filterIsInstance<ElevationGainedRecord>().single()
            elevation.metadata.clientRecordId shouldBe "karoo_elev_ride-99"
            elevation.elevation.inMeters shouldBe 300.0

            val heartRate = capturedRecords.asSequence().filterIsInstance<HeartRateRecord>().single()
            heartRate.metadata.clientRecordId shouldBe "karoo_hr_ride-99"
            heartRate.samples.first().beatsPerMinute shouldBe 140

            val power = capturedRecords.asSequence().filterIsInstance<PowerRecord>().single()
            power.metadata.clientRecordId shouldBe "karoo_pwr_ride-99"
            power.samples.first().power.inWatts shouldBe 200.0

            val cadence = capturedRecords.asSequence().filterIsInstance<CyclingPedalingCadenceRecord>().single()
            cadence.metadata.clientRecordId shouldBe "karoo_cad_ride-99"
            cadence.samples.first().revolutionsPerMinute shouldBe 85.0

            val speed = capturedRecords.asSequence().filterIsInstance<SpeedRecord>().single()
            speed.metadata.clientRecordId shouldBe "karoo_spd_ride-99"
            speed.samples.first().speed.inMetersPerSecond shouldBe 8.0
        }

        "should omit disabled metric records when user preferences disable specific metrics" {
            //given
            val gateway = AndroidHealthConnectGateway(client)
            val preferences = SyncPreferences(
                syncHeartRate = false,
                syncPower = false,
                syncCadence = false,
                syncSpeed = false,
                syncCalories = false,
                syncElevation = false,
                syncRoute = false,
            )

            //when
            gateway.upsertRide(sampleRide, preferences)

            //then
            capturedRecords shouldHaveSize 2 // Only ExerciseSessionRecord and DistanceRecord

            val session = capturedRecords.asSequence().filterIsInstance<ExerciseSessionRecord>().single()
            session.exerciseRouteResult shouldBe ExerciseRouteResult.NoData()

            capturedRecords.filterIsInstance<HeartRateRecord>() shouldBe emptyList()
            capturedRecords.filterIsInstance<PowerRecord>() shouldBe emptyList()
            capturedRecords.filterIsInstance<CyclingPedalingCadenceRecord>() shouldBe emptyList()
            capturedRecords.filterIsInstance<SpeedRecord>() shouldBe emptyList()
            capturedRecords.filterIsInstance<TotalCaloriesBurnedRecord>() shouldBe emptyList()
            capturedRecords.filterIsInstance<ActiveCaloriesBurnedRecord>() shouldBe emptyList()
            capturedRecords.filterIsInstance<ElevationGainedRecord>() shouldBe emptyList()
        }

        "should retry without route when inserting session with route throws SecurityException" {
            //given
            val gateway = AndroidHealthConnectGateway(client)
            var sessionCallCount = 0
            coEvery { client.insertRecords(match { it.any { record -> record is ExerciseSessionRecord } }) } answers {
                sessionCallCount++
                val records = firstArg<List<Record>>()
                val session = records.first() as ExerciseSessionRecord
                if (session.exerciseRouteResult is ExerciseRouteResult.Data) {
                    throw SecurityException("Route permission not granted")
                }
                capturedRecords.addAll(records)
                InsertRecordsResponse(emptyList())
            }

            //when
            gateway.upsertRide(sampleRide, SyncPreferences())

            //then
            sessionCallCount shouldBe 2
            val session = capturedRecords.filterIsInstance<ExerciseSessionRecord>().single()
            session.exerciseRouteResult shouldBe ExerciseRouteResult.NoData()
        }

        "should continue inserting other metrics when cadence record throws SecurityException" {
            //given
            val gateway = AndroidHealthConnectGateway(client)
            coEvery { client.insertRecords(match { it.any { record -> record is CyclingPedalingCadenceRecord } }) } throws
                SecurityException("Cadence permission denied")

            //when
            gateway.upsertRide(sampleRide, SyncPreferences())

            //then
            capturedRecords.filterIsInstance<CyclingPedalingCadenceRecord>() shouldBe emptyList()
            capturedRecords.filterIsInstance<HeartRateRecord>() shouldHaveSize 1
            capturedRecords.filterIsInstance<PowerRecord>() shouldHaveSize 1
            capturedRecords.filterIsInstance<SpeedRecord>() shouldHaveSize 1
        }

        "should propagate ride local zone offset to all Health Connect records when non-UTC offset provided" {
            //given
            val gateway = AndroidHealthConnectGateway(client)
            val localOffset = ZoneOffset.ofHours(2)
            val localRide = sampleRide.copy(zoneOffset = localOffset)

            //when
            gateway.upsertRide(localRide, SyncPreferences())

            //then
            capturedRecords shouldHaveSize 9

            val session = capturedRecords.filterIsInstance<ExerciseSessionRecord>().single()
            session.startTime shouldBe startTime
            session.endTime shouldBe endTime
            session.startZoneOffset shouldBe localOffset
            session.endZoneOffset shouldBe localOffset

            val distance = capturedRecords.filterIsInstance<DistanceRecord>().single()
            distance.startTime shouldBe startTime
            distance.endTime shouldBe endTime
            distance.startZoneOffset shouldBe localOffset
            distance.endZoneOffset shouldBe localOffset

            val calories = capturedRecords.filterIsInstance<TotalCaloriesBurnedRecord>().single()
            calories.startTime shouldBe startTime
            calories.endTime shouldBe endTime
            calories.startZoneOffset shouldBe localOffset
            calories.endZoneOffset shouldBe localOffset

            val activeCalories = capturedRecords.filterIsInstance<ActiveCaloriesBurnedRecord>().single()
            activeCalories.startTime shouldBe startTime
            activeCalories.endTime shouldBe endTime
            activeCalories.startZoneOffset shouldBe localOffset
            activeCalories.endZoneOffset shouldBe localOffset

            val elevation = capturedRecords.filterIsInstance<ElevationGainedRecord>().single()
            elevation.startTime shouldBe startTime
            elevation.endTime shouldBe endTime
            elevation.startZoneOffset shouldBe localOffset
            elevation.endZoneOffset shouldBe localOffset

            val sampleStartTime = startTime.plusSeconds(10)
            val sampleEndTime = sampleStartTime.plusMillis(1)

            val heartRate = capturedRecords.filterIsInstance<HeartRateRecord>().single()
            heartRate.startTime shouldBe sampleStartTime
            heartRate.endTime shouldBe sampleEndTime
            heartRate.startZoneOffset shouldBe localOffset
            heartRate.endZoneOffset shouldBe localOffset

            val power = capturedRecords.filterIsInstance<PowerRecord>().single()
            power.startTime shouldBe sampleStartTime
            power.endTime shouldBe sampleEndTime
            power.startZoneOffset shouldBe localOffset
            power.endZoneOffset shouldBe localOffset

            val cadence = capturedRecords.filterIsInstance<CyclingPedalingCadenceRecord>().single()
            cadence.startTime shouldBe sampleStartTime
            cadence.endTime shouldBe sampleEndTime
            cadence.startZoneOffset shouldBe localOffset
            cadence.endZoneOffset shouldBe localOffset

            val speed = capturedRecords.filterIsInstance<SpeedRecord>().single()
            speed.startTime shouldBe sampleStartTime
            speed.endTime shouldBe sampleEndTime
            speed.startZoneOffset shouldBe localOffset
            speed.endZoneOffset shouldBe localOffset
        }

        "should tag all records as actively recorded by Hammerhead Karoo with version 2 when upserting ride" {
            //given
            val gateway = AndroidHealthConnectGateway(client)
            val expectedDevice = Device(
                type = Device.TYPE_FITNESS_BAND,
                manufacturer = "Hammerhead",
                model = "Karoo",
            )

            //when
            gateway.upsertRide(sampleRide, SyncPreferences())

            //then
            capturedRecords shouldHaveSize 9
            capturedRecords.forEach { record ->
                record.metadata.recordingMethod shouldBe Metadata.RECORDING_METHOD_ACTIVELY_RECORDED
                record.metadata.clientRecordVersion shouldBe 2L
                record.metadata.device shouldBe expectedDevice
            }
        }

        "should preserve active recording metadata when retrying session without route after SecurityException" {
            //given
            val gateway = AndroidHealthConnectGateway(client)
            val expectedDevice = Device(
                type = Device.TYPE_FITNESS_BAND,
                manufacturer = "Hammerhead",
                model = "Karoo",
            )
            coEvery { client.insertRecords(match { it.any { record -> record is ExerciseSessionRecord } }) } answers {
                val records = firstArg<List<Record>>()
                val session = records.first() as ExerciseSessionRecord
                if (session.exerciseRouteResult is ExerciseRouteResult.Data) {
                    throw SecurityException("Route permission not granted")
                }
                capturedRecords.addAll(records)
                InsertRecordsResponse(emptyList())
            }

            //when
            gateway.upsertRide(sampleRide, SyncPreferences())

            //then
            val session = capturedRecords.filterIsInstance<ExerciseSessionRecord>().single()
            session.metadata.recordingMethod shouldBe Metadata.RECORDING_METHOD_ACTIVELY_RECORDED
            session.metadata.clientRecordVersion shouldBe 2L
            session.metadata.device shouldBe expectedDevice
        }

        "should chunk series records, downsample route, and batch inserts without exceeding size limits for a 6-hour ride" {
            //given
            val totalSeconds = 21_600
            val longEndTime = startTime.plusSeconds(totalSeconds.toLong())
            val turnIndexes = listOf(5_400, 10_800, 16_200)
            val gpsTrack = List(totalSeconds) { second ->
                val (lat, lon) = when {
                    second <= 5_400 -> (47.0 + (second * 0.00005)) to 8.5
                    second <= 10_800 -> (47.0 + (5_400 * 0.00005)) to (8.5 + ((second - 5_400) * 0.00005))
                    second <= 16_200 -> (47.0 + ((16_200 - second) * 0.00005)) to (8.5 + (5_400 * 0.00005))
                    else -> 47.0 to (8.5 + ((totalSeconds - 1 - second) * 0.00005))
                }
                GpsPoint(startTime.plusSeconds(second.toLong()), lat, lon, 450.0)
            }
            val longRide = Ride(
                id = RideId("long-ride-6h"),
                title = "Gran Fondo",
                startTime = startTime,
                endTime = longEndTime,
                zoneOffset = ZoneOffset.UTC,
                metrics = RideMetrics(
                    heartRates = List(totalSeconds) { HeartRateSample(startTime.plusSeconds(it.toLong()), 145) },
                    powers = List(totalSeconds) { PowerSample(startTime.plusSeconds(it.toLong()), 220) },
                    cadences = List(totalSeconds) { CadenceSample(startTime.plusSeconds(it.toLong()), 88) },
                    speeds = List(totalSeconds) { SpeedSample(startTime.plusSeconds(it.toLong()), 9.2) },
                    route = gpsTrack,
                    totalDistanceMeters = 198_000.0,
                    totalElevationGainMeters = 2_400.0,
                    totalCalories = 4_800,
                ),
            )
            val capturedBatches = mutableListOf<List<Record>>()
            coEvery { client.insertRecords(any()) } answers {
                val batch = firstArg<List<Record>>()
                check(batch.size <= 5) { "Batch exceeded max size 5: ${batch.size}" }
                batch.forEach { record ->
                    val estimatedBytes = estimateRecordBytes(record)
                    check(estimatedBytes < 1_000_000) {
                        "Record ${record::class.simpleName} exceeded 1 MB limit: estimated $estimatedBytes bytes"
                    }
                }
                capturedBatches.add(batch)
                capturedRecords.addAll(batch)
                InsertRecordsResponse(emptyList())
            }
            val gateway = AndroidHealthConnectGateway(client)

            //when
            gateway.upsertRide(longRide, SyncPreferences())

            //then
            capturedBatches.all { it.size <= 5 } shouldBe true

            val session = capturedRecords.filterIsInstance<ExerciseSessionRecord>().single()
            val routeData = session.exerciseRouteResult.shouldBeInstanceOf<ExerciseRouteResult.Data>()
            val simplifiedRoute = routeData.exerciseRoute.route
            simplifiedRoute.size shouldBeLessThanOrEqual 3_000
            simplifiedRoute.first().time shouldBe gpsTrack.first().timestamp
            simplifiedRoute.first().latitude shouldBe gpsTrack.first().latitude
            simplifiedRoute.last().time shouldBe gpsTrack.last().timestamp
            simplifiedRoute.last().latitude shouldBe gpsTrack.last().latitude
            turnIndexes.forEach { turnIndex ->
                simplifiedRoute.map { it.time } shouldContain gpsTrack[turnIndex].timestamp
            }

            val heartRateRecords = capturedRecords.filterIsInstance<HeartRateRecord>()
            heartRateRecords.sumOf { it.samples.size } shouldBe totalSeconds
            heartRateRecords.map { it.metadata.clientRecordId }.distinct() shouldHaveSize heartRateRecords.size
            heartRateRecords.first().metadata.clientRecordId shouldBe "karoo_hr_long-ride-6h"
            heartRateRecords[1].metadata.clientRecordId shouldBe "karoo_hr_long-ride-6h_1"
            heartRateRecords.forEach { record ->
                record.samples.size shouldBeInRange 1..1_000
                (record.startTime < record.endTime) shouldBe true
                (record.endTime.toKotlinInstant() - record.startTime.toKotlinInstant()) shouldBeLessThanOrEqualTo 15.minutes
                record.samples.all { it.time in record.startTime..record.endTime } shouldBe true
            }

            val powerRecords = capturedRecords.filterIsInstance<PowerRecord>()
            powerRecords.sumOf { it.samples.size } shouldBe totalSeconds
            powerRecords.map { it.metadata.clientRecordId }.distinct() shouldHaveSize powerRecords.size
            powerRecords.first().metadata.clientRecordId shouldBe "karoo_pwr_long-ride-6h"
            powerRecords[1].metadata.clientRecordId shouldBe "karoo_pwr_long-ride-6h_1"
            powerRecords.forEach { record ->
                record.samples.size shouldBeInRange 1..1_000
                (record.startTime < record.endTime) shouldBe true
                (record.endTime.toKotlinInstant() - record.startTime.toKotlinInstant()) shouldBeLessThanOrEqualTo 15.minutes
                record.samples.all { it.time in record.startTime..record.endTime } shouldBe true
            }

            val cadenceRecords = capturedRecords.filterIsInstance<CyclingPedalingCadenceRecord>()
            cadenceRecords.sumOf { it.samples.size } shouldBe totalSeconds
            cadenceRecords.map { it.metadata.clientRecordId }.distinct() shouldHaveSize cadenceRecords.size
            cadenceRecords.first().metadata.clientRecordId shouldBe "karoo_cad_long-ride-6h"
            cadenceRecords[1].metadata.clientRecordId shouldBe "karoo_cad_long-ride-6h_1"
            cadenceRecords.forEach { record ->
                record.samples.size shouldBeInRange 1..1_000
                (record.startTime < record.endTime) shouldBe true
                (record.endTime.toKotlinInstant() - record.startTime.toKotlinInstant()) shouldBeLessThanOrEqualTo 15.minutes
                record.samples.all { it.time in record.startTime..record.endTime } shouldBe true
            }

            val speedRecords = capturedRecords.filterIsInstance<SpeedRecord>()
            speedRecords.sumOf { it.samples.size } shouldBe totalSeconds
            speedRecords.map { it.metadata.clientRecordId }.distinct() shouldHaveSize speedRecords.size
            speedRecords.first().metadata.clientRecordId shouldBe "karoo_spd_long-ride-6h"
            speedRecords[1].metadata.clientRecordId shouldBe "karoo_spd_long-ride-6h_1"
            speedRecords.forEach { record ->
                record.samples.size shouldBeInRange 1..1_000
                (record.startTime < record.endTime) shouldBe true
                (record.endTime.toKotlinInstant() - record.startTime.toKotlinInstant()) shouldBeLessThanOrEqualTo 15.minutes
                record.samples.all { it.time in record.startTime..record.endTime } shouldBe true
            }
        }

        "should stop inserting remaining cadence batches when first cadence batch throws SecurityException" {
            //given
            val sampleCount = 6_000
            val ride = sampleRide.copy(
                endTime = startTime.plusSeconds(sampleCount.toLong()),
                metrics = sampleRide.metrics.copy(
                    cadences = List(sampleCount) { CadenceSample(startTime.plusSeconds(it.toLong()), 85) },
                ),
            )
            var cadenceBatchCalls = 0
            coEvery { client.insertRecords(match { it.any { record -> record is CyclingPedalingCadenceRecord } }) } answers {
                cadenceBatchCalls++
                throw SecurityException("Cadence permission denied")
            }
            val gateway = AndroidHealthConnectGateway(client)

            //when
            gateway.upsertRide(ride, SyncPreferences())

            //then
            cadenceBatchCalls shouldBe 1
            capturedRecords.filterIsInstance<CyclingPedalingCadenceRecord>() shouldBe emptyList()
            capturedRecords.filterIsInstance<HeartRateRecord>() shouldHaveSize 1
            capturedRecords.filterIsInstance<PowerRecord>() shouldHaveSize 1
            capturedRecords.filterIsInstance<SpeedRecord>() shouldHaveSize 1
        }

        "should insert granular 1-minute DistanceRecord chunks batched within limits and skip pauses when distance samples provided" {
            //given
            val totalSeconds = 7_200
            val pauseStart = 3_000
            val pauseEnd = 3_900
            val localOffset = ZoneOffset.ofHours(1)
            val expectedDevice = Device(
                type = Device.TYPE_FITNESS_BAND,
                manufacturer = "Hammerhead",
                model = "Karoo",
            )
            var cumulative = 0.0
            val distanceSamples = (0..totalSeconds).map { second ->
                if ((second > 0) && (second !in (pauseStart + 1)..pauseEnd)) {
                    cumulative += 10.0
                }
                DistanceSample(startTime.plusSeconds(second.toLong()), cumulative)
            }
            val ride = sampleRide.copy(
                id = RideId("ride-granular"),
                endTime = startTime.plusSeconds(totalSeconds.toLong()),
                zoneOffset = localOffset,
                metrics = sampleRide.metrics.copy(
                    distances = distanceSamples,
                    totalDistanceMeters = cumulative,
                ),
            )
            val capturedDistanceBatches = mutableListOf<List<DistanceRecord>>()
            coEvery { client.insertRecords(match { it.any { record -> record is DistanceRecord } }) } answers {
                val batch = firstArg<List<Record>>()
                val distanceBatch = batch.filterIsInstance<DistanceRecord>()
                check(batch.size <= 100) { "Distance batch exceeded max size 100: ${batch.size}" }
                capturedDistanceBatches.add(distanceBatch)
                capturedRecords.addAll(batch)
                InsertRecordsResponse(emptyList())
            }
            val gateway = AndroidHealthConnectGateway(client)

            //when
            gateway.upsertRide(ride, SyncPreferences())

            //then
            capturedDistanceBatches.size shouldBe 2
            capturedDistanceBatches.all { it.size <= 100 } shouldBe true

            val distanceRecords = capturedRecords.filterIsInstance<DistanceRecord>()
            distanceRecords shouldHaveSize 105
            distanceRecords.sumOf { it.distance.inMeters } shouldBe (cumulative plusOrMinus 0.01)
            distanceRecords.first().metadata.clientRecordId shouldBe "karoo_dist_ride-granular"
            distanceRecords[1].metadata.clientRecordId shouldBe "karoo_dist_ride-granular_1"
            distanceRecords.map { it.metadata.clientRecordId }.distinct() shouldHaveSize distanceRecords.size

            val pauseStartTime = startTime.plusSeconds(pauseStart.toLong())
            val pauseEndTime = startTime.plusSeconds(pauseEnd.toLong())
            distanceRecords.none { record ->
                record.startTime.isBefore(pauseEndTime) && record.endTime.isAfter(pauseStartTime)
            } shouldBe true

            distanceRecords.forEach { record ->
                (record.startTime < record.endTime) shouldBe true
                record.startZoneOffset shouldBe localOffset
                record.endZoneOffset shouldBe localOffset
                record.metadata.recordingMethod shouldBe Metadata.RECORDING_METHOD_ACTIVELY_RECORDED
                record.metadata.clientRecordVersion shouldBe 2L
                record.metadata.device shouldBe expectedDevice
            }
        }

        "should still insert total calories when active calories throws SecurityException" {
            //given
            val gateway = AndroidHealthConnectGateway(client)
            coEvery { client.insertRecords(match { it.any { record -> record is ActiveCaloriesBurnedRecord } }) } throws
                SecurityException("Active calories permission denied")

            //when
            gateway.upsertRide(sampleRide, SyncPreferences())

            //then
            capturedRecords.filterIsInstance<ActiveCaloriesBurnedRecord>() shouldBe emptyList()
            capturedRecords.filterIsInstance<TotalCaloriesBurnedRecord>() shouldHaveSize 1
        }

        "should stop inserting remaining distance batches when first batch throws SecurityException while still inserting other metrics" {
            //given
            val totalSeconds = 7_200
            val distanceSamples = (0..totalSeconds).map { second ->
                DistanceSample(startTime.plusSeconds(second.toLong()), second * 10.0)
            }
            val ride = sampleRide.copy(
                endTime = startTime.plusSeconds(totalSeconds.toLong()),
                metrics = sampleRide.metrics.copy(
                    distances = distanceSamples,
                    totalDistanceMeters = 72_000.0,
                ),
            )
            var distanceBatchCalls = 0
            coEvery { client.insertRecords(match { it.any { record -> record is DistanceRecord } }) } answers {
                distanceBatchCalls++
                throw SecurityException("Distance permission denied")
            }
            val gateway = AndroidHealthConnectGateway(client)

            //when
            gateway.upsertRide(ride, SyncPreferences())

            //then
            distanceBatchCalls shouldBe 1
            capturedRecords.filterIsInstance<DistanceRecord>() shouldBe emptyList()
            capturedRecords.filterIsInstance<HeartRateRecord>() shouldHaveSize 1
            capturedRecords.filterIsInstance<PowerRecord>() shouldHaveSize 1
            capturedRecords.filterIsInstance<SpeedRecord>() shouldHaveSize 1
        }
    }

    private fun estimateRecordBytes(record: Record): Int = when (record) {
        is ExerciseSessionRecord -> {
            val routePoints = (record.exerciseRouteResult as? ExerciseRouteResult.Data)
                ?.exerciseRoute
                ?.route
                ?.size
                ?: 0
            1_024 + (routePoints * 128)
        }
        is HeartRateRecord -> 512 + (record.samples.size * 64)
        is PowerRecord -> 512 + (record.samples.size * 64)
        is CyclingPedalingCadenceRecord -> 512 + (record.samples.size * 64)
        is SpeedRecord -> 512 + (record.samples.size * 64)
        else -> 512
    }
}
