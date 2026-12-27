import type * as PageTree from "fumadocs-core/page-tree"

/**
 * The groups of the sidebar, in their order, each with its guides by the names of their files
 * in docs/. A guide that is in none is missing from the sidebar (`sidebar.test.ts`).
 */
export const GROUPS = [
  { name: "Getting started", guides: ["quickstart"] },
  {
    name: "Guides",
    guides: ["providers", "adding-a-verifier", "filters", "deliveries", "retries"],
  },
  { name: "Operations", guides: ["configuration", "security", "backup-and-upgrade"] },
  { name: "API reference", guides: ["api"] },
]

/** The pages of the guides in the groups of the sidebar, each group under its name. */
export function sidebarOf(tree: PageTree.Root): PageTree.Root {
  const pages = new Map(
    tree.children.flatMap((node) => (node.type === "page" ? [[node.url, node] as const] : []))
  )

  return {
    ...tree,
    children: GROUPS.flatMap(({ name, guides }) => [
      { type: "separator" as const, name },
      ...guides.map((guide) => {
        const page = pages.get(`/docs/${guide}`)
        if (!page) throw new Error(`The sidebar names a guide that there is not: ${guide}.`)
        return page
      }),
    ]),
  }
}
