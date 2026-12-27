import { mdxPreset } from "fumadocs-core/content/mdx/preset-bundler"
import { loader } from "fumadocs-core/source"
import { metaSchema, pageSchema } from "fumadocs-core/source/schema"
import { defineDocs } from "fumadocs-mdx/macro"

import { remarkGuideLinks } from "@/lib/guide-links"
import { remarkGuideTitle } from "@/lib/guide-title"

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
        remarkPlugins: (plugins) => [remarkGuideTitle, remarkGuideLinks, ...plugins],
      }),
    // The Markdown that Fumadocs would render for each page again comes from fumadocs-core,
    // which a file outside apps/www cannot import. A guide is plain Markdown, its own text.
    postprocess: { includeProcessedMarkdown: false },
  },
  meta: { schema: metaSchema },
})

export const source = loader(guides.toFumadocsSource(), { baseUrl: "/docs" })
