import {
  expect,
  test,
  type APIRequestContext,
  type Locator,
  type Page,
  type Response,
} from "@playwright/test";
import { existsSync, mkdirSync, writeFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const backend = required("RCV2_E2E_BACKEND_URL");
const bearer = required("RCV2_E2E_BEARER");
const userId = Number(required("RCV2_E2E_USER_ID"));
const restartRequest = required("RCV2_E2E_RESTART_REQUEST");
const restartAck = required("RCV2_E2E_RESTART_ACK");
const screenshotEvidenceEnabled = process.env.RCV2_E2E_SCREENSHOT_EVIDENCE === "1";
const screenshotDir = process.env.RCV2_E2E_SCREENSHOT_DIR ?? null;
const verifiedCommit = process.env.RCV2_E2E_COMMIT ?? null;
const assetsStore = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  "../../AssetsStore",
);

if (screenshotEvidenceEnabled && !screenshotDir) {
  throw new Error("RCV2_E2E_SCREENSHOT_DIR is required in screenshot evidence mode");
}

interface ScreenshotEvidence {
  id: string;
  file: string;
  screen: string;
  state: string;
  route: string;
  entry_condition: string;
  user_action: string;
  expected_result: string;
  classification: "V2_ADDED" | "V2_CHANGED" | "LEGACY_UNCHANGED";
  artifact_group: "PRODUCT_INTRO" | "PRODUCT_VALIDATION";
  review_group: "PRODUCT_STATE" | "QA_ERROR_STATE";
  proves: string;
}

const screenshotEvidence: ScreenshotEvidence[] = [];
const screenshotMetadata: Record<string, {
  screen: string;
  userAction: string;
  classification: ScreenshotEvidence["classification"];
}> = {
  "01-reflection-entry.png": {
    screen: "Run detail · reflection entry",
    userAction: "Review the form before choosing Save reflection or Skip.",
    classification: "V2_ADDED",
  },
  "02-proposal-actions.png": {
    screen: "Run detail · source-free proposal",
    userAction: "Review the generated report and choose Accept or Reject.",
    classification: "V2_ADDED",
  },
  "03-active-mission-applied.png": {
    screen: "Run detail · accepted active mission",
    userAction: "Choose Accept on a valid distance proposal.",
    classification: "V2_ADDED",
  },
  "04-retryable-failure.png": {
    screen: "Run detail · recoverable generation failure",
    userAction: "Wait until the server enables same-input retry.",
    classification: "V2_ADDED",
  },
  "05-final-failure.png": {
    screen: "Run detail · final generation failure",
    userAction: "Open the result after a terminal validation failure.",
    classification: "V2_ADDED",
  },
  "06-met-result.png": {
    screen: "Run detail · mission met",
    userAction: "Complete an eligible run above the frozen target.",
    classification: "V2_ADDED",
  },
  "07-not-met-result.png": {
    screen: "Run detail · mission not met",
    userAction: "Complete an eligible run below the frozen target.",
    classification: "V2_ADDED",
  },
  "08-unverifiable-no-gps-detail.png": {
    screen: "Run detail · no-GPS report-only result",
    userAction: "Finish a run with no GPS points and explicitly skip reflection.",
    classification: "V2_CHANGED",
  },
  "09-monthly-missing-measurement.png": {
    screen: "Monthly history · missing measurements",
    userAction: "Open monthly history after the no-GPS run.",
    classification: "V2_CHANGED",
  },
  "09-monthly-history.png": {
    screen: "Monthly history · completed runs",
    userAction: "Open monthly history after completing a measured distance mission.",
    classification: "V2_CHANGED",
  },
  "10-running-active.png": {
    screen: "Running · active phone session",
    userAction: "Start a new distance-coaching phone run from Home.",
    classification: "V2_CHANGED",
  },
  "11-home-current-session.png": {
    screen: "Home · same-device current session",
    userAction: "Return to Home while the locally bound server session is open.",
    classification: "V2_CHANGED",
  },
  "12-running-paused.png": {
    screen: "Running · paused controls",
    userAction: "Pause the active run.",
    classification: "V2_CHANGED",
  },
  "13-processing.png": {
    screen: "Run detail · coaching generation in progress",
    userAction: "Submit reflection while the deterministic provider call is held.",
    classification: "V2_ADDED",
  },
  "14-source-mission-proposal-actions.png": {
    screen: "Run detail · proposal with frozen mission source",
    userAction: "Retry the same frozen input after a recoverable provider failure.",
    classification: "V2_ADDED",
  },
  "15-decision-stale-error.png": {
    screen: "Run detail · stale decision error",
    userAction: "Submit an action after a synthetic stale-state conflict.",
    classification: "V2_ADDED",
  },
  "16-measured-zero-detail.png": {
    screen: "Run detail · measured zero distance",
    userAction: "Finish a synthetic run with two identical valid GPS points.",
    classification: "V2_CHANGED",
  },
  "17-monthly-empty.png": {
    screen: "Monthly history · empty month",
    userAction: "Move from the populated synthetic month to the next month.",
    classification: "LEGACY_UNCHANGED",
  },
};

