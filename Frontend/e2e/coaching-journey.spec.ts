import {
  expect,
  test,
  type APIRequestContext,
  type Page,
  type Response,
} from "@playwright/test";
import { existsSync, writeFileSync } from "node:fs";

const backend = required("RCV2_E2E_BACKEND_URL");
const bearer = required("RCV2_E2E_BEARER");
const userId = Number(required("RCV2_E2E_USER_ID"));
const restartRequest = required("RCV2_E2E_RESTART_REQUEST");
const restartAck = required("RCV2_E2E_RESTART_ACK");

interface FinishPayload {
  clientSecretKey: string;
  startTime: number;
  endTime: number;
  summary: {
    totalSteps: number;
    totalDistance: number | null;
    totalCalories: number;
    avgHeartRate: number;
    duration: number;
    avgCadence: number;
    avgPace: number | null;
    elevation: number | null;
  };
  cadenceRecords: never[];
  heartRateRecords: never[];
  gpsPoints: {
    seq: number;
    latitude: number;
    longitude: number;
    altitude: number;
    speed: number;
    createdAt: number;
  }[];
}

test.beforeEach(async ({ page }) => {
  await page.addInitScript(({ owner, token }) => {
    localStorage.setItem("auth", JSON.stringify({
      state: {
        user: { userId: owner, nickname: "E2E 러너", totalExp: 0 },
        accessToken: token,
        accessTokenExpiresAt: new Date(Date.now() + 30 * 60_000).toISOString(),
      },
      version: 0,
    }));

    type BridgeWindow = Window & {
      __rcv2FinishPayload?: FinishPayload;
      __rcv2StartedSession?: number;
      onAndroidMessage?: (message: unknown) => void;
      Android?: Record<string, (...args: string[]) => unknown>;
      kakao?: unknown;
    };
    const bridge = window as BridgeWindow;
    bridge.kakao = {
      maps: {
        load: (callback: () => void) => callback(),
        LatLng: class {},
        LatLngBounds: class { extend() { return undefined; } },
        Map: class { setBounds() { return undefined; } },
        Polyline: class { setMap() { return undefined; } },
      },
    };
    bridge.Android = {
      startRunning: (sessionId: string) => {
        bridge.__rcv2StartedSession = Number(sessionId);
      },
      stopRunning: (sessionId: string) => {
        const payload = bridge.__rcv2FinishPayload;
        if (!payload) throw new Error("contract finish payload missing");
        window.setTimeout(() => bridge.onAndroidMessage?.({
          type: "RUNNING_TERMINAL_RESULT",
          sessionId: Number(sessionId),
          payload,
        }), 0);
      },
      pauseRunning: () => undefined,
      resumeRunning: () => undefined,
      getGPSData: () => JSON.stringify({ lat: 37.5665, lng: 126.978 }),
      getHeartRate: () => 145,
      measureHeartRate: () => undefined,
      pairWatch: () => undefined,
      showToast: () => undefined,
      vibrate: () => undefined,
    };
  }, { owner: userId, token: bearer });
});

