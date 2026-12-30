import { mdxPreset } from "fumadocs-core/content/mdx/preset-bundler"
import { loader } from "fumadocs-core/source"
import { metaSchema, pageSchema } from "fumadocs-core/source/schema"
import { defineDocs } from "fumadocs-mdx/macro"

import { remarkGuideAlerts } from "@/lib/guide-alerts"
import { remarkGuideLinks } from "@/lib/guide-links"
import { remarkGuideTitle } from "@/lib/guide-title"
import { openapi, referenceSource } from "@/lib/openapi"

/**
 * The guides, as they are in the repository's docs/ folder. GitHub shows the same files, so
 * they stay there and are not copied into the site.
 */
const guides = defineDocs({
  dir: "../../docs",
  docs: {
    schema: pageSchema,
    mdxOptions: () =>
      mdxPreset({
        remarkPlugins: (plugins) => [
          remarkGuideTitle,
          remarkGuideLinks,
          remarkGuideAlerts,
          ...plugins,
        ],
      }),
    // The Markdown that Fumadocs would render for each page again comes from fumadocs-core,
    // which a file outside apps/www cannot import. A guide is plain Markdown, its own text.
    postprocess: { includeProcessedMarkdown: false },
  },
  meta: { schema: metaSchema },
})

/** The guides, and the API reference in the folder `reference` (`lib/openapi.ts`). */
export const source = loader(
  { guide: guides.toFumadocsSource(), operation: await referenceSource() },
  // The plugin marks each operation in the sidebar with its method.
  { baseUrl: "/docs", plugins: [openapi.loaderPlugin()] }
)
