import { defineConfig, devices } from "@playwright/test";

const baseURL = process.env.RCV2_E2E_FRONTEND_URL;
if (!baseURL) throw new Error("RCV2_E2E_FRONTEND_URL is required");

export default defineConfig({
  testDir: "./e2e",
  outputDir: process.env.RCV2_E2E_ARTIFACT_DIR ?? "test-results",
  timeout: 120_000,
  expect: { timeout: 15_000 },
  fullyParallel: false,
  workers: 1,
  retries: 0,
  reporter: [["line"]],
  use: {
    baseURL,
    trace: "off",
    screenshot: "only-on-failure",
  },
  projects: [
    {
      name: "chromium-mobile",
      use: {
        ...devices["Pixel 7"],
        browserName: "chromium",
      },
    },
  ],
});
