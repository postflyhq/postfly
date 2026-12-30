import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"

import Home from "./page"

/*
 * The homepage is the design in the light theme, and has the colors of the design's dark
 * sections in the dark one. So a part that has a light color, such as a white ground, a stone
 * border or dark words, has its dark color in the same class list (`dark:`), in the same state
 * (`dark:hover:`). The parts that are dark in both themes, such as the self-hosting section,
 * have no light color. The brand's stripes are the same in both, and so is the orange of the
 * buttons, which is that of orange words too (`orange-600`).
 */

/** A class that gives a part a light color, and the start of the class with its dark one. */
const LIGHT: [RegExp, string][] = [
  [/^bg-(white|stone-(50|100|200)|orange-100|amber-tint)(\/\d+)?$/, "bg-"],
  [/^bg-\[radial-gradient\(var\(--color-stone-200\)/, "bg-["],
  [/^border-(stone-(200|300)|orange-300)(\/\d+)?$/, "border-"],
  [/^text-(stone-(600|700|800|900)|orange-700|red-600|amber-800)$/, "text-"],
  [/^stroke-stone-300$/, "stroke-"],
]

const html = renderToStaticMarkup(createElement(Home))
const classLists = [...html.matchAll(/\sclass="([^"]*)"/g)].map(([, list]) => list!.split(/\s+/))

/** The light colors of the page that have no dark one, each with its class list. */
function withoutDark(lists: string[][]) {
  const missing: string[] = []
  let light = 0
  for (const list of lists) {
    for (const name of list) {
      const variant = name.slice(0, name.lastIndexOf(":") + 1)
      if (variant.split(":").includes("dark")) continue
      const utility = name.slice(variant.length)
      for (const [color, property] of LIGHT) {
        if (!color.test(utility)) continue
        light++
        if (!list.some((other) => other.startsWith(`dark:${variant}${property}`))) {
          missing.push(`${name} in "${list.join(" ")}"`)
        }
      }
    }
  }
  return { light, missing }
}

describe("the homepage in the dark theme", () => {
  it("finds the light colors of the page", () => {
    expect(withoutDark(classLists).light).toBeGreaterThan(60)
  })

  it("has a dark color for every light one", () => {
    expect(withoutDark(classLists).missing).toEqual([])
  })

  it("tells a light color without its dark one", () => {
    expect(withoutDark([["border", "border-stone-200", "bg-white", "dark:bg-stone-900"]])).toEqual({
      light: 2,
      missing: ['border-stone-200 in "border border-stone-200 bg-white dark:bg-stone-900"'],
    })
    expect(withoutDark([["hover:text-stone-900", "dark:text-stone-50"]]).missing).toHaveLength(1)
    expect(withoutDark([["hover:text-stone-900", "dark:hover:text-stone-50"]]).missing).toEqual([])
  })
})
