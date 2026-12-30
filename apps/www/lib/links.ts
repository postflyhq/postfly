/** Where the links of the site go. */

export const GITHUB = "https://github.com/postflyhq/postfly"

export const LINKS = {
  docs: "/docs",
  quickstart: "/docs/quickstart",
  providers: "/docs/providers",
  github: GITHUB,
  goodFirstIssues: `${GITHUB}/issues?q=is%3Aissue%20is%3Aopen%20label%3A%22good%20first%20issue%22`,
  changelog: `${GITHUB}/releases`,
  contributing: `${GITHUB}/blob/main/CONTRIBUTING.md`,
  security: `${GITHUB}/blob/main/SECURITY.md`,
} as const

/** The homepage, which the logo of the header leads to (`toTop`). */
export const HOME = "/"

/**
 * The sections of the homepage that the header leads to. Each is a path with the section, so
 * that a link leads there from every page of the site, and on the homepage only scrolls.
 */
export const SECTIONS = {
  how: "/#how",
  features: "/#features",
  selfHost: "/#self-host",
  faq: "/#faq",
  start: "/#start",
} as const

/** The two commands of the quickstart, which the closing section shows and copies. */
export const QUICKSTART = ["curl -fsSLO https://postfly.org/compose.yml", "docker compose up -d"]
