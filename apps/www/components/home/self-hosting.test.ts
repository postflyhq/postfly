import { readFileSync } from "node:fs"
import { createElement } from "react"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"
import { parse } from "yaml"

import { SelfHosting } from "./self-hosting"

/*
 * The homepage shows a Compose file that is shorter than deploy/compose.yml, the file that the
 * quickstart downloads. Whoever copies it gets the same image, the same settings and the same
 * volumes, so the test holds each of those to the file.
 */

interface Service {
  image?: string
  environment?: Record<string, string>
  ports?: string[]
  volumes?: string[]
  depends_on?: Record<string, { condition: string }>
}

interface Compose {
  name?: string
  services: Record<string, Service>
  volumes?: Record<string, unknown>
}

const COMPOSE = readFileSync(new URL("../../../../deploy/compose.yml", import.meta.url), "utf8")

const ENTITIES: Record<string, string> = { amp: "&", lt: "<", gt: ">", quot: '"', "#x27": "'" }

/** The text of the first `<pre>` of some markup, as a browser shows it. */
function preText(html: string) {
  const pre = /<pre[^>]*>([\s\S]*?)<\/pre>/.exec(html)?.[1]
  if (pre === undefined) throw new Error("The section has no <pre>.")
  return pre
    .replace(/<[^>]+>/g, "")
    .replace(/&(amp|lt|gt|quot|#x27);/g, (_, name) => ENTITIES[name]!)
}

/** A JDBC URL as PostgreSQL reads it: where it names no port, the port is 5432. */
const jdbc = (url: string) => url.replace(/^(jdbc:postgresql:\/\/[^/:]+)\//, "$1:5432/")

/** The settings of the shell (`${NAME:-default}`) in a text, each with its default. */
const variables = (text: string) => [...new Set(text.match(/\$\{[^}]*\}/g))].sort()

/** The classes of the box of the file: the element around the bar with its name, and its lines. */
function boxOf(html: string) {
  const before = html.slice(0, html.indexOf(">compose.yml<"))
  const lists = [...before.matchAll(/<div class="([^"]*)"/g)].map(([, list]) => list!.split(" "))
  return lists.at(-2) ?? []
}

const html = renderToStaticMarkup(createElement(SelfHosting))
const shown = preText(html)
const snippet = parse(shown) as Compose
const file = parse(COMPOSE) as Compose

describe("the Compose file on the homepage", () => {
  it("is YAML with the services of deploy/compose.yml", () => {
    expect(snippet.name).toBe(file.name)
    expect(Object.keys(snippet.services)).toEqual(Object.keys(file.services))
    expect(Object.keys(snippet.volumes ?? {})).toEqual(Object.keys(file.volumes ?? {}))
  })

  it("starts the images of deploy/compose.yml", () => {
    for (const [name, service] of Object.entries(snippet.services)) {
      expect(service.image, name).toBe(file.services[name]?.image)
    }
  })

  it("has the settings of deploy/compose.yml, with their values", () => {
    for (const [name, service] of Object.entries(snippet.services)) {
      const settings = file.services[name]?.environment ?? {}

      for (const [key, value] of Object.entries(service.environment ?? {})) {
        expect(settings, `${name}: ${key}`).toHaveProperty(key)
        expect(jdbc(value), `${name}: ${key}`).toBe(jdbc(settings[key]!))
      }
    }
  })

  it("reads the variables of deploy/compose.yml and no others", () => {
    expect(variables(shown)).not.toEqual([])
    for (const variable of variables(shown)) {
      expect(COMPOSE, variable).toContain(variable)
    }
  })

  it("is as wide as its longest line, so that it scrolls sideways only on a phone", () => {
    // The box starts at the width of its lines, and goes below the text where they do not fit
    // beside it. On a phone it gets narrower than its lines and scrolls, as code does there.
    expect(boxOf(html)).toEqual(expect.arrayContaining(["flex-[1_1_max-content]", "min-w-0"]))
    expect(boxOf('<div class="a b"><div class="c"><span>compose.yml</span>')).toEqual(["a", "b"])
  })

  it("has the ports, the volumes and the order of start of deploy/compose.yml", () => {
    for (const [name, service] of Object.entries(snippet.services)) {
      const original = file.services[name]

      expect(service.ports, name).toEqual(original?.ports)
      expect(service.volumes, name).toEqual(original?.volumes)
      expect(service.depends_on, name).toEqual(original?.depends_on)
    }
  })
})
