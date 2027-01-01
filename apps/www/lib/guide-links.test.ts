import { readdirSync, readFileSync } from "node:fs"

import type { Definition, Link, List, Paragraph, Root } from "mdast"
import { loader } from "fumadocs-core/source"
import { describe, expect, test } from "vitest"

import { fromHere, remarkGuideLinks } from "./guide-links"

const DOCS = new URL("../../../docs/", import.meta.url)
const GUIDES = readdirSync(DOCS, { recursive: true })
  .map(String)
  .filter((file) => file.endsWith(".md"))

const link = (url: string): Link => ({
  type: "link",
  url,
  children: [{ type: "text", value: url }],
})
const paragraph = (...children: Paragraph["children"]): Paragraph => ({
  type: "paragraph",
  children,
})

describe("a link of a guide", () => {
  test.each(["deliveries.md", "deliveries.md#sending-again", "images/flow.svg"])(
    "to a file beside it starts from there: %s",
    (url) => {
      expect(fromHere(url)).toBe(`./${url}`)
    }
  )

  test.each([
    "./deliveries.md",
    "../SECURITY.md",
    "/docs/quickstart",
    "#sending-again",
    "https://github.com/postflyhq/postfly/blob/main/SECURITY.md",
    "http://localhost:8080",
    "mailto:security@example.test",
    "",
  ])("stays as it is otherwise: %s", (url) => {
    expect(fromHere(url)).toBe(url)
  })

  test("is written so wherever it is, in a list or as a reference", () => {
    const list: List = {
      type: "list",
      children: [{ type: "listItem", children: [paragraph(link("retries.md"))] }],
    }
    const reference: Definition = { type: "definition", identifier: "f", url: "filters.md" }
    const tree: Root = {
      type: "root",
      children: [paragraph(link("api.md#errors")), list, reference],
    }

    remarkGuideLinks()(tree)

    expect(JSON.stringify(tree)).toContain('"url":"./api.md#errors"')
    expect(JSON.stringify(tree)).toContain('"url":"./retries.md"')
    expect(JSON.stringify(tree)).toContain('"url":"./filters.md"')
  })
})

/*
 * Fumadocs leads a link to its page by the files of the source. A source of the guides as files,
 * without their content, is enough to ask it about every link that a guide has.
 */
describe("the links between the guides", () => {
  const source = loader(
    { files: GUIDES.map((path) => ({ type: "page" as const, path, data: { title: path } })) },
    { baseUrl: "/docs" }
  )
  const links = GUIDES.flatMap((file) =>
    [
      ...readFileSync(new URL(file, DOCS), "utf8").matchAll(
        /\]\(((?:\.\.\/|[\w-]+\/)*[\w-]+\.md)(#[\w-]+)?\)/g
      ),
    ].map(([, target, hash = ""]) => ({ file, target: target!, hash }))
  )

  test("are many", () => {
    expect(links.length).toBeGreaterThan(50)
    expect(links.some((each) => each.hash)).toBe(true)
  })

  test("lead to the page of the guide that they name, at the heading", () => {
    for (const { file, target, hash } of links) {
      const page = source.getPage(file.replace(/\.md$/, "").split("/"))
      // What the link leads to, from the folder of the guide that has it.
      const guide = new URL(target, new URL(file, "file:///docs/")).pathname

      expect(page, file).toBeDefined()
      expect(source.resolveHref(fromHere(target + hash), page!), `${file}: ${target}`).toBe(
        `${guide.replace(/\.md$/, "")}${hash}`
      )
    }
  })

  test("are written so when the guides are compiled", () => {
    const compiled = readFileSync(new URL("source.ts", import.meta.url), "utf8")

    expect(compiled).toMatch(/remarkPlugins: \(plugins\) => \[[^\]]*\bremarkGuideLinks\b/)
  })
})
