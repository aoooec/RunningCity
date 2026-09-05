// src/entities/run/model/types.ts

export interface RunningMetrics {
  heartRate: number; // 심박수 (bpm)
  pace: number; // 페이스 (초/km)
  time: number; // 시간 (초)
  distance: number; // 거리 (km)
  energy?: number; // 에너지 (선택사항)
}

export type RunningState = 'IDLE' | 'RUNNING' | 'PAUSED' | 'STOPPED';

export type ExperienceMode = "LEGACY" | "COACHING_V1";

export interface PhoneFinishPayload {
  clientSecretKey: string;
  startTime: number;
  endTime: number;
  summary: {
    totalSteps: number | null;
    totalDistance: number | null;
    totalCalories: number | null;
    avgHeartRate: number | null;
    duration: number;
    avgCadence: number | null;
    avgPace: number | null;
    elevation: number | null;
  };
  cadenceRecords: { seq: number; cadence: number; createdAt: number }[];
  heartRateRecords: { seq: number; heartRate: number; createdAt: number }[];
  gpsPoints: {
    seq: number;
    latitude: number;
    longitude: number;
    altitude: number;
    speed: number;
    createdAt: number;
  }[];
}

export interface RunningSession {
  sessionId: number;
  userId: number;
  startTime: string;
  endTime?: string;
  metrics: RunningMetrics;
  state: RunningState;
}
