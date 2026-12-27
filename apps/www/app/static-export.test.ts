import { readdirSync, readFileSync, statSync } from "node:fs"

import { describe, expect, test } from "vitest"

const WWW = new URL("../", import.meta.url)
const APP = new URL("app/", WWW)

/** Every file below a folder, as a path from the folder. */
function filesIn(folder: URL, prefix = ""): string[] {
  return readdirSync(folder).flatMap((name) => {
    const entry = new URL(name, folder)
    return statSync(entry).isDirectory()
      ? filesIn(new URL(`${name}/`, folder), `${prefix}${name}/`)
      : [`${prefix}${name}`]
  })
}

const files = filesIn(APP)
const sources = files.filter((file) => /\.tsx?$/.test(file) && !file.endsWith(".test.ts"))
const read = (file: string) => readFileSync(new URL(file, APP), "utf8")

/**
 * postfly.org is files on Cloudflare. Whatever needs a server of Next.js would be missing there
 * without a word, so the build writes every address as a file, and nothing else is in the site.
 */
describe("the site is a static export", () => {
  test("is built as one", () => {
    expect(readFileSync(new URL("next.config.ts", WWW), "utf8")).toContain('output: "export"')
  })

  test("has pages to look at", () => {
    expect(files.filter((file) => /(^|\/)page\.tsx$/.test(file)).length).toBeGreaterThan(1)
  })

  test("writes every address of a dynamic segment, and no other", () => {
    const dynamic = files.filter((file) => file.includes("[") && /\/(page|route)\.tsx?$/.test(file))

    expect(dynamic.length).toBeGreaterThan(0)
    for (const file of dynamic) {
      expect(read(file), file).toMatch(/^export (async )?function generateStaticParams\(/m)
      expect(read(file), file).toContain("\nexport const dynamicParams = false\n")
    }
  })

  test("has route handlers that the build answers once, with a file", () => {
    const routes = files.filter((file) => /(^|\/)route\.[jt]sx?$/.test(file))

    expect(routes.length).toBeGreaterThan(0)
    for (const file of routes) {
      expect(read(file), file).toContain("\nexport const revalidate = false\n")
      expect(read(file), file).not.toMatch(/\b(POST|PUT|PATCH|DELETE|OPTIONS|HEAD)\b/)
    }
  })

  // A picture of the metadata that code draws, such as `opengraph-image.tsx`, is written as a
  // file without an extension, which Cloudflare serves as no picture. The picture that a shared
  // link shows is a route whose name has one (`og.png`).
  test("draws every picture into a file with the extension of a picture", () => {
    const drawn = files.filter((file) =>
      /(^|\/)(opengraph-image|twitter-image|icon|apple-icon)\.[jt]sx?$/.test(file)
    )

    expect(drawn).toEqual([])
    expect(files).toContain("og.png/route.tsx")
  })

  test("has no middleware and no proxy", () => {
    const beside = readdirSync(WWW).filter((name) => /^(middleware|proxy)\.[jt]sx?$/.test(name))

    expect(beside).toEqual([])
  })

  test("has no server action", () => {
    const withActions = sources.filter((file) => /^\s*["']use server["']/m.test(read(file)))

    expect(withActions).toEqual([])
  })

  test.each(["cookies", "headers", "draftMode"])("asks no server for %s", (name) => {
    const asking = sources.filter((file) =>
      new RegExp(`import \\{[^}]*\\b${name}\\b[^}]*\\} from "next/headers"`).test(read(file))
    )

    expect(asking).toEqual([])
  })
})
