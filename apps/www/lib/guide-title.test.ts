import type { Heading, Paragraph, Root } from "mdast"
import { describe, expect, test } from "vitest"

import { remarkGuideTitle } from "./guide-title"

const heading = (depth: Heading["depth"], text: string): Heading => ({
  type: "heading",
  depth,
  children: [{ type: "text", value: text }],
})
const paragraph = (text: string): Paragraph => ({
  type: "paragraph",
  children: [{ type: "text", value: text }],
})

/** What is left of a guide, as the plugin hands it on. */
function afterTitle(...children: Root["children"]): Root["children"] {
  const tree: Root = { type: "root", children }
  remarkGuideTitle()(tree)
  return tree.children
}

describe("the heading of a guide", () => {
  test("is left out when it is the title, as the guide starts", () => {
    expect(afterTitle(heading(1, "Deliveries"), paragraph("A delivery is ..."))).toEqual([
      paragraph("A delivery is ..."),
    ])
  })

  test("stays when the guide starts with something else", () => {
    const children = [paragraph("A delivery is ..."), heading(1, "Deliveries")]

    expect(afterTitle(...children)).toEqual(children)
  })

  test("stays when it is a section", () => {
    const children = [heading(2, "Sending again"), paragraph("A replay ...")]

    expect(afterTitle(...children)).toEqual(children)
  })

  test("takes nothing of an empty guide", () => {
    expect(afterTitle()).toEqual([])
  })
})
