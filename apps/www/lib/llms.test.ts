import { existsSync, readdirSync, readFileSync } from "node:fs"

import { loader } from "fumadocs-core/source"
import { describe, expect, test } from "vitest"

import {
  guideOfMarkdown,
  guideText,
  listsOf,
  llmsIndex,
  markdownParams,
  markdownUrl,
  siteUrl,
} from "./llms"
import { referenceSource } from "./openapi"
import { GROUPS } from "./sidebar"
import { DESCRIPTION } from "./site"

const DOCS = new URL("../../../docs/", import.meta.url)
const GUIDES = readdirSync(DOCS, { recursive: true })
  .map(String)
  .filter((file) => file.endsWith(".md"))
const APP = new URL("../app/", import.meta.url)

const GUIDE = `---
title: Retries
description: When Postfly tries a delivery that failed again, and how long it waits in
  between.
---

# Retries

A delivery that failed is [tried again](deliveries.md#sending-again), as the
[guide to deliveries](deliveries.md) says, and as [RFC 9110](https://www.rfc-editor.org/rfc/rfc9110)
has it. See [below](#backoff).
`

describe("a guide in llms-full.txt", () => {
  test("is its Markdown, with the address of its page below its title", () => {
    expect(guideText(GUIDE, "/docs/retries", () => "")).toMatch(
      /^# Retries\n\nURL: https:\/\/postfly\.org\/docs\/retries\n\nA delivery that failed/
    )
  })

  test("links another guide at its page, and keeps every other link", () => {
    const text = guideText(GUIDE, "/docs/retries", (file) => `https://postfly.test/${file}`)

    expect(text).toContain("[tried again](https://postfly.test/deliveries.md#sending-again)")
    expect(text).toContain("[guide to deliveries](https://postfly.test/deliveries.md)")
    expect(text).toContain("[RFC 9110](https://www.rfc-editor.org/rfc/rfc9110)")
    expect(text).toContain("[below](#backoff)")
  })

  test("starts with its title", () => {
    expect(() =>
      guideText("---\ntitle: Retries\n---\n\nNo title.\n", "/docs/retries", String)
    ).toThrow("The guide at /docs/retries does not start with its title.")
  })

  test.each(GUIDES)("leads every link of %s to another guide to its page", (file) => {
    const markdown = readFileSync(new URL(file, DOCS), "utf8")
    const relative = [...markdown.matchAll(/\]\((?!https?:|mailto:|#)([^)]*)\)/g)]
    const linked: string[] = []
    const text = guideText(markdown, `/docs/${file.replace(/\.md$/, "")}`, (target) => {
      linked.push(target)
      return siteUrl(`/docs/${target.replace(/\.md/, "")}`)
    })

    expect(linked).toEqual(relative.map(([, target]) => target))
    for (const target of linked) {
      expect(existsSync(new URL(target.split("#")[0]!, new URL(file, DOCS)))).toBe(true)
    }
    expect(text).not.toMatch(/\]\((?!https?:|mailto:|#)/)
    expect(text).toMatch(/^# .+\n\nURL: https:\/\/postfly\.org\/docs\/[a-z/-]+\n\n/)
  })
})

describe("llms.txt", () => {
  test("has the name, what Postfly is, and a section for each group of the sidebar", () => {
    const text = llmsIndex(
      {
        name: "Docs",
        children: [
          { type: "separator", name: "Getting started" },
          { type: "page", name: "Quickstart", url: "/docs/quickstart" },
          { type: "separator", name: "Guides" },
          { type: "page", name: "Filters", url: "/docs/filters" },
        ],
      },
      (node) => `- ${node.type === "page" ? node.url : ""}`
    )

    expect(text).toBe(
      [
        "# Postfly",
        "",
        `> ${DESCRIPTION}`,
        "",
        "Postfly is an open source, self-hosted webhook gateway. It runs where you run it, as " +
          "one container next to PostgreSQL. The guides are also in one file: " +
          "[llms-full.txt](https://postfly.org/llms-full.txt).",
        "",
        "## Getting started",
        "",
        "- /docs/quickstart",
        "",
        "## Guides",
        "",
        "- /docs/filters",
        "",
      ].join("\n")
    )
  })

  test("links the Markdown of a guide and the page of an operation, with what it is about or its method and path", async () => {
    const pages = loader(
      {
        guide: {
          files: [
            {
              type: "page",
              path: "quickstart.md",
              data: { title: "Quickstart", description: "Start Postfly." },
            },
          ],
        },
        operation: await referenceSource(),
      },
      { baseUrl: "/docs" }
    )
    const lists = listsOf(pages)
    const tree = pages.getPageTree()
    const events = tree.children
      .flatMap((node) => (node.type === "folder" ? node.children : []))
      .find((node) => node.name === "Events")

    expect(lists.indexNode(tree.children.find((node) => node.type === "page")!)).toBe(
      "- [Quickstart](https://postfly.org/llms.mdx/docs/quickstart.md): Start Postfly."
    )
    expect(lists.indexNode(events!).split("\n").slice(0, 3)).toEqual([
      "- Events",
      "  - [List events](https://postfly.org/docs/reference/events/list-events): GET /api/events",
      "  - [Get event](https://postfly.org/docs/reference/events/get-event): GET /api/events/{id}",
    ])
  })

  test("and llms-full.txt are files that the build writes from the sidebar and the guides", () => {
    const index = readFileSync(new URL("llms.txt/route.ts", APP), "utf8")
    const full = readFileSync(new URL("llms-full.txt/route.ts", APP), "utf8")
    const guide = readFileSync(new URL("../lib/guide-markdown.ts", APP), "utf8")

    expect(index).toContain("llmsIndex(sidebarOf(source.getPageTree()), (node) =>")
    expect(index).toContain("listsOf(source)")
    expect(full).toContain("GROUPS.flatMap((group) => group.guides)")
    expect(full).toContain("guides.map(markdownOf)")
    expect(guide).toContain("guideText(markdown, page.url,")
  })
})

describe("the Markdown of a guide", () => {
  test("is a file below /llms.mdx, as Fumadocs has it in a static export", () => {
    expect(markdownUrl("/docs/retries")).toBe("/llms.mdx/docs/retries.md")
    expect(markdownUrl("/docs/agents/mcp")).toBe("/llms.mdx/docs/agents/mcp.md")
  })

  test("is written by the build for every guide of the sidebar, also one in a folder", () => {
    const guides = GROUPS.flatMap((group) => group.guides)
    const params = markdownParams(guides)

    expect(params).toContainEqual({ slug: ["agents", "mcp.md"] })
    expect(params).toContainEqual({ slug: ["retries.md"] })
    expect(params.map(({ slug }) => guideOfMarkdown(slug))).toEqual(guides)
    expect(params.map(({ slug }) => `/llms.mdx/docs/${slug.join("/")}`)).toEqual(
      guides.map((guide) => markdownUrl(`/docs/${guide}`))
    )
  })

  test("is no other file", () => {
    expect(() => guideOfMarkdown(["retries"])).toThrow("retries is not the Markdown of a guide.")
  })

  test("is the text of the guide for agents, which its page copies and links", () => {
    const route = readFileSync(new URL("llms.mdx/docs/[...slug]/route.ts", APP), "utf8")
    const page = readFileSync(new URL("docs/[...slug]/page.tsx", APP), "utf8")

    expect(route).toContain("markdownParams(GROUPS.flatMap((group) => group.guides))")
    expect(route).toContain("markdownOf(guideOfMarkdown(slug))")
    expect(route).toContain('"Content-Type": "text/markdown; charset=utf-8"')
    expect(page).toContain("<MarkdownCopyButton markdownUrl={markdownUrl(page.url)} />")
    expect(page).toContain("href={markdownUrl(page.url)}")
  })
})
