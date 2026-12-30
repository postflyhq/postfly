import { DESKTOP, PHONE, expect, test } from "./support/site"

/*
 * The homepage at the two sizes of the design (design/website-reference/index.html), held to
 * pictures that the maintainer approved, in e2e/screenshots/. Chromium draws text a little
 * differently on every system and with every set of fonts, so the pictures are made and
 * compared in the Docker image of Playwright alone, which `e2e/screenshots.sh` starts, in CI
 * too. The animation stands at its start.
 */
test.skip(!process.env.POSTFLY_SCREENSHOTS, "Compared in the image of Playwright alone.")

const SIZES = [
  ["desktop", DESKTOP],
  ["phone", PHONE],
] as const

for (const [name, viewport] of SIZES) {
  test(`the homepage at ${viewport.width}×${viewport.height} is its picture`, async ({ page }) => {
    await page.setViewportSize(viewport)
    await page.emulateMedia({ colorScheme: "light" })
    await page.goto("/")
    // A picture far below the window loads when it comes near, and this one has the whole page.
    await page.evaluate(async () => {
      const images = [...document.images]
      for (const image of images) image.loading = "eager"
      await Promise.all(images.map((image) => image.decode().catch(() => undefined)))
      await document.fonts.ready
    })

    await expect(page).toHaveScreenshot(`home-${name}.png`, { fullPage: true })
  })
}
