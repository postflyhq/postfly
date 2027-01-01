/*
 * Serves the export (`out/`) as Cloudflare serves it, for the end-to-end tests: on this machine
 * alone, with the settings of wrangler.jsonc. `html_handling: auto-trailing-slash` answers a
 * page without the `.html` of its file, and sends `/file.html` and `/file/` to `/file`.
 * `not_found_handling: 404-page` answers what is not there with the nearest 404.html, as a 404.
 *
 *   node e2e/support/serve.ts 18081
 *
 * It runs as it is, with the types of TypeScript stripped by Node.js, so it imports no other
 * file of the site.
 */
import { createReadStream, statSync } from "node:fs"
import { createServer, type ServerResponse } from "node:http"
import { dirname, extname, join, relative } from "node:path"
import { fileURLToPath } from "node:url"

const OUT = fileURLToPath(new URL("../../out/", import.meta.url))
/** The port, the first argument. */
const PORT = Number(process.argv[2])

/** The types of the files that the export has. Cloudflare goes by the extension too. */
const TYPES: Record<string, string> = {
  ".css": "text/css; charset=utf-8",
  ".html": "text/html; charset=utf-8",
  ".ico": "image/x-icon",
  ".js": "text/javascript; charset=utf-8",
  ".json": "application/json",
  ".md": "text/markdown; charset=utf-8",
  ".png": "image/png",
  ".svg": "image/svg+xml",
  ".txt": "text/plain; charset=utf-8",
  ".woff2": "font/woff2",
  ".yml": "application/yaml",
}

/** The file of the export at a path of an address, if it is one and inside the export. */
function fileAt(path: string): string | undefined {
  const file = join(OUT, path)
  if (relative(OUT, file).startsWith("..")) return undefined
  return statSync(file, { throwIfNoEntry: false })?.isFile() ? file : undefined
}

/** The page that an address of a page without its `.html` is, as Cloudflare serves it. */
const pageAt = (path: string) => (path === "/" ? fileAt("index.html") : fileAt(`${path}.html`))

type Answer = { file: string; status?: number } | { redirect: string }

function answer(path: string): Answer {
  const file = path.endsWith("/") ? undefined : fileAt(path)
  if (path.endsWith(".html") || path.endsWith("/index")) {
    // `/file.html` and `/folder/index.html` go to the address of their page.
    const page = path.replace(/\.html$/, "").replace(/(^|\/)index$/, "") || "/"
    if (pageAt(page)) return { redirect: page }
  } else if (path !== "/" && path.endsWith("/")) {
    const page = path.slice(0, -1)
    if (pageAt(page)) return { redirect: page }
    const index = fileAt(`${path}index.html`)
    if (index) return { file: index }
  } else if (file) {
    return { file }
  } else {
    const page = pageAt(path)
    if (page) return { file: page }
    if (fileAt(`${path}/index.html`)) return { redirect: `${path}/` }
  }
  // The nearest 404.html, from the folder of the address up.
  for (let folder = dirname(`${path}x`); ; folder = dirname(folder)) {
    const notFound = fileAt(join(folder, "404.html"))
    if (notFound) return { file: notFound, status: 404 }
    if (folder === "/") break
  }
  return { file: "", status: 404 }
}

function send(response: ServerResponse, { file, status = 200 }: { file: string; status?: number }) {
  response.writeHead(status, {
    "Content-Type": TYPES[extname(file)] ?? "application/octet-stream",
  })
  if (file === "") response.end()
  else createReadStream(file).pipe(response)
}

createServer((request, response) => {
  const url = new URL(request.url ?? "/", "http://localhost")
  let path: string
  try {
    path = decodeURIComponent(url.pathname)
  } catch {
    response.writeHead(400).end()
    return
  }
  if (path.includes("\0") || path.split("/").includes("..")) {
    response.writeHead(400).end()
    return
  }
  const result = answer(path)
  if ("redirect" in result) {
    response.writeHead(307, { Location: result.redirect + url.search }).end()
  } else if (request.method === "HEAD") {
    response.writeHead(result.status ?? 200).end()
  } else {
    send(response, result)
  }
}).listen(PORT, "127.0.0.1", () => {
  console.log(`The export is served on http://127.0.0.1:${PORT}`)
})
