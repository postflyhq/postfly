import { QUICKSTART } from "../lib/links"
import { DESCRIPTION } from "../lib/site"
import {
  DESKTOP,
  PHONE,
  expect,
  flightPanel,
  scrollsSideways,
  test,
  type Page,
} from "./support/site"

/** The parts of the first screen of the homepage, from the headline to the panel. */
const firstScreen = (page: Page) => {
  const headline = page.getByRole("heading", {
    level: 1,
    name: "A safe landing for every webhook.",
  })
  const hero = page.getByRole("main").locator("section", { has: headline })
  return [
    headline,
    hero.getByText(DESCRIPTION),
    hero.getByRole("link", { name: "Get started" }),
    hero.getByRole("link", { name: "View on GitHub" }),
    flightPanel(page),
  ]
}

test.describe("the first screen at 1440×900", () => {
  test.use({ viewport: DESKTOP })

  test("has the headline, the subheading, the buttons and the whole panel", async ({ page }) => {
    await page.goto("/")

    for (const part of firstScreen(page)) await expect(part).toBeInViewport({ ratio: 1 })
    const panel = await flightPanel(page).boundingBox()
    expect(panel!.y + panel!.height).toBeLessThanOrEqual(DESKTOP.height)
  })
})

test.describe("the page", () => {
  for (const width of [360, 390, 640, 641, 760, 761, 800, 960, 961, 1024, 1440, 1920]) {
    test(`does not scroll sideways ${width} pixels wide`, async ({ page }) => {
      await page.setViewportSize({ width, height: 844 })
      await page.goto("/")

      expect(await scrollsSideways(page)).toBe(false)
    })
  }

  for (const path of ["/docs", "/docs/quickstart", "/docs/api"]) {
    test(`${path} does not scroll sideways on a phone`, async ({ page }) => {
      await page.setViewportSize(PHONE)
      await page.goto(path)

      expect(await scrollsSideways(page)).toBe(false)
    })
  }
})

