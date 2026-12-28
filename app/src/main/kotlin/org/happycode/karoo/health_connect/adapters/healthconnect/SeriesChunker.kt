package org.happycode.karoo.health_connect.adapters.healthconnect

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

internal data class SeriesChunk<T>(
    val samples: List<T>,
    val startTime: Instant,
    val endTime: Instant,
)

internal class SeriesChunker(
    private val maxSamplesPerChunk: Int = DEFAULT_MAX_SAMPLES_PER_CHUNK,
    private val maxWindow: Duration = DEFAULT_MAX_WINDOW,
) {
    init {
        require(maxSamplesPerChunk > 0) { "maxSamplesPerChunk must be positive" }
        require(maxWindow > Duration.ZERO) { "maxWindow must be positive" }
    }

    fun <T> chunk(
        samples: List<T>,
        rideStartTime: Instant,
        rideEndTime: Instant,
        timestampSelector: (T) -> Instant,
    ): List<SeriesChunk<T>> {
        val sortedSamples = samples
            .filter { timestampSelector(it) in rideStartTime..rideEndTime }
            .sortedBy(timestampSelector)

        if (sortedSamples.isEmpty()) {
            return emptyList()
        }

        return groupIntoChunks(sortedSamples, timestampSelector)
            .map { chunkSamples ->
                toSeriesChunk(chunkSamples, rideStartTime, rideEndTime, timestampSelector)
            }
    }

    private fun <T> groupIntoChunks(
        sortedSamples: List<T>,
        timestampSelector: (T) -> Instant,
    ): List<List<T>> {
        val chunks = mutableListOf<List<T>>()
        var currentSamples = mutableListOf<T>()
        var windowLimit: Instant? = null

        for (sample in sortedSamples) {
            val timestamp = timestampSelector(sample)
            val shouldSplit = currentSamples.isNotEmpty() && (
                (currentSamples.size >= maxSamplesPerChunk) ||
                    ((windowLimit != null) && (timestamp > windowLimit))
                )

            if (shouldSplit) {
                chunks.add(currentSamples)
                currentSamples = mutableListOf()
                windowLimit = null
            }

            if (windowLimit == null) {
                windowLimit = timestamp + maxWindow
            }
            currentSamples.add(sample)
        }

        if (currentSamples.isNotEmpty()) {
            chunks.add(currentSamples)
        }

        return chunks
    }

    private fun <T> toSeriesChunk(
        chunkSamples: List<T>,
        rideStartTime: Instant,
        rideEndTime: Instant,
        timestampSelector: (T) -> Instant,
    ): SeriesChunk<T> {
        val firstTime = timestampSelector(chunkSamples.first())
        val lastTime = timestampSelector(chunkSamples.last())
        val (startTime, endTime) = resolveChunkBounds(firstTime, lastTime, rideStartTime, rideEndTime)
        return SeriesChunk(chunkSamples, startTime, endTime)
    }

    private fun resolveChunkBounds(
        firstTime: Instant,
        lastTime: Instant,
        rideStartTime: Instant,
        rideEndTime: Instant,
    ): Pair<Instant, Instant> = when {
        lastTime > firstTime -> firstTime to lastTime
        lastTime < rideEndTime -> firstTime to minOf(lastTime + MIN_CHUNK_SPAN, rideEndTime)
        firstTime > rideStartTime -> maxOf(firstTime - MIN_CHUNK_SPAN, rideStartTime) to lastTime
        else -> firstTime to (lastTime + MIN_CHUNK_SPAN)
    }

    companion object {
        const val DEFAULT_MAX_SAMPLES_PER_CHUNK = 1_000
        val DEFAULT_MAX_WINDOW: Duration = 15.minutes
        private val MIN_CHUNK_SPAN: Duration = 1.milliseconds
    }
}
