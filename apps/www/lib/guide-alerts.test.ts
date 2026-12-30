import { readFileSync } from "node:fs"

import type { Blockquote, Emphasis, ListItem, Paragraph, Root, Text } from "mdast"
import { describe, expect, test } from "vitest"

import { ALERTS, remarkGuideAlerts } from "./guide-alerts"

const paragraph = (...children: Paragraph["children"]): Paragraph => ({
  type: "paragraph",
  children,
})
const text = (value: string): Text => ({ type: "text", value })
const quote = (...children: Blockquote["children"]): Blockquote => ({
  type: "blockquote",
  children,
})

/** What the plugin makes of a guide that has these parts. */
function rewritten(...children: Root["children"]) {
  const tree: Root = { type: "root", children }
  remarkGuideAlerts()(tree)
  return tree.children
}

const callout = (type: string, title: string, children: unknown[]) => ({
  type: "mdxJsxFlowElement",
  name: "Callout",
  attributes: [
    { type: "mdxJsxAttribute", name: "type", value: type },
    { type: "mdxJsxAttribute", name: "title", value: title },
  ],
  children,
})

describe("an alert of a guide", () => {
  test.each(Object.entries(ALERTS))("[!%s] is a callout with GitHub's title", (kind, alert) => {
    expect(rewritten(quote(paragraph(text(`[!${kind}]\nComing in the next release.`))))).toEqual([
      callout(alert.type, alert.title, [paragraph(text("Coming in the next release."))]),
    ])
  })

  test("keeps the words, the parts of its line and the paragraphs after its first line", () => {
    const emphasis: Emphasis = { type: "emphasis", children: [text("filters")] }
    const after = paragraph(text("Until then, the release before it is the one in the image."))

    expect(
      rewritten(quote(paragraph(text("[!NOTE]\nThe "), emphasis, text(" are coming.")), after))
    ).toEqual([
      callout("info", "Note", [paragraph(text("The "), emphasis, text(" are coming.")), after]),
    ])
  })

  test("leaves out a first line that has the word of the alert alone", () => {
    const words = paragraph(text("Coming in the next release."))

    expect(rewritten(quote(paragraph(text("[!WARNING]")), words))).toEqual([
      callout("warning", "Warning", [words]),
    ])
  })

  test("is a callout also inside a list", () => {
    const item: ListItem = {
      type: "listItem",
      children: [quote(paragraph(text("[!TIP]\nA tip.")))],
    }
    const [list] = rewritten({ type: "list", children: [item] })

    expect(list).toEqual({
      type: "list",
      children: [{ ...item, children: [callout("idea", "Tip", [paragraph(text("A tip."))])] }],
    })
  })

  test.each([
    "A quote.",
    "[!note]\nGitHub takes capitals alone.",
    "[!SOMETHING]\nAn alert that GitHub does not know.",
    "Some words, then [!NOTE]",
  ])("is a quote otherwise: %j", (words) => {
    const plain = quote(paragraph(text(words)))

    expect(rewritten(plain)).toEqual([plain])
  })

  test("is a callout when the guides are compiled", () => {
    const compiled = readFileSync(new URL("source.ts", import.meta.url), "utf8")

    expect(compiled).toMatch(/remarkPlugins: \(plugins\) => \[[^\]]*\bremarkGuideAlerts\b/)
  })
})
