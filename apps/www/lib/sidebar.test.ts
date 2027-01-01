import { readdirSync } from "node:fs"

import type * as PageTree from "fumadocs-core/page-tree"
import { describe, expect, test } from "vitest"

import { GROUPS, sidebarOf } from "./sidebar"

const DOCS = new URL("../../../docs/", import.meta.url)
const GUIDES = readdirSync(DOCS, { recursive: true })
  .map(String)
  .filter((file) => file.endsWith(".md"))
  .map((file) => file.replace(/\.md$/, ""))

const page = (guide: string): PageTree.Item => ({
  type: "page",
  name: guide,
  url: `/docs/${guide}`,
})
const folder = (name: string, ...children: PageTree.Node[]): PageTree.Folder => ({
  type: "folder",
  $id: name,
  name,
  children,
})
const REFERENCE = folder(
  "reference",
  folder("reference/api-keys", page("reference/api-keys/list-api-keys")),
  folder("reference/sources", page("reference/sources/list-sources"))
)

describe("the sidebar of the docs", () => {
  test("has every guide of docs/ once", () => {
    const listed = GROUPS.flatMap((group) => group.guides)

    expect([...listed].sort()).toEqual([...GUIDES].sort())
    expect(new Set(listed).size).toBe(listed.length)
  })

  test("shows the guides in their groups, each under its name", () => {
    const tree: PageTree.Root = {
      name: "Docs",
      // A guide in a folder of docs/ is a page in a folder of the tree.
      children: [
        REFERENCE,
        ...[...GUIDES]
          .reverse()
          .map((guide) =>
            guide.includes("/")
              ? folder(guide.slice(0, guide.indexOf("/")), page(guide))
              : page(guide)
          ),
      ],
    }
    const shown = sidebarOf(tree).children.map((node) =>
      node.type === "separator"
        ? `— ${node.name}`
        : node.type === "folder"
          ? `▸ ${node.$id}`
          : node.url
    )

    expect(shown).toEqual(
      GROUPS.flatMap((group) => [
        `— ${group.name}`,
        ...group.guides.map((guide) => `/docs/${guide}`),
        ...(group.reference ? ["▸ reference/api-keys", "▸ reference/sources"] : []),
      ])
    )
  })

  test("has the operations of the API after the guide to it", () => {
    const group = GROUPS.find((group) => group.reference)

    expect(group).toEqual({ name: "API reference", guides: ["api"], reference: true })
    expect(GROUPS.filter((group) => group.reference)).toHaveLength(1)
  })

  test("names no guide that there is not", () => {
    const tree: PageTree.Root = { name: "Docs", children: [REFERENCE, page("quickstart")] }

    expect(() => sidebarOf(tree)).toThrow("The sidebar names a guide that there is not: providers.")
  })

  test("has an API reference", () => {
    const tree: PageTree.Root = { name: "Docs", children: GUIDES.map(page) }

    expect(() => sidebarOf(tree)).toThrow("The docs have no API reference.")
  })
})
