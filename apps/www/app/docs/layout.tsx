import { DocsLayout } from "fumadocs-ui/layouts/docs"

import { Header } from "@/components/home/header"
import { baseOptions } from "@/lib/layout.shared"
import { sidebarOf } from "@/lib/sidebar"
import { source } from "@/lib/source"

/**
 * The header of the site stays at the top of the docs, as on the homepage, and Fumadocs puts
 * its sidebar and the rest below a band of the header's height (`--fd-banner-height`): a row of
 * 40-pixel buttons, or the 44-pixel menu button up to 960 pixels wide, with 8 pixels above and
 * below it and its border.
 */
const BELOW_THE_HEADER = "[--fd-banner-height:57px] upto-960:[--fd-banner-height:61px]"

/**
 * The header has the width of the layout of Fumadocs (`--fd-layout-width`, centered), and its
 * logo starts where the content of the sidebar does, and on a phone the title of the page: 15
 * pixels in, the 16 of the sidebar's padding less its border.
 */
const ALONG_THE_DOCS = "mx-auto box-border max-w-[var(--fd-layout-width,97rem)] px-[15px]"

export default function Layout({ children }: LayoutProps<"/docs">) {
  return (
    <>
      <Header wrap={ALONG_THE_DOCS} />
      <DocsLayout
        tree={sidebarOf(source.getPageTree())}
        containerProps={{ className: BELOW_THE_HEADER }}
        {...baseOptions()}
      >
        {children}
      </DocsLayout>
    </>
  )
}
