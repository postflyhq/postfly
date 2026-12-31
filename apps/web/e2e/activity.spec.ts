import { expect, test } from "@playwright/test"

import { ADMIN, send, signIn } from "./support/admin"
import { activityPage } from "./support/activity"
import { scrollsSideways, SMALL_PHONE } from "./support/browser"
import { createSource, unique } from "./support/data"
import { createKey } from "./support/settings"
import { shell } from "./support/shell"

const PATH = "/settings/activity"

test.beforeEach(async ({ page }) => {
  await signIn(page)
})

test.describe("the tabs of the settings", () => {
  test("lead from the keys to the activity and back, each a page of its own", async ({ page }) => {
    await page.goto("/settings")
    const activity = activityPage(page)
    const general = activity.tabs.getByRole("link", { name: "General" })
    const tab = activity.tabs.getByRole("link", { name: "Activity" })
    await expect(general).toHaveAttribute("aria-current", "page")
    await expect(tab).not.toHaveAttribute("aria-current")

    await tab.click()

    await expect(page).toHaveURL(PATH)
    await expect(page).toHaveTitle("Activity · Postfly")
    await expect(shell(page).heading).toHaveText("Settings")
    await expect(tab).toHaveAttribute("aria-current", "page")
    await expect(general).not.toHaveAttribute("aria-current")
    await expect(shell(page).breadcrumbs).toHaveText(/Settings.*Activity/)
    await expect(shell(page).current).toHaveText("Settings")
    await expect(activity.table).toBeVisible()

    await general.click()
    await expect(page).toHaveURL("/settings")
    await expect(page.getByRole("main").getByRole("region", { name: "API keys" })).toBeVisible()
  })
})

test.describe("the activity", () => {
  test("shows who did what to which thing, and what came of it", async ({ page }) => {
    const source = await createSource(page.request)
    await page.goto(PATH)
    const activity = activityPage(page)

    const row = activity.about(source.id)
    await expect(row).toHaveCount(1)
    await expect(activity.cell(row, 1)).toHaveText(ADMIN.email)
    await expect(activity.actionOf(row)).toHaveText("Create a source")
    await expect(activity.cell(row, 4)).toHaveText("Done")
    await expect(activity.cell(row, 0).locator("time")).toHaveAttribute("datetime", /Z$/)

    await activity.cell(row, 3).getByRole("link").click()
    await expect(page).toHaveURL(`/sources/view?id=${source.id}`)
  })

  test("shows a refusal of a key, by the key", async ({ page }) => {
    const key = await createKey(page.request)
    const refused = await page.request.post("/api/sources", {
      headers: { Authorization: `Bearer ${key.key}` },
      data: { name: unique("Refused"), verifier: "none" },
    })
    expect(refused.status()).toBe(403)

    await page.goto(`${PATH}?actorType=api_key&result=denied`)
    const activity = activityPage(page)

    await expect(activity.chosen(activity.who)).toHaveText("An API key")
    await expect(activity.chosen(activity.result)).toHaveText("Refused")
    const row = activity.rows.first()
    await expect(activity.cell(row, 1)).toHaveText(`API key ${key.prefix}`)
    await expect(activity.actionOf(row)).toHaveText("Create a source")
    await expect(activity.cell(row, 3)).toHaveText("None")
    await expect(activity.cell(row, 4)).toHaveText("Refused")
  })

  test("is narrowed by its filters, which are in the address", async ({ page }) => {
    await page.goto(PATH)
    const activity = activityPage(page)
    await expect(activity.chosen(activity.result)).toHaveText("Any result")

    await activity.choose(activity.result, "Done")
    await expect(page).toHaveURL(`${PATH}?result=ok`)
    await activity.choose(activity.action, "Create a source")
    await expect(page).toHaveURL(`${PATH}?action=source.create&result=ok`)
    await expect(activity.rows.first()).toBeVisible()
    for (const row of await activity.rows.all()) {
      await expect(activity.actionOf(row)).toHaveText("Create a source")
    }

    await page.reload()
    await expect(activity.chosen(activity.action)).toHaveText("Create a source")
    await expect(activity.chosen(activity.result)).toHaveText("Done")

    await activity.clear.click()
    await expect(page).toHaveURL(PATH)
    await expect(activity.chosen(activity.action)).toHaveText("Any action")
  })

  test("says what the API says about a value of the address that it refuses", async ({ page }) => {
    await page.goto(`${PATH}?result=maybe`)
    const activity = activityPage(page)

    await expect(activity.problem).toContainText(
      "The value of result must be one of ok, denied, error."
    )
    await expect(activity.problem.getByRole("button", { name: "Try again" })).toHaveCount(0)
    await activity.problem.getByRole("button", { name: "Clear filters" }).click()
    await expect(page).toHaveURL(PATH)
    await expect(activity.table).toBeVisible()
  })

  test("goes page by page, the newest first", async ({ page }) => {
    const source = await createSource(page.request)
    for (let change = 0; change < 51; change++) {
      await send(page.request, "PATCH", `/api/sources/${source.id}`, { name: unique("Paged") })
    }
    await page.goto(`${PATH}?action=source.update`)
    const activity = activityPage(page)
    await expect(activity.rows).toHaveCount(50)
    // The 50 newest changes are of this source, and the oldest of its 51 is on the next page.
    await expect(activity.about(source.id)).toHaveCount(50)
    await expect(activity.newer).toBeDisabled()

    await activity.older.click()

    await expect(activity.newer).toBeEnabled()
    await expect(activity.about(source.id)).toHaveCount(1)
    await expect(activity.rows.first()).toContainText("Change a source")

    await activity.newer.click()
    await expect(activity.about(source.id)).toHaveCount(50)
    await expect(activity.newer).toBeDisabled()
  })

  test("fits a phone, with who did it below the action", async ({ page }) => {
    await page.setViewportSize(SMALL_PHONE)
    await page.goto(PATH)
    const activity = activityPage(page)
    const row = activity.rows.first()
    await expect(row).toBeVisible()

    expect(await scrollsSideways(page)).toBe(false)
    await expect(activity.cell(row, 1)).toBeHidden()
    await expect(activity.cell(row, 2).getByText(ADMIN.email)).toBeVisible()
    await expect(activity.cell(row, 4)).toBeInViewport({ ratio: 1 })
    expect(
      await activity.table.evaluate((table) => {
        const box = table.parentElement
        return box ? box.scrollWidth > box.clientWidth : true
      }),
      "the table scrolls sideways"
    ).toBe(false)
  })
})
