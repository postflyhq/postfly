import { Card, Cards } from "fumadocs-ui/components/card"
import { DocsBody, DocsDescription, DocsPage, DocsTitle } from "fumadocs-ui/layouts/docs/page"
import type { Metadata } from "next"

import { GROUPS, referenceOf } from "@/lib/sidebar"
import { source } from "@/lib/source"

export const metadata: Metadata = { title: "Documentation" }

/**
 * The guides in the groups of the sidebar, each with what its front matter says it is about,
 * and the tags of the API reference, each leading to its first operation.
 */
export default function DocsIndexPage() {
  return (
    <DocsPage>
      <DocsTitle>Documentation</DocsTitle>
      <DocsDescription>How to run Postfly, and what it does with your webhooks.</DocsDescription>
      <DocsBody>
        {GROUPS.map((group) => (
          <section key={group.name}>
            <h2>{group.name}</h2>
            <Cards>
              {group.guides.map((guide) => {
                const page = source.getPage(guide.split("/"))
                if (!page) throw new Error(`There is no guide ${guide}.`)

                return (
                  <Card
                    key={page.url}
                    href={page.url}
                    title={page.data.title}
                    description={page.data.description}
                  />
                )
              })}
              {group.reference &&
                referenceOf(source.getPageTree()).map((tag) => {
                  const operations = tag.children.filter((node) => node.type === "page")
                  return (
                    <Card
                      key={tag.$id}
                      href={operations[0]?.url}
                      title={tag.name}
                      description={countOf(operations.length)}
                    />
                  )
                })}
            </Cards>
          </section>
        ))}
      </DocsBody>
    </DocsPage>
  )
}

function countOf(operations: number) {
  return operations === 1 ? "1 operation" : `${operations} operations`
}
