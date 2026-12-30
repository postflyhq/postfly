import { readFileSync } from "node:fs"

import { describe, expect, test } from "vitest"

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

describe("/compose.yml", () => {
  test("is deploy/compose.yml, byte for byte", async () => {
    const served = Buffer.from(await (await GET()).arrayBuffer())

    expect(served.equals(readFileSync(new URL("deploy/compose.yml", ROOT)))).toBe(true)
  })
})

/**
 * Cloudflare builds and deploys the site with the settings of README.md, which no test of
 * Cloudflare's can check. They are held here to what the repository has.
 */
describe("the deploy to Cloudflare", () => {
  test("serves the files of the export alone, with the 404 page of the export", () => {
    expect(wrangler).toEqual({
      name: "postfly-www",
      compatibility_date: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
      assets: {
        directory: "./out",
        html_handling: "auto-trailing-slash",
        not_found_handling: "404-page",
      },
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
