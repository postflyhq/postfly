import type { RootProviderProps } from "fumadocs-ui/provider/base"

/**
 * The theme of the site, as Fumadocs' provider takes it (next-themes). It forces none, so the
 * system's is the one until the reader clicks the switch of the header, and it is a class of
 * the page (`.dark`), which `dark:` goes by. No key switches it: a key that changes the page by
 * itself surprises whoever presses it.
 */
export const THEME: RootProviderProps["theme"] = { hotKey: false }
