import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"

import { baseOptions } from "@/lib/layout.shared"
import { THEME } from "@/lib/theme"

import { Header } from "./header"

/*
 * The site has one theme switch: a button of the header, above the homepage and the docs, which
 * a click turns from light to dark or back.
 */

const html = renderToStaticMarkup(createElement(Header))
const switches = [...html.matchAll(/<button[^>]*\saria-label="Dark theme"[^>]*>/g)].map(
  ([tag]) => tag
)
/** The tags that the switch is in, from the header down. */
const around = (() => {
  const before = html.slice(0, html.indexOf(switches[0] ?? "\0"))
  const open: string[] = []
  for (const [tag, closing, name] of before.matchAll(/<(\/?)(\w+)\b[^>]*>/g)) {
    if (tag.endsWith("/>") || ["img", "input", "link", "meta"].includes(name!)) continue
    if (closing) open.pop()
    else open.push(tag)
  }
  return open
})()

describe("the theme switch", () => {
  it("is one button of the header", () => {
    expect(switches).toHaveLength(1)
    expect(switches[0]).toContain('type="button"')
    expect(around[0]).toMatch(/^<header\b/)
  })

  // Up to 960 pixels wide the links and the other buttons are in the menu. The switch is not.
  it("is there at every width, and not in the menu of a phone", () => {
    for (const tag of [...around, switches[0]!]) {
      expect(tag).not.toMatch(/\s(hidden(="")?|id="mobile-menu")[\s>]/)
      expect(tag).not.toMatch(/class="[^"]*(?<![\w:-])(upto-960:)?hidden[\s"]/)
    }
  })

  // The page as it is built knows no reader. The browser says whether the site is dark.
  it("says whether it is pressed only in the browser", () => {
    expect(switches[0]).not.toContain("aria-pressed")
  })

  it("leaves the theme to the system until the reader clicks, and to no key", () => {
    expect(THEME).toEqual({ hotKey: false })
  })

  it("is the only one: the layout of the docs has none of its own", () => {
    expect(baseOptions().themeSwitch).toEqual({ enabled: false })
  })
})
