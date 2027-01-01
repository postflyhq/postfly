import { expect, test } from "./support/site"

/** What an attribute of an HTML page says, with its characters written out. */
const unescape = (value: string) =>
  value
    .replaceAll("&quot;", '"')
    .replaceAll("&#x27;", "'")
    .replaceAll("&#39;", "'")
    .replaceAll("&lt;", "<")
    .replaceAll("&gt;", ">")
    .replaceAll("&amp;", "&")

const attributes = (html: string, name: string) =>
  [...html.matchAll(new RegExp(`\\s${name}="([^"]*)"`, "g"))].map(([, value]) => unescape(value!))

/** The addresses that the links of a page lead to. */
const linksOf = (html: string) =>
  [...html.matchAll(/<a\b[^>]*>/g)].flatMap(([tag]) => attributes(tag, "href"))

test.describe("the links of the site", () => {
  test("lead to a page or a file of the site, and to a part of the page that is there", async ({
    page,
    baseURL,
  }) => {
    test.setTimeout(120_000)
    const site = new URL(baseURL!).origin
    const pages = new Map<string, Set<string>>()
    const files = new Set<string>()
    const asked: [from: string, to: URL][] = []
    const queue = ["/"]

    while (queue.length > 0) {
      const path = queue.shift()!
      const response = await page.request.get(path, { maxRedirects: 0 })
      expect(response.status(), path).toBe(200)
      if (!response.headers()["content-type"]?.startsWith("text/html")) {
        files.add(path)
        continue
      }
      const html = await response.text()
      pages.set(path, new Set(attributes(html, "id")))
      for (const href of linksOf(html)) {
        const to = new URL(href, site + path)
        if (to.origin !== site) continue
        asked.push([path, to])
        const known = pages.has(to.pathname) || files.has(to.pathname)
        if (!known && !queue.includes(to.pathname)) queue.push(to.pathname)
      }
    }

    expect(pages.size, "the pages that were found").toBeGreaterThan(40)
    for (const path of ["/docs", "/docs/quickstart", "/docs/api", "/docs/reference/sources"]) {
      expect(pages.has(path) || [...pages.keys()].some((page) => page.startsWith(path)), path).toBe(
        true
      )
    }
    const parts = asked.filter(([, to]) => to.hash !== "")
    expect(parts.length, "the links to a part of a page").toBeGreaterThan(20)
    for (const [from, to] of parts) {
      const ids = pages.get(to.pathname)
      expect(ids, `${from} links ${to.pathname}${to.hash}`).toBeDefined()
      expect(ids!.has(decodeURIComponent(to.hash.slice(1))), `${from} links ${to.href}`).toBe(true)
    }
  })

  test("are not followed to a page that is not there", async ({ page }) => {
    const response = await page.goto("/docs/not-a-guide")

    expect(response!.status()).toBe(404)
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible()
  })
})

test.describe("the search of the docs", () => {
  test("finds a guide in the index that the build wrote, and leads to it", async ({ page }) => {
    const index = page.waitForResponse((response) => response.url().endsWith("/api/search"))
    await page.goto("/docs")

    await page
      .getByRole("button", { name: /search/i })
      .first()
      .click()
    const dialog = page.getByRole("dialog")
    await dialog.getByRole("combobox").or(dialog.getByRole("textbox")).fill("retention")
    expect((await index).status()).toBe(200)

    const result = dialog
      .getByRole("option")
      .filter({ hasText: /retention/i })
      .first()
    await expect(result).toBeVisible()
    await result.click()

    await expect(page).toHaveURL(/\/docs\/[a-z-]+(#.*)?$/)
    await expect(page.getByRole("main")).toContainText(/retention/i)
  })
})

test.describe("the Markdown of a guide", () => {
  test.use({ permissions: ["clipboard-read", "clipboard-write"] })

  test("is what Copy Markdown copies", async ({ page }) => {
    await page.goto("/docs/agents/mcp")
    const markdown = await (await page.request.get("/llms.mdx/docs/agents/mcp.md")).text()
    await page.evaluate(() => navigator.clipboard.writeText("something else"))

    await page.getByRole("button", { name: "Copy Markdown" }).click()

    await expect(page.getByRole("button", { name: "Copied Markdown" })).toBeVisible()
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(markdown)
    expect(markdown).toMatch(
      /^# AI agents \(MCP\)\n\nURL: https:\/\/postfly\.org\/docs\/agents\/mcp\n/
    )
  })

  test("is where View as Markdown leads, as Markdown", async ({ page }) => {
    await page.goto("/docs/retries")
    const link = page.getByRole("link", { name: "View as Markdown" })

    await expect(link).toHaveAttribute("href", "/llms.mdx/docs/retries.md")
    const response = await page.request.get((await link.getAttribute("href"))!)
    expect(response.status()).toBe(200)
    expect(response.headers()["content-type"]).toBe("text/markdown; charset=utf-8")
    expect(await response.text()).toMatch(
      /^# Retries\n\nURL: https:\/\/postfly\.org\/docs\/retries\n/
    )
  })

  test("is what llms.txt links for each guide, and an operation is linked at its page", async ({
    page,
  }) => {
    const index = await (await page.request.get("/llms.txt")).text()
    const links = [...index.matchAll(/\]\((https:\/\/postfly\.org[^)]*)\)/g)].map(([, url]) => url!)
    const guides = links.filter((url) => url.endsWith(".md"))

    expect(guides).toContain("https://postfly.org/llms.mdx/docs/agents/mcp.md")
    expect(guides.length).toBeGreaterThan(10)
    expect(links.some((url) => url.includes("/docs/reference/"))).toBe(true)
    for (const url of links) {
      const response = await page.request.get(new URL(url).pathname, { maxRedirects: 0 })
      expect(response.status(), url).toBe(200)
      expect(response.headers()["content-type"], url).toMatch(
        url.endsWith(".md") ? /^text\/markdown/ : /^text\/(html|plain)/
      )
    }
  })
})
