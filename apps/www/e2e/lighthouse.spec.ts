import { execFile } from "node:child_process"
import { promisify } from "node:util"

import { chromium } from "@playwright/test"

import { expect, test } from "./support/site"

/**
 * The version of Lighthouse, which npx fetches as the build fetches Wrangler: with its
 * dependencies it is nearly 100 MB that no install of the workspace needs.
 */
const LIGHTHOUSE = "lighthouse@13.9.1"

/**
 * The orange of the primary buttons and of the orange words, orange-600. White on it, and it on
 * a light ground, have 3.0:1 to 3.6:1, below the 4.5:1 that WCAG asks of text: the maintainer's
 * decision, which Lighthouse counts against the accessibility of the page.
 */
const ORANGE = "#ea580c"
const ORANGE_AT_LEAST = 3

interface Audit {
  score: number | null
  details?: { items?: { node: { snippet: string; explanation?: string } }[] }
}

interface Report {
  runtimeError?: { message: string }
  categories: Record<string, { score: number; auditRefs: { id: string; weight: number }[] }>
  audits: Record<string, Audit>
}

const percent = ({ score }: { score: number }) => Math.round(score * 100)

/** The contrast of an element that Lighthouse found too low, and its two colors. */
function contrastOf(explanation = "") {
  const found = explanation.match(
    /contrast of ([\d.]+) \(foreground color: (#[\da-f]+), background color: (#[\da-f]+)/
  )
  return found && { ratio: Number(found[1]), colors: [found[2], found[3]] }
}

/*
 * Lighthouse asks the homepage what it asks of a page on a phone, in the Chromium of the tests.
 * Its accessibility is held, at 90 and with no audit failing but the contrast of the orange.
 * What it says of the performance depends on how fast the machine is, so it is only reported.
 */
test("the homepage has the accessibility that Lighthouse asks of a page on a phone", async ({
  baseURL,
}) => {
  test.setTimeout(240_000)
  const { stdout } = await promisify(execFile)(
    "npx",
    [
      "--yes",
      LIGHTHOUSE,
      `${baseURL}/`,
      "--quiet",
      "--only-categories=accessibility,performance",
      "--output=json",
      "--output-path=stdout",
      // Without the sandbox of Chromium, as Playwright starts its browsers: Ubuntu 24.04, the
      // system of CI's runners, keeps a Chromium of Playwright's from making it, and the browser
      // stops before Lighthouse can reach it. The page is the export on this machine.
      "--chrome-flags=--headless=new --no-sandbox",
    ],
    { env: { ...process.env, CHROME_PATH: chromium.executablePath() }, maxBuffer: 2 ** 26 }
  )
  const report: Report = JSON.parse(stdout)
  expect(report.runtimeError).toBeUndefined()
  const { accessibility, performance } = report.categories
  const scores = [
    `accessibility ${percent(accessibility!)}`,
    `performance ${percent(performance!)}`,
  ].join(", ")
  test.info().annotations.push({ type: "Lighthouse", description: scores })
  console.log(`Lighthouse on a phone: ${scores}`)

  expect(accessibility!.score).toBeGreaterThanOrEqual(0.9)
  const failed = accessibility!.auditRefs
    .filter(({ id, weight }) => weight > 0 && (report.audits[id]?.score ?? 1) < 1)
    .map(({ id }) => id)
  expect(failed.filter((id) => id !== "color-contrast")).toEqual([])
  for (const { node } of report.audits["color-contrast"]?.details?.items ?? []) {
    const contrast = contrastOf(node.explanation)

    expect(contrast, node.snippet).not.toBeNull()
    expect(contrast!.colors, node.snippet).toContain(ORANGE)
    expect(contrast!.ratio, node.snippet).toBeGreaterThanOrEqual(ORANGE_AT_LEAST)
  }
})
