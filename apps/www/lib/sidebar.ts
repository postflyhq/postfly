import type * as PageTree from "fumadocs-core/page-tree"

import { REFERENCE } from "@/lib/openapi"

/**
 * The groups of the sidebar, in their order, each with its guides by the paths of their files in
 * docs/, without `.md` (`agents/mcp`). A guide that is in none is missing from the sidebar
 * (`sidebar.test.ts`). The group with `reference` has the operations of the API after its
 * guides, a folder for each tag.
 */
export const GROUPS: { name: string; guides: string[]; reference?: true }[] = [
  { name: "Getting started", guides: ["quickstart"] },
  {
    name: "Guides",
    guides: ["providers", "adding-a-verifier", "filters", "deliveries", "retries"],
  },
  {
    name: "AI",
    guides: ["ai", "agents/mcp", "agents/skills", "agents/github", "agents/stripe"],
  },
  { name: "Operations", guides: ["configuration", "security", "backup-and-upgrade"] },
  { name: "API reference", guides: ["api"], reference: true },
]

/** The pages of the guides in the groups of the sidebar, each group under its name. */
export function sidebarOf(tree: PageTree.Root): PageTree.Root {
  const pages = new Map(pagesOf(tree.children).map((node) => [node.url, node] as const))

  return {
    ...tree,
    children: GROUPS.flatMap(({ name, guides, reference }) => [
      { type: "separator" as const, name },
      ...guides.map((guide) => {
        const page = pages.get(`/docs/${guide}`)
        if (!page) throw new Error(`The sidebar names a guide that there is not: ${guide}.`)
        return page
      }),
      ...(reference ? referenceOf(tree) : []),
    ]),
  }
}

/** Every page of the tree, also those in its folders, such as a guide in docs/agents/. */
function pagesOf(nodes: PageTree.Node[]): PageTree.Item[] {
  return nodes.flatMap((node) =>
    node.type === "page" ? [node] : node.type === "folder" ? pagesOf(node.children) : []
  )
}

/** The folders of the API reference, one for each tag, with the pages of its operations. */
export function referenceOf(tree: PageTree.Root): PageTree.Folder[] {
  const folder = tree.children.find((node) => node.type === "folder" && node.$id === REFERENCE)
  if (folder?.type !== "folder") throw new Error("The docs have no API reference.")

  return folder.children.filter((node) => node.type === "folder")
}
