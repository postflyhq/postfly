import { readFile } from "node:fs/promises"
import * as path from "node:path"

// The screenshots of the web UI that the README shows, .github/assets/screenshot-light.png and
// -dark.png byte for byte, written once by the build as /screenshots/light.png and dark.png.
// The end-to-end tests of the web app take them (e2e/readme-screenshot.spec.ts), and nothing
// copies them: the homepage shows the files that the README shows.
export const revalidate = false
export const dynamicParams = false

/** The screenshots, by the name of their address. */
const SCREENSHOTS: Record<string, string> = {
  "light.png": "screenshot-light.png",
  "dark.png": "screenshot-dark.png",
}

export function generateStaticParams() {
  return Object.keys(SCREENSHOTS).map((file) => ({ file }))
}

export async function GET(_request: Request, context: RouteContext<"/screenshots/[file]">) {
  const { file } = await context.params
  const name = SCREENSHOTS[file]
  if (name === undefined) return new Response(null, { status: 404 })

  // From apps/www, where the build runs.
  const screenshot = await readFile(path.resolve("../../.github/assets", name))

  return new Response(screenshot, { headers: { "Content-Type": "image/png" } })
}