const productIntroCaptures = new Set([
  "01-reflection-entry.png",
  "02-proposal-actions.png",
  "03-active-mission-applied.png",
  "06-met-result.png",
  "09-monthly-history.png",
  "10-running-active.png",
  "20-home-idle.png",
  "21-entry-map.png",
  "22-entry-result.png",
  "23-boutique.png",
  "24-showroom.png",
  "25-showroom-customize.png",
  "27-friendship.png",
  "49-auth-landing.png",
]);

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
  await page.route("http://k13a405.p.ssafy.io/store-assets/**", async (route) => {
    const pathname = decodeURIComponent(new URL(route.request().url()).pathname);
    const prefix = "/store-assets/";
    const relative = pathname.startsWith(prefix) ? pathname.slice(prefix.length) : "";
    let localAsset = path.resolve(assetsStore, relative);
    if (!localAsset.startsWith(`${assetsStore}${path.sep}`) || !existsSync(localAsset)) {
      localAsset = path.resolve(assetsStore, "spritesheets/complete/custom_avatar01.png");
    }
    await route.fulfill({ status: 200, path: localAsset });
  });
  await page.route("**/showroom/equipped/*", async (route) => {
    await route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({
        status: 200,
        code: "EQUIPPED_ITEMS_2000",
        message: "synthetic equipped avatar",
        data: [{
          equippedId: 1,
          itemId: 1,
          category: "bodies",
          subcategory: "male",
          style: null,
          basePath: "spritesheets/complete/custom_avatar01.png",
          spriteType: "COMPLETE",
        }],
      }),
    });
  });
  await page.addInitScript(({ owner, token }) => {
    if (sessionStorage.getItem("rcv2-webview-guest-catalog") !== "1") {
      localStorage.setItem("auth", JSON.stringify({
        state: {
          user: { userId: owner, nickname: "도시러너", totalExp: 0 },
          accessToken: token,
          accessTokenExpiresAt: new Date(Date.now() + 30 * 60_000).toISOString(),
        },
        version: 0,
      }));
    }

    type BridgeWindow = Window & {
      __rcv2FinishPayload?: FinishPayload;
      __rcv2StartedSession?: number;
      onAndroidMessage?: (message: unknown) => void;
      Android?: Record<string, (...args: string[]) => unknown>;
      kakao?: unknown;
    };
    const bridge = window as BridgeWindow;
    class SyntheticLatLng {
      constructor(public latitude: number, public longitude: number) {}
    }
    class SyntheticMap {
      readonly container: HTMLElement;
      readonly svg: SVGSVGElement;

      constructor(container: HTMLElement) {
        this.container = container;
        container.replaceChildren();
        container.style.position = "relative";
        container.style.overflow = "hidden";
        container.style.border = "1px solid #1d849c";
        container.style.borderRadius = "12px";
        container.style.background = "linear-gradient(145deg, #102536, #162f42)";
        const namespace = "http://www.w3.org/2000/svg";
        const svg = document.createElementNS(namespace, "svg");
        svg.setAttribute("viewBox", "0 0 320 260");
        svg.setAttribute("width", "100%");
        svg.setAttribute("height", "100%");
        svg.setAttribute("role", "img");
        svg.setAttribute("aria-label", "러닝 경로");
        for (let offset = 30; offset < 320; offset += 50) {
          const vertical = document.createElementNS(namespace, "path");
          vertical.setAttribute("d", `M${offset} 0 L${Math.max(0, offset - 80)} 260`);
          vertical.setAttribute("stroke", "#275166");
          vertical.setAttribute("stroke-width", "2");
          svg.append(vertical);
        }
        for (let offset = 35; offset < 260; offset += 45) {
          const horizontal = document.createElementNS(namespace, "path");
          horizontal.setAttribute("d", `M0 ${offset} L320 ${Math.min(260, offset + 35)}`);
          horizontal.setAttribute("stroke", "#24475a");
          horizontal.setAttribute("stroke-width", "2");
          svg.append(horizontal);
        }
        container.append(svg);
        this.svg = svg;
      }

      setBounds() { return undefined; }
    }
    class SyntheticPolyline {
      private readonly layer: SVGGElement;

      constructor(options: { map?: SyntheticMap; path: SyntheticLatLng[] }) {
        const namespace = "http://www.w3.org/2000/svg";
        const layer = document.createElementNS(namespace, "g");
        const latitudes = options.path.map((point) => point.latitude);
        const longitudes = options.path.map((point) => point.longitude);
        const minLat = Math.min(...latitudes);
        const maxLat = Math.max(...latitudes);
        const minLon = Math.min(...longitudes);
        const maxLon = Math.max(...longitudes);
        const latSpan = Math.max(maxLat - minLat, 0.000001);
        const lonSpan = Math.max(maxLon - minLon, 0.000001);
        const points = options.path.map((point) => {
          const x = 60 + ((point.longitude - minLon) / lonSpan) * 200;
          const y = 220 - ((point.latitude - minLat) / latSpan) * 180;
          return `${x},${y}`;
        }).join(" ");
        const line = document.createElementNS(namespace, "polyline");
        line.setAttribute("points", points);
        line.setAttribute("fill", "none");
        line.setAttribute("stroke", "#18d7ee");
        line.setAttribute("stroke-width", "6");
        line.setAttribute("stroke-linecap", "round");
        line.setAttribute("stroke-linejoin", "round");
        layer.append(line);
        for (const point of [options.path[0], options.path.at(-1)]) {
          if (!point) continue;
          const index = options.path.indexOf(point);
          const [x, y] = points.split(" ")[index].split(",");
          const marker = document.createElementNS(namespace, "circle");
          marker.setAttribute("cx", x);
          marker.setAttribute("cy", y);
          marker.setAttribute("r", "7");
          marker.setAttribute("fill", index === 0 ? "#dffcff" : "#ff637d");
          layer.append(marker);
        }
        this.layer = layer;
        if (options.map) options.map.svg.append(layer);
      }

      setMap(map: SyntheticMap | null) {
        if (map == null) this.layer.remove();
        else map.svg.append(this.layer);
      }
    }
    bridge.kakao = {
      maps: {
        load: (callback: () => void) => callback(),
        LatLng: SyntheticLatLng,
        LatLngBounds: class { extend() { return undefined; } },
        Map: SyntheticMap,
        Polyline: SyntheticPolyline,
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
  await expect(page.getByRole("button", { name: "회고 저장" })).toBeVisible();
  await page.getByRole("button", { name: "회고 저장" }).scrollIntoViewIfNeeded();
  await captureEvidence(
    page,
    "01-reflection-entry.png",
    "synthetic 5.0 km source-free run",
    "REFLECTION_WAITING",
    "The user can submit a reflection or explicitly skip it.",
    page.getByRole("button", { name: "회고 저장" }),
  );
  await submitReflection(page);
  await expect(page.getByText("이번 달리기 기록을 바탕으로 다음 목표를 준비했어요."))
    .toBeVisible();
  await expect(page.getByTestId("report-route-map")).toBeVisible();
  await expect(page.getByRole("img", { name: "러닝 경로" })).toBeVisible();
  await captureEvidence(
    page,
    "02-proposal-actions.png",
    "synthetic source-free proposal",
    "SUCCEEDED_PROPOSAL",
    "The AI report, bounded mission proposal, Accept, and Reject actions are visible.",
    page.getByRole("button", { name: "새 목표 수락" }),
  );
  await chooseProposal(page, "제안 거절");

  const accepted = await finishRun(page, 5_100, 1);
  sessions.push(accepted);
  await submitReflection(page);
  await chooseProposal(page, "새 목표 수락");
  await expect(page.getByText(/현재 목표:/)).toContainText("km");
  await captureEvidence(
    page,
    "03-active-mission-applied.png",
    "synthetic 5.1 km accepted proposal",
    "ACTIVE_MISSION",
    "The selected distance target is reflected as the current active mission.",
    page.getByText(/현재 목표:/),
  );

  const retryable = await finishRun(page, 4_900, 2);
  sessions.push(retryable);
  await page.getByRole("button", { name: "건너뛰기" }).click();
  await expect.poll(() => coachingStatus(request, retryable)).toBe("FAILED_RETRYABLE");
  await expect.poll(() => providerCalls(request, "retry-once")).toBe(1);
  await expect(page.getByRole("button", { name: "같은 기록으로 다시 시도" }))
    .toBeVisible();
  await captureEvidence(
    page,
    "04-retryable-failure.png",
    "synthetic retry-once provider failure",
    "FAILED_RETRYABLE_RETRY_ALLOWED",
    "A recoverable generation failure exposes the same-input retry action.",
    page.getByRole("button", { name: "같은 기록으로 다시 시도" }),
  );
  await page.getByRole("button", { name: "같은 기록으로 다시 시도" }).click();
  await expect.poll(() => coachingStatus(request, retryable)).toBe("PENDING");
  await expect.poll(() => providerCalls(request, "retry-once")).toBe(1);
  await wakeWorker(request);
  await expect.poll(() => coachingStatus(request, retryable), { timeout: 12_000 })
    .toBe("SUCCEEDED");
  await expect.poll(() => providerCalls(request, "retry-once")).toBe(2);
  await expect(page.getByRole("button", { name: "현재 목표 유지" })).toBeVisible();
  await page.getByRole("button", { name: "현재 목표 유지" }).scrollIntoViewIfNeeded();
  await captureEvidence(
    page,
    "14-source-mission-proposal-actions.png",
    "synthetic proposal whose frozen source mission is ACTIVE",
    "SUCCEEDED_PROPOSAL_WITH_SOURCE",
    "The source-aware proposal offers Accept and Maintain but not Reject.",
    page.getByRole("button", { name: "현재 목표 유지" }),
  );
  if (screenshotEvidenceEnabled) {
    await page.route("**/coaching/proposal/decision", async (route) => {
      await route.fulfill({
        status: 409,
        contentType: "application/json",
        body: JSON.stringify({ status: 409, code: "COACHING_4093", message: "stale" }),
      });
    }, { times: 1 });
    await page.getByRole("button", { name: "현재 목표 유지" }).click();
    await expect(page.getByRole("alert")).toContainText("최신 상태를 다시 확인해 주세요");
    await page.getByRole("alert").scrollIntoViewIfNeeded();
    await captureEvidence(
      page,
      "15-decision-stale-error.png",
      "synthetic stale action response with the immutable result retained",
      "DECISION_CONFLICT_USER_ERROR",
      "A stale decision displays a recoverable public error without exposing internal audit data.",
      page.getByRole("alert"),
    );
  }
  await chooseProposal(page, "현재 목표 유지");
  await expect(page.getByText(/목표에 미달했어요/)).toBeVisible();

  const failedFinal = await finishRun(page, 5_300, 3);
  sessions.push(failedFinal);
  await expireReflection(request, failedFinal);
  await expect.poll(() => reflectionState(request, failedFinal)).toBe("TIMED_OUT");
  await page.reload();
  const finalFailure = page.getByText("이번 러닝의 코칭 결과를 만들지 못했습니다.");
  await expect(finalFailure).toBeVisible();
  await expect.poll(() => coachingStatus(request, failedFinal)).toBe("FAILED_FINAL");
  await finalFailure.scrollIntoViewIfNeeded();
  await captureEvidence(
    page,
    "05-final-failure.png",
    "synthetic invalid provider output after reflection timeout",
    "FAILED_FINAL",
    "A final validation failure is user-visible without a retry action.",
    finalFailure,
  );

  const restarted = await finishRun(page, 5_400, 4);
  sessions.push(restarted);
  await submitReflection(page);
  await expect.poll(() => providerCalls(request, "restart-stall")).toBe(1);
  await expect(page.getByText("러닝 기록을 바탕으로 코칭을 준비하고 있어요.")).toBeVisible();
  await captureEvidence(
    page,
    "13-processing.png",
    "synthetic provider stall before the forced JVM restart",
    "PROCESSING",
    "The shared waiting/pending/processing presentation remains visible while generation is in flight.",
    page.getByText("러닝 기록을 바탕으로 코칭을 준비하고 있어요."),
  );
  writeFileSync(restartRequest, `${restarted}\n`, { encoding: "utf8" });
  await expect.poll(() => existsSync(restartAck), { timeout: 25_000 }).toBe(true);
  await expect.poll(() => backendHealthy(request), { timeout: 25_000 }).toBe(true);
  await expect.poll(async () => {
    await wakeWorker(request);
    return coachingStatus(request, restarted);
  }, { timeout: 25_000, intervals: [1_000] })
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
  await captureEvidence(
    page,
    "06-met-result.png",
    "synthetic run above the frozen distance target",
    "MET_COMPLETED",
    "A later eligible run is marked MET and the mission is completed.",
    page.getByText("이번 러닝으로 목표가 완료됐어요."),
  );
  await chooseProposal(page, "현재 목표 유지");

  if (screenshotEvidenceEnabled) {
    await page.goto("/#/report");
    const completedMissionRecord = page.locator("li")
      .filter({ hasText: "5.2km" })
      .filter({ hasText: "코칭 목표 달성" })
      .first();
    await expect(completedMissionRecord).toBeVisible();
    await captureEvidence(
      page,
      "09-monthly-history.png",
      "measured monthly history after completing a distance mission",
      "MONTHLY_MEASURED_HISTORY",
      "Monthly history keeps measured run facts and the completed coaching-mission badge together.",
      completedMissionRecord,
    );
  }

  const notMet = await finishRun(page, 4_000, 7);
  sessions.push(notMet);
  await page.getByRole("button", { name: "건너뛰기" }).click();
  await expect(page.getByText(/목표에 미달했어요/)).toBeVisible();
  await expect(page.getByText("코칭 목표는 계속 진행 중이에요.")).toBeVisible();
  await captureEvidence(
    page,
    "07-not-met-result.png",
    "synthetic run below the frozen distance target",
    "NOT_MET_ACTIVE",
    "A NOT_MET result leaves the coaching mission active.",
    page.getByText("코칭 목표는 계속 진행 중이에요."),
  );

  const unverifiable = await finishRun(page, null, 8);
  sessions.push(unverifiable);
  await page.getByRole("button", { name: "건너뛰기" }).click();
  await expect(page.getByText("위치 기록이 없어 이번 러닝의 목표 달성 여부를 판정할 수 없어요."))
    .toBeVisible();
  await expect(page.getByTestId("report-route-map")).toHaveCount(0);
  await expect(page.getByText("측정 안 됨").first()).toBeVisible();
  await expect(page.getByText("0:01:00")).toBeVisible();
  await expect(page.getByRole("button", { name: "현재 목표 유지" })).toBeVisible();
  await captureEvidence(
    page,
    "08-unverifiable-no-gps-detail.png",
    "synthetic one-minute run with zero GPS points",
    "UNVERIFIABLE_DISTANCE_MISSING_REPORT_ONLY",
    "No-GPS distance and route remain unmeasured while real duration and report-only maintain remain visible.",
  );
  await chooseReportOnlyMaintain(page);

  if (screenshotEvidenceEnabled) {
    const measuredZero = await finishRun(page, 0, 9);
    sessions.push(measuredZero);
    await expect(page.getByText("0.00km")).toBeVisible();
    await expect(page.getByText("측정 안 됨").first()).toBeVisible();
    await captureEvidence(
      page,
      "16-measured-zero-detail.png",
      "synthetic run with valid GPS evidence and exactly zero displacement",
      "MEASURED_ZERO_DISTANCE",
      "A measured zero is rendered as 0.00km and remains distinct from an unmeasured pace.",
    );
  }

  await page.goto("/#/report");
  const missingMeasurementRecord = page.locator("li").filter({
    hasText: /거리\s*측정 안 됨\s*평균 페이스\s*측정 안 됨/,
  });
  await expect(missingMeasurementRecord).toHaveCount(1);
  await expect(page.getByText("0:01:00").first()).toBeVisible();
  await expect(page.getByText("코칭 목표 달성").first()).toBeVisible();
  await missingMeasurementRecord.scrollIntoViewIfNeeded();
  await captureEvidence(
    page,
    "09-monthly-missing-measurement.png",
    "synthetic nine-run monthly history including a no-GPS run",
    "MONTHLY_DISTANCE_AND_PACE_MISSING",
    "Monthly history renders missing distance and pace as unmeasured while retaining actual duration and mission badges.",
    missingMeasurementRecord,
  );
  if (screenshotEvidenceEnabled) {
    await page.getByRole("button", { name: ">" }).click();
    await expect(page.getByText("아직 러닝 기록이 없습니다.")).toBeVisible();
    await captureEvidence(
      page,
      "17-monthly-empty.png",
      "month after the synthetic journey with no stored runs",
      "MONTHLY_EMPTY",
      "The existing monthly empty state remains usable after nullable measurement changes.",
    );
  }
  if (screenshotEvidenceEnabled) {
    sessions.push(await captureFinishRetryState(page, sessions.length));
    await captureDetailErrorState(page);
    await captureLegacyWebviewRoutes(page, rejected);
    await captureLegacyWebviewModals(page);
    await captureGuestWebviewRoutes(page);
  }
  writeScreenshotManifest();

  expect(sessions).toHaveLength(screenshotEvidenceEnabled ? 11 : 9);
  expect(new Set(sessions).size).toBe(sessions.length);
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
  if (screenshotEvidenceEnabled && ordinal === 0) {
    await expect(page.getByRole("button", { name: "일시정지" })).toBeVisible();
    await captureEvidence(
      page,
      "10-running-active.png",
      "newly created server-backed phone session with a matching local owner marker",
      "RUNNING_ACTIVE",
      "The protected running route exposes active metrics and Pause only for the bound session.",
    );
    await page.goto("/#/");
    await expect(page.getByText("이 기기에서 진행 중인 러닝이 있습니다.")).toBeVisible();
    await captureEvidence(
      page,
      "11-home-current-session.png",
      "open server session with the same owner/session/native marker",
      "CURRENT_SESSION_RETURN_AND_CANCEL",
      "Home offers Return and Cancel only when the local marker matches the authenticated current session.",
    );
    await page.getByRole("button", { name: "러닝으로 돌아가기" }).click();
    await expect(page).toHaveURL(/#\/running$/);
  }
  await page.getByRole("button", { name: "일시정지" }).click();
  if (screenshotEvidenceEnabled && ordinal === 0) {
    await captureEvidence(
      page,
      "12-running-paused.png",
      "same bound phone session after native pause",
      "RUNNING_PAUSED",
      "Paused state replaces Pause with explicit Stop and Resume actions.",
    );
  }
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

async function wakeWorker(request: APIRequestContext): Promise<void> {
  const response = await request.post(`${backend}/__contract/worker/wake`);
  expect(response.ok()).toBe(true);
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

async function captureEvidence(
  page: Page,
  file: string,
  scenario: string,
  state: string,
  proves: string,
  focus?: Locator,
) {
  if (!screenshotEvidenceEnabled || !screenshotDir) return;
  const metadata = screenshotMetadata[file];
  if (!metadata) throw new Error(`screenshot metadata missing: ${file}`);
  await captureCatalogEvidence(page, {
    file,
    screen: metadata.screen,
    state,
    entryCondition: scenario,
    userAction: metadata.userAction,
    expectedResult: proves,
    classification: metadata.classification,
    proves,
    focus,
  });
}

interface CatalogCapture {
  file: string;
  screen: string;
  state: string;
  entryCondition: string;
  userAction: string;
  expectedResult: string;
  classification: ScreenshotEvidence["classification"];
  proves: string;
  focus?: Locator;
}

async function captureCatalogEvidence(page: Page, capture: CatalogCapture) {
  if (!screenshotEvidenceEnabled || !screenshotDir) return;
  const artifactGroup = productIntroCaptures.has(capture.file)
    ? "PRODUCT_INTRO"
    : "PRODUCT_VALIDATION";
  const artifactDirectory = artifactGroup === "PRODUCT_INTRO"
    ? "product-intro"
    : "product-validation";
  const relativeFile = `${artifactDirectory}/${capture.file}`;
  mkdirSync(path.join(screenshotDir, artifactDirectory), { recursive: true });
  await resetCatalogScroll(page);
  if (capture.focus) {
    await capture.focus.evaluate((element) => {
      element.scrollIntoView({ block: "nearest", inline: "nearest" });
    });
    await page.waitForTimeout(50);
  }
  await page.screenshot({
    path: path.join(screenshotDir, relativeFile),
    fullPage: false,
    animations: "disabled",
  });
  const route = new URL(page.url()).hash.replace(/^#/, "")
    .replace(/\/report\/\d+$/, "/report/:sid") || "/";
  screenshotEvidence.push({
    id: capture.file.replace(/\.png$/, ""),
    file: relativeFile,
    screen: capture.screen,
    state: capture.state,
    route,
    entry_condition: capture.entryCondition,
    user_action: capture.userAction,
    expected_result: capture.expectedResult,
    classification: capture.classification,
    artifact_group: artifactGroup,
    review_group: reviewGroupForState(capture.state),
    proves: capture.proves,
  });
}

async function resetCatalogScroll(page: Page) {
  await page.evaluate(() => {
    window.scrollTo(0, 0);
    document.querySelectorAll<HTMLElement>("main, [class*='overflow-y-auto']")
      .forEach((element) => { element.scrollTop = 0; });
  });
  await page.waitForTimeout(50);
}

function reviewGroupForState(
  state: string,
): ScreenshotEvidence["review_group"] {
  return [
    "FAILED_RETRYABLE_RETRY_ALLOWED",
    "FAILED_FINAL",
    "DECISION_CONFLICT_USER_ERROR",
    "FINISH_FAILED_RETRYABLE_UI",
    "REPORT_DETAIL_ERROR",
  ].includes(state) ? "QA_ERROR_STATE" : "PRODUCT_STATE";
}

async function captureFinishRetryState(page: Page, ordinal: number): Promise<number> {
  await page.goto("/#/");
  await page.getByRole("button", { name: "러닝 에너지 모으기 ▶" }).click();
  await expect(page).toHaveURL(/#\/running$/);
  const payload = finishPayload(4_600, ordinal);
  await page.evaluate((next) => {
    (window as Window & { __rcv2FinishPayload?: FinishPayload }).__rcv2FinishPayload = next;
  }, payload);
  await page.route("**/sessions/*/finish?*", async (route) => {
    await route.fulfill({
      status: 503,
      contentType: "application/json",
      body: JSON.stringify({ status: 503, code: "COMMON_5030", message: "synthetic" }),
    });
  }, { times: 1 });
  await page.getByRole("button", { name: "일시정지" }).click();
  await page.getByRole("button", { name: "종료" }).click();
  await expect(page.getByText("러닝 저장에 실패했습니다. 같은 기록으로 다시 시도해 주세요."))
    .toBeVisible();
  await expect(page.getByRole("button", { name: "같은 기록 다시 저장" })).toBeVisible();
  await captureCatalogEvidence(page, {
    file: "18-finish-retry-error.png",
    screen: "Running · terminal finish retry",
    state: "FINISH_FAILED_RETRYABLE_UI",
    entryCondition: "synthetic backend failure after AndroidBridge delivered one immutable terminal payload",
    userAction: "Stop the run, observe safe persistence failure, then retry the same record.",
    expectedResult: "The page retains the terminal payload and offers Same record retry.",
    classification: "V2_CHANGED",
    proves: "Phone finish failure does not fabricate success and exposes an explicit same-payload retry.",
    focus: page.getByRole("button", { name: "같은 기록 다시 저장" }),
  });
  await page.getByRole("button", { name: "같은 기록 다시 저장" }).click();
  await expect(page).toHaveURL(/#\/report\/\d+$/);
  const match = /#\/report\/(\d+)$/.exec(page.url());
  if (!match) throw new Error("retried finish session id missing");
  return Number(match[1]);
}

async function captureDetailErrorState(page: Page) {
  await page.route("**/report/987654?*", async (route) => {
    await route.fulfill({
      status: 500,
      contentType: "application/json",
      body: JSON.stringify({ status: 500, code: "COMMON_5000", message: "synthetic" }),
    });
  }, { times: 1 });
  await page.goto("/#/report/987654");
  await expect(page.getByText("기록을 불러오지 못했습니다.")).toBeVisible();
  await expect(page.getByRole("button", { name: "이전으로" })).toBeVisible();
  await expect(page.getByRole("button", { name: "다시 시도" })).toBeVisible();
  await captureCatalogEvidence(page, {
    file: "19-report-detail-error.png",
    screen: "Run detail · load failure",
    state: "REPORT_DETAIL_ERROR",
    entryCondition: "synthetic public server error for a non-sensitive detail id",
    userAction: "Open a run detail whose public report request fails.",
    expectedResult: "The detail route shows a bounded user-facing error instead of partial data.",
    classification: "V2_CHANGED",
    proves: "The changed result route has an explicit failure presentation.",
  });
}

async function captureLegacyWebviewRoutes(page: Page, detailSessionId: number) {
  await page.route("**/friends/ranking?*", async (route) => {
    await route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({
        status: 200,
        code: "COMMON_2000",
        message: "친구 랭킹 조회 성공",
        data: [{
          rank: 1,
          userId,
          nickname: "도시러너",
          profileImageUrl: "",
          level: 1,
          totalExp: 0,
          isMe: true,
        }],
      }),
    });
  });
  await page.route("**/friends/my-code?*", async (route) => {
    await route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({
        status: 200,
        code: "COMMON_2000",
        message: "친구 코드 조회 성공",
        data: { userCode: "CITY-2026" },
      }),
    });
  });
  for (const endpoint of ["sent-requests", "received-requests"]) {
    await page.route(`**/friends/${endpoint}?*`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          status: 200,
          code: "COMMON_2000",
          message: "친구 요청 조회 성공",
          data: [],
        }),
      });
    });
  }
  await page.route("**/showroom/office/*", async (route) => {
    await route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({
        status: 200,
        code: "MY_OFFICE_2000",
        message: "synthetic showroom",
        data: {
          totalDist: 39.9,
          maxDist: 5.4,
          avgPace: 312,
          bestPace: 290,
          totalEntryCnt: 3,
          equippedItemList: [{
            equippedId: 1,
            itemId: 1,
            category: "bodies",
            subcategory: "male",
            style: null,
            basePath: "spritesheets/complete/custom_avatar01.png",
            spriteType: "COMPLETE",
          }],
          privacySetting: {
            userId,
            globalPublic: true,
            showTotalRunning: true,
            showMaxDistance: true,
            showAvgPace: true,
            showBestPace: true,
            showHikingCount: true,
            tags: ["러닝", "거리목표"],
          },
        },
      }),
    });
  });
  const routes: (CatalogCapture & { href: string })[] = [
    {
      href: "/#/", file: "20-home-idle.png", screen: "Home · ready to start",
      state: "NO_CURRENT_SESSION", entryCondition: "authenticated synthetic user with no open session",
      userAction: "Open Home.", expectedResult: "The primary start-running action is available.",
      classification: "V2_CHANGED", proves: "The V2 current-session controls preserve the normal Home start state.",
    },
    {
      href: "/#/entry", file: "21-entry-map.png", screen: "Entry map",
      state: "LEGACY_MAIN", entryCondition: "authenticated synthetic user",
      userAction: "Open the Entry tab.", expectedResult: "The existing entry exploration surface renders.",
      classification: "LEGACY_UNCHANGED", proves: "Legacy entry navigation remains present beside the V2 loop.",
    },
    {
      href: `/#/entry/${detailSessionId}`, file: "22-entry-result.png", screen: "Entry result",
      state: "LEGACY_RESULT", entryCondition: "synthetic stored session id",
      userAction: "Open an Entry result route.", expectedResult: "The legacy result surface renders its bounded state.",
      classification: "LEGACY_UNCHANGED", proves: "The existing Entry result route remains addressable.",
    },
    {
      href: "/#/boutique", file: "23-boutique.png", screen: "Boutique",
      state: "LEGACY_MAIN", entryCondition: "authenticated synthetic user",
      userAction: "Open Boutique.", expectedResult: "Store and gacha layout or its designed empty/error state renders.",
      classification: "LEGACY_UNCHANGED", proves: "The V2 work does not remove the boutique product surface.",
    },
    {
      href: "/#/showroom", file: "24-showroom.png", screen: "Showroom",
      state: "LEGACY_MAIN", entryCondition: "authenticated synthetic user",
      userAction: "Open Showroom.", expectedResult: "The office/avatar surface or designed empty state renders.",
      classification: "LEGACY_UNCHANGED", proves: "The existing showroom remains reachable.",
    },
    {
      href: "/#/showroom/customize", file: "25-showroom-customize.png", screen: "Showroom customization",
      state: "LEGACY_MAIN", entryCondition: "authenticated synthetic user",
      userAction: "Open Customize.", expectedResult: "Avatar equipment controls render.",
      classification: "LEGACY_UNCHANGED", proves: "The existing customization route remains present.",
    },
    {
      href: "/#/showroom/edit", file: "26-showroom-edit.png", screen: "Showroom edit",
      state: "LEGACY_MAIN", entryCondition: "authenticated synthetic user",
      userAction: "Open Edit.", expectedResult: "Showroom edit controls render.",
      classification: "LEGACY_UNCHANGED", proves: "The existing showroom edit route remains present.",
    },
    {
      href: "/#/friendship", file: "27-friendship.png", screen: "Friend ranking",
      state: "LEGACY_MAIN_OR_EMPTY", entryCondition: "authenticated synthetic user",
      userAction: "Open Friendship.", expectedResult: "Ranking or its designed empty state renders.",
      classification: "LEGACY_UNCHANGED", proves: "The existing friendship route remains present.",
    },
    {
      href: "/#/friendship/request", file: "28-friendship-requests.png", screen: "Friend requests",
      state: "LEGACY_MAIN_OR_EMPTY", entryCondition: "authenticated synthetic user",
      userAction: "Open friend requests.", expectedResult: "Request code and sent/received empty states render.",
      classification: "LEGACY_UNCHANGED", proves: "The existing friend-request workflow remains present.",
    },
    {
      href: "/#/webview-catalog-not-found", file: "29-not-found.png", screen: "Not found",
      state: "HTTP_ROUTE_NOT_FOUND", entryCondition: "authenticated synthetic user on an unknown route",
      userAction: "Open an unsupported WebView route.", expectedResult: "The 404 recovery surface renders.",
      classification: "LEGACY_UNCHANGED", proves: "Unknown routes retain the existing bounded recovery UI.",
    },
  ];
  for (const capture of routes) {
    const { href, ...evidence } = capture;
    await page.goto(href);
    await settleCatalogPage(page);
    if (["20-home-idle.png", "24-showroom.png", "25-showroom-customize.png"]
      .includes(capture.file)) {
      await expect(page.locator("canvas").first()).toBeVisible();
    }
    await captureCatalogEvidence(page, evidence);
  }
}

