package org.disasternet.app

import org.disasternet.app.domain.model.MeshMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeasurementMetricsTest {

    @Test
    fun metricsComputeDeliveryRatioMedianAndP95Latencies() {
        val empty = MeshMetrics()
        assertEquals(0.0, empty.deliveryRatio, 0.0001)
        assertNull(empty.medianLatencyMs)
        assertNull(empty.p95LatencyMs)

        val latencies = (1L..100L).map { it * 10L } // 10ms .. 1000ms
        val metrics = MeshMetrics(
            sentCount = 100,
            deliveredCount = 96,
            deliveryLatenciesMs = latencies
        )
        assertEquals(0.96, metrics.deliveryRatio, 0.0001)
        assertEquals(500L, metrics.medianLatencyMs)
        assertEquals(950L, metrics.p95LatencyMs)
    }
}
