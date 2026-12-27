import { readdirSync } from "node:fs"

import type * as PageTree from "fumadocs-core/page-tree"
import { describe, expect, test } from "vitest"

import { GROUPS, sidebarOf } from "./sidebar"

const DOCS = new URL("../../../docs/", import.meta.url)
const GUIDES = readdirSync(DOCS)
  .filter((file) => file.endsWith(".md"))
  .map((file) => file.replace(/\.md$/, ""))

const page = (guide: string): PageTree.Item => ({
  type: "page",
  name: guide,
  url: `/docs/${guide}`,
})

describe("the sidebar of the docs", () => {
  test("has every guide of docs/ once", () => {
    const listed = GROUPS.flatMap((group) => group.guides)

    expect([...listed].sort()).toEqual([...GUIDES].sort())
    expect(new Set(listed).size).toBe(listed.length)
  })

  test("shows the guides in their groups, each under its name", () => {
    const tree: PageTree.Root = { name: "Docs", children: [...GUIDES].reverse().map(page) }
    const shown = sidebarOf(tree).children.map((node) =>
      node.type === "separator" ? `— ${node.name}` : (node as PageTree.Item).url
    )

    expect(shown).toEqual(
      GROUPS.flatMap((group) => [
        `— ${group.name}`,
        ...group.guides.map((guide) => `/docs/${guide}`),
      ])
    )
  })

  test("names no guide that there is not", () => {
    const tree: PageTree.Root = { name: "Docs", children: [page("quickstart")] }

    expect(() => sidebarOf(tree)).toThrow("The sidebar names a guide that there is not: providers.")
  })
})
