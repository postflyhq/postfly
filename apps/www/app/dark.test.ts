import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"

import Home from "./page"

/*
 * The homepage is the design in the light theme, and has the colors of the design's dark
 * sections in the dark one. So a part that has a light color, such as a white ground, a stone
 * border or dark words, has its dark color in the same class list (`dark:`), in the same state
 * (`dark:hover:`). The parts that are dark in both themes, such as the self-hosting section,
 * have no light color. The brand's stripes are orange and black, with the ground of the page in
 * their gaps, and in the dark theme that ground is their black: orange and black stripes of one
 * width, never white. The orange of the buttons is the same in both, and it is that of orange
 * words (`orange-600`).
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

/** The stripes of every striped part of the page, each with its color, start and end. */
const striped = classLists
  .flat()
  .filter((name) => name.includes("repeating-linear-gradient"))
  .map((name) => ({
    dark: name.startsWith("dark:"),
    stripes: [...name.matchAll(/(var\(--color-[a-z]+-\d+\)|transparent)_(\w+)_(\w+)/g)].map(
      ([, color, from, to]) => ({ color: color!, from: from!, to: to! })
    ),
  }))
const colorsOf = (dark: boolean) =>
  striped.filter((part) => part.dark === dark).map(({ stripes }) => stripes.map((s) => s.color))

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

  it("has stripes of orange and black, and the ground in their gaps", () => {
    const brand = [
      "var(--color-orange-500)",
      "transparent",
      "var(--color-stone-900)",
      "transparent",
    ]
    expect(colorsOf(false)).toEqual([brand, brand])
  })

  it("has orange and black stripes of one width in the dark theme, the black of the ground", () => {
    expect(colorsOf(true)).toEqual([
      ["var(--color-orange-500)", "transparent"],
      ["var(--color-orange-500)", "transparent"],
    ])
    expect(striped.map((part) => part.dark)).toEqual([false, true, false, true])
    for (let i = 0; i < striped.length; i += 2) {
      const [light, dark] = [striped[i]!.stripes, striped[i + 1]!.stripes]
      const width = parseInt(light[0]!.to)
      expect(dark).toEqual([
        light[0],
        { color: "transparent", from: `${width}px`, to: `${2 * width}px` },
      ])
    }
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
