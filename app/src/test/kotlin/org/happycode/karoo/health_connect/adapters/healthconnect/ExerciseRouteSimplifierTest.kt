package org.happycode.karoo.health_connect.adapters.healthconnect

import io.kotest.core.spec.style.FreeSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toJavaInstant
import org.happycode.karoo.health_connect.domain.model.GpsPoint

class ExerciseRouteSimplifierTest : FreeSpec({
    val simplifier = ExerciseRouteSimplifier()
    val startTime = Instant.parse("2026-11-09T08:00:00Z")

    "should return tracks with zero, one, or two points unchanged" {
        //given
        val p1 = GpsPoint(startTime.toJavaInstant(), 47.3769, 8.5417, 400.0)
        val p2 = GpsPoint((startTime + 10.seconds).toJavaInstant(), 47.3869, 8.5417, 405.0)

        //when & then
        simplifier.simplify(emptyList()) shouldBe emptyList()
        simplifier.simplify(listOf(p1)) shouldContainExactly listOf(p1)
        simplifier.simplify(listOf(p1, p2)) shouldContainExactly listOf(p1, p2)
    }

    "should collapse dense straight-line GPS track to start and end points" {
        //given
        val points = List(1_000) { index ->
            GpsPoint(
                timestamp = (startTime + index.seconds).toJavaInstant(),
                latitude = 47.0 + (index * 0.0001),
                longitude = 8.5,
                altitudeMeters = 400.0,
            )
        }

        //when
        val simplified = simplifier.simplify(points)

        //then
        simplified shouldContainExactly listOf(points.first(), points.last())
    }

    "should preserve start, end, and sharp turn vertices on multi-turn GPS track" {
        //given
        val legLength = 250
        val leg1 = List(legLength) { i ->
            GpsPoint((startTime + i.seconds).toJavaInstant(), 47.0 + (i * 0.0001), 8.5, 400.0)
        }
        val turn1 = leg1.last()
        val leg2 = (1..legLength).map { i ->
            GpsPoint(
                timestamp = (startTime + (legLength - 1 + i).seconds).toJavaInstant(),
                latitude = turn1.latitude,
                longitude = 8.5 + (i * 0.0001),
                altitudeMeters = 410.0,
            )
        }
        val turn2 = leg2.last()
        val leg3 = (1..legLength).map { i ->
            GpsPoint(
                timestamp = (startTime + ((2 * legLength) - 1 + i).seconds).toJavaInstant(),
                latitude = turn2.latitude + (i * 0.0001),
                longitude = turn2.longitude,
                altitudeMeters = 420.0,
            )
        }
        val points = leg1 + leg2 + leg3

        //when
        val simplified = simplifier.simplify(points)

        //then
        simplified shouldContainExactly listOf(points.first(), turn1, turn2, points.last())
    }

    "should preserve loop geometry when start and end coordinates are identical" {
        //given
        val pointCount = 360
        val radiusDegrees = 0.01
        val points = List(pointCount + 1) { index ->
            val angle = (2.0 * PI * (index % pointCount)) / pointCount
            GpsPoint(
                timestamp = (startTime + index.seconds).toJavaInstant(),
                latitude = 47.37 + (radiusDegrees * sin(angle)),
                longitude = 8.54 + (radiusDegrees * cos(angle)),
                altitudeMeters = 400.0,
            )
        }

        //when
        val simplified = simplifier.simplify(points)

        //then
        simplified.first() shouldBe points.first()
        simplified.last() shouldBe points.last()
        simplified.size shouldBeGreaterThan 10
        simplified.size shouldBeLessThanOrEqual (pointCount / 2)
        (simplified.minOf { it.longitude } < 8.531) shouldBe true
        (simplified.maxOf { it.latitude } > 47.379) shouldBe true
        (simplified.minOf { it.latitude } < 47.361) shouldBe true
    }

    "should enforce maxPoints cap on extreme zigzag track while keeping start, end, and order" {
        //given
        val pointLimit = 200
        val limitedSimplifier = ExerciseRouteSimplifier(toleranceMeters = 1.0, maxPoints = pointLimit)
        val points = List(2_000) { index ->
            val offset = if ((index % 2) == 0) 0.0 else 0.05
            GpsPoint(
                timestamp = (startTime + index.seconds).toJavaInstant(),
                latitude = 47.0 + offset,
                longitude = 8.5 + (index * 0.001),
                altitudeMeters = 400.0,
            )
        }

        //when
        val simplified = limitedSimplifier.simplify(points)

        //then
        simplified.size shouldBeLessThanOrEqual pointLimit
        simplified.first() shouldBe points.first()
        simplified.last() shouldBe points.last()
        simplified.zipWithNext().all { (a, b) -> a.timestamp < b.timestamp } shouldBe true
    }
})
