import type { Metadata } from "next"
import { Inter, JetBrains_Mono, Outfit } from "next/font/google"

import "./global.css"
import { Provider } from "@/components/provider"
import { DESCRIPTION, SHARED_IMAGE, SITE_URL, TITLE } from "@/lib/site"

// The fonts of the design, each in the weights that it uses. They are files of the site, so
// no page asks Google for anything. A character that a font lacks, such as → or ≥, is drawn by
// the fonts after it in the stacks of the design (`global.css`). So next/font adds no fallback
// of its own (`fallback: []`): it would be Arial, which would draw such a character first.
// `adjustFontFallback: false` does not do that with Turbopack.
const inter = Inter({
  subsets: ["latin"],
  weight: ["400", "500", "600"],
  variable: "--font-inter",
  fallback: [],
})
const outfit = Outfit({
  subsets: ["latin"],
  weight: ["500", "600", "700", "800"],
  variable: "--font-outfit",
  fallback: [],
})
const mono = JetBrains_Mono({
  subsets: ["latin"],
  weight: ["400", "500"],
  variable: "--font-jetbrains-mono",
  fallback: [],
})

export const metadata: Metadata = {
  metadataBase: new URL(SITE_URL),
  title: { default: TITLE, template: "%s · Postfly" },
  description: DESCRIPTION,
  openGraph: { siteName: "Postfly", type: "website", images: [SHARED_IMAGE] },
  twitter: { card: "summary_large_image" },
}

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html
      lang="en"
      className={`${inter.variable} ${outfit.variable} ${mono.variable} font-sans antialiased`}
      suppressHydrationWarning
    >
      <body className="flex min-h-screen flex-col">
        <Provider>{children}</Provider>
      </body>
    </html>
  )
}
