package com.runningcity.domain.model

data class PhoneTerminalResult(
    val clientSecretKey: String,
    val startTime: Long,
    val endTime: Long,
    val summary: Summary,
    val cadenceRecords: List<CadenceRecord>,
    val heartRateRecords: List<HeartRateRecord>,
    val gpsPoints: List<GpsPoint>
) {
    data class Summary(
        val totalSteps: Int?,
        val totalDistance: Double?,
        val totalCalories: Int?,
        val avgHeartRate: Int?,
        val duration: Int,
        val avgCadence: Int?,
        val avgPace: Int?,
        val elevation: Double?
    )

    data class CadenceRecord(val seq: Int, val cadence: Double, val createdAt: Long)
    data class HeartRateRecord(val seq: Int, val heartRate: Int, val createdAt: Long)
    data class GpsPoint(
        val seq: Int,
        val latitude: Double,
        val longitude: Double,
        val altitude: Double,
        val speed: Double,
        val createdAt: Long
    )
}
