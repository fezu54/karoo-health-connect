package org.happycode.karoo.health_connect.adapters.fit

import com.garmin.fit.ActivityMesg
import com.garmin.fit.BufferEncoder
import com.garmin.fit.DateTime
import com.garmin.fit.File
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Fit
import com.garmin.fit.Manufacturer
import com.garmin.fit.RecordMesg
import com.garmin.fit.SessionMesg
import com.garmin.fit.Sport
import io.kotest.core.spec.style.FreeSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date

class GarminFitParserAdapterTest : FreeSpec() {
    init {
        val adapter = GarminFitParserAdapter { ZoneId.of("Europe/Berlin") }

    "should parse ride aggregate with telemetry from binary fit stream when valid stream provided" {
        //given
        val startTime = Instant.parse("2026-11-09T08:00:00Z")
        val encoder = BufferEncoder(Fit.ProtocolVersion.V2_0)

        val fileIdMesg = FileIdMesg().apply {
            type = File.ACTIVITY
            manufacturer = Manufacturer.DEVELOPMENT
            serialNumber = 987654L
            timeCreated = DateTime(Date.from(startTime))
        }
        encoder.write(fileIdMesg)

        val sessionMesg = SessionMesg().apply {
            this.startTime = DateTime(Date.from(startTime))
            totalElapsedTime = 3600f
            totalTimerTime = 3600f
            totalDistance = 30000f
            totalCalories = 750
            totalAscent = 250
            sport = Sport.CYCLING
        }
        encoder.write(sessionMesg)

        val recordMesg = RecordMesg().apply {
            timestamp = DateTime(Date.from(startTime))
            heartRate = 150
            power = 240
            cadence = 90
            speed = 8.33f
            distance = 1250.5f
            positionLat = 565257912
            positionLong = 101869824
            altitude = 410.5f
        }
        encoder.write(recordMesg)

        val fitBytes = encoder.close()
        val fitInputStream = ByteArrayInputStream(fitBytes)

        //when
        val (_, title, parsedStartTime, endTime, zoneOffset, metrics) = adapter.parse(fitInputStream)

        //then
        parsedStartTime shouldBe startTime
        endTime shouldBe startTime.plusSeconds(3600)
        zoneOffset shouldBe ZoneOffset.ofHours(1)
        title shouldBe "Cycling"
        metrics.totalDistanceMeters shouldBe 30000.0
        metrics.totalCalories shouldBe 750
        metrics.totalElevationGainMeters shouldBe 250.0

        metrics.heartRates.size shouldBe 1
        metrics.heartRates.first().beatsPerMinute shouldBe 150

        metrics.powers.size shouldBe 1
        metrics.powers.first().watts shouldBe 240

        metrics.cadences.size shouldBe 1
        metrics.cadences.first().revolutionsPerMinute shouldBe 90

        metrics.speeds.size shouldBe 1
        metrics.speeds.first().metersPerSecond shouldBe (8.33 plusOrMinus 0.01)

        metrics.distances.size shouldBe 1
        metrics.distances.first().cumulativeMeters shouldBe (1250.5 plusOrMinus 0.1)

        metrics.route.size shouldBe 1
        val (_, lat, long, alt) = metrics.route.first()
        lat shouldBe (47.3769 plusOrMinus 0.01)
        long shouldBe (8.5417 plusOrMinus 0.01)
        alt shouldBe (410.5 plusOrMinus 0.2)
    }

    "should parse ride gracefully when telemetry records have null or missing sensors" {
        //given
        val startTime = Instant.parse("2026-11-09T09:00:00Z")
        val encoder = BufferEncoder(Fit.ProtocolVersion.V2_0)

        val sessionMesg = SessionMesg().apply {
            this.startTime = DateTime(Date.from(startTime))
            totalElapsedTime = 1800f
            totalDistance = 15000f
            sport = Sport.CYCLING
        }
        encoder.write(sessionMesg)

        val recordMesg = RecordMesg().apply {
            timestamp = DateTime(Date.from(startTime))
            speed = 7.0f
        }
        encoder.write(recordMesg)

        val fitBytes = encoder.close()
        val fitInputStream = ByteArrayInputStream(fitBytes)

        //when
        val (_, _, _, _, _, metrics) = adapter.parse(fitInputStream)

        //then
        metrics.heartRates shouldBe emptyList()
        metrics.powers shouldBe emptyList()
        metrics.cadences shouldBe emptyList()
        metrics.distances shouldBe emptyList()
        metrics.route shouldBe emptyList()
        metrics.speeds.size shouldBe 1
        metrics.speeds.first().metersPerSecond shouldBe (7.0 plusOrMinus 0.01)
    }

    "should extract positive zone offset from ActivityMesg when localTimestamp is present" {
        //given
        val startTime = Instant.parse("2026-11-09T08:00:00Z")
        val fitInputStream = createFitStream(startTime) { utcSeconds ->
            localTimestamp = utcSeconds + 7200L
        }
        val customAdapter = GarminFitParserAdapter { ZoneId.of("America/New_York") }

        //when
        val ride = customAdapter.parse(fitInputStream)

        //then
        ride.startTime shouldBe startTime
        ride.zoneOffset shouldBe ZoneOffset.ofHours(2)
    }

    "should extract negative zone offset from ActivityMesg when localTimestamp is behind UTC" {
        //given
        val startTime = Instant.parse("2026-11-09T13:00:00Z")
        val fitInputStream = createFitStream(startTime) { utcSeconds ->
            localTimestamp = utcSeconds - 18000L
        }

        //when
        val ride = adapter.parse(fitInputStream)

        //then
        ride.startTime shouldBe startTime
        ride.zoneOffset shouldBe ZoneOffset.ofHours(-5)
    }

    "should fall back to device local timezone with DST rules when ActivityMesg localTimestamp is missing or zero" {
        //given
        val summerStartTime = Instant.parse("2026-07-09T08:00:00Z")
        val missingLocalStream = createFitStream(summerStartTime) {}
        val zeroLocalStream = createFitStream(summerStartTime) {
            localTimestamp = 0L
        }

        //when
        val missingLocalRide = adapter.parse(missingLocalStream)
        val zeroLocalRide = adapter.parse(zeroLocalStream)

        //then
        missingLocalRide.zoneOffset shouldBe ZoneOffset.ofHours(2)
        zeroLocalRide.zoneOffset shouldBe ZoneOffset.ofHours(2)
    }

    "should fall back to device local timezone when ActivityMesg offset is out of valid bounds" {
        //given
        val winterStartTime = Instant.parse("2026-11-09T08:00:00Z")
        val fitInputStream = createFitStream(winterStartTime) { utcSeconds ->
            localTimestamp = utcSeconds + 100_000L
        }

        //when
        val ride = adapter.parse(fitInputStream)

        //then
        ride.zoneOffset shouldBe ZoneOffset.ofHours(1)
    }

    "should parse cumulative distance samples in order and fall back totalDistanceMeters when session distance missing" {
        //given
        val startTime = Instant.parse("2026-11-09T08:00:00Z")
        val encoder = BufferEncoder(Fit.ProtocolVersion.V2_0)
        encoder.write(
            SessionMesg().apply {
                this.startTime = DateTime(Date.from(startTime))
                totalElapsedTime = 120f
                sport = Sport.CYCLING
            },
        )
        listOf(0L to 0.0f, 60L to 520.5f, 120L to 1_100.25f).forEach { (offsetSeconds, cumulativeMeters) ->
            encoder.write(
                RecordMesg().apply {
                    timestamp = DateTime(Date.from(startTime.plusSeconds(offsetSeconds)))
                    distance = cumulativeMeters
                },
            )
        }
        val fitInputStream = ByteArrayInputStream(encoder.close())

        //when
        val ride = adapter.parse(fitInputStream)

        //then
        ride.metrics.distances.size shouldBe 3
        ride.metrics.distances[0].cumulativeMeters shouldBe (0.0 plusOrMinus 0.1)
        ride.metrics.distances[1].cumulativeMeters shouldBe (520.5 plusOrMinus 0.1)
        ride.metrics.distances[2].cumulativeMeters shouldBe (1_100.25 plusOrMinus 0.1)
        ride.metrics.totalDistanceMeters shouldBe (1_100.25 plusOrMinus 0.1)
    }
}

    private fun createFitStream(
        startTime: Instant,
        elapsedSeconds: Float = 3600f,
        configureActivity: ActivityMesg.(Long) -> Unit,
    ): ByteArrayInputStream {
        val encoder = BufferEncoder(Fit.ProtocolVersion.V2_0)
        val sessionMesg = SessionMesg().apply {
            this.startTime = DateTime(Date.from(startTime))
            totalElapsedTime = elapsedSeconds
            sport = Sport.CYCLING
        }
        encoder.write(sessionMesg)

        val endDateTime = DateTime(Date.from(startTime.plusSeconds(elapsedSeconds.toLong())))
        val activityMesg = ActivityMesg().apply {
            timestamp = endDateTime
            configureActivity(endDateTime.timestamp)
        }
        encoder.write(activityMesg)

        return ByteArrayInputStream(encoder.close())
    }
}
