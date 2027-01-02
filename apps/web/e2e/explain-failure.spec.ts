import { readFileSync } from "node:fs"

import { expect, type Page, type Route, test } from "@playwright/test"

import { ADMIN, send, signIn } from "./support/admin"
import { bodiesTo, requestsTo } from "./support/auth"
import { SMALL_PHONE, scrollsSideways } from "./support/browser"
import {
  createConnection,
  createDestination,
  createSource,
  deliveryStates,
  sendWebhook,
  startDestination,
} from "./support/data"
import { eventPage } from "./support/event"

/** The instructions of an explanation, as Postfly sends them. */
const INSTRUCTIONS = readFileSync(
  new URL(
    "../../../backend/src/main/resources/ai/prompts/failure-explanation.v1.md",
    import.meta.url
  ),
  "utf8"
)

/** The start of the message of an explanation. */
const ASKED = "Postfly could not deliver a webhook to a destination, and the admin asks you why."

const A_TIME = /^[A-Z][a-z]{2} \d{1,2}, \d{2}:\d{2}:\d{2}$/

let eventId: string
let deliveryId: string
let hook: Awaited<ReturnType<typeof startDestination>>

test.beforeAll(async ({ playwright, baseURL }) => {
  const request = await playwright.request.newContext({ baseURL })
  await send(request, "POST", "/api/auth/login", ADMIN)
  hook = await startDestination()
  const source = await createSource(request)
  const destination = await createDestination(request, hook.url("/fail"))
  await createConnection(request, source, destination, { retryPolicy: { maxAttempts: 1 } })
  eventId = await sendWebhook(request, source, '{"type": "invoice.paid"}')
  await expect.poll(() => deliveryStates(request, eventId), { timeout: 20_000 }).toEqual(["FAILED"])
  const event = (await (await request.get(`/api/events/${eventId}`)).json()) as {
    deliveries: { id: string }[]
  }
  deliveryId = event.deliveries[0]!.id
})

test.afterAll(async () => {
  await hook.close()
})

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

/** An explanation as the API answers one. */
function explanation(change: Record<string, unknown> = {}) {
  return {
    deliveryId,
    attemptCount: 1,
    summary: "The destination answered 500 to the only attempt.",
    likelyCause: "The app behind the destination fails at this webhook.",
    suggestedFixes: ["Look at the log of the app at the time of the attempt.", "Retry it."],
    confidence: "medium",
    cached: false,
    createdAt: new Date().toISOString(),
    model: "qwen2.5:1.5b",
    durationMs: 3120,
    requests: 1,
    inputTokens: 2240,
    outputTokens: 118,
    sent: [
      {
        prompt: "failure-explanation.v1",
        system: INSTRUCTIONS,
        user: `${ASKED}\n\nThe message of the test.`,
      },
    ],
    ...change,
  }
}

const EXPLAIN_URL = () => `/api/deliveries/${deliveryId}/explain`

/** Answers the first question and the one that regenerates with explanations of their own. */
function answers(route: Route) {
  const asked = route.request().postDataJSON() as { regenerate?: boolean }
  return route.fulfill({
    json: asked.regenerate
      ? explanation({ summary: "Asked again: the app fails.", confidence: "high" })
      : explanation(),
  })
}

