package com.tailkite.app.core.engine

import com.tailkite.app.model.TrafficSample

internal data class PeerTrafficCounters(
    val peerKey: String,
    val sampledAtMillis: Long,
    val receivedBytes: Long,
    val sentBytes: Long
) {
    fun sampleSince(previous: PeerTrafficCounters?): TrafficSample {
        val elapsedMillis = previous?.let { sampledAtMillis - it.sampledAtMillis } ?: 0L
        if (previous == null || peerKey != previous.peerKey || elapsedMillis <= 0) {
            return TrafficSample(sampledAtMillis, 0L, 0L)
        }
        return TrafficSample(
            sampledAtMillis,
            bytesPerSecond(receivedBytes, previous.receivedBytes, elapsedMillis),
            bytesPerSecond(sentBytes, previous.sentBytes, elapsedMillis)
        )
    }

    private fun bytesPerSecond(current: Long, previous: Long, elapsedMillis: Long): Long =
        ((current - previous).coerceAtLeast(0) * 1000.0 / elapsedMillis).toLong()
}
