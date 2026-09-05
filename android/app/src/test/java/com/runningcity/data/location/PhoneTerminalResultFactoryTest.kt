package com.runningcity.data.location

import com.runningcity.data.model.LocationDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneTerminalResultFactoryTest {
    @Test
    fun `builds a truthful ordered finish payload from the complete archive`() {
        val payload = PhoneTerminalResultFactory.create(
            startedAt = 1_700_000_000_000,
            endedAt = 1_700_000_060_000,
            locations = listOf(
                location(latitude = 37.0009, timestamp = 1_700_000_020_000, altitude = 13.0),
                location(latitude = 37.0000, timestamp = 1_700_000_010_000, altitude = 10.0)
            ),
            clientSecretKey = "fixed-terminal-key"
        )

        assertEquals("fixed-terminal-key", payload.clientSecretKey)
        assertEquals(60, payload.summary.duration)
        assertTrue(payload.summary.totalDistance!! > 99.0)
        assertEquals(3.0, payload.summary.elevation!!, 0.001)
        assertEquals(listOf(1, 2), payload.gpsPoints.map { it.seq })
        assertEquals(listOf(1_700_000_010_000, 1_700_000_020_000), payload.gpsPoints.map { it.createdAt })
        assertTrue(payload.cadenceRecords.isEmpty())
        assertTrue(payload.heartRateRecords.isEmpty())
        assertEquals(null, payload.summary.avgCadence)
        assertEquals(null, payload.summary.avgHeartRate)
    }

    @Test
    fun `finishes without inventing GPS derived or uncollected metrics`() {
        val payload = PhoneTerminalResultFactory.create(
            startedAt = 1_700_000_000_000,
            endedAt = 1_700_000_001_000,
            locations = emptyList(),
            clientSecretKey = "fixed-empty-terminal-key"
        )

        assertEquals("fixed-empty-terminal-key", payload.clientSecretKey)
        assertEquals(1, payload.summary.duration)
        assertEquals(null, payload.summary.totalDistance)
        assertEquals(null, payload.summary.avgPace)
        assertEquals(null, payload.summary.elevation)
        assertEquals(null, payload.summary.totalSteps)
        assertEquals(null, payload.summary.totalCalories)
        assertEquals(null, payload.summary.avgHeartRate)
        assertEquals(null, payload.summary.avgCadence)
        assertTrue(payload.gpsPoints.isEmpty())
        assertTrue(payload.cadenceRecords.isEmpty())
        assertTrue(payload.heartRateRecords.isEmpty())
    }

    @Test
    fun `preserves one GPS point but leaves route derived metrics unavailable`() {
        val payload = PhoneTerminalResultFactory.create(
            startedAt = 1_700_000_000_000,
            endedAt = 1_700_000_001_000,
            locations = listOf(location(
                latitude = 37.0,
                timestamp = 1_700_000_000_500,
                altitude = 10.0
            ))
        )

        assertEquals(1, payload.gpsPoints.size)
        assertEquals(null, payload.summary.totalDistance)
        assertEquals(null, payload.summary.avgPace)
        assertEquals(null, payload.summary.elevation)
    }

    private fun location(latitude: Double, timestamp: Long, altitude: Double) = LocationDto(
        latitude = latitude,
        longitude = 127.0,
        accuracy = 2f,
        altitude = altitude,
        speed = 3f,
        bearing = 0f,
        provider = "gps",
        timestamp = timestamp
    )
}