test.describe("the explanation of a failure", () => {
  test.beforeEach(async ({ page }) => {
    await signIn(page)
  })

  // An answer asks for the status again, and that question can still be in its route when a
  // test is over.
  test.afterEach(async ({ page }) => {
    await page.unrouteAll({ behavior: "wait" })
  })

  test("is not offered while the AI features are off, and the diagnosis is there", async ({
    page,
  }) => {
    await page.goto(`/events/view?id=${eventId}`)
    const event = eventPage(page)

    await expect(event.diagnosis(1)).toContainText("Server error")
    await expect(event.explain(1)).toHaveCount(0)
  })

  test("shows what the model said, labeled, with what went to it, and asks again", async ({
    page,
  }) => {
    await turnedOn(page)
    await page.route(`**${EXPLAIN_URL()}`, answers)
    const asked = bodiesTo(page, EXPLAIN_URL(), "POST")
    const statusAsked = requestsTo(page, "/api/ai/status")
    await page.goto(`/events/view?id=${eventId}`)
    const event = eventPage(page)

    await event.explain(1).click()

    const explained = event.explanation(1)
    await expect(explained).toContainText("AI explanation")
    await expect(explained).toContainText("Medium confidence")
    await expect(
      explained.getByText("The destination answered 500 to the only attempt.", { exact: true })
    ).toBeVisible()
    await expect(
      explained.getByText("The app behind the destination fails at this webhook.", {
        exact: true,
      })
    ).toBeVisible()
    await expect(
      explained.getByRole("list", { name: "Suggested fixes" }).getByRole("listitem")
    ).toHaveText(["Look at the log of the app at the time of the attempt.", "Retry it."])
    await expect(explained).toContainText("Asked after 1 attempt, at")
    await expect(explained.locator("time")).toHaveText(A_TIME)
    await expect(event.explain(1)).toHaveCount(0)
    expect(asked()).toEqual([{}])

    // What went to the model, as it went.
    await explained.getByText("What's sent to the model", { exact: true }).click()
    const sent = explained.getByRole("region", { name: "What's sent to the model" })
    await expect(sent).toContainText("failure-explanation.v1")
    await expect(sent).toContainText("qwen2.5:1.5b")
    await expect(sent.getByLabel("The instructions", { exact: true })).toHaveText(INSTRUCTIONS)
    await expect(sent.getByLabel("The message", { exact: true })).toHaveText(
      `${ASKED}\n\nThe message of the test.`
    )

    // The status is asked for again, as a question counts for the daily limit.
    await expect.poll(() => statusAsked.length).toBeGreaterThan(1)
    const before = statusAsked.length
    await explained.getByRole("button", { name: "Regenerate", exact: true }).click()

    await expect(explained.getByText("Asked again: the app fails.", { exact: true })).toBeVisible()
    await expect(explained).toContainText("High confidence")
    expect(asked()).toEqual([{}, { regenerate: true }])
    await expect.poll(() => statusAsked.length).toBeGreaterThan(before)
  })

  test("says that an answer was kept from an earlier question", async ({ page }) => {
    await turnedOn(page)
    await page.route(`**${EXPLAIN_URL()}`, (route) =>
      route.fulfill({ json: explanation({ cached: true, attemptCount: 3 }) })
    )
    await page.goto(`/events/view?id=${eventId}`)
    const event = eventPage(page)

    await event.explain(1).click()

    await expect(event.explanation(1)).toContainText("Kept from a question after 3 attempts, at")
  })

  test("shows the words of the model as text and nothing else", async ({ page }) => {
    const html = '<img src="/x" alt="from the model"><b>bold</b>'
    await turnedOn(page)
    await page.route(`**${EXPLAIN_URL()}`, (route) =>
      route.fulfill({
        json: explanation({ summary: html, likelyCause: html, suggestedFixes: [html] }),
      })
    )
    await page.goto(`/events/view?id=${eventId}`)
    const event = eventPage(page)

    await event.explain(1).click()

    const explained = event.explanation(1)
    await expect(explained.getByText(html, { exact: true })).toHaveCount(3)
    await expect(explained.locator("img, b")).toHaveCount(0)
  })

  test("says what the API refused, and can be asked again", async ({ page }) => {
    await turnedOn(page)
    let refused = true
    await page.route(`**${EXPLAIN_URL()}`, (route) =>
      refused
        ? route.fulfill({
            status: 429,
            json: {
              error: {
                code: "ai_daily_limit",
                message: "The daily limit of requests to the model is reached.",
                details: {},
              },
            },
          })
        : route.fulfill({ json: explanation() })
    )
    await page.goto(`/events/view?id=${eventId}`)
    const event = eventPage(page)

    await event.explain(1).click()

    await expect(event.delivery(1).getByRole("alert")).toHaveText(
      "The daily limit of requests to the model is reached."
    )
    await expect(event.explanation(1)).toHaveCount(0)

    refused = false
    await event.explain(1).click()

    await expect(event.explanation(1)).toBeVisible()
    await expect(event.delivery(1).getByRole("alert")).toHaveCount(0)
  })

  test("fits a phone", async ({ page }) => {
    const long = "A long word of the model: " + "x".repeat(300)
    await turnedOn(page)
    await page.route(`**${EXPLAIN_URL()}`, (route) =>
      route.fulfill({
        json: explanation({
          summary: long,
          likelyCause: long,
          suggestedFixes: [long, long],
          model: "m".repeat(120),
        }),
      })
    )
    await page.setViewportSize(SMALL_PHONE)
    await page.goto(`/events/view?id=${eventId}`)
    const event = eventPage(page)

    await event.explain(1).click()
    const explained = event.explanation(1)
    await explained.getByText("What's sent to the model", { exact: true }).click()

    await expect(explained.getByRole("region", { name: "What's sent to the model" })).toBeVisible()
    expect(await scrollsSideways(page)).toBe(false)
  })
})
