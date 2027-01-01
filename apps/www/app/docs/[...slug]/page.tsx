import { buttonVariants } from "fumadocs-ui/components/ui/button"
import {
  DocsBody,
  DocsDescription,
  DocsPage,
  DocsTitle,
  MarkdownCopyButton,
} from "fumadocs-ui/layouts/docs/page"
import { createRelativeLink } from "fumadocs-ui/mdx"
import type { Metadata } from "next"
import { notFound } from "next/navigation"

import { OpenAPIPage } from "@/components/api-page"
import { getMDXComponents } from "@/components/mdx"
import { markdownUrl } from "@/lib/llms"
import { source } from "@/lib/source"

// Every guide and every operation is a page of the export. Any other address is the 404 page.
export const dynamicParams = false

export default async function GuidePage(props: PageProps<"/docs/[...slug]">) {
  const { slug } = await props.params
  const page = source.getPage(slug)
  if (!page) notFound()

  if (page.type === "operation") {
    return (
      <DocsPage toc={page.data.toc} full={page.data.full}>
        <DocsTitle>{page.data.title}</DocsTitle>
        <DocsBody>
          <OpenAPIPage {...page.data.getOpenAPIPageProps()} />
        </DocsBody>
      </DocsPage>
    )
  }

  const { body: Body, toc } = await page.data.load()

  return (
    <DocsPage toc={toc}>
      <DocsTitle>{page.data.title}</DocsTitle>
      <DocsDescription>{page.data.description}</DocsDescription>
      {/* The guide as Markdown, as the build writes it for agents (`app/llms.mdx`). */}
      <div className="flex flex-row items-center gap-2 border-b pb-6">
        <MarkdownCopyButton markdownUrl={markdownUrl(page.url)} />
        <a
          href={markdownUrl(page.url)}
          className={buttonVariants({ variant: "secondary", size: "sm", className: "gap-2" })}
        >
          View as Markdown
        </a>
      </div>
      <DocsBody>
        {/* A link to another guide is to its file, as GitHub reads it: it goes to its page. */}
        <Body components={getMDXComponents({ a: createRelativeLink(source, page) })} />
      </DocsBody>
    </DocsPage>
  )
}

export function generateStaticParams() {
  return source.generateParams()
}

export async function generateMetadata(props: PageProps<"/docs/[...slug]">): Promise<Metadata> {
  const { slug } = await props.params
  const page = source.getPage(slug)
  if (!page) notFound()

  return { title: page.data.title, description: page.data.description }
}
