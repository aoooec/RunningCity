package com.runningcity.data.location

import android.location.Location
import com.runningcity.data.model.LocationDto

/**
 * 📦 LocationBufferManager
 * ────────────────────────────────────────────────
 * - ForegroundService(LocationService) 에서 수집한 위치 데이터를 임시 저장
 * - RepositoryImpl.stopSession() 시 flush() 로 전체 데이터 반환 및 초기화
 * - Thread-safe 하게 관리 (CopyOnWriteArrayList 사용)
 * ────────────────────────────────────────────────
 */
object LocationBufferManager {

    // 위치 데이터 버퍼 (Thread-safe)
    private val uploadBuffer = mutableListOf<LocationDto>()
    private val sessionArchive = mutableListOf<LocationDto>()
    private var activeSessionId: Long? = null
    private var startedAt: Long? = null

    /**
     * ➕ 위치 추가
     * - Location → LocationDto 변환 후 버퍼에 저장
     */
    @Synchronized
    fun addLocation(location: Location) {
        val dto = LocationDto(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracy = location.accuracy,
            altitude = location.altitude,
            speed = location.speed,
            bearing = location.bearing,
            provider = location.provider,
            timestamp = System.currentTimeMillis()
        )
        uploadBuffer.add(dto)
        sessionArchive.add(dto)
    }

    @Synchronized
    fun beginSession(sessionId: Long, startedAt: Long) {
        uploadBuffer.clear()
        sessionArchive.clear()
        activeSessionId = sessionId
        this.startedAt = startedAt
    }

    /**
     * 🧹 버퍼 초기화
     */
    @Synchronized
    fun clear() {
        uploadBuffer.clear()
        sessionArchive.clear()
        activeSessionId = null
        startedAt = null
    }

    /**
     * 🚀 버퍼에 있는 데이터를 반환 후 비우기
     * - stopSession() 호출 시 사용
     */
    @Synchronized
    fun flush(): List<LocationDto> {
        val copy = uploadBuffer.toList()
        uploadBuffer.clear()
        return copy
    }

    @Synchronized
    fun restoreUpload(locations: List<LocationDto>) {
        uploadBuffer.addAll(0, locations)
    }

    @Synchronized
    fun terminalSnapshot(sessionId: Long): Pair<Long, List<LocationDto>> {
        check(activeSessionId == sessionId) { "Terminal session does not match active session" }
        return checkNotNull(startedAt) to sessionArchive.toList()
    }

    @Synchronized
    fun completeSession(sessionId: Long) {
        check(activeSessionId == sessionId) { "Completed session does not match active session" }
        clear()
    }

    /**
     * 🔍 현재 버퍼 크기 확인 (디버그용)
     */
    @Synchronized
    fun size(): Int = uploadBuffer.size
}
