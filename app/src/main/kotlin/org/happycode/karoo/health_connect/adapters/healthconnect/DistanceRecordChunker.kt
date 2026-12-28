package org.happycode.karoo.health_connect.adapters.healthconnect

import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.toKotlinInstant
import org.happycode.karoo.health_connect.domain.model.DistanceSample

internal data class DistanceChunk(
    val startTime: Instant,
    val endTime: Instant,
    val distanceMeters: Double,
)

internal class DistanceRecordChunker(
    private val chunkWindow: Duration = DEFAULT_CHUNK_WINDOW,
) {
    init {
        require(chunkWindow > Duration.ZERO) { "chunkWindow must be positive" }
    }

    fun chunk(
        samples: List<DistanceSample>,
        totalDistanceMeters: Double?,
        rideStartTime: Instant,
        rideEndTime: Instant,
    ): List<DistanceChunk> {
        if (rideStartTime >= rideEndTime) {
            return emptyList()
        }

        val normalized = normalizeSamples(samples, rideStartTime, rideEndTime)
        val rawChunks = buildRawChunks(normalized, rideStartTime)
        if (rawChunks.isEmpty()) {
            return fallbackSingleChunk(totalDistanceMeters, rideStartTime, rideEndTime)
        }

        return reconcileTotal(rawChunks, totalDistanceMeters)
    }

    private fun normalizeSamples(
        samples: List<DistanceSample>,
        rideStartTime: Instant,
        rideEndTime: Instant,
    ): List<TimedDistance> = samples
        .asSequence()
        .map { (timestamp, cumulativeMeters) -> TimedDistance(timestamp.toKotlinInstant(), cumulativeMeters) }
        .filter { (timestamp, cumulativeMeters) -> (timestamp in rideStartTime..rideEndTime) && (cumulativeMeters >= 0.0) }
        .sortedWith(compareBy<TimedDistance> { it.timestamp }.thenBy { it.cumulativeMeters })
        .fold(mutableListOf<TimedDistance>()) { acc, point ->
            if (acc.isNotEmpty() && (acc.last().timestamp == point.timestamp)) {
                acc[acc.lastIndex] = point
            } else {
                acc.add(point)
            }
            acc
        }

    private fun buildRawChunks(
        normalized: List<TimedDistance>,
        rideStartTime: Instant,
    ): List<DistanceChunk> {
        val points = withStartAnchor(normalized, rideStartTime)
        if (points.size < 2) {
            return emptyList()
        }

        val chunks = mutableListOf<DistanceChunk>()
        var chunkStart = points.first().timestamp
        var chunkStartDistance = points.first().cumulativeMeters
        var prevTime = chunkStart
        var highWaterDistance = chunkStartDistance

        for (index in 1 until points.size) {
            val point = points[index]
            val currentDistance = maxOf(highWaterDistance, point.cumulativeMeters)

            if ((point.timestamp - prevTime) > chunkWindow) {
                if ((prevTime > chunkStart) && (highWaterDistance > chunkStartDistance)) {
                    chunks.add(DistanceChunk(chunkStart, prevTime, highWaterDistance - chunkStartDistance))
                }
                chunkStart = point.timestamp
                chunkStartDistance = highWaterDistance
                prevTime = point.timestamp
                highWaterDistance = currentDistance
                continue
            }

            if ((point.timestamp - chunkStart) >= chunkWindow) {
                if (currentDistance > chunkStartDistance) {
                    chunks.add(DistanceChunk(chunkStart, point.timestamp, currentDistance - chunkStartDistance))
                }
                chunkStart = point.timestamp
                chunkStartDistance = currentDistance
            }

            prevTime = point.timestamp
            highWaterDistance = currentDistance
        }

        appendTrailingChunk(chunks, points, chunkStart, chunkStartDistance, prevTime, highWaterDistance)
        return chunks
    }

    private fun withStartAnchor(
        normalized: List<TimedDistance>,
        rideStartTime: Instant,
    ): List<TimedDistance> {
        val first = normalized.firstOrNull() ?: return emptyList()
        return if ((first.timestamp > rideStartTime) && (first.cumulativeMeters > 0.0)) {
            listOf(TimedDistance(rideStartTime, 0.0)) + normalized
        } else {
            normalized
        }
    }

    private fun appendTrailingChunk(
        chunks: MutableList<DistanceChunk>,
        points: List<TimedDistance>,
        chunkStart: Instant,
        chunkStartDistance: Double,
        prevTime: Instant,
        highWaterDistance: Double,
    ) {
        val remaining = highWaterDistance - chunkStartDistance
        if (remaining <= 0.0) {
            return
        }

        when {
            prevTime > chunkStart -> chunks.add(DistanceChunk(chunkStart, prevTime, remaining))
            else -> {
                val fallbackStart = maxOf(points[points.lastIndex - 1].timestamp, prevTime - chunkWindow)
                if (fallbackStart < prevTime) {
                    chunks.add(DistanceChunk(fallbackStart, prevTime, remaining))
                }
            }
        }
    }

    private fun fallbackSingleChunk(
        totalDistanceMeters: Double?,
        rideStartTime: Instant,
        rideEndTime: Instant,
    ): List<DistanceChunk> {
        val total = totalDistanceMeters?.takeIf { it > 0.0 } ?: return emptyList()
        return listOf(DistanceChunk(rideStartTime, rideEndTime, total))
    }

    private fun reconcileTotal(
        chunks: List<DistanceChunk>,
        totalDistanceMeters: Double?,
    ): List<DistanceChunk> {
        val targetTotal = totalDistanceMeters?.takeIf { it > 0.0 } ?: return chunks
        val rawTotal = chunks.sumOf { it.distanceMeters }
        if ((rawTotal <= 0.0) || (abs(targetTotal - rawTotal) <= RECONCILE_EPSILON_METERS)) {
            return chunks
        }
        val scale = targetTotal / rawTotal
        return chunks.map { chunk -> chunk.copy(distanceMeters = chunk.distanceMeters * scale) }
    }

    private data class TimedDistance(
        val timestamp: Instant,
        val cumulativeMeters: Double,
    )

    companion object {
        val DEFAULT_CHUNK_WINDOW: Duration = 1.minutes
        private const val RECONCILE_EPSILON_METERS = 0.01
    }
}
