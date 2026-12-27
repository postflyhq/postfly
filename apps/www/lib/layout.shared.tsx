import type { BaseLayoutProps } from "fumadocs-ui/layouts/shared"

import { GITHUB } from "@/lib/links"

export function baseOptions(): BaseLayoutProps {
  return {
    nav: { title: "Postfly" },
    githubUrl: GITHUB,
  }
}
