import { existsSync } from "node:fs"
import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"

import { Icon } from "../components/home/icons"
import { GITHUB, SECTIONS } from "../lib/links"
import Home from "./page"

/*
 * Every link of the homepage leads somewhere: to a section of the page, to a guide that there
 * is, or to the repository on GitHub. The design has placeholders (`#docs`, `#github`) where
 * the site has these.
 */

const ROOT = new URL("../../../", import.meta.url)
const html = renderToStaticMarkup(createElement(Home))
const ENTITIES: Record<string, string> = { amp: "&", quot: '"', "#x27": "'" }
const links = [...html.matchAll(/<a\s[^>]*?href="([^"]*)"/g)].map(([, href]) =>
  href!.replace(/&(amp|quot|#x27);/g, (_, name) => ENTITIES[name]!)
)
const ids = new Set([...html.matchAll(/\sid="([^"]+)"/g)].map(([, id]) => id))

/** What an icon draws: the inside of its `<svg>`. */
const shapesOf = (markup: string) =>
  [...markup.matchAll(/<svg[^>]*>(.*?)<\/svg>/gs)].map(([, s]) => s)
const GITHUB_MARK = shapesOf(renderToStaticMarkup(createElement(Icon, { name: "github" })))[0]
const onGitHubLinks = [...html.matchAll(/<a\s[^>]*?href="(https:[^"]*)"[^>]*>(.*?)<\/a>/gs)]
  .filter(([, href]) => href === GITHUB || href!.startsWith(`${GITHUB}/`))
  .flatMap(([, , inside]) => shapesOf(inside!))

describe("the homepage", () => {
  it("has links", () => {
    expect(links.length).toBeGreaterThan(20)
  })

  it("has every section that the header leads to", () => {
    for (const section of Object.values(SECTIONS)) {
      expect(ids, section).toContain(section.slice(2))
    }
  })

  it("leads to sections of the page, guides and the repository, and nowhere else", () => {
    for (const link of links) {
      if (link.startsWith("/#")) {
        expect(ids, link).toContain(link.slice(2))
      } else if (link.startsWith("/docs")) {
        const guide = /^\/docs(?:\/([a-z-]+))?$/.exec(link)
        expect(guide, link).not.toBeNull()
        if (guide?.[1]) expect(existsSync(new URL(`docs/${guide[1]}.md`, ROOT)), link).toBe(true)
      } else {
        expect(link === GITHUB || link.startsWith(`${GITHUB}/`), link).toBe(true)
      }
    }
  })

  it("leads from the logo to the very top: the page itself, above the stripes and the header", () => {
    const logo = /<a\s[^>]*?href="([^"]*)"[^>]*><img[^>]*alt="Postfly"/.exec(html)?.[1]
    const page = html.replace(/^(<link[^>]*>)+/, "")

    expect(logo).toBe(SECTIONS.top)
    expect(page).toMatch(/^<div id="top"[\s>]/)
    expect(html.match(/\sid="top"/g)).toHaveLength(1)
  })

  it("has GitHub's mark on the buttons that lead to GitHub, and no other icon there", () => {
    // The header, its menu for a phone, and the hero.
    expect(onGitHubLinks.length).toBeGreaterThanOrEqual(3)
    for (const icon of onGitHubLinks) expect(icon).toBe(GITHUB_MARK)
    expect(GITHUB_MARK).toMatch(/^<path fill="currentColor" stroke="none" d="M10\.226 17\.284c/)
  })

  it("leads to files of the repository that there are", () => {
    const files = links.flatMap((link) => /\/blob\/main\/(.+)$/.exec(link)?.[1] ?? [])

    expect(files.length).toBeGreaterThan(0)
    for (const file of files) {
      expect(existsSync(new URL(file, ROOT)), file).toBe(true)
    }
  })
})