test("distance-only coaching journey survives failure and preserves missing measurements", async ({
  page,
  request,
}) => {
  const sessions: number[] = [];

  const rejected = await finishRun(page, 5_000, 0);
  sessions.push(rejected);
  await submitReflection(page);
  await expect(page.getByText("검증용 러닝 기록을 바탕으로 만든 결정론적 코칭 요약입니다."))
    .toBeVisible();
  await chooseProposal(page, "제안 거절");

  const accepted = await finishRun(page, 5_100, 1);
  sessions.push(accepted);
  await submitReflection(page);
  await chooseProposal(page, "새 목표 수락");
  await expect(page.getByText(/현재 목표:/)).toContainText("km");

  const retryable = await finishRun(page, 4_900, 2);
  sessions.push(retryable);
  await page.getByRole("button", { name: "건너뛰기" }).click();
  await expect.poll(() => coachingStatus(request, retryable)).toBe("FAILED_RETRYABLE");
  await expect(page.getByRole("button", { name: "같은 기록으로 다시 시도" }))
    .toBeVisible();
  await page.getByRole("button", { name: "같은 기록으로 다시 시도" }).click();
  await expect.poll(() => coachingStatus(request, retryable), { timeout: 12_000 })
    .toBe("SUCCEEDED");
  await expect(page.getByRole("button", { name: "현재 목표 유지" })).toBeVisible();
  await chooseProposal(page, "현재 목표 유지");
  await expect(page.getByText(/목표에 미달했어요/)).toBeVisible();

  const failedFinal = await finishRun(page, 5_300, 3);
  sessions.push(failedFinal);
  await expireReflection(request, failedFinal);
  await expect.poll(() => reflectionState(request, failedFinal)).toBe("TIMED_OUT");
  await page.reload();
  await expect(page.getByText("이번 러닝의 코칭 결과를 만들지 못했습니다."))
    .toBeVisible();
  await expect.poll(() => coachingStatus(request, failedFinal)).toBe("FAILED_FINAL");

  const restarted = await finishRun(page, 5_400, 4);
  sessions.push(restarted);
  await submitReflection(page);
  await expect.poll(() => providerCalls(request, "restart-stall")).toBe(1);
  writeFileSync(restartRequest, `${restarted}\n`, { encoding: "utf8" });
  await expect.poll(() => existsSync(restartAck), { timeout: 25_000 }).toBe(true);
  await expect.poll(() => backendHealthy(request), { timeout: 25_000 }).toBe(true);
  await expect.poll(() => coachingStatus(request, restarted), { timeout: 25_000 })
    .toBe("SUCCEEDED");
  await page.reload();
  await chooseProposal(page, "새 목표 수락");

  const replaced = await finishRun(page, 5_000, 5);
  sessions.push(replaced);
  await submitReflection(page);
  await expect(page.getByText(/목표에 미달했어요/)).toBeVisible();
  await chooseProposal(page, "새 목표 수락");

  const met = await finishRun(page, 5_200, 6);
  sessions.push(met);
  await page.getByRole("button", { name: "건너뛰기" }).click();
  await expect(page.getByText(/목표를 충족했어요/)).toBeVisible();
  await expect(page.getByText("이번 러닝으로 목표가 완료됐어요.")).toBeVisible();
  await chooseProposal(page, "현재 목표 유지");

  const notMet = await finishRun(page, 4_000, 7);
  sessions.push(notMet);
  await page.getByRole("button", { name: "건너뛰기" }).click();
  await expect(page.getByText(/목표에 미달했어요/)).toBeVisible();
  await expect(page.getByText("코칭 목표는 계속 진행 중이에요.")).toBeVisible();

  const unverifiable = await finishRun(page, null, 8);
  sessions.push(unverifiable);
  await page.getByRole("button", { name: "건너뛰기" }).click();
  await expect(page.getByText("위치 기록이 없어 이번 러닝의 목표 달성 여부를 판정할 수 없어요."))
    .toBeVisible();
  await expect(page.getByText("경로 측정 안 됨")).toBeVisible();
  await expect(page.getByText("측정 안 됨").first()).toBeVisible();
  await expect(page.getByText("0:01:00")).toBeVisible();
  await expect(page.getByRole("button", { name: "현재 목표 유지" })).toBeVisible();
  await chooseReportOnlyMaintain(page);

  await page.goto("/#/report");
  await expect(page.getByText("측정 안 됨").first()).toBeVisible();
  await expect(page.getByText("0:01:00").first()).toBeVisible();
  await expect(page.getByText("코칭 목표 달성").first()).toBeVisible();
  await page.screenshot({ path: `${required("RCV2_E2E_EVIDENCE_DIR")}/journey-final.png`, fullPage: true });

  expect(sessions).toHaveLength(9);
  expect(new Set(sessions).size).toBe(9);
});

