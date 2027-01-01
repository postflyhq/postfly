import { readFileSync } from "node:fs"

import { expect, type Page, type Route, test } from "@playwright/test"

import { signIn } from "./support/admin"
import { scrollsSideways, SMALL_PHONE } from "./support/browser"

const PATH = "/settings/ai"

/** The instructions of the test, as Postfly sends them. */
const INSTRUCTIONS = readFileSync(
  new URL("../../../backend/src/main/resources/ai/prompts/test.v1.md", import.meta.url),
  "utf8"
)

/** The page of the AI features. */
function aiPage(page: Page) {
  const main = page.getByRole("main")
  const outcome = main.getByRole("region", { name: "What came of the test" })
  return {
    section: main.getByRole("region", { name: "AI features" }),
    off: main.locator("p").filter({ hasText: "The AI features are off" }),
    override: main.getByLabel("compose.override.yml"),
    settings: main.getByLabel("The settings in .env"),
    commands: main.getByLabel("The commands"),
    guide: main.getByRole("link", { name: "how to turn them on" }),
    sentGuide: main.getByRole("link", { name: "what is sent to the model" }),
    fact: (name: string) => main.locator("dt", { hasText: name }).locator("xpath=.."),
    test: main.getByRole("button", { name: "Test connection" }),
    outcome,
    answer: outcome.getByLabel("The answer of the model"),
    instructions: outcome.getByLabel("The instructions"),
    message: outcome.getByLabel("The message"),
    alert: main.getByRole("alert"),
  }
}

/** The AI features as an instance has them on: the status of the API with the settings of one. */
async function turnedOn(page: Page, settings: Record<string, unknown> = {}) {
  let asked = 0
  await page.route("**/api/ai/status", async (route) => {
    asked++
    const status = (await (await route.fetch()).json()) as Record<string, unknown>
    await route.fulfill({
      json: {
        ...status,
        enabled: true,
        provider: "openai",
        model: "qwen2.5:1.5b",
        baseUrlHost: "ollama:11434",
        requestsToday: 11 + asked,
        dailyLimit: 500,
        includeValues: false,
        redactPaths: [],
        ...settings,
      },
    })
  })
  return { asked: () => asked }
}

/** A test that the model answered, as the API answers one. */
const answered = (route: Route) =>
  route.fulfill({
    json: {
      model: "qwen2.5:1.5b",
      durationMs: 1834,
      requests: 1,
      inputTokens: 61,
      outputTokens: 9,
      reply: "pong",
      sent: { prompt: "test.v1", system: INSTRUCTIONS, user: "Answer with the word pong." },
    },
  })

test.beforeEach(async ({ page }) => {
  await signIn(page)
})

test("is a tab of the settings that says how to turn the features on", async ({ page }) => {
  await page.goto("/settings")
  await page
    .getByRole("navigation", { name: "Settings" })
    .getByRole("link", { name: "AI", exact: true })
    .click()
  const ai = aiPage(page)

  await expect(page).toHaveURL(PATH)
  await expect(page).toHaveTitle("AI · Postfly")
  await expect(ai.section).toBeVisible()
  await expect(ai.off).toContainText("Postfly asks no model")
  await expect(ai.override).toContainText("image: ollama/ollama")
  await expect(ai.settings).toContainText("POSTFLY_AI_BASE_URL=http://ollama:11434/v1")
  await expect(ai.commands).toContainText("docker compose exec ollama ollama pull qwen2.5:1.5b")
  await expect(ai.guide).toHaveAttribute("href", /\/docs\/ai#turning-them-on$/)
  await expect(ai.guide).toHaveAttribute("target", "_blank")
  await expect(ai.sentGuide).toHaveAttribute("href", /\/docs\/ai#what-is-sent-and-what-never-is$/)
  await expect(ai.test).toHaveCount(0)
})

test("shows the model, tests it and shows what was sent to it", async ({ page }) => {
  const status = await turnedOn(page)
  await page.route("**/api/ai/test", answered)
  await page.goto(PATH)
  const ai = aiPage(page)

  await expect(ai.fact("Provider")).toContainText("OpenAI")
  await expect(ai.fact("Provider")).toContainText("At ollama:11434")
  await expect(ai.fact("Model")).toContainText("qwen2.5:1.5b")
  await expect(ai.fact("Requests today")).toContainText("12 of 500")
  await expect(ai.fact("What goes of a webhook")).toContainText("The shape of a body")
  await expect(ai.fact("What goes of a webhook")).toContainText("Never a secret")
  await expect(ai.off).toHaveCount(0)

  await ai.test.click()

  await expect(ai.answer).toHaveText("pong")
  await expect(ai.outcome.locator("dd")).toContainText(["qwen2.5:1.5b", "1.8 s", "1 request"])
  await expect(ai.outcome).toContainText("61 in, 9 out")
  await expect(ai.outcome).toContainText("test.v1")
  await expect(ai.instructions).toHaveText(INSTRUCTIONS)
  await expect(ai.message).toHaveText("Answer with the word pong.")
  // The test counts for the daily limit, so the page asks how many went again.
  await expect(ai.fact("Requests today")).toContainText("13 of 500")
  expect(status.asked()).toBe(2)
})

test("says in Postfly's words why the model gave no answer", async ({ page }) => {
  await turnedOn(page)
  await page.route("**/api/ai/test", (route) =>
    route.fulfill({
      status: 504,
      json: {
        error: {
          code: "ai_timeout",
          message: "The AI provider did not answer in time.",
          details: {},
        },
      },
    })
  )
  await page.goto(PATH)
  const ai = aiPage(page)

  await ai.test.click()

  await expect(ai.alert).toHaveText("The AI provider did not answer in time.")
  await expect(ai.outcome).toHaveCount(0)
  await expect(ai.test).toBeEnabled()
})

test("names the places whose values never go, when the values go", async ({ page }) => {
  await turnedOn(page, { includeValues: true, redactPaths: ["$.customer.note", "$.lines[*]"] })
  await page.goto(PATH)
  const fact = aiPage(page).fact("What goes of a webhook")

  await expect(fact).toContainText("The values of a body, masked")
  await expect(fact.getByRole("listitem")).toHaveText(["$.customer.note", "$.lines[*]"])
})

test("fits the width of a phone, off and on", async ({ page }) => {
  await page.setViewportSize(SMALL_PHONE)
  await page.goto(PATH)
  const ai = aiPage(page)

  await expect(ai.commands).toBeVisible()
  expect(await scrollsSideways(page), "off").toBe(false)

  await turnedOn(page, {
    model: "a-model-with-a-name-that-is-much-longer-than-a-phone-is-wide-2027-01-01",
    includeValues: true,
    redactPaths: ["$.a.path.that.is.much.longer.than.a.phone.is.wide.and.goes.on"],
  })
  await page.route("**/api/ai/test", answered)
  await page.reload()
  await ai.test.click()

  await expect(ai.instructions).toBeVisible()
  expect(await scrollsSideways(page), "on").toBe(false)
})