async function captureLegacyWebviewModals(page: Page) {
  const item = {
    itemId: 1, category: "clothes", subcategory: "tshirt", name: "네온 러닝 셔츠",
    assetKey: "synthetic-shirt", basePath: "/synthetic/missing.png", rarity: "rare",
    priceCr: 100, isPurchased: false,
  };
  const modals: {
    flow: string;
    step: string;
    file: string;
    screen: string;
    payload?: unknown;
    waitMillis?: number;
  }[] = [
    { flow: "setting", step: "root", file: "30-modal-setting-root.png", screen: "Modal · settings" },
    { flow: "setting", step: "confirm", file: "31-modal-setting-confirm.png", screen: "Modal · settings saved", payload: { target: 5 } },
    { flow: "setting", step: "withdraw", file: "32-modal-setting-withdraw.png", screen: "Modal · account deletion" },
    { flow: "setting", step: "goal", file: "33-modal-setting-goal.png", screen: "Modal · profile distance goal" },
    { flow: "setting", step: "tutorial", file: "34-modal-tutorial.png", screen: "Modal · tutorial" },
    { flow: "alert", step: "root", file: "35-modal-alert.png", screen: "Modal · notification" },
    { flow: "user", step: "modify", file: "36-modal-user-modify.png", screen: "Modal · edit nickname", payload: { nickname: "도시러너", userId } },
    { flow: "user", step: "confirm", file: "37-modal-user-confirm.png", screen: "Modal · user change saved" },
    { flow: "entry", step: "root", file: "38-modal-entry-root.png", screen: "Modal · entry settings" },
    { flow: "entry", step: "level", file: "39-modal-entry-level.png", screen: "Modal · entry start", payload: { entryName: "중앙 광장 기지", baseId: 1, userId } },
    { flow: "mission", step: "root", file: "40-modal-mission-root.png", screen: "Modal · daily and weekly mission", waitMillis: 1_200 },
    { flow: "mission", step: "confirm", file: "41-modal-mission-confirm.png", screen: "Modal · mission reward received", payload: { date: "2026-09-06" } },
    { flow: "boutique", step: "purchaseConfirm", file: "42-modal-boutique-purchase.png", screen: "Modal · boutique purchase", payload: { item, userCurrency: 500 } },
    { flow: "boutique", step: "gachaResult", file: "43-modal-boutique-gacha.png", screen: "Modal · gacha result", waitMillis: 2_200, payload: { result: { sessionId: "catalog-1", drawType: "single", totalDraws: 1, spentCredit: 50, remainingCredit: 450, items: [{ itemId: 1, itemName: "네온 러닝 셔츠", category: "clothes", subcategory: "tshirt", rarity: "rare", path: "/catalog/missing.png", isNew: true }] } } },
    { flow: "privacySetting", step: "root", file: "44-modal-privacy-root.png", screen: "Modal · privacy settings" },
    { flow: "privacySetting", step: "confirm", file: "45-modal-privacy-confirm.png", screen: "Modal · privacy saved" },
    { flow: "privacySetting", step: "alert", file: "46-modal-privacy-alert.png", screen: "Modal · privacy tag limit" },
    { flow: "showroom", step: "alert", file: "47-modal-showroom-alert.png", screen: "Modal · showroom saved", payload: { msg: "착장이 저장되었습니다." } },
    { flow: "common", step: "fail", file: "48-modal-common-fail.png", screen: "Modal · common failure", payload: { message: "요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요." } },
  ];
  for (const modal of modals) {
    await openCatalogModal(page, modal.flow, modal.step, modal.payload);
    await page.waitForTimeout(modal.waitMillis ?? 350);
    await captureCatalogEvidence(page, {
      file: modal.file,
      screen: modal.screen,
      state: "LEGACY_MODAL",
      entryCondition: `authenticated synthetic user opens ${modal.flow}/${modal.step}`,
      userAction: "Open the corresponding WebView modal action.",
      expectedResult: "The registered modal renders over its Home background.",
      classification: "LEGACY_UNCHANGED",
      proves: "The modal registry surface remains available beside the V2 coaching flow.",
    });
  }
}

