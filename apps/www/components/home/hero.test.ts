import { readFileSync } from "node:fs"
import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"

import { Hero } from "./hero"

/*
 * The signature presets under the flight panel show GitHub and Stripe by their logos: the files
 * of their brand kits as they are, in the colors that each allows. GitHub's logo is black or
 * white (github.com/logos), and Stripe's wordmark is slate or blurple on a light ground and white
 * on a dark one (stripe.com/newsroom/brand-assets).
 */

const PUBLIC = new URL("../../public/", import.meta.url)
const html = renderToStaticMarkup(createElement(Hero))
const presets = html.slice(html.indexOf("Signature presets"))

/** The images of the presets, with their attributes. */
const images = [...presets.matchAll(/<img\s[^>]*>/g)].map(([tag]) =>
  Object.fromEntries(
    [...tag.matchAll(/\s([\w-]+)="([^"]*)"/g)].map(([, name, value]) => [name, value])
  )
)

/** Each logo with the color that it has to have in each theme. */
const LOGOS = [
  { name: "GitHub", light: "github-lockup-black.svg", dark: "github-lockup-white.svg" },
  { name: "Stripe", light: "stripe-wordmark-slate.svg", dark: "stripe-wordmark-white.svg" },
]
const COLORS: Record<string, string> = {
  "github-lockup-black.svg": "black",
  "github-lockup-white.svg": "white",
  "stripe-wordmark-slate.svg": "#061B31",
  "stripe-wordmark-white.svg": "white",
}

const svgOf = (file: string) => readFileSync(new URL(`logos/${file}`, PUBLIC), "utf8")

/** The colors that the shapes of an SVG are painted in, without those of its clip paths. */
const paintOf = (svg: string) =>
  new Set(
    [...svg.replace(/<defs>[\s\S]*<\/defs>/, "").matchAll(/<path\s[^>]*fill="([^"]+)"/g)].map(
      ([, c]) => c
    )
  )

describe("the signature presets", () => {
  it("show GitHub and Stripe by their logos, each in its theme, and any other sender by name", () => {
    expect(images.map(({ src, alt }) => [alt, src])).toEqual(
      LOGOS.flatMap(({ name, light, dark }) => [
        [name, `/logos/${light}`],
        [name, `/logos/${dark}`],
      ])
    )
    for (const [i, image] of images.entries()) {
      expect(image.class!.split(" ")).toEqual(
        expect.arrayContaining(i % 2 === 0 ? ["dark:hidden"] : ["hidden", "dark:block"])
      )
    }
    expect(presets).toMatch(/>Any HMAC-SHA256<\/span>/)
  })

  it("have the logos in the colors of their brand kits, one color in a file", () => {
    for (const [file, color] of Object.entries(COLORS)) {
      expect([...paintOf(svgOf(file))], file).toEqual([color])
    }
  })

  it("draw each logo in the size of its file", () => {
    for (const image of images) {
      const file = image.src!.slice("/logos/".length)
      const box = /viewBox="0 0 ([\d.]+) ([\d.]+)"/.exec(svgOf(file))

      expect([image.width, image.height], file).toEqual([box?.[1], box?.[2]])
    }
  })
})
