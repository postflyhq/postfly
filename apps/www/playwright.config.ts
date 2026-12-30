import { defineConfig, devices } from "@playwright/test"

/**
 * The end-to-end tests drive a browser through the site as it is exported, served as Cloudflare
 * serves it (`e2e/support/serve.ts`), on this machine.
 *
 * `pnpm --filter www e2e` builds the export and runs them. They read the site alone, so they
 * run side by side.
 */
const PORT = 18081
const ADDRESS = `http://127.0.0.1:${PORT}`

export default defineConfig({
  testDir: "./e2e",
  outputDir: "./e2e/.results",
  // The approved pictures of the homepage (screenshots.spec.ts), by their names alone: they are
  // made in one image of Playwright, whatever system starts it.
  snapshotPathTemplate: "{testDir}/screenshots/{arg}{ext}",
  fullyParallel: true,
  forbidOnly: true,
  reporter: [["list"], ["html", { open: "never", outputFolder: "e2e/.report" }]],
  use: {
    baseURL: ADDRESS,
    trace: "retain-on-failure",
  },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
  webServer: {
    command: `node e2e/support/serve.ts ${PORT}`,
    url: ADDRESS,
    reuseExistingServer: false,
  },
})
