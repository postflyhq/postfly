import { readdirSync, readFileSync } from "node:fs"

import { describe, expect, test } from "vitest"

import { QUICKSTART } from "../lib/links"
import { SITE_URL } from "../lib/site"
import { GET } from "./compose.yml/route"

const WWW = new URL("../", import.meta.url)
const ROOT = new URL("../../", WWW)
const read = (path: string, from = WWW) => readFileSync(new URL(path, from), "utf8")

// The comments of wrangler.jsonc are lines of their own.
const wrangler = JSON.parse(read("wrangler.jsonc").replace(/^\s*\/\/.*$/gm, ""))
const readme = read("README.md")

/** A setting of the table in README.md, by its name. */
const setting = (name: string) =>
  readme.match(new RegExp(`^\\| ${name} \\| \`([^\`]+)\` \\|$`, "m"))?.[1]

/** The build watch paths that README.md lists. */
const watched = [...readme.matchAll(/^ {2}- `([^`]+)`$/gm)].map(([, path]) => path!)

/** The code and the settings of the website, without what is installed or built. */
const sources = (folder = WWW): URL[] =>
  readdirSync(folder, { withFileTypes: true }).flatMap((entry) => {
    if (entry.name.startsWith(".") || ["node_modules", "out"].includes(entry.name)) return []
    if (entry.isDirectory()) return sources(new URL(`${entry.name}/`, folder))
    return /\.(ts|tsx|js|mjs|json|jsonc)$/.test(entry.name) ? [new URL(entry.name, folder)] : []
  })

describe("/compose.yml", () => {
  test("is deploy/compose.yml, byte for byte", async () => {
    const served = Buffer.from(await (await GET()).arrayBuffer())

    expect(served.equals(readFileSync(new URL("deploy/compose.yml", ROOT)))).toBe(true)
  })

  test("is what the quickstart downloads, by the commands that the homepage shows", () => {
    const guide = read("docs/quickstart.md", ROOT)
    const commands = /\n## Start Postfly\n[^#]*?```sh\n([^`]*)```/.exec(guide)?.[1]

    expect(commands?.trimEnd().split("\n")).toEqual(QUICKSTART)
    expect(QUICKSTART[0]).toBe(`curl -fsSLO ${new URL("compose.yml", SITE_URL)}`)
  })
})

/**
 * Cloudflare builds and deploys the site with the settings of README.md, which no test of
 * Cloudflare's can check. They are held here to what the repository has.
 */
describe("the deploy to Cloudflare", () => {
  test("serves the files of the export alone, live and as a preview", () => {
    expect(wrangler).toEqual({
      name: "postfly-www",
      compatibility_date: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
      assets: {
        directory: "./out",
        html_handling: "auto-trailing-slash",
        not_found_handling: "404-page",
      },
      previews: {},
    })
  })

  test("is the Worker of wrangler.jsonc, built from main as the workspace builds it", () => {
    const { name } = JSON.parse(read("package.json"))

    expect(setting("Project name")).toBe(wrangler.name)
    expect(setting("Production branch")).toBe("main")
    expect(setting("Root directory")).toBe("apps/www")
    expect(setting("Build command")).toBe(
      `pnpm install --frozen-lockfile && pnpm exec turbo run build --filter=${name}`
    )
    expect(setting("Deploy command")).toBe("npx wrangler@4 deploy")
    expect(setting("Preview command")).toBe("npx wrangler@4 preview")
  })

  test("builds with the Node.js of CI, and installs with the build command", () => {
    const versions = new Set(
      [...read(".github/workflows/ci.yml", ROOT).matchAll(/node-version: (\d+)/g)].map(
        ([, version]) => version
      )
    )

    expect(versions.size).toBe(1)
    expect(readme).toContain(`\`NODE_VERSION\` with the value \`${[...versions][0]}\``)
    expect(readme).toContain("`SKIP_DEPENDENCY_INSTALL` with the value `1`")
  })

  test("builds again when anything that the build reads changes", () => {
    const outside = JSON.parse(read("turbo.json"))
      .tasks.build.inputs.filter((input: string) => input.startsWith("$TURBO_ROOT$/"))
      .map((input: string) => input.slice("$TURBO_ROOT$/".length).replace(/\*\*$/, ""))
    const covers = (rule: string, path: string) =>
      rule.endsWith("*") ? path.startsWith(rule.slice(0, -1)) : path === rule

    expect(outside.length).toBeGreaterThan(0)
    for (const path of [...outside, "apps/www/", "packages/", "package.json", "pnpm-lock.yaml"]) {
      expect(
        watched.some((rule) => covers(rule, path)),
        path
      ).toBe(true)
    }
  })
})

/**
 * CI leaves out the tasks of the website for a pull request that changes the backend alone
 * (.github/scripts/ci-scope.sh), so neither the build of the website nor its tests read a file
 * of the backend.
 */
describe("the scope of CI", () => {
  test("has the website read nothing of the backend", () => {
    const { tasks } = JSON.parse(read("turbo.json"))
    const inputs = Object.values<{ inputs: string[] }>(tasks).flatMap(({ inputs }) => inputs)
    // This test names the folder of the backend itself.
    const files = sources().filter((file) => file.href !== import.meta.url)
    const names = files.map((file) => file.href.slice(WWW.href.length))

    expect(inputs.length).toBeGreaterThan(0)
    expect(names).toEqual(expect.arrayContaining(["next.config.ts", "lib/openapi.ts"]))
    for (const input of inputs) expect(input).not.toMatch(/backend/)
    for (const file of files) {
      const text = readFileSync(file, "utf8")

      expect(text, String(file)).not.toMatch(/[/"'`]backend\b|\bbackend\//)
    }
  })
})
