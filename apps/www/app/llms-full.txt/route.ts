import { markdownOf } from "@/lib/guide-markdown"
import { GROUPS } from "@/lib/sidebar"

// Every guide in one file for agents, written once by the build as /llms-full.txt.
export const revalidate = false

export async function GET() {
  const guides = GROUPS.flatMap((group) => group.guides)
  const texts = await Promise.all(guides.map(markdownOf))

  return new Response(`${texts.join("\n\n")}\n`, {
    headers: { "Content-Type": "text/plain; charset=utf-8" },
  })
}
