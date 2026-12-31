import { readdirSync, readFileSync } from "node:fs"
import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"

import { Hero } from "./hero"

/*
 * The signature presets under the flight panel name the senders that Postfly has a preset for,
 * as the design does. Stripe lets a project that is not its partner write its name, and show no
 * logo of it (stripe.com/legal/marks), so the site has none of its logos.
 */

const PUBLIC = new URL("../../public/", import.meta.url)
const DESIGN = readFileSync(
  new URL("../../../../design/website-reference/index.html", import.meta.url),
  "utf8"
)
const html = renderToStaticMarkup(createElement(Hero))

/** The row of the presets in some markup, from its label to the end of the row. */
function rowOf(markup: string) {
  const row = markup.slice(markup.indexOf(">Signature presets<"))
  return row.slice(0, row.indexOf("</div>"))
}

/** The chips of the row, each with its classes and its text. */
const chipsOf = (markup: string) =>
  [...rowOf(markup).matchAll(/<span class="([^"]*)"[^>]*>([^<]*)<\/span>/g)].map(
    ([, classes, text]) => ({ classes: classes!.split(" "), text })
  )

describe("the signature presets", () => {
  it("name the senders as the design does", () => {
    expect(chipsOf(DESIGN).map(({ text }) => text)).toEqual(["GitHub", "Stripe", "Any HMAC-SHA256"])
    expect(chipsOf(html).map(({ text }) => text)).toEqual(chipsOf(DESIGN).map(({ text }) => text))
  })

  it("are words in the type of code, with no picture", () => {
    for (const { classes, text } of chipsOf(html)) {
      expect(classes, text).toContain("font-mono")
    }
    expect(rowOf(html)).not.toMatch(/<(img|svg|picture)\b/)
  })

  it("leave the site without a logo of Stripe", () => {
    const files = readdirSync(PUBLIC, { recursive: true }).map(String)

    expect(files.filter((file) => /stripe/i.test(file))).toEqual([])
  })
})
