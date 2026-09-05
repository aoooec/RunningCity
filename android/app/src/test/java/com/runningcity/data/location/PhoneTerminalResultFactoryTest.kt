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
        assertTrue(payload.summary.totalDistance > 99.0)
        assertEquals(3.0, payload.summary.elevation, 0.001)
        assertEquals(listOf(1, 2), payload.gpsPoints.map { it.seq })
        assertEquals(listOf(1_700_000_010_000, 1_700_000_020_000), payload.gpsPoints.map { it.createdAt })
        assertTrue(payload.cadenceRecords.isEmpty())
        assertTrue(payload.heartRateRecords.isEmpty())
        assertEquals(0, payload.summary.avgCadence)
        assertEquals(0, payload.summary.avgHeartRate)
    }

    @Test(expected = InsufficientTerminalLocationException::class)
    fun `refuses to invent a finish payload without GPS evidence`() {
        PhoneTerminalResultFactory.create(
            startedAt = 1_700_000_000_000,
            endedAt = 1_700_000_001_000,
            locations = emptyList()
        )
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
