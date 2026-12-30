import type { BaseLayoutProps } from "fumadocs-ui/layouts/shared"

import { GITHUB } from "@/lib/links"

/**
 * What the layout of the docs has besides its pages. The logo is in the header of the site
 * above it, so the sidebar starts with the way back to the list of guides. So is the theme
 * switch of the site, and the layout has none of its own.
 */
export function baseOptions(): BaseLayoutProps {
  return {
    nav: { title: "Documentation", url: "/docs" },
    githubUrl: GITHUB,
    themeSwitch: { enabled: false },
  }
}