test.describe("the menu of a phone", () => {
  test.use({ viewport: PHONE })

  const menu = (page: Page) => page.getByRole("banner").getByRole("button", { name: "Menu" })
  const panel = (page: Page) => page.getByRole("navigation", { name: "Mobile" })

  test("is a button of 44 by 44 pixels in the place of the links", async ({ page }) => {
    await page.goto("/")

    await expect(page.getByRole("navigation", { name: "Main" })).toBeHidden()
    const box = await menu(page).boundingBox()
    expect([box!.width, box!.height]).toEqual([44, 44])
    await expect(menu(page)).toHaveAttribute("aria-expanded", "false")
    await expect(panel(page)).toBeHidden()
  })

  test("opens and closes with a click", async ({ page }) => {
    await page.goto("/")

    await menu(page).click()
    await expect(menu(page)).toHaveAttribute("aria-expanded", "true")
    for (const name of ["How it works", "Features", "Self-hosting", "FAQ", "Docs"]) {
      await expect(panel(page).getByRole("link", { name, exact: true })).toBeVisible()
    }
    await expect(panel(page).getByRole("link", { name: "Star on GitHub" })).toBeVisible()
    await expect(panel(page).getByRole("link", { name: "Get started" })).toBeVisible()

    await menu(page).click()
    await expect(menu(page)).toHaveAttribute("aria-expanded", "false")
    await expect(panel(page)).toBeHidden()
  })

  test("closes when a link of it is tapped", async ({ page }) => {
    await page.goto("/")
    await menu(page).click()

    await panel(page).getByRole("link", { name: "FAQ" }).click()

    await expect(page).toHaveURL(/\/#faq$/)
    await expect(menu(page)).toHaveAttribute("aria-expanded", "false")
    await expect(panel(page)).toBeHidden()
  })

  test("works with the keyboard", async ({ page }) => {
    await page.goto("/")
    await menu(page).focus()

    await page.keyboard.press("Enter")
    await expect(menu(page)).toHaveAttribute("aria-expanded", "true")
    await page.keyboard.press("Tab")
    await expect(panel(page).getByRole("link", { name: "How it works" })).toBeFocused()

    await page.keyboard.press("Escape")
    await expect(panel(page)).toBeHidden()
    await expect(menu(page)).toBeFocused()

    await page.keyboard.press("Space")
    await expect(menu(page)).toHaveAttribute("aria-expanded", "true")
  })

  test("is not there on a desktop, which has the links", async ({ page }) => {
    await page.setViewportSize(DESKTOP)
    await page.goto("/")

    await expect(menu(page)).toBeHidden()
    await expect(page.getByRole("navigation", { name: "Main" })).toBeVisible()
  })
})

test.describe("the panel", () => {
  const stage = (page: Page, which: "wide" | "narrow") => page.locator(`[data-stage=${which}]`)

  test("has the diagram across above 760 pixels, and downwards up to 760", async ({ page }) => {
    await page.setViewportSize({ width: 761, height: 900 })
    await page.goto("/")
    await expect(stage(page, "wide")).toBeVisible()
    await expect(stage(page, "narrow")).toBeHidden()

    await page.setViewportSize({ width: 760, height: 900 })
    await expect(stage(page, "narrow")).toBeVisible()
    await expect(stage(page, "wide")).toBeHidden()
  })

  test("shows the senders, Postfly and the services on a phone without scrolling sideways", async ({
    page,
  }) => {
    await page.setViewportSize(PHONE)
    await page.goto("/")
    const narrow = stage(page, "narrow")

    const parts = [
      ["Senders", "Stripe", "GitHub", "HMAC", "Unknown"],
      ["Verify signature", "Store in Postgres", "Route and filter", "Deliver and retry"],
      ["billing", "ledger", "ci-runner", "slack", "Your services"],
    ].flat()
    const boxes = [
      ...parts.map((part) => [part, narrow.getByText(part, { exact: true })] as const),
      ["the logo", narrow.locator("img[alt=Postfly]").locator("visible=true")] as const,
    ]
    for (const [part, locator] of boxes) {
      const box = await locator.boundingBox()
      expect(box, part).not.toBeNull()
      expect(box!.x, part).toBeGreaterThanOrEqual(0)
      expect(box!.x + box!.width, part).toBeLessThanOrEqual(PHONE.width)
    }
    expect(await narrow.evaluate((box) => box.scrollWidth > box.clientWidth)).toBe(false)
  })

  test("moves on one loop of 8 seconds", async ({ page }) => {
    await page.setViewportSize(DESKTOP)
    await page.goto("/")

    const loops = await flightPanel(page).evaluate((panel) =>
      panel
        .getAnimations({ subtree: true })
        .map((animation) => animation.effect!.getTiming())
        .map(({ duration, iterations }) => `${String(duration)} ms, ${iterations} times`)
    )
    expect(loops.length).toBeGreaterThan(10)
    // The dot beside the title of the panel pulses on a loop of its own.
    expect(new Set(loops)).toEqual(new Set(["8000 ms, Infinity times", "1600 ms, Infinity times"]))
  })

  for (const viewport of [DESKTOP, PHONE]) {
    test(`stands still ${viewport.width} pixels wide for whoever asks for less motion`, async ({
      page,
    }) => {
      await page.setViewportSize(viewport)
      await page.goto("/")
      const moving = () => page.evaluate(() => document.getAnimations().length)
      expect(await moving(), "what moves without the setting").toBeGreaterThan(0)

      await page.emulateMedia({ reducedMotion: "reduce" })
      await page.reload()

      expect(await moving()).toBe(0)
    })
  }
})

test.describe("the copy button of the quickstart", () => {
  test.use({ permissions: ["clipboard-read", "clipboard-write"] })

  test("copies the two commands with the keyboard and says so for 1.6 seconds", async ({
    page,
  }) => {
    await page.clock.install()
    await page.goto("/")
    // The time stands still from here on, and moves by what the test says alone.
    await page.clock.pauseAt(await page.evaluate(() => Date.now() + 1000))
    await page.evaluate(() => navigator.clipboard.writeText("something else"))
    const button = page.getByRole("button", { name: "Copy the install commands" })

    await button.focus()
    await page.keyboard.press("Enter")

    await expect(button).toHaveText("Copied")
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(QUICKSTART.join("\n"))
    await page.clock.runFor(1599)
    await expect(button).toHaveText("Copied")
    await page.clock.runFor(1)
    await expect(button).toHaveText("Copy")
  })
})

test.describe("the theme switch", () => {
  const toggle = (page: Page) =>
    page.getByRole("banner").getByRole("button", { name: "Dark theme" })
  const dark = (page: Page) =>
    page.evaluate(() => document.documentElement.classList.contains("dark"))

  test("starts with the theme of the system", async ({ page }) => {
    for (const colorScheme of ["light", "dark"] as const) {
      await page.emulateMedia({ colorScheme })
      await page.goto("/")

      await expect(toggle(page)).toHaveAttribute("aria-pressed", String(colorScheme === "dark"))
      expect(await dark(page)).toBe(colorScheme === "dark")
    }
  })

  test("turns the theme from light to dark and back, and keeps it", async ({ page }) => {
    await page.emulateMedia({ colorScheme: "light" })
    await page.goto("/")

    await toggle(page).click()
    await expect(toggle(page)).toHaveAttribute("aria-pressed", "true")
    expect(await dark(page)).toBe(true)
    await page.goto("/docs/quickstart")
    await expect(toggle(page)).toHaveAttribute("aria-pressed", "true")
    expect(await dark(page)).toBe(true)

    await toggle(page).click()
    await expect(toggle(page)).toHaveAttribute("aria-pressed", "false")
    await page.reload()
    await expect(toggle(page)).toHaveAttribute("aria-pressed", "false")
    expect(await dark(page)).toBe(false)
  })

  test("is in the header on a phone, beside the menu", async ({ page }) => {
    await page.setViewportSize(PHONE)
    await page.goto("/")

    await expect(toggle(page)).toBeVisible()
    await expect(page.getByRole("button", { name: "Dark theme" })).toHaveCount(1)
  })
})

test.describe("the logo", () => {
  const logo = (page: Page) => page.getByRole("banner").getByRole("link", { name: "Postfly" })

  test("scrolls the homepage to the very top, without a section in the address", async ({
    page,
  }) => {
    await page.goto("/#faq")
    await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(1000)

    await logo(page).click()

    await expect(page).toHaveURL(/\/$/)
    await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(0)
    await page.goBack()
    await expect(page).toHaveURL(/\/#faq$/)
  })

  test("leads to the homepage from the docs", async ({ page }) => {
    await page.goto("/docs/quickstart")

    await logo(page).click()

    await expect(page).toHaveURL(/127\.0\.0\.1:\d+\/$/)
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(
      "A safe landing for every webhook."
    )
    expect(await page.evaluate(() => window.scrollY)).toBe(0)
  })
})
