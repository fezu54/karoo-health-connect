package org.happycode.karoo.health_connect.adapters.healthconnect

import io.kotest.core.spec.style.FreeSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.comparables.shouldBeGreaterThanOrEqualTo
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private data class Sample(
    val timestamp: Instant,
    val value: Int,
)

class SeriesChunkerTest : FreeSpec({
    val chunker = SeriesChunker()
    val rideStart = Instant.parse("2026-11-09T08:00:00Z")

    "should split large 1 Hz series into valid bounded chunks without dropping samples" {
        //given
        val sampleCount = 2_500
        val rideEnd = rideStart + sampleCount.seconds
        val samples = List(sampleCount) { second ->
            Sample(rideStart + second.seconds, 130 + (second % 30))
        }

        //when
        val chunks = chunker.chunk(samples, rideStart, rideEnd) { it.timestamp }

        //then
        chunks shouldHaveSize 3
        chunks.flatMap { it.samples } shouldContainExactly samples
        chunks.forEach { chunk ->
            chunk.samples.size shouldBeLessThanOrEqual SeriesChunker.DEFAULT_MAX_SAMPLES_PER_CHUNK
            (chunk.startTime < chunk.endTime) shouldBe true
            (chunk.endTime - chunk.startTime) shouldBeLessThanOrEqualTo SeriesChunker.DEFAULT_MAX_WINDOW
            chunk.startTime shouldBeGreaterThanOrEqualTo rideStart
            chunk.endTime shouldBeLessThanOrEqualTo rideEnd
            chunk.samples.forEach { sample ->
                (sample.timestamp in chunk.startTime..chunk.endTime) shouldBe true
            }
        }
    }

    "should split high-frequency series by sample count cap when within single time window" {
        //given
        val sampleCount = 2_500
        val rideEnd = rideStart + 5.minutes
        val samples = List(sampleCount) { index ->
            Sample(rideStart + (index * 100L).milliseconds, 140)
        }

        //when
        val chunks = chunker.chunk(samples, rideStart, rideEnd) { it.timestamp }

        //then
        chunks.map { it.samples.size } shouldContainExactly listOf(1_000, 1_000, 500)
        chunks.flatMap { it.samples } shouldContainExactly samples
        chunks.forEach { chunk ->
            (chunk.startTime < chunk.endTime) shouldBe true
            (chunk.endTime - chunk.startTime) shouldBeLessThanOrEqualTo SeriesChunker.DEFAULT_MAX_WINDOW
        }
    }

    "should split sparse series by 15-minute window cap" {
        //given
        val rideEnd = rideStart + 60.minutes
        val samples = (0L..60L step 5L).map { minute ->
            Sample(rideStart + minute.minutes, 125)
        }

        //when
        val chunks = chunker.chunk(samples, rideStart, rideEnd) { it.timestamp }

        //then
        chunks.map { it.samples.size } shouldContainExactly listOf(4, 4, 4, 1)
        chunks.flatMap { it.samples } shouldContainExactly samples
        chunks.forEach { chunk ->
            (chunk.startTime < chunk.endTime) shouldBe true
            (chunk.endTime - chunk.startTime) shouldBeLessThanOrEqualTo SeriesChunker.DEFAULT_MAX_WINDOW
        }
    }

    "should guarantee strictly increasing chunk bounds for single-sample edge cases" {
        //given
        val rideEnd = rideStart + 60.seconds
        val cases = listOf(
            Triple(rideStart + 30.seconds, rideStart, rideEnd),
            Triple(rideEnd, rideStart, rideEnd),
            Triple(rideStart, rideStart, rideEnd),
            Triple(rideStart, rideStart, rideStart),
        )

        //when & then
        cases.forEach { (sampleTime, start, end) ->
            val sample = Sample(sampleTime, 150)
            val chunk = chunker.chunk(listOf(sample), start, end) { it.timestamp }.single()

            (chunk.startTime < chunk.endTime) shouldBe true
            (sample.timestamp in chunk.startTime..chunk.endTime) shouldBe true
            if (start < end) {
                chunk.startTime shouldBeGreaterThanOrEqualTo start
                chunk.endTime shouldBeLessThanOrEqualTo end
            }
        }
    }

    "should filter out-of-range samples and sort unordered samples chronologically" {
        //given
        val rideEnd = rideStart + 60.seconds
        val first = Sample(rideStart + 5.seconds, 120)
        val second = Sample(rideStart + 20.seconds, 135)
        val beforeRide = Sample(rideStart - 1.seconds, 100)
        val afterRide = Sample(rideEnd + 1.seconds, 170)

        //when
        val chunks = chunker.chunk(
            samples = listOf(afterRide, second, beforeRide, first),
            rideStartTime = rideStart,
            rideEndTime = rideEnd,
        ) { it.timestamp }

        //then
        chunks shouldHaveSize 1
        chunks.single().samples shouldContainExactly listOf(first, second)
        chunks.single().startTime shouldBe first.timestamp
        chunks.single().endTime shouldBe second.timestamp
    }

    "should return empty list when no samples fall within ride bounds" {
        //given
        val rideEnd = rideStart + 60.seconds
        val samples = listOf(Sample(rideStart - 10.seconds, 110))

        //when
        val chunks = chunker.chunk(samples, rideStart, rideEnd) { it.timestamp }

        //then
        chunks shouldBe emptyList()
    }
})
