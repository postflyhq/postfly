import { readFileSync } from "node:fs"
import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"

import { FlightPanel } from "./flight-panel"

/*
 * The panel moves as the design does: each packet on its path, each flash in its color, and
 * each at its second of the loop. The design is the source of truth, so the test reads it.
 */

const DESIGN = readFileSync(
  new URL("../../../../design/website-reference/index.html", import.meta.url),
  "utf8"
)

/** The tones of the design, by the color that it gives each. */
const TONES: Record<string, string> = {
  "#F97316": "verified",
  "#EF4444": "forged",
  "#10B981": "delivered",
  "#F59E0B": "retrying",
}

type Moment = string

const seconds = (style: string) => {
  const delay = /animation-delay:\s*([\d.]+)s/.exec(style)?.[1]
  if (delay === undefined) throw new Error(`No delay in ${style}`)
  return Number(delay).toFixed(1)
}

const attribute = (tag: string, name: string) =>
  new RegExp(`\\s${name}="([^"]*)"`).exec(tag)?.[1] ?? ""

/** What moves in a stage of the design, one line for each part, in the order of the page. */
function designMoments(stage: string): Moment[] {
  const parts = stage.matchAll(/<(?:path|span|div)\b[^>]*?\sclass="(pk|hit|pop)"[^>]*>([^<]*)/g)
  return [...parts].map(([tag, kind, text]) => {
    const style = attribute(tag, "style")
    if (kind === "pk") {
      const tone = TONES[/stroke:(#[0-9A-F]{6})/.exec(style)?.[1] ?? ""]
      const length = /--l:(\d+)px/.exec(style)?.[1]
      return `packet ${tone} ${attribute(tag, "d")} ${length}px at ${seconds(style)}`
    }
    if (kind === "pop") return `pop "${text}" at ${seconds(style)}`
    if (text) return `label "${text}" at ${seconds(style)}`
    const tone = TONES[/inset 0 0 0 1\.5px (#[0-9A-F]{6})/.exec(style)?.[1] ?? ""]
    return `hit ${tone} at ${seconds(style)}`
  })
}

/** The same of a stage of the panel. */
function panelMoments(stage: string): Moment[] {
  const parts = stage.matchAll(/<(?:path|span|div)\b[^>]*?\sclass="(flight-[^"]*)"[^>]*>([^<]*)/g)
  return [...parts].flatMap(([tag, classes, text]) => {
    const style = attribute(tag, "style")
    const names = classes!.split(" ")
    if (names.includes("flight-packet")) {
      const tone = names.includes("flight-packet-forged") ? "forged" : "verified"
      const length = /--l:\s*(\d+)px/.exec(style)?.[1]
      return [`packet ${tone} ${attribute(tag, "d")} ${length}px at ${seconds(style)}`]
    }
    if (names.includes("flight-pop")) return [`pop "${text}" at ${seconds(style)}`]
    if (names.includes("flight-hit")) {
      if (text) return [`label "${text}" at ${seconds(style)}`]
      const tone = names.find((name) => name.startsWith("flight-hit-"))?.slice(11)
      return [`hit ${tone} at ${seconds(style)}`]
    }
    return []
  })
}

/** The two stages of a page, each from where it starts to where the next part starts. */
function stages(html: string, wide: string, narrow: string, end?: string) {
  const start = html.indexOf(wide)
  const middle = html.indexOf(narrow, start)
  const stop = end === undefined ? html.length : html.indexOf(end, middle)
  if (start < 0 || middle < start || stop < middle) throw new Error("A stage is missing.")
  return { wide: html.slice(start, middle), narrow: html.slice(middle, stop) }
}

const design = stages(DESIGN, 'class="only-wide"', 'class="only-narrow"', "</section>")
const panel = stages(
  renderToStaticMarkup(createElement(FlightPanel)),
  'data-stage="wide"',
  'data-stage="narrow"'
)

describe("the flight panel", () => {
  it("finds what moves in the design", () => {
    expect(designMoments(design.wide)).toHaveLength(34)
    expect(designMoments(design.narrow)).toHaveLength(33)
    expect(designMoments(design.wide)).toContain(
      "packet forged M 232 284 C 340.0 284, 340.0 250, 448 250 220px at 3.6"
    )
  })

  it("moves on the wide stage as the design does", () => {
    expect(panelMoments(panel.wide)).toEqual(designMoments(design.wide))
  })

  it("moves on the narrow stage as the design does", () => {
    expect(panelMoments(panel.narrow)).toEqual(designMoments(design.narrow))
  })
})

/*
 * In the dark theme the panel has the colors of the dark diagram of the README, which is the
 * light one in other colors (DocsLinksTests). Each flash of the dark diagram has its tone by
 * the flash in its place in the light one.
 */

const ASSETS = new URL("../../../../.github/assets/", import.meta.url)
const LIGHT_DIAGRAM = readFileSync(new URL("postfly-flow.svg", ASSETS), "utf8")
const DARK_DIAGRAM = readFileSync(new URL("postfly-flow-dark.svg", ASSETS), "utf8")
const CSS = readFileSync(new URL("../../app/global.css", import.meta.url), "utf8")

/** The colors of the theme in global.css, by name (`orange-500`). */
const TOKENS = Object.fromEntries(
  [...CSS.matchAll(/--color-([\w-]+):\s*(#[0-9a-f]{6});/g)].map(([, name, hex]) => [name, hex])
)

/** A color as red, green, blue and alpha, from `#F97316` or `rgba(249,115,22,.16)`. */
function rgba(color: string, alpha = 1): number[] {
  const hex = /^#([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(color)
  if (hex) return [...hex.slice(1).map((part) => parseInt(part, 16)), alpha]
  const parts = /^rgba\((\d+),(\d+),(\d+),([\d.]+)\)$/.exec(color)
  if (!parts) throw new Error(`Not a color: ${color}`)
  return parts.slice(1).map(Number)
}

/** The fill and the line of every flash of a diagram, in its order. */
const flashesOf = (svg: string) =>
  [...svg.matchAll(/<rect class="hit"[^>]*\sfill="([^"]+)" stroke="([^"]+)"/g)].map(
    ([, fill, stroke]) => ({ fill: rgba(fill!), stroke: rgba(stroke!) })
  )

/** What a rule of global.css sets, such as `.dark .flight-hit-delivered`. */
function rule(selector: string) {
  const escaped = selector.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")
  return new RegExp(`^\\s*${escaped} \\{([^}]*)\\}`, "m").exec(CSS)?.[1] ?? ""
}

/** The ground and the line of a flash of the panel in the dark theme. */
function darkFlash(tone: string) {
  const ground = /background: --alpha\(var\(--color-([\w-]+)\) \/ (\d+)%\)/.exec(
    rule(`.dark .flight-hit-${tone}`)
  )
  const line = /box-shadow: inset 0 0 0 1\.5px var\(--color-([\w-]+)\)/
  const lineColor = (line.exec(rule(`.dark .flight-hit-${tone}`)) ??
    line.exec(rule(`.flight-hit-${tone}`)))?.[1]
  if (!ground || !lineColor) throw new Error(`No dark flash for ${tone}`)
  return {
    fill: rgba(TOKENS[ground[1]!]!, Number(ground[2]) / 100),
    stroke: rgba(TOKENS[lineColor]!),
  }
}

describe("the flight panel in the dark theme", () => {
  const light = flashesOf(LIGHT_DIAGRAM)
  const dark = flashesOf(DARK_DIAGRAM)

  it("finds the flashes of the dark diagram", () => {
    expect(dark).toHaveLength(23)
    expect(light).toHaveLength(dark.length)
  })

  it("flashes in the colors of the dark diagram", () => {
    for (const [index, flash] of dark.entries()) {
      const hex = LIGHT_DIAGRAM.match(/<rect class="hit"[^>]*\sstroke="(#[0-9A-F]{6})"/g)![index]!
      const tone = TONES[/stroke="(#[0-9A-F]{6})"/.exec(hex)![1]!]!

      expect(darkFlash(tone), `${tone}, flash ${index + 1}`).toEqual(flash)
    }
  })

  it("has the dots and the retrying words of the dark diagram", () => {
    const dots = /<pattern id="dots"[^>]*><circle [^>]*fill="(#[0-9A-F]{6})"/.exec(DARK_DIAGRAM)
    const retrying = /<rect [^>]*fill="(#[0-9A-F]{6})"\/><text [^>]*>503 · retrying</.exec(
      DARK_DIAGRAM
    )
    const html = renderToStaticMarkup(createElement(FlightPanel))

    expect(TOKENS["dot-dark"]?.toUpperCase()).toBe(dots?.[1])
    expect(TOKENS["amber-tint-dark"]?.toUpperCase()).toBe(retrying?.[1])
    expect(html).toContain("dark:bg-[radial-gradient(var(--color-dot-dark)")
    expect(html).toContain("dark:bg-amber-tint-dark")
  })
})
