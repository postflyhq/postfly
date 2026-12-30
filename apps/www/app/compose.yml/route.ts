import { readFile } from "node:fs/promises"
import * as path from "node:path"

// The Compose file of the quickstart, deploy/compose.yml byte for byte, written once by the
// build as /compose.yml. There is one file, and this is it: `curl -O` gets what the repository
// has.
export const revalidate = false

export async function GET() {
  // From apps/www, where the build runs.
  const compose = await readFile(path.resolve("../../deploy/compose.yml"))

  return new Response(compose, { headers: { "Content-Type": "text/yaml; charset=utf-8" } })
}
