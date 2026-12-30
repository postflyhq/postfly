import { readFileSync } from "node:fs"
import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"

import { GET, generateStaticParams } from "../../app/screenshots/[file]/route"
import { Inspector, SCREENSHOT, SCREENSHOT_ALT } from "./inspector"

/*
 * The Inspector section shows the screenshot of the README, the page of an event in the web UI,
 * in the theme of the site, below its title, which is one line at every width: as large as the
 * other titles where it fits, and smaller where it does not. The site serves the files of the
 * README, and has no copy of them.
 */

const ROOT = new URL("../../../../", import.meta.url)
const THEMES = ["light", "dark"] as const
const fileOf = (theme: string) =>
  readFileSync(new URL(`.github/assets/screenshot-${theme}.png`, ROOT))

/** The width and the height of a PNG, from its header. */
const sizeOf = (png: Buffer) => ({ width: png.readUInt32BE(16), height: png.readUInt32BE(20) })

/** What the route answers for a file. */
const served = (file: string) =>
  GET(new Request(`http://site.test/screenshots/${file}`), { params: Promise.resolve({ file }) })

const html = renderToStaticMarkup(createElement(Inspector))
const images = [...html.matchAll(/<img\s[^>]*>/g)].map(([tag]) => {
  const attributes = Object.fromEntries(
    [...tag.matchAll(/\s([\w-]+)="([^"]*)"/g)].map(([, name, value]) => [name, value])
  )
  return { ...attributes, classes: (attributes.class ?? "").split(" ") }
})

describe("the Inspector section", () => {
  it("has its title alone above the screenshot, on one line", () => {
    const title = /<h2 class="([^"]*)">([^<]*)<\/h2>/.exec(html)

    expect(title?.[2]).toBe("See every attempt. Replay any event.")
    expect(html).not.toMatch(/<(p|ul|li)[\s>]/)
    expect(html).toMatch(/^<section id="inspector" class="[^"]*@container[\s"]/)
    expect(title?.[1]!.split(" ")).toEqual(
      expect.arrayContaining(["whitespace-nowrap", "text-[min(clamp(34px,4vw,52px),5.9cqw)]"])
    )
  })
})

describe("the screenshots of the web UI", () => {
  it("are served as the files of the README, byte for byte", async () => {
    expect(generateStaticParams()).toEqual(THEMES.map((theme) => ({ file: `${theme}.png` })))
    for (const theme of THEMES) {
      const answer = await served(`${theme}.png`)

      expect(answer.headers.get("Content-Type")).toBe("image/png")
      expect(Buffer.from(await answer.arrayBuffer()).equals(fileOf(theme)), theme).toBe(true)
    }
    expect((await served("../screenshot-light.png")).status).toBe(404)
  })

  it("are in the Inspector section, each in its theme, and loaded when they are near", () => {
    expect(images.map(({ src }) => src)).toEqual([
      "/screenshots/light.png",
      "/screenshots/dark.png",
    ])
    expect(images[0]!.classes).toContain("dark:hidden")
    expect(images[1]!.classes).toEqual(expect.arrayContaining(["hidden", "dark:block"]))
    for (const image of images) expect(image).toMatchObject({ loading: "lazy" })
  })

  it("have the size of the files, which are the same size", () => {
    for (const theme of THEMES) expect(sizeOf(fileOf(theme)), theme).toEqual(SCREENSHOT)
    for (const image of images) {
      expect(image).toMatchObject({
        width: String(SCREENSHOT.width),
        height: String(SCREENSHOT.height),
      })
    }
  })

  it("say what they show as the README does", () => {
    const readme = readFileSync(new URL("README.md", ROOT), "utf8")
    const alt = /<img src="\.github\/assets\/screenshot-light\.png"[^>]*\salt="([^"]+)"/.exec(
      readme
    )

    expect(alt?.[1]).toBe(SCREENSHOT_ALT)
    for (const image of images) expect(image.alt).toBe(SCREENSHOT_ALT)
  })
})
