import { readFileSync } from "node:fs"

import { type APIRequestContext, expect, type Page, type Route, test } from "@playwright/test"

import { signIn } from "./support/admin"
import { bodiesTo } from "./support/auth"
import { SMALL_PHONE, scrollsSideways } from "./support/browser"
import { allConnections, connectionOf, connectionPages, type Rule } from "./support/connections"
import {
  createDestination,
  createSource,
  deliveryStates,
  type Source,
  sendWebhook,
  startDestination,
  unique,
} from "./support/data"

const SUGGEST_URL = "/api/ai/filters/suggest"
/** Where nothing answers: a destination that the tests do not send to. */
const NOWHERE = "http://127.0.0.1:9"

/** The instructions of a suggestion, as Postfly sends them. */
const INSTRUCTIONS = readFileSync(
  new URL(
    "../../../backend/src/main/resources/ai/prompts/filter-suggestion.v1.md",
    import.meta.url
  ),
  "utf8"
)

const DESCRIPTION = "Only the pushes to the main branch"

/** The start of the message of a suggestion, before the description. */
const DESCRIBED = "The admin describes the webhooks that the connection is to deliver:"

const PUSHES_TO_MAIN: Rule[] = [
  { header: "X-GitHub-Event", op: "eq", value: "push" },
  { path: "$.ref", op: "eq", value: "refs/heads/main" },
]

/** The AI features as an instance has them on. The Postfly of the tests has them off. */
async function turnedOn(page: Page) {
  await page.route("**/api/ai/status", async (route) => {
    const status = (await (await route.fetch()).json()) as Record<string, unknown>
    await route.fulfill({
      json: {
        ...status,
        enabled: true,
        provider: "openai",
        model: "qwen2.5:1.5b",
        baseUrlHost: "ollama:11434",
        dailyLimit: 500,
        includeValues: false,
        redactPaths: [],
      },
    })
  })
}

/** A suggestion as the API answers one, for the source that the request names. */
function suggestion(change: Record<string, unknown> = {}) {
  return (route: Route) => {
    const asked = route.request().postDataJSON() as { description: string }
    return route.fulfill({
      json: {
        filterRules: PUSHES_TO_MAIN,
        explanation: "Pushes to the main branch.",
        unsupported: null,
        preview: { evaluated: 3, matched: 1, sampleMatchedIds: [], sampleUnmatchedIds: [] },
        model: "qwen2.5:1.5b",
        durationMs: 2406,
        requests: 1,
        inputTokens: 1812,
        outputTokens: 96,
        sent: [
          {
            prompt: "filter-suggestion.v1",
            system: INSTRUCTIONS,
            user: `${DESCRIBED}\n\n${asked.description}`,
          },
        ],
        ...change,
      },
    })
  }
}

/** A push of GitHub, as a source that checks no signature stores it. */
const push = (request: APIRequestContext, source: Source, ref: string) =>
  sendWebhook(request, source, JSON.stringify({ ref }), { "X-GitHub-Event": "push" })

const newConnectionOf = (source: Source, destination: { id: string }) =>
  `/connections/new?source=${source.id}&destination=${destination.id}`

