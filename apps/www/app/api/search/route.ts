import { createFromSource } from "fumadocs-core/search/server"

import { source } from "@/lib/source"

// The index of the search, written once by the build as the file /api/search.
export const revalidate = false

export const { staticGET: GET } = createFromSource(source, { language: "english" })
