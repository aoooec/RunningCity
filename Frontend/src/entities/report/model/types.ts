// src/entities/report/model/types.ts
export type ApiResponse<T> = {
  status: number;
  code: string;
  message: string;
  data: T;
  error: unknown | null;
};

export type ReportDetail = {
  type: "NORMAL" | "ENTRY";
  summary: {
    totalSteps: number | null;
    totalDistance: number | null; // meters
    totalCalories: number | null;
    avgHeartRate: number | null;
    duration: number | null; // seconds
    avgCadence: number | null;
    avgPace: number | null; // sec/km
    elevation: number | null;
  };
  rewards?: { credit?: number; exp?: number };
  route?: { geojson: string }; // GeoJSON LineString (WGS84, [lon,lat])
  aiReport?: {
    content: string;
  } | null;
  coachingEvaluation: {
    state: "NOT_APPLICABLE" | "PENDING" | "EVALUATED";
    outcome: "MET" | "NOT_MET" | "UNVERIFIABLE" | null;
    reason: "TARGET_REACHED" | "BELOW_TARGET" | "DISTANCE_MISSING" | "DISTANCE_INVALID" | null;
    targetMetres: number | null;
    completionStatus:
      | "COMPLETED_BY_THIS_RUN"
      | "ALREADY_COMPLETED"
      | "MISSION_REMAINS_ACTIVE"
      | null;
  } | null;
};

export type ReportListItem = {
  sessionId: number;
  startTime: string; // ISO
  type: "NORMAL" | "ENTRY" | string;
  totalDistance: number; // 백엔드 스펙에 맞춰 단위 고정
  duration: number;
  avgPace: number;
};

export type ReportMonthPayload = {
  content: ReportListItem[];
  MonthtotalDistance: number;
  totalAvgPace: number;
  totalSession: number;
};

export type AiReport = {
  content: string;
};
