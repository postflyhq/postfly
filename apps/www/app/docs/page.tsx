import { Card, Cards } from "fumadocs-ui/components/card"
import { DocsBody, DocsDescription, DocsPage, DocsTitle } from "fumadocs-ui/layouts/docs/page"
import type { Metadata } from "next"

import { source } from "@/lib/source"

export const metadata: Metadata = { title: "Documentation" }

/** The guides, each with what its front matter says it is about. */
export default function DocsIndexPage() {
  return (
    <DocsPage>
      <DocsTitle>Documentation</DocsTitle>
      <DocsDescription>How to run Postfly, and what it does with your webhooks.</DocsDescription>
      <DocsBody>
        <Cards>
          {source.getPages().map((page) => (
            <Card
              key={page.url}
              href={page.url}
              title={page.data.title}
              description={page.data.description}
            />
          ))}
        </Cards>
      </DocsBody>
    </DocsPage>
  )
}
