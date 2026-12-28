package org.happycode.karoo.health_connect.adapters.healthconnect

import io.kotest.core.spec.style.FreeSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import org.happycode.karoo.health_connect.domain.model.DistanceSample

class DistanceRecordChunkerTest : FreeSpec({
    val chunker = DistanceRecordChunker()
    val rideStart = Instant.parse("2026-11-09T08:00:00Z")

    "should split continuous 1 Hz distance samples into contiguous 1-minute chunks" {
        //given
        val rideEnd = rideStart + 150.seconds
        val samples = (0..150).map { second ->
            DistanceSample((rideStart + second.seconds).toJavaInstant(), second * 10.0)
        }

        //when
        val chunks = chunker.chunk(samples, totalDistanceMeters = 1_500.0, rideStart, rideEnd)

        //then
        chunks shouldHaveSize 3
        chunks[0].startTime shouldBe rideStart
        chunks[0].endTime shouldBe (rideStart + 60.seconds)
        chunks[0].distanceMeters shouldBe (600.0 plusOrMinus 0.01)

        chunks[1].startTime shouldBe (rideStart + 60.seconds)
        chunks[1].endTime shouldBe (rideStart + 120.seconds)
        chunks[1].distanceMeters shouldBe (600.0 plusOrMinus 0.01)

        chunks[2].startTime shouldBe (rideStart + 120.seconds)
        chunks[2].endTime shouldBe rideEnd
        chunks[2].distanceMeters shouldBe (300.0 plusOrMinus 0.01)
    }

    "should skip constant-distance pause minutes without losing distance" {
        //given
        val rideEnd = rideStart + 6.minutes
        val samples = buildList {
            for (second in 0..120) {
                add(DistanceSample((rideStart + second.seconds).toJavaInstant(), second * 10.0))
            }
            for (second in 121..300) {
                add(DistanceSample((rideStart + second.seconds).toJavaInstant(), 1_200.0))
            }
            for (second in 301..360) {
                add(DistanceSample((rideStart + second.seconds).toJavaInstant(), 1_200.0 + ((second - 300) * 10.0)))
            }
        }

        //when
        val chunks = chunker.chunk(samples, totalDistanceMeters = 1_800.0, rideStart, rideEnd)

        //then
        chunks shouldHaveSize 3
        chunks.map { it.startTime to it.endTime } shouldBe listOf(
            rideStart to (rideStart + 60.seconds),
            (rideStart + 60.seconds) to (rideStart + 120.seconds),
            (rideStart + 300.seconds) to rideEnd,
        )
        chunks.sumOf { it.distanceMeters } shouldBe (1_800.0 plusOrMinus 0.01)
    }

    "should skip auto-pause recording gaps and keep post-pause distance" {
        //given
        val rideEnd = rideStart + 17.minutes
        val samples = buildList {
            for (second in 0..60) {
                add(DistanceSample((rideStart + second.seconds).toJavaInstant(), second * 10.0))
            }
            for (second in 960..1_020) {
                add(DistanceSample((rideStart + second.seconds).toJavaInstant(), 605.0 + ((second - 960) * 10.0)))
            }
        }

        //when
        val chunks = chunker.chunk(samples, totalDistanceMeters = 1_205.0, rideStart, rideEnd)

        //then
        chunks shouldHaveSize 2
        chunks[0].startTime shouldBe rideStart
        chunks[0].endTime shouldBe (rideStart + 60.seconds)
        chunks[0].distanceMeters shouldBe (600.0 plusOrMinus 0.01)

        chunks[1].startTime shouldBe (rideStart + 960.seconds)
        chunks[1].endTime shouldBe rideEnd
        chunks[1].distanceMeters shouldBe (605.0 plusOrMinus 0.01)
    }

    "should scale chunks proportionally when session total differs from raw sample sum" {
        //given
        val rideEnd = rideStart + 120.seconds
        val samples = (0..120).map { second ->
            DistanceSample((rideStart + second.seconds).toJavaInstant(), second * 10.0)
        }

        //when
        val higherChunks = chunker.chunk(samples, totalDistanceMeters = 1_320.0, rideStart, rideEnd)
        val lowerChunks = chunker.chunk(samples, totalDistanceMeters = 1_080.0, rideStart, rideEnd)

        //then
        higherChunks shouldHaveSize 2
        higherChunks.all { it.distanceMeters > 0.0 } shouldBe true
        higherChunks.sumOf { it.distanceMeters } shouldBe (1_320.0 plusOrMinus 0.01)
        higherChunks[0].distanceMeters shouldBe (660.0 plusOrMinus 0.01)
        higherChunks[1].distanceMeters shouldBe (660.0 plusOrMinus 0.01)

        lowerChunks shouldHaveSize 2
        lowerChunks.all { it.distanceMeters > 0.0 } shouldBe true
        lowerChunks.sumOf { it.distanceMeters } shouldBe (1_080.0 plusOrMinus 0.01)
        lowerChunks[0].distanceMeters shouldBe (540.0 plusOrMinus 0.01)
        lowerChunks[1].distanceMeters shouldBe (540.0 plusOrMinus 0.01)
    }

    "should fall back to single full-ride chunk when distance samples are empty" {
        //given
        val rideEnd = rideStart + 30.minutes

        //when
        val chunks = chunker.chunk(emptyList(), totalDistanceMeters = 12_500.0, rideStart, rideEnd)

        //then
        chunks shouldHaveSize 1
        chunks.single().startTime shouldBe rideStart
        chunks.single().endTime shouldBe rideEnd
        chunks.single().distanceMeters shouldBe 12_500.0
    }

    "should handle non-monotonic values, duplicates, out-of-range points, and leading distance" {
        //given
        val rideEnd = rideStart + 120.seconds
        val samples = listOf(
            DistanceSample((rideStart - 10.seconds).toJavaInstant(), 50.0),
            DistanceSample((rideStart + 30.seconds).toJavaInstant(), 200.0),
            DistanceSample((rideStart + 60.seconds).toJavaInstant(), 400.0),
            DistanceSample((rideStart + 60.seconds).toJavaInstant(), 450.0),
            DistanceSample((rideStart + 90.seconds).toJavaInstant(), 430.0),
            DistanceSample((rideStart + 120.seconds).toJavaInstant(), 900.0),
            DistanceSample((rideEnd + 5.seconds).toJavaInstant(), 999.0),
        )

        //when
        val chunks = chunker.chunk(samples, totalDistanceMeters = null, rideStart, rideEnd)

        //then
        chunks shouldHaveSize 2
        chunks[0].startTime shouldBe rideStart
        chunks[0].endTime shouldBe (rideStart + 60.seconds)
        chunks[0].distanceMeters shouldBe (450.0 plusOrMinus 0.01)

        chunks[1].startTime shouldBe (rideStart + 60.seconds)
        chunks[1].endTime shouldBe rideEnd
        chunks[1].distanceMeters shouldBe (450.0 plusOrMinus 0.01)
        chunks.all { it.distanceMeters > 0.0 } shouldBe true
    }

    "should return empty list for zero-duration ride or missing total with no samples" {
        //given
        val sample = DistanceSample(rideStart.toJavaInstant(), 100.0)

        //when & then
        chunker.chunk(listOf(sample), totalDistanceMeters = 100.0, rideStart, rideStart) shouldBe emptyList()
        chunker.chunk(emptyList(), totalDistanceMeters = null, rideStart, rideStart + 60.seconds) shouldBe emptyList()
    }
})
