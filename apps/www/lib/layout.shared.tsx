import type { BaseLayoutProps } from "fumadocs-ui/layouts/shared"

import { GITHUB } from "@/lib/links"

/**
 * What the layout of the docs has besides its pages. The logo is in the header of the site
 * above it, so the sidebar starts with the way back to the list of guides. The docs follow the
 * theme of the system until the reader picks one, and the switch can go back to the system.
 */
export function baseOptions(): BaseLayoutProps {
  return {
    nav: { title: "Documentation", url: "/docs" },
    githubUrl: GITHUB,
    themeSwitch: { mode: "light-dark-system" },
  }
}
