package org.happycode.karoo.health_connect.adapters.healthconnect

import androidx.health.connect.client.HealthConnectClient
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
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.mockk
import java.time.Instant
import java.time.ZoneOffset
import org.happycode.karoo.health_connect.domain.model.CadenceSample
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
            capturedRecords shouldHaveSize 8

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
            capturedRecords shouldHaveSize 8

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

            val elevation = capturedRecords.filterIsInstance<ElevationGainedRecord>().single()
            elevation.startTime shouldBe startTime
            elevation.endTime shouldBe endTime
            elevation.startZoneOffset shouldBe localOffset
            elevation.endZoneOffset shouldBe localOffset

            val heartRate = capturedRecords.filterIsInstance<HeartRateRecord>().single()
            heartRate.startTime shouldBe startTime
            heartRate.endTime shouldBe endTime
            heartRate.startZoneOffset shouldBe localOffset
            heartRate.endZoneOffset shouldBe localOffset

            val power = capturedRecords.filterIsInstance<PowerRecord>().single()
            power.startTime shouldBe startTime
            power.endTime shouldBe endTime
            power.startZoneOffset shouldBe localOffset
            power.endZoneOffset shouldBe localOffset

            val cadence = capturedRecords.filterIsInstance<CyclingPedalingCadenceRecord>().single()
            cadence.startTime shouldBe startTime
            cadence.endTime shouldBe endTime
            cadence.startZoneOffset shouldBe localOffset
            cadence.endZoneOffset shouldBe localOffset

            val speed = capturedRecords.filterIsInstance<SpeedRecord>().single()
            speed.startTime shouldBe startTime
            speed.endTime shouldBe endTime
            speed.startZoneOffset shouldBe localOffset
            speed.endZoneOffset shouldBe localOffset
        }

        "should tag all records as actively recorded by Hammerhead Karoo with version 1 when upserting ride" {
            //given
            val gateway = AndroidHealthConnectGateway(client)
            val expectedDevice = Device(
                type = Device.TYPE_UNKNOWN,
                manufacturer = "Hammerhead",
                model = "Karoo",
            )

            //when
            gateway.upsertRide(sampleRide, SyncPreferences())

            //then
            capturedRecords shouldHaveSize 8
            capturedRecords.forEach { record ->
                record.metadata.recordingMethod shouldBe Metadata.RECORDING_METHOD_ACTIVELY_RECORDED
                record.metadata.clientRecordVersion shouldBe 1L
                record.metadata.device shouldBe expectedDevice
            }
        }

        "should preserve active recording metadata when retrying session without route after SecurityException" {
            //given
            val gateway = AndroidHealthConnectGateway(client)
            val expectedDevice = Device(
                type = Device.TYPE_UNKNOWN,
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
            session.metadata.clientRecordVersion shouldBe 1L
            session.metadata.device shouldBe expectedDevice
        }
    }
}
