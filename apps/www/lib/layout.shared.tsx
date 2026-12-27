import type { BaseLayoutProps } from "fumadocs-ui/layouts/shared"

export const GITHUB_URL = "https://github.com/postflyhq/postfly"

export function baseOptions(): BaseLayoutProps {
  return {
    nav: { title: "Postfly" },
    githubUrl: GITHUB_URL,
  }
}
