import { markdownOf } from "@/lib/guide-markdown"
import { guideOfMarkdown, markdownParams } from "@/lib/llms"
import { GROUPS } from "@/lib/sidebar"

// The Markdown of each guide, such as /llms.mdx/docs/agents/mcp.md, written once by the build:
// what "Copy Markdown" copies and what /llms.txt links. An operation has none.
export const revalidate = false
export const dynamicParams = false

export function generateStaticParams() {
  return markdownParams(GROUPS.flatMap((group) => group.guides))
}

export async function GET(_: Request, props: RouteContext<"/llms.mdx/docs/[...slug]">) {
  const { slug } = await props.params
  const text = await markdownOf(guideOfMarkdown(slug))

  return new Response(`${text}\n`, { headers: { "Content-Type": "text/markdown; charset=utf-8" } })
}
