import { readFile } from "node:fs/promises"
import * as path from "node:path"

import { createOpenAPI } from "fumadocs-openapi/server"

/**
 * The copy of the OpenAPI document that the web app's client is generated from. The backend's
 * tests hold it to the API, so the reference cannot drift from it. The build and the tests run
 * in apps/www.
 */
export const DOCUMENT = path.resolve("../web/lib/api/openapi.json")

/**
 * Where the examples send their requests: a Postfly on this machine, as the quickstart starts
 * it and as docs/api.md writes it. The document has `/`, the address of the Postfly that serves
 * it, which would be postfly.org here.
 */
export const SERVER = "http://localhost:8080"

/** The API reference, made by the build from the document as the site shows it. */
export const openapi = createOpenAPI({
  input: { postfly: async () => forTheSite(JSON.parse(await readFile(DOCUMENT, "utf8"))) },
})

type Security = Record<string, string[]>[]
type Document = { paths: Record<string, Record<string, { security?: Security }>> }

/**
 * The document with the server of the examples (`SERVER`), and with an API key as the first way
 * in of every operation that takes one: the example of an operation goes in by the first, and
 * whoever reads the reference writes a program, which goes in by a key (docs/api.md).
 */
export function forTheSite<T extends Document>(document: T) {
  const paths = Object.entries(document.paths).map(([route, item]) => [
    route,
    Object.fromEntries(
      Object.entries(item).map(([method, { security, ...operation }]) => [
        method,
        { ...operation, ...(security && { security: keyFirst(security) }) },
      ])
    ),
  ])

  return { ...document, servers: [{ url: SERVER }], paths: Object.fromEntries(paths) }
}

function keyFirst(security: Security) {
  return [...security].sort((a, b) => Number("apiKey" in b) - Number("apiKey" in a))
}

/** Where the pages of the operations are, below /docs. */
export const REFERENCE = "reference"

/**
 * A page for each operation, in a folder for each tag of the document, in the order of their
 * paths in the document. A page and a folder are called by their names in words (`titleOf`),
 * and the folder of them all is the API reference, as the search names it above an operation.
 */
export async function referenceSource() {
  const { files } = await openapi.staticSource({
    baseDir: REFERENCE,
    per: "operation",
    groupBy: "tag",
    meta: true,
    name(output) {
      if (output.type === "webhook") return slugOf(output.item.name)

      const id = this.fromExtractedOperation(output.item)?.operation.operationId
      if (!id) throw new Error(`The operation ${output.item.path} has no id.`)
      return slugOf(id)
    },
  })

  for (const file of files) {
    const named = file.type === "meta" ? path.posix.dirname(file.path) : file.path
    file.data.title =
      named === REFERENCE ? "API reference" : titleOf(path.posix.basename(named, ".mdx"))
  }
  return { files }
}

/** The words that the guides write in capitals. */
const CAPITALS = new Set(["api", "ai"])

/**
 * The name of an operation or of a tag in words, as the guides write it: `listApiKeys` and
 * `list-api-keys` are "List API keys", and `getAiStatus` is "Get AI status".
 */
export function titleOf(id: string) {
  const words = id
    .split(/-|(?=[A-Z])/)
    .map((word) => (CAPITALS.has(word.toLowerCase()) ? word.toUpperCase() : word.toLowerCase()))
  const title = words.join(" ")
  return title.charAt(0).toUpperCase() + title.slice(1)
}

/** The name of an operation in the address of its page: `listApiKeys` is `list-api-keys`. */
export function slugOf(id: string) {
  return id.replace(/(?=[A-Z])/g, "-").toLowerCase()
}
