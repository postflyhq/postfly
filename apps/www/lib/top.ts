import { HOME } from "@/lib/links"

/** What a click on the logo needs of the page: where it is, its history, and its scrolling. */
export interface Page {
  location: { pathname: string; hash: string }
  history: { pushState(data: unknown, unused: string, url: string): void }
  scrollTo(x: number, y: number): void
}

/** What the logo needs of a click: which button, which keys, and whether to follow the link. */
export interface Click {
  button: number
  metaKey: boolean
  ctrlKey: boolean
  shiftKey: boolean
  altKey: boolean
  defaultPrevented: boolean
  preventDefault(): void
}

/**
 * The logo of the header leads to the top of the homepage. On the homepage, a click scrolls
 * there and leaves no section in the address: `/#faq` becomes `/`, a step that the way back
 * undoes, and `/` stays as it is. Anywhere else, and for a click that opens the link in another
 * tab or window, the browser follows the link.
 */
export function toTop(click: Click, page: Page) {
  const elsewhere = click.button !== 0 || click.metaKey || click.ctrlKey || click.shiftKey
  if (page.location.pathname !== HOME || elsewhere || click.altKey || click.defaultPrevented) {
    return
  }
  click.preventDefault()
  if (page.location.hash) page.history.pushState(null, "", HOME)
  page.scrollTo(0, 0)
}
