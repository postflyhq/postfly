import { test as base, expect, type Page } from "@playwright/test"

/** The window of the design's desktop, and that of its phone. */
export const DESKTOP = { width: 1440, height: 900 }
export const PHONE = { width: 390, height: 844 }

/**
 * A test of a page of the site, which asks nothing outside it: no page of the site asks another
 * address for anything, such as Google for its fonts, and the tests send nothing out. A request
 * to another address is refused, and fails the test.
 */
export const test = base.extend<{ outside: string[] }>({
  outside: [
    async ({ page, baseURL }, use) => {
      const outside: string[] = []
      await page.route(
        (url) => url.origin !== new URL(baseURL!).origin,
        (route) => {
          outside.push(route.request().url())
          return route.abort()
        }
      )
      await use(outside)
      expect(outside, "requests to other addresses").toEqual([])
    },
    { auto: true },
  ],
})

export { expect, type Page }

/** Whether the page is wider than its window, so that it scrolls sideways. */
export const scrollsSideways = (page: Page) =>
  page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth)

/** The panel of the hero, around both of its diagrams. */
export const flightPanel = (page: Page) => page.locator("[data-stage=wide]").locator("..")
