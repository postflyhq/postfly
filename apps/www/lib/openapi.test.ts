import { readFileSync } from "node:fs"

import { loader } from "fumadocs-core/source"
import { describe, expect, test } from "vitest"

import {
  DOCUMENT,
  forTheSite,
  openapi,
  REFERENCE,
  referenceSource,
  SERVER,
  slugOf,
  titleOf,
} from "./openapi"

type Security = Record<string, string[]>[]
type Operation = { operationId: string; tags: string[]; security?: Security }
const document: { paths: Record<string, Record<string, Operation>> } = JSON.parse(
  readFileSync(DOCUMENT, "utf8")
)
const OPERATIONS = Object.entries(document.paths).flatMap(([path, item]) =>
  Object.entries(item).map(([method, operation]) => ({ path, method, ...operation }))
)

const reference = loader(await referenceSource(), { baseUrl: "/docs" })

describe("the API reference", () => {
  test("reads the copy of the document that the web app's client is generated from", () => {
    expect(DOCUMENT.endsWith("/apps/web/lib/api/openapi.json")).toBe(true)
    expect(OPERATIONS.length).toBeGreaterThan(30)
  })

  test("has a page for every operation of the document, and no other", () => {
    const pages = reference.getPages().map((page) => {
      const { operations } = page.data.getOpenAPIPageProps()
      return { url: page.url, title: page.data.title, operations }
    })

    expect(pages).toEqual(
      expect.arrayContaining(
        OPERATIONS.map(({ path, method, operationId, tags }) => ({
          url: `/docs/${REFERENCE}/${tags[0]}/${slugOf(operationId)}`,
          title: titleOf(operationId),
          operations: [expect.objectContaining({ path, method })],
        }))
      )
    )
    expect(pages).toHaveLength(OPERATIONS.length)
  })

  test("has a folder for each tag, called by it, with the operations of the tag", () => {
    const tags = [...new Set(OPERATIONS.map((operation) => operation.tags[0]!))]
    const all = reference.getPageTree().children.find((node) => node.$id === REFERENCE)
    const folders = all?.type === "folder" ? all.children : []

    expect(all?.name).toBe("API reference")
    expect(folders.map((folder) => folder.name)).toEqual(tags.map(titleOf))
    for (const folder of folders) {
      const tag = tags.find((name) => titleOf(name) === folder.name)
      const urls =
        folder.type === "folder" ? folder.children.map((node) => "url" in node && node.url) : []

      expect([...urls].sort()).toEqual(
        OPERATIONS.filter((operation) => operation.tags[0] === tag)
          .map((operation) => `/docs/${REFERENCE}/${tag}/${slugOf(operation.operationId)}`)
          .sort()
      )
    }
  })

  test("sends its examples to a Postfly on this machine, as the guide to the API", async () => {
    const { bundled } = await openapi.getSchema("postfly")
    const guide = readFileSync(new URL("../../../docs/api.md", import.meta.url), "utf8")

    expect(bundled.servers).toEqual([{ url: SERVER }])
    expect(guide).toContain(SERVER)
  })

  test("goes in by an API key in the example of every operation that takes one", async () => {
    const shown = forTheSite(document)
    const takesKey = (security: Security = []) => security.some((way) => "apiKey" in way)

    for (const { path, method, security } of OPERATIONS) {
      const ways = shown.paths[path]![method]!.security

      expect(ways, `${method} ${path}`).toHaveLength(security?.length ?? 0)
      expect(ways ?? [], `${method} ${path}`).toEqual(expect.arrayContaining(security ?? []))
      expect("apiKey" in (ways?.[0] ?? {}), `${method} ${path}`).toBe(takesKey(security))
    }
    expect(OPERATIONS.filter(({ security }) => takesKey(security)).length).toBeGreaterThan(20)
    expect(
      OPERATIONS.filter(({ security }) => security?.length && !takesKey(security)).length
    ).toBeGreaterThan(0)

    const { bundled } = await openapi.getSchema("postfly")
    expect(bundled.paths?.["/api/sources"]?.get?.security?.[0]).toEqual({ apiKey: ["read"] })
  })

  test("is a part of the docs", () => {
    const docs = readFileSync(new URL("source.ts", import.meta.url), "utf8")

    expect(docs).toMatch(/operation: await referenceSource\(\)/)
    expect(docs).toMatch(/plugins: \[openapi\.loaderPlugin\(\)\]/)
  })
})

describe("the name of an operation", () => {
  test.each([
    ["listApiKeys", "List API keys", "list-api-keys"],
    ["getEventBody", "Get event body", "get-event-body"],
    ["retryFailedDeliveries", "Retry failed deliveries", "retry-failed-deliveries"],
    ["login", "Login", "login"],
    ["getAiStatus", "Get AI status", "get-ai-status"],
  ])("%s is %s, at %s", (id, title, slug) => {
    expect(titleOf(id)).toBe(title)
    expect(slugOf(id)).toBe(slug)
  })

  test.each([
    ["api-keys", "API keys"],
    ["ai", "AI"],
    ["stats", "Stats"],
  ])("of the tag %s is %s", (tag, title) => {
    expect(titleOf(tag)).toBe(title)
  })
})
