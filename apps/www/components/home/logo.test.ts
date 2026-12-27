import { readdirSync, readFileSync } from "node:fs"
import { describe, expect, it } from "vitest"

/*
 * The website shows the logo files of brand/ as they are, like the web app does
 * (apps/web/components/logo.test.ts, which also holds brand/ itself to its colors).
 */

const WWW = new URL("../../", import.meta.url)
const BRAND = new URL("../../brand/", WWW)
const SERVED = new URL("public/brand/", WWW)
const HOME = new URL("components/home/", WWW)

const bytes = (folder: URL, file: string) => readFileSync(new URL(file, folder))
/** Without what the system puts into a folder by itself, such as `.DS_Store`. */
const filesOf = (folder: URL) =>
  readdirSync(folder)
    .filter((name) => !name.startsWith("."))
    .sort()

/** Every picture of the homepage that is a file of `/brand/`, with the file of its component. */
const images = filesOf(HOME)
  .filter((file) => file.endsWith(".tsx"))
  .flatMap((file) =>
    [...readFileSync(new URL(file, HOME), "utf8").matchAll(/<img\s[^>]*src="\/brand\/[^>]*>/g)].map(
      ([image]) => ({ file, image })
    )
  )

describe("the website", () => {
  it("serves the logos and the mark of brand/ byte for byte", () => {
    const served = filesOf(SERVED)

    expect(served).toEqual(["postfly-logo-dark.svg", "postfly-logo-light.svg", "postfly-mark.svg"])
    for (const file of served) {
      expect(bytes(SERVED, file).equals(bytes(BRAND, file)), file).toBe(true)
    }
  })

  it("has the mark and the icons of brand/ as its own icons", () => {
    const icons = {
      "icon.svg": "postfly-mark.svg",
      "favicon.ico": "favicon.ico",
      "apple-icon.png": "apple-icon.png",
    }

    for (const [icon, source] of Object.entries(icons)) {
      expect(bytes(new URL("app/", WWW), icon).equals(bytes(BRAND, source)), icon).toBe(true)
    }
  })

  it("shows only files that it serves, each named for who cannot see it", () => {
    expect(images.length).toBeGreaterThan(0)
    for (const { file, image } of images) {
      const shown = /src="\/brand\/([^"]+)"/.exec(image)?.[1]

      expect(filesOf(SERVED), file).toContain(shown)
      expect(image, file).toMatch(/\salt="Postfly[^"]*"/)
    }
  })

  // The homepage is light. The docs can be dark, and their header has the logo for a dark
  // background there, which shows its wordmark in light.
  it("shows the logo for each theme in the header, each where the other is hidden", () => {
    const header = images.filter(({ file }) => file === "header.tsx").map(({ image }) => image)

    expect(header.map((image) => /src="\/brand\/([^"]+)"/.exec(image)?.[1])).toEqual([
      "postfly-logo-light.svg",
      "postfly-logo-dark.svg",
    ])
    expect(header[0]).toContain("dark:hidden")
    expect(header[1]).toMatch(/"hidden [^"]*dark:block/)
  })
})
