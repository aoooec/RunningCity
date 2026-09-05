console.log("✅ React App Loaded");

import { useEffect } from "react";
import { HashRouter } from "react-router-dom";
import { Providers } from "./providers";
import { AppRoutes } from "./routes";
import { AppErrorBoundary } from "@/shared/error/AppErrorBoundary";
import { initializeAndroidListener } from "@/shared/lib";
import { useAuthStore } from "@/features/auth/model/useAuthStore";
import { apiPost } from "@/shared/api/http";
import { ApiResponse } from "@/shared/api/types";
import { useActiveRunStore } from "@/features/running/model/useActiveRunStore";

interface WatchWorkoutPayload {
  clientSecretKey?: string;
  startTime?: number;
  endTime?: number;
  summary?: object;
  cadenceRecords?: unknown[];
  heartRateRecords?: unknown[];
  gpsPoints?: unknown[];
}

function parseWatchWorkout(raw: unknown): WatchWorkoutPayload {
  const parsed: unknown = typeof raw === "string" ? JSON.parse(raw) as unknown : raw;
  if (typeof parsed !== "object" || parsed == null || Array.isArray(parsed)) {
    throw new Error("Invalid watch workout payload");
  }
  return parsed as WatchWorkoutPayload;
}

async function saveWatchWorkout(raw: unknown): Promise<void> {
  try {
    console.log("📩 [App] 워치 데이터 수신");
    const workoutData = parseWatchWorkout(raw);
    const userId = useAuthStore.getState().user?.userId;

    if (!userId) {
      console.error("❌ userId가 없습니다. 로그인이 필요합니다.");
      return;
    }

    const requestBody = {
      clientSecretKey: workoutData.clientSecretKey ?? "",
      startTime: workoutData.startTime ?? 0,
      endTime: workoutData.endTime ?? 0,
      summary: workoutData.summary ?? {},
      cadenceRecords: workoutData.cadenceRecords ?? [],
      heartRateRecords: workoutData.heartRateRecords ?? [],
      gpsPoints: workoutData.gpsPoints ?? [],
    };
    const response = await apiPost<ApiResponse<void>>(
      `/sessions/watch?userId=${userId}`,
      requestBody,
    );

    if (response.status !== 200 || response.code !== "COMMON_2000") {
      throw new Error(response.message || "저장 실패");
    }
    console.log("✅ 워치 데이터 저장 완료!");
  } catch (error) {
    console.error("❌ 워치 데이터 저장 실패:", error);
  }
}

function App() {
  // 전역 Android 리스너 설정 (앱이 시작될 때 한 번만)
  // 워치 데이터 저장만 전역으로 처리 (어느 페이지에 있든 데이터 수신 가능)
  useEffect(() => {
    console.log("🔧 [App] 전역 리스너 등록 (WORKOUT_RESULT 처리)");
    
    // initializeAndroidListener가 cleanup 함수를 반환
    const cleanup = initializeAndroidListener((data) => {
      if (data.type === "RUNNING_STATE") {
        const running = data.state === "STARTED" || data.state === "RUNNING" || data.isRunning;
        const nextState = data.state === "PAUSED"
          ? "PAUSED"
          : running
            ? "RUNNING"
            : "STOPPED";
        useActiveRunStore.getState().setNativeState(data.sessionId, nextState);
      }

      // 워치 데이터 수신 처리만 전역으로
      if (data.type === "WORKOUT_RESULT") {
        void saveWatchWorkout(data.data);
      }
    });
    
    // cleanup 함수 반환 (앱이 종료될 때만 실행됨)
    return cleanup;
  }, []); // 빈 배열: 앱이 시작될 때 한 번만 실행

  return (
    <Providers>
      <HashRouter>
        <AppErrorBoundary>
          <AppRoutes />
        </AppErrorBoundary>
      </HashRouter>
    </Providers>
  );
}

export default App;
