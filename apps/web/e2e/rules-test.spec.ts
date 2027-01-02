import { expect, type Page, test } from "@playwright/test"

import { signIn } from "./support/admin"
import { holdBack, requestsTo } from "./support/auth"
import { SMALL_PHONE, scrollsSideways } from "./support/browser"
import { connectionOf, connectionPages } from "./support/connections"
import {
  createConnection,
  createDestination,
  createSource,
  type Source,
  sendWebhook,
  unique,
} from "./support/data"

const TEST_URL = "/api/connections/test-filter"
/** Where nothing answers: a destination that the tests do not send to. */
const NOWHERE = "http://127.0.0.1:9"

/** A source with three webhooks, two of which are paid invoices, and a destination. */
async function shopWithWebhooks(page: Page) {
  const source = await createSource(page.request, { name: unique("Shop") })
  const destination = await createDestination(page.request, `${NOWHERE}/billing`, {
    name: unique("Billing"),
  })
  const paid = [await sendWebhook(page.request, source, '{"type": "paid"}')]
  const refunded = await sendWebhook(page.request, source, '{"type": "refunded"}')
  paid.unshift(await sendWebhook(page.request, source, '{"type": "paid"}'))
  return { source, destination, paid, refunded }
}

const newConnectionOf = (source: Source, destination: { id: string }) =>
  `/connections/new?source=${source.id}&destination=${destination.id}`

test.describe("the test of the rules", () => {
  test.beforeEach(async ({ page }) => {
    await signIn(page)
  })

  test("holds the rules against the recent events of the source, and follows them", async ({
    page,
  }) => {
    const { source, destination, paid, refunded } = await shopWithWebhooks(page)
    await page.goto(newConnectionOf(source, destination))
    const form = connectionPages(page)
    const tests = requestsTo(page, TEST_URL)

    await form.testRules.click()

    await expect(form.ruleTest).toContainText(
      "All of the 3 most recent events match, and would go to the destination."
    )
    await expect(form.testRules).toHaveCount(0)

    await form.addRule.click()
    await form.where(1).fill("$.type")
    await expect(form.ruleTest).toContainText(
      "None of the 3 most recent events match: they would be filtered."
    )
    const before = tests.length
    await form.value(1).pressSequentially("paid", { delay: 50 })

    await expect(form.ruleTest).toContainText(
      "2 of the 3 most recent events match, and would go to the destination. The other one" +
        " would be filtered."
    )
    expect(tests.length - before, "one test once the typing stopped").toBe(1)
    expect(JSON.parse(tests.at(-1)?.body ?? "null")).toEqual({
      sourceId: source.id,
      filterRules: [{ path: "$.type", op: "eq", value: "paid" }],
    })
    const links = form.ruleTest.getByRole("link")
    await expect(links).toHaveCount(3)
    const hrefs = await links.evaluateAll((all) => all.map((link) => link.getAttribute("href")))
    expect(hrefs).toEqual([...paid, refunded].map((id) => `/events/view?id=${id}`))
    await expect(links.first()).toHaveAttribute("target", "_blank")
  })

  test("tests the rules of a connection that there is, and saves nothing", async ({ page }) => {
    const { source, destination } = await shopWithWebhooks(page)
    const rules = [{ path: "$.type", op: "eq", value: "refunded" }]
    const made = await createConnection(page.request, source, destination, {
      name: unique("Refunds"),
      filterRules: rules,
    })
    await page.goto(`/connections/view?id=${made.id}`)
    const form = connectionPages(page)
    const changes = requestsTo(page, `/api/connections/${made.id}`)

    await form.testRules.click()

    await expect(form.ruleTest).toContainText(
      "1 of the 3 most recent events matches, and would go to the destination. The other 2" +
        " events would be filtered."
    )

    await form.value(1).fill("paid")

    await expect(form.ruleTest).toContainText("2 of the 3 most recent events match")
    expect(changes.filter((request) => request.method !== "GET")).toEqual([])
    expect((await connectionOf(page.request, made.id)).filterRules).toEqual(rules)

    await form.stopTesting.click()

    await expect(form.ruleTest).toHaveCount(0)
    await expect(form.testRules).toBeVisible()
  })

  test("says what the form sees first, and what the API says about the rules", async ({ page }) => {
    const { source, destination } = await shopWithWebhooks(page)
    await page.goto(newConnectionOf(source, destination))
    const form = connectionPages(page)
    await form.addRule.click()
    await form.where(1).fill("$.amount")
    await form.choose(form.kind(1), "Number")
    await form.testRules.click()
    const tests = requestsTo(page, TEST_URL)

    await form.value(1).fill("many")

    await expect(form.ruleTest).toContainText('Rule 1: "many" is not a number.')
    expect(tests).toEqual([])

    await form.value(1).fill("5")
    await form.where(1).fill("amount")

    await expect(form.ruleTest.getByRole("alert")).toContainText("Rule 1:")
    await expect(form.ruleTest.getByRole("button", { name: "Try again" })).toHaveCount(0)
  })

  test("has a source to test against first", async ({ page }) => {
    await page.goto("/connections/new")
    const form = connectionPages(page)

    await form.testRules.click()

    await expect(form.ruleTest).toContainText("Choose a source to test the rules against.")
  })

  test("says when the source has no events yet", async ({ page }) => {
    const source = await createSource(page.request, { name: unique("Quiet") })
    await page.goto(`/connections/new?source=${source.id}`)
    const form = connectionPages(page)

    await form.testRules.click()

    await expect(form.ruleTest).toContainText(
      "The source has no events yet to test the rules against."
    )
  })

  test("has gray bars until the API has answered", async ({ page }) => {
    const { source, destination } = await shopWithWebhooks(page)
    const letGo = await holdBack(page, `**${TEST_URL}`)
    await page.goto(newConnectionOf(source, destination))
    const form = connectionPages(page)

    await form.testRules.click()

    await expect(form.loadingTest).toBeVisible()

    letGo()

    await expect(form.ruleTest).toContainText("All of the 3 most recent events match")
    await expect(form.loadingTest).toHaveCount(0)
  })

  test("fits a phone", async ({ page }) => {
    const { source, destination } = await shopWithWebhooks(page)
    await page.setViewportSize(SMALL_PHONE)
    await page.goto(newConnectionOf(source, destination))
    const form = connectionPages(page)

    await form.addRule.click()
    await form.where(1).fill("$.type")
    await form.value(1).fill("paid")
    await form.testRules.click()

    await expect(form.ruleTest.getByRole("link")).toHaveCount(3)
    expect(await scrollsSideways(page)).toBe(false)
  })
})
