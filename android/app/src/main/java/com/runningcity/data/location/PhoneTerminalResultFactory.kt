package com.runningcity.data.location

import com.runningcity.data.model.LocationDto
import com.runningcity.domain.model.PhoneTerminalResult
import java.util.UUID
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object PhoneTerminalResultFactory {
    fun create(
        startedAt: Long,
        endedAt: Long,
        locations: List<LocationDto>,
        clientSecretKey: String = UUID.randomUUID().toString()
    ): PhoneTerminalResult {
        val ordered = locations.sortedBy { it.timestamp }
        val safeEnd = max(endedAt, startedAt + 1L)
        val hasRouteEvidence = ordered.size >= 2
        val distanceMetres = if (hasRouteEvidence) {
            ordered.zipWithNext { first, second -> distance(first, second) }.sum()
        } else {
            null
        }
        val durationSeconds = max(1L, (safeEnd - startedAt) / 1_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val pace = if (distanceMetres != null && distanceMetres > 0.0) {
            (durationSeconds / (distanceMetres / 1_000.0)).roundToInt().coerceAtLeast(0)
        } else {
            null
        }
        val elevationGain = if (hasRouteEvidence) {
            ordered.zipWithNext { first, second ->
                (second.altitude - first.altitude).coerceAtLeast(0.0)
            }.sum()
        } else {
            null
        }

        return PhoneTerminalResult(
            clientSecretKey = clientSecretKey,
            startTime = startedAt,
            endTime = safeEnd,
            summary = PhoneTerminalResult.Summary(
                totalSteps = null,
                totalDistance = distanceMetres,
                totalCalories = null,
                avgHeartRate = null,
                duration = durationSeconds,
                avgCadence = null,
                avgPace = pace,
                elevation = elevationGain
            ),
            cadenceRecords = emptyList(),
            heartRateRecords = emptyList(),
            gpsPoints = ordered.mapIndexed { index, point ->
                PhoneTerminalResult.GpsPoint(
                    seq = index + 1,
                    latitude = point.latitude,
                    longitude = point.longitude,
                    altitude = point.altitude.takeIf(Double::isFinite) ?: 0.0,
                    speed = point.speed.toDouble().takeIf(Double::isFinite)?.coerceAtLeast(0.0) ?: 0.0,
                    createdAt = point.timestamp
                )
            }
        )
    }

    private fun distance(first: LocationDto, second: LocationDto): Double {
        val earthRadiusMetres = 6_371_000.0
        val lat1 = Math.toRadians(first.latitude)
        val lat2 = Math.toRadians(second.latitude)
        val deltaLat = lat2 - lat1
        val deltaLon = Math.toRadians(second.longitude - first.longitude)
        val haversine = sin(deltaLat / 2) * sin(deltaLat / 2) +
            cos(lat1) * cos(lat2) * sin(deltaLon / 2) * sin(deltaLon / 2)
        return 2 * earthRadiusMetres * asin(sqrt(haversine.coerceIn(0.0, 1.0)))
    }
}
