import type * as PageTree from "fumadocs-core/page-tree"
import { llms, type LoaderOutput } from "fumadocs-core/source"

import { DESCRIPTION, SITE_URL } from "@/lib/site"

/** A path of the site as the whole address, which is how the files for agents link it. */
export function siteUrl(path: string) {
  return new URL(path, SITE_URL).href
}

/**
 * The lists of `/llms.txt`, by `llms()` of Fumadocs: a link to each page, with what its front
 * matter says it is about, and for an operation its method and path.
 */
export function listsOf(pages: LoaderOutput) {
  return llms(pages, {
    renderUrl: (node) => siteUrl(node.url),
    renderDescription(node) {
      const page = node.type === "page" ? pages.getNodePage(node) : undefined
      const data: { description?: string; getOpenAPIPageProps?: () => OperationProps } =
        page?.data ?? {}
      const [operation] = data.getOpenAPIPageProps?.().operations ?? []

      return operation
        ? `${operation.method.toUpperCase()} ${operation.path}`
        : (data.description ?? "")
    },
  })
}

type OperationProps = { operations?: { method: string; path: string }[] }

/**
 * `/llms.txt`, as llmstxt.org lays it out: the name, what Postfly is, and a section for each
 * group of the sidebar, with the list of each node of the sidebar (`listsOf`).
 */
export function llmsIndex(sidebar: PageTree.Root, listOf: (node: PageTree.Node) => string) {
  const lines = [
    "# Postfly",
    "",
    `> ${DESCRIPTION}`,
    "",
    "Postfly is an open source, self-hosted webhook gateway. It runs where you run it, as one " +
      "container next to PostgreSQL. The guides are also in one file: " +
      `[llms-full.txt](${siteUrl("/llms-full.txt")}).`,
  ]
  for (const node of sidebar.children) {
    lines.push(...(node.type === "separator" ? ["", `## ${node.name}`, ""] : [listOf(node)]))
  }
  return `${lines.join("\n")}\n`
}

/**
 * A guide in `/llms-full.txt`: its Markdown without the front matter, with the address of its
 * page below its title. A link to another guide names its file, as GitHub reads it
 * (`deliveries.md#sending-again`, `../api.md` from a guide in a folder), and `pageOf` gives the
 * page that it goes to.
 */
export function guideText(markdown: string, url: string, pageOf: (file: string) => string) {
  const text = markdown
    .replace(/^---\n[\s\S]*?\n---\n+/, "")
    .replace(/^(# .+\n)/, `$1\nURL: ${siteUrl(url)}\n`)
    .replace(
      /\]\(((?:\.\.\/|[\w-]+\/)*[\w-]+\.md(?:#[\w-]+)?)\)/g,
      (_, file: string) => `](${pageOf(file)})`
    )

  if (!text.startsWith("# ")) throw new Error(`The guide at ${url} does not start with its title.`)
  return text.trimEnd()
}
