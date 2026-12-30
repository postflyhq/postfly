import { listsOf, llmsIndex } from "@/lib/llms"
import { sidebarOf } from "@/lib/sidebar"
import { source } from "@/lib/source"

// The list of the pages for agents (llmstxt.org), written once by the build as /llms.txt.
export const revalidate = false

export function GET() {
  const lists = listsOf(source)
  const text = llmsIndex(sidebarOf(source.getPageTree()), (node) => lists.indexNode(node))

  return new Response(text, { headers: { "Content-Type": "text/plain; charset=utf-8" } })
}