async function finishRun(page: Page, distanceMetres: number | null, ordinal: number) {
  await page.goto("/#/");
  await expect(page.getByRole("button", { name: "러닝 에너지 모으기 ▶" })).toBeVisible();
  const payload = finishPayload(distanceMetres, ordinal);
  await page.evaluate((next) => {
    (window as Window & { __rcv2FinishPayload?: FinishPayload }).__rcv2FinishPayload = next;
  }, payload);
  await page.getByRole("button", { name: "러닝 에너지 모으기 ▶" }).click();
  await expect(page).toHaveURL(/#\/running$/);
  await page.getByRole("button", { name: "일시정지" }).click();
  await page.getByRole("button", { name: "종료" }).click();
  await expect(page).toHaveURL(/#\/report\/\d+$/);
  const match = /#\/report\/(\d+)$/.exec(page.url());
  if (!match) throw new Error("finished session id missing from report URL");
  return Number(match[1]);
}

async function submitReflection(page: Page) {
  await expect(page.getByRole("button", { name: "회고 저장" })).toBeVisible();
  const [response] = await Promise.all([
    page.waitForResponse((candidate) =>
      candidate.request().method() === "PUT" &&
      candidate.url().includes("/reflection")
    ),
    page.getByRole("button", { name: "회고 저장" }).click(),
  ]);
  if (!response.ok()) {
    const body: unknown = await response.json();
    const code = isRecord(body) && typeof body.code === "string" ? body.code : "UNKNOWN";
    throw new Error(`reflection submit failed: HTTP_${response.status()}:${code}`);
  }
}

async function chooseProposal(
  page: Page,
  label: "새 목표 수락" | "현재 목표 유지" | "제안 거절",
) {
  const [response] = await Promise.all([
    page.waitForResponse((candidate) =>
      candidate.request().method() === "POST" &&
      candidate.url().includes("/coaching/proposal/decision")
    ),
    page.getByRole("button", { name: label }).click(),
  ]);
  await requireSuccessfulMutation(response, `proposal action ${label}`);
  await expect(page.getByText("목표 선택이 반영됐습니다.")).toBeVisible();
}

async function chooseReportOnlyMaintain(page: Page) {
  const [response] = await Promise.all([
    page.waitForResponse((candidate) =>
      candidate.request().method() === "POST" &&
      candidate.url().includes("/coaching/result/maintain")
    ),
    page.getByRole("button", { name: "현재 목표 유지" }).click(),
  ]);
  await requireSuccessfulMutation(response, "report-only maintain");
  await expect(page.getByText("목표 선택이 반영됐습니다.")).toBeVisible();
}

async function requireSuccessfulMutation(
  response: Response,
  action: string,
) {
  if (response.ok()) return;
  const body: unknown = await response.json();
  const code = isRecord(body) && typeof body.code === "string" ? body.code : "UNKNOWN";
  throw new Error(`${action} failed: HTTP_${response.status()}:${code}`);
}

function finishPayload(distanceMetres: number | null, ordinal: number): FinishPayload {
  const startTime = Date.now() - (20 - ordinal) * 60_000;
  const endTime = startTime + 60_000;
  const gpsPoints = distanceMetres == null ? [] : [
    {
      seq: 1,
      latitude: 37.0,
      longitude: 127.0,
      altitude: 0,
      speed: 2.5,
      createdAt: startTime + 100,
    },
    {
      seq: 2,
      latitude: 37.0 + distanceMetres / 110_980,
      longitude: 127.0,
      altitude: 0,
      speed: 2.5,
      createdAt: endTime - 100,
    },
  ];
  return {
    clientSecretKey: `rcv2-e2e-${ordinal}-${startTime}`,
    startTime,
    endTime,
    summary: {
      totalSteps: 123 + ordinal,
      totalDistance: distanceMetres,
      totalCalories: 40,
      avgHeartRate: 145,
      duration: 60,
      avgCadence: 168,
      avgPace: distanceMetres == null ? null : Math.max(1, Math.round(60_000 / distanceMetres)),
      elevation: distanceMetres == null ? null : 0,
    },
    cadenceRecords: [],
    heartRateRecords: [],
    gpsPoints,
  };
}

async function coachingStatus(request: APIRequestContext, sessionId: number): Promise<string> {
  const response = await request.get(`${backend}/v2/sessions/${sessionId}/coaching`, {
    headers: authHeader(),
  });
  if (!response.ok()) return `HTTP_${response.status()}`;
  const body: unknown = await response.json();
  return nestedString(body, "status");
}

async function reflectionState(request: APIRequestContext, sessionId: number): Promise<string> {
  const response = await request.get(`${backend}/v2/sessions/${sessionId}/reflection`, {
    headers: authHeader(),
  });
  if (!response.ok()) return `HTTP_${response.status()}`;
  const body: unknown = await response.json();
  return nestedString(body, "state");
}

async function expireReflection(request: APIRequestContext, sessionId: number) {
  const response = await request.post(
    `${backend}/__contract/sessions/${sessionId}/expire-reflection`,
  );
  expect(response.ok()).toBe(true);
}

async function providerCalls(request: APIRequestContext, key: string): Promise<number> {
  const response = await request.get(`${backend}/__contract/provider/${key}`);
  if (!response.ok()) return 0;
  const body: unknown = await response.json();
  return isRecord(body) && typeof body.callCount === "number" ? body.callCount : 0;
}

async function backendHealthy(request: APIRequestContext): Promise<boolean> {
  try {
    const response = await request.get(`${backend}/actuator/health`, { timeout: 1_000 });
    return response.ok();
  } catch {
    return false;
  }
}

function authHeader() {
  return { Authorization: `Bearer ${bearer}` };
}

function nestedString(body: unknown, field: string): string {
  if (!isRecord(body) || !isRecord(body.data) || typeof body.data[field] !== "string") {
    return "INVALID_RESPONSE";
  }
  return body.data[field];
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value != null && !Array.isArray(value);
}

function required(name: string): string {
  const value = process.env[name];
  if (!value) throw new Error(`${name} is required`);
  return value;
}
