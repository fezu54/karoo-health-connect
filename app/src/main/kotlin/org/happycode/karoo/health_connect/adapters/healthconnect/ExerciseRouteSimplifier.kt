package org.happycode.karoo.health_connect.adapters.healthconnect

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.happycode.karoo.health_connect.domain.model.GpsPoint

internal class ExerciseRouteSimplifier(
    private val toleranceMeters: Double = DEFAULT_TOLERANCE_METERS,
    private val maxPoints: Int = DEFAULT_MAX_POINTS,
) {
    init {
        require(toleranceMeters > 0.0) { "toleranceMeters must be positive" }
        require(maxPoints >= 2) { "maxPoints must be at least 2" }
    }

    fun simplify(points: List<GpsPoint>): List<GpsPoint> {
        if (points.size <= 2) {
            return points
        }

        var currentTolerance = toleranceMeters
        var simplified = douglasPeucker(points, currentTolerance)
        var escalations = 0

        while ((simplified.size > maxPoints) && (escalations < MAX_TOLERANCE_ESCALATIONS)) {
            currentTolerance *= 2.0
            simplified = douglasPeucker(points, currentTolerance)
            escalations++
        }

        return if (simplified.size > maxPoints) {
            downsampleUniformly(simplified, maxPoints)
        } else {
            simplified
        }
    }

    private fun douglasPeucker(points: List<GpsPoint>, tolerance: Double): List<GpsPoint> {
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.lastIndex] = true

        val stack = ArrayDeque<IntRange>()
        stack.addLast(0..points.lastIndex)

        while (stack.isNotEmpty()) {
            val range = stack.removeLast()
            if ((range.last - range.first) <= 1) {
                continue
            }

            val (maxIndex, maxDistance) = findFarthestPoint(points, range.first, range.last)
            if (maxDistance > tolerance) {
                keep[maxIndex] = true
                stack.addLast(range.first..maxIndex)
                stack.addLast(maxIndex..range.last)
            }
        }

        return points.filterIndexed { index, _ -> keep[index] }
    }

    private fun findFarthestPoint(
        points: List<GpsPoint>,
        startIndex: Int,
        endIndex: Int,
    ): Pair<Int, Double> {
        val start = points[startIndex]
        val end = points[endIndex]
        var maxIndex = startIndex
        var maxDistance = -1.0

        for (index in (startIndex + 1) until endIndex) {
            val distance = perpendicularDistanceMeters(points[index], start, end)
            if (distance > maxDistance) {
                maxDistance = distance
                maxIndex = index
            }
        }

        return maxIndex to maxDistance
    }

    private fun perpendicularDistanceMeters(
        point: GpsPoint,
        start: GpsPoint,
        end: GpsPoint,
    ): Double {
        val midLatitudeRadians = ((start.latitude + end.latitude) / 2.0) * RADIANS_PER_DEGREE
        val metersPerDegreeLongitude = METERS_PER_DEGREE_LATITUDE * cos(midLatitudeRadians)

        val bx = normalizeLongitudeDelta(end.longitude - start.longitude) * metersPerDegreeLongitude
        val by = (end.latitude - start.latitude) * METERS_PER_DEGREE_LATITUDE
        val px = normalizeLongitudeDelta(point.longitude - start.longitude) * metersPerDegreeLongitude
        val py = (point.latitude - start.latitude) * METERS_PER_DEGREE_LATITUDE

        val segmentLengthSquared = (bx * bx) + (by * by)
        if (segmentLengthSquared == 0.0) {
            return hypot(px, py)
        }

        val projection = (((px * bx) + (py * by)) / segmentLengthSquared).coerceIn(0.0, 1.0)
        return hypot(px - (projection * bx), py - (projection * by))
    }

    private fun normalizeLongitudeDelta(deltaDegrees: Double): Double =
        ((deltaDegrees + 540.0) % 360.0) - 180.0

    private fun downsampleUniformly(points: List<GpsPoint>, limit: Int): List<GpsPoint> {
        val lastIndex = points.lastIndex
        val step = lastIndex.toDouble() / (limit - 1)
        return List(limit) { i ->
            when (i) {
                0 -> points.first()
                limit - 1 -> points.last()
                else -> points[(i * step).roundToInt().coerceIn(1, lastIndex - 1)]
            }
        }
    }

    companion object {
        const val DEFAULT_TOLERANCE_METERS = 5.0
        const val DEFAULT_MAX_POINTS = 3_000
        private const val MAX_TOLERANCE_ESCALATIONS = 12
        private const val EARTH_RADIUS_METERS = 6_371_000.0
        private const val RADIANS_PER_DEGREE = PI / 180.0
        private const val METERS_PER_DEGREE_LATITUDE = EARTH_RADIUS_METERS * RADIANS_PER_DEGREE
    }
}