async function openCatalogModal(page: Page, flow: string, step: string, payload: unknown) {
  await page.goto("/#/");
  await settleCatalogPage(page);
  await page.evaluate(({ nextFlow, nextStep, nextPayload }) => {
    const background = { pathname: "/", search: "", hash: "", state: null, key: "catalog" };
    const userState = {
      background,
      stack: [{ flow: nextFlow, step: nextStep }],
      payload: nextPayload,
    };
    const currentState: unknown = history.state;
    const currentIndex = typeof currentState === "object" && currentState !== null
      && "idx" in currentState && typeof currentState.idx === "number"
      ? currentState.idx
      : 0;
    const nextState = {
      usr: userState,
      key: `catalog-${nextFlow}-${nextStep}`,
      idx: currentIndex + 1,
    };
    history.pushState(
      nextState,
      "",
      `#/m/${nextFlow}/${nextStep}`,
    );
    window.dispatchEvent(new PopStateEvent("popstate", { state: nextState }));
  }, { nextFlow: flow, nextStep: step, nextPayload: payload });
  await expect(page.getByRole("dialog")).toBeVisible();
}

async function captureGuestWebviewRoutes(page: Page) {
  await page.evaluate(() => {
    sessionStorage.setItem("rcv2-webview-guest-catalog", "1");
    localStorage.removeItem("auth");
  });
  await page.reload();
  const guestRoutes: (CatalogCapture & { href: string })[] = [
    {
      href: "/#/auth", file: "49-auth-landing.png", screen: "Authentication landing",
      state: "GUEST", entryCondition: "synthetic signed-out WebView",
      userAction: "Open the authentication landing route.", expectedResult: "Login and signup entry actions render.",
      classification: "LEGACY_UNCHANGED", proves: "Bearer auth changes preserve the existing guest entry surface.",
    },
    {
      href: "/#/login", file: "50-login.png", screen: "Login",
      state: "GUEST_FORM", entryCondition: "synthetic signed-out WebView",
      userAction: "Choose Login.", expectedResult: "The login form renders without exposing token metadata.",
      classification: "V2_CHANGED", proves: "Token handling remains behind the existing login UI.",
    },
    {
      href: "/#/signup", file: "51-signup.png", screen: "Signup",
      state: "GUEST_FORM", entryCondition: "synthetic signed-out WebView",
      userAction: "Choose Signup.", expectedResult: "The signup form renders.",
      classification: "LEGACY_UNCHANGED", proves: "The existing signup route remains present.",
    },
  ];
  for (const capture of guestRoutes) {
    const { href, ...evidence } = capture;
    await page.goto(href);
    await settleCatalogPage(page);
    await captureCatalogEvidence(page, evidence);
  }
  await page.evaluate(({ owner, token }) => {
    sessionStorage.removeItem("rcv2-webview-guest-catalog");
    localStorage.setItem("auth", JSON.stringify({
      state: {
        user: { userId: owner, nickname: "도시러너", totalExp: 0 },
        accessToken: token,
        accessTokenExpiresAt: new Date(Date.now() + 30 * 60_000).toISOString(),
      },
      version: 0,
    }));
  }, { owner: userId, token: bearer });
  await page.reload();
  const profileRoutes: (CatalogCapture & { href: string })[] = [
    {
      href: "/#/nickname", file: "52-nickname.png", screen: "Nickname setup",
      state: "PROFILE_FORM", entryCondition: "synthetic authenticated WebView profile setup",
      userAction: "Open nickname setup.", expectedResult: "The nickname form renders.",
      classification: "LEGACY_UNCHANGED", proves: "The existing nickname route remains present.",
    },
    {
      href: "/#/onboarding", file: "53-onboarding.png", screen: "Onboarding",
      state: "PROFILE_FORM", entryCondition: "synthetic authenticated WebView onboarding",
      userAction: "Open onboarding.", expectedResult: "The running-profile setup surface renders.",
      classification: "LEGACY_UNCHANGED", proves: "The existing onboarding route remains present.",
    },
  ];
  for (const capture of profileRoutes) {
    const { href, ...evidence } = capture;
    await page.goto(href);
    await settleCatalogPage(page);
    await captureCatalogEvidence(page, evidence);
  }
}

async function settleCatalogPage(page: Page) {
  await page.waitForTimeout(850);
  await page.evaluate(async () => document.fonts.ready);
}

function writeScreenshotManifest() {
  if (!screenshotEvidenceEnabled || !screenshotDir) return;
  writeFileSync(
    path.join(screenshotDir, "manifest.json"),
    `${JSON.stringify({
      schema_version: 3,
      artifact_id: "RCV2-43-45-SCREENSHOT-001",
      verified_commit: verifiedCommit,
      surface: "WEBVIEW",
      synthetic_data_only: true,
      actual_openai_calls: 0,
      browser: { engine: "chromium", project: "chromium-mobile", device: "Pixel 7" },
      captures: [...screenshotEvidence].sort((left, right) => left.id.localeCompare(right.id)),
    }, null, 2)}\n`,
    { encoding: "utf8" },
  );
}
