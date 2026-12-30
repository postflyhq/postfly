import { describe, expect, it } from "vitest"

import { type Click, type Page, toTop } from "./top"

/** A page at an address, which notes what is done to it. */
function pageAt(address: string) {
  const url = new URL(address, "https://postfly.test")
  const done: string[] = []
  const page: Page = {
    location: { pathname: url.pathname, hash: url.hash },
    history: { pushState: (_data, _unused, to) => done.push(`push ${to}`) },
    scrollTo: (x, y) => done.push(`scroll ${x},${y}`),
  }
  return { page, done }
}

/** A click with the main button and no keys, unless it is told otherwise. */
function click(keys: Partial<Click> = {}) {
  const event = {
    button: 0,
    metaKey: false,
    ctrlKey: false,
    shiftKey: false,
    altKey: false,
    defaultPrevented: false,
    ...keys,
    preventDefault: () => (event.defaultPrevented = true),
  }
  return event
}

describe("a click on the logo", () => {
  it("scrolls to the top of the homepage, without a section in the address", () => {
    const { page, done } = pageAt("/#faq")
    const event = click()

    toTop(event, page)

    expect(event.defaultPrevented).toBe(true)
    expect(done).toEqual(["push /", "scroll 0,0"])
  })

  it("leaves the address of the homepage as it is", () => {
    const { page, done } = pageAt("/")

    toTop(click(), page)

    expect(done).toEqual(["scroll 0,0"])
  })

  it("is followed by the browser on any other page", () => {
    const { page, done } = pageAt("/docs/quickstart")
    const event = click()

    toTop(event, page)

    expect([event.defaultPrevented, done]).toEqual([false, []])
  })

  it.each<[string, Partial<Click>]>([
    ["the middle button", { button: 1 }],
    ["Cmd", { metaKey: true }],
    ["Ctrl", { ctrlKey: true }],
    ["Shift", { shiftKey: true }],
    ["Alt", { altKey: true }],
    ["a handler before it", { defaultPrevented: true }],
  ])("is followed by the browser, on the homepage too, with %s", (_, keys) => {
    const { page, done } = pageAt("/#faq")
    const event = click(keys)

    toTop(event, page)

    expect(done).toEqual([])
  })
})
