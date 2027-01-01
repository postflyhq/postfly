import { readFile } from "node:fs/promises"
import * as path from "node:path"

import { fromHere } from "@/lib/guide-links"
import { guideText, siteUrl } from "@/lib/llms"
import { GROUPS } from "@/lib/sidebar"
import { source } from "@/lib/source"

// Every guide in one file for agents, written once by the build as /llms-full.txt.
export const revalidate = false

/** The guides, from apps/www, where the build runs. */
const DOCS = path.resolve("../../docs")

export async function GET() {
  const guides = GROUPS.flatMap((group) => group.guides)
  const texts = await Promise.all(
    guides.map(async (guide) => {
      const page = source.getPage(guide.split("/"))
      if (!page) throw new Error(`There is no guide ${guide}.`)

      const markdown = await readFile(path.join(DOCS, `${guide}.md`), "utf8")
      return guideText(markdown, page.url, (file) => {
        // A link of a guide in a folder of docs/ starts from that folder.
        const dir = path.posix.dirname(guide).replace(/^\.$/, "")
        const linked = source.getPageByHref(fromHere(file), { dir })
        if (!linked) throw new Error(`The guide ${guide} links ${file}, which is no guide.`)
        return siteUrl(linked.page.url + (linked.hash ? `#${linked.hash}` : ""))
      })
    })
  )

  return new Response(`${texts.join("\n\n")}\n`, {
    headers: { "Content-Type": "text/plain; charset=utf-8" },
  })
}