test.describe("a description of a filter", () => {
  test.beforeEach(async ({ page }) => {
    await signIn(page)
  })

  // A suggestion asks for the status again, and that question can still be in its route when a
  // test is over.
  test.afterEach(async ({ page }) => {
    await page.unrouteAll({ behavior: "wait" })
  })

  test("is not there while the AI features are off, and the rules are", async ({ page }) => {
    const source = await createSource(page.request, { name: unique("Repository") })
    const destination = await createDestination(page.request, `${NOWHERE}/hooks`)
    await page.goto(newConnectionOf(source, destination))
    const form = connectionPages(page)

    await expect(form.addRule).toBeVisible()
    await expect(form.testRules).toBeVisible()
    await expect(form.describe).toHaveCount(0)
    await expect(form.suggestRules).toHaveCount(0)
  })

  test("fills the rows, which are saved with the connection and route what arrives", async ({
    page,
  }) => {
    const hook = await startDestination()
    try {
      await turnedOn(page)
      await page.route("**" + SUGGEST_URL, suggestion())
      const asked = bodiesTo(page, SUGGEST_URL, "POST")
      const source = await createSource(page.request, { name: unique("Repository") })
      const destination = await createDestination(page.request, hook.url("/ok"))
      await page.goto(newConnectionOf(source, destination))
      const form = connectionPages(page)

      await form.describe.fill(DESCRIPTION)
      await form.suggestRules.click()

      await expect(form.suggestion).toContainText("AI-generated")
      await expect(form.suggestion).toContainText("Pushes to the main branch.")
      await expect(form.suggestion).toContainText(
        "The rules are in the rows below, and not saved. 1 of the 3 most recent events" +
          " matches, and would go to the destination."
      )
      expect(asked()).toEqual([{ sourceId: source.id, description: DESCRIPTION }])
      await expect(form.rulesOf).toHaveCount(2)
      await expect(form.where(1)).toHaveValue("X-GitHub-Event")
      await expect(form.value(1)).toHaveValue("push")
      await expect(form.where(2)).toHaveValue("$.ref")
      await expect(form.value(2)).toHaveValue("refs/heads/main")
      // Nothing is saved until the form is.
      expect(await allConnections(page.request, `?source=${source.id}`)).toEqual([])

      await form.sentToModel.click()
      const sent = form.suggestion.getByRole("region", { name: "What's sent to the model" })
      await expect(sent.getByLabel("The instructions")).toHaveText(INSTRUCTIONS)
      await expect(sent.getByLabel("The message", { exact: true })).toContainText(DESCRIPTION)
      await expect(sent).toContainText("filter-suggestion.v1")
      await expect(sent).toContainText("1 request")

      await form.create.click()
      await expect(page).toHaveURL(/\/connections\/view\?id=/)
      const id = new URL(page.url()).searchParams.get("id") ?? ""
      expect((await connectionOf(page.request, id)).filterRules).toEqual(PUSHES_TO_MAIN)

      const toMain = await push(page.request, source, "refs/heads/main")
      const toAFeature = await push(page.request, source, "refs/heads/feature")
      await expect
        .poll(() => deliveryStates(page.request, toMain), { timeout: 20_000 })
        .toEqual(["SUCCEEDED"])
      expect(await deliveryStates(page.request, toAFeature)).toEqual(["FILTERED"])
      expect(hook.received("/ok").map((request) => request.body)).toEqual([
        '{"ref":"refs/heads/main"}',
      ])
    } finally {
      await hook.close()
    }
  })

  test("puts back the rules that the suggestion replaced", async ({ page }) => {
    await turnedOn(page)
    await page.route("**" + SUGGEST_URL, suggestion())
    const source = await createSource(page.request, { name: unique("Repository") })
    const destination = await createDestination(page.request, `${NOWHERE}/hooks`)
    await page.goto(newConnectionOf(source, destination))
    const form = connectionPages(page)
    await form.addRule.click()
    await form.where(1).fill("$.action")
    await form.value(1).fill("opened")

    await form.describe.fill(DESCRIPTION)
    await form.suggestRules.click()
    await expect(form.rulesOf).toHaveCount(2)
    await form.putBack.click()

    await expect(form.rulesOf).toHaveCount(1)
    await expect(form.where(1)).toHaveValue("$.action")
    await expect(form.value(1)).toHaveValue("opened")
    await expect(form.suggestion).toHaveCount(0)
  })

  test("says what the rules cannot do, and changes no row", async ({ page }) => {
    await turnedOn(page)
    await page.route(
      "**" + SUGGEST_URL,
      suggestion({
        filterRules: [],
        explanation: "",
        unsupported:
          "The rules of a connection are joined by AND. Make two connections: one for the" +
          " pushes to main, and one for every issue.",
        preview: null,
      })
    )
    const source = await createSource(page.request, { name: unique("Repository") })
    const destination = await createDestination(page.request, `${NOWHERE}/hooks`)
    await page.goto(newConnectionOf(source, destination))
    const form = connectionPages(page)
    await form.addRule.click()
    await form.where(1).fill("$.action")

    await form.describe.fill("The pushes to main, and every issue")
    await form.suggestRules.click()

    await expect(form.suggestion).toContainText("Make two connections")
    await expect(form.suggestion).toContainText("AI-generated")
    await expect(form.suggestion).not.toContainText("not saved")
    await expect(form.putBack).toHaveCount(0)
    await expect(form.rulesOf).toHaveCount(1)
    await expect(form.where(1)).toHaveValue("$.action")
  })

  test("shows the words of the API when it refuses", async ({ page }) => {
    await turnedOn(page)
    const message =
      "The model suggested no filter rules that can be used, also when it was asked once more." +
      ' Rule 1: "path" must start with $.'
    await page.route("**" + SUGGEST_URL, (route) =>
      route.fulfill({
        status: 502,
        json: { error: { code: "ai_invalid_answer", message, details: {} } },
      })
    )
    const source = await createSource(page.request, { name: unique("Repository") })
    const destination = await createDestination(page.request, `${NOWHERE}/hooks`)
    await page.goto(newConnectionOf(source, destination))
    const form = connectionPages(page)

    await form.describe.fill(DESCRIPTION)
    await form.suggestRules.click()

    await expect(form.rules.getByRole("alert")).toHaveText(message)
    await expect(form.rulesOf).toHaveCount(0)
    await expect(form.suggestRules).toBeEnabled()
  })

  test("waits for a source to be chosen", async ({ page }) => {
    await turnedOn(page)
    await page.goto("/connections/new")
    const form = connectionPages(page)

    await expect(form.describe).toBeVisible()
    await expect(form.suggestRules).toBeDisabled()
    await expect(form.rules).toContainText("Choose the source first")
  })

  test("fits a phone", async ({ page }) => {
    await turnedOn(page)
    await page.route("**" + SUGGEST_URL, suggestion())
    const source = await createSource(page.request, { name: unique("Repository") })
    const destination = await createDestination(page.request, `${NOWHERE}/hooks`)
    await page.setViewportSize(SMALL_PHONE)
    await page.goto(newConnectionOf(source, destination))
    const form = connectionPages(page)

    await form.describe.fill(DESCRIPTION)
    await form.suggestRules.click()
    await form.sentToModel.click()

    await expect(form.suggestion.getByLabel("The instructions")).toBeVisible()
    expect(await scrollsSideways(page)).toBe(false)
  })
})
