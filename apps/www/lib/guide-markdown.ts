import { readFile } from "node:fs/promises"
import * as path from "node:path"

import { fromHere } from "@/lib/guide-links"
import { guideText, siteUrl } from "@/lib/llms"
import { source } from "@/lib/source"

/** The guides, from apps/www, where the build runs. */
const DOCS = path.resolve("../../docs")

/**
 * A guide as agents read it (`guideText`), such as `agents/mcp`: in `/llms-full.txt`, and as
 * the Markdown of its page. A link to another guide goes to the page of that guide.
 */
export async function markdownOf(guide: string) {
  const page = source.getPage(guide.split("/"))
  if (!page || page.type !== "guide") throw new Error(`There is no guide ${guide}.`)

  const markdown = await readFile(path.join(DOCS, `${guide}.md`), "utf8")
  return guideText(markdown, page.url, (file) => {
    // A link of a guide in a folder of docs/ starts from that folder.
    const dir = path.posix.dirname(guide).replace(/^\.$/, "")
    const linked = source.getPageByHref(fromHere(file), { dir })
    if (!linked) throw new Error(`The guide ${guide} links ${file}, which is no guide.`)
    return siteUrl(linked.page.url + (linked.hash ? `#${linked.hash}` : ""))
  })
}
