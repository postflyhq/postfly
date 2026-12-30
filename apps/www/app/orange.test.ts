import { readFileSync } from "node:fs"
import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"

import Home from "./page"

/*
 * The orange of words is the orange of the primary buttons, in both themes: on the homepage and
 * in the docs, where it is the primary color of Fumadocs. The pictures on the homepage, the
 * flight panel and the page of the web UI, have the colors of what they are pictures of, and
 * the code has colors of its own.
 */

const ORANGE = "orange-600"
const html = renderToStaticMarkup(createElement(Home))
const CSS = readFileSync(new URL("global.css", import.meta.url), "utf8")

/** A part that has colors of its own: a picture, or code. */
const ownColors = (tag: string, name: string) =>
  name === "pre" || /\sdata-stage="/.test(tag) || /\sclass="[^"]*\bshadow-inspector\b/.test(tag)

/** The orange text colors of the page, outside the parts that have colors of their own. */
function orangeWords(markup: string) {
  const found: string[] = []
  const inOwn: boolean[] = [false]
  for (const [tag, closing, name] of markup.matchAll(/<(\/?)(\w+)\b[^>]*>/g)) {
    if (closing) {
      inOwn.pop()
      continue
    }
    const own = inOwn.at(-1)! || ownColors(tag, name!)
    if (!own) {
      const classes = /\sclass="([^"]*)"/.exec(tag)?.[1] ?? ""
      found.push(...(classes.match(/(?<![\w-])([\w-]+:)*text-orange-\d+/g) ?? []))
    }
    if (!tag.endsWith("/>") && !["img", "input", "link", "meta"].includes(name!)) inOwn.push(own)
  }
  return found
}

describe("the orange of words", () => {
  it("is the orange of the primary buttons", () => {
    expect(html).toMatch(new RegExp(`class="[^"]*\\bbg-${ORANGE} text-white\\b[^"]*">Get started`))
  })

  it("is that orange everywhere on the homepage, in both themes", () => {
    const words = orangeWords(html)

    expect(words.length).toBeGreaterThan(10)
    expect([...new Set(words)]).toEqual([`text-${ORANGE}`])
  })

  it("leaves the pictures and the code their colors", () => {
    expect(
      orangeWords('<div data-stage="wide"><span class="text-orange-700">x</span></div>')
    ).toEqual([])
    expect(orangeWords('<pre><span class="text-orange-400">$</span></pre>')).toEqual([])
    expect(orangeWords('<p class="dark:text-orange-400 text-orange-600">x</p>')).toEqual([
      "dark:text-orange-400",
      "text-orange-600",
    ])
  })

  it("is the primary color of the docs, in both themes", () => {
    const primaries = [...CSS.matchAll(/--color-fd-primary:\s*([^;]+);/g)].map(([, value]) => value)

    expect(primaries).toEqual([`var(--color-${ORANGE})`, `var(--color-${ORANGE})`])
  })
})
