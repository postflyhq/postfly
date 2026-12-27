import type { Metadata } from "next"
import { Inter, JetBrains_Mono, Outfit } from "next/font/google"

import "./global.css"
import { Provider } from "@/components/provider"

// The fonts of the design, each in the weights that it uses. They are files of the site, so
// no page asks Google for anything.
const inter = Inter({ subsets: ["latin"], weight: ["400", "500", "600"], variable: "--font-inter" })
const outfit = Outfit({
  subsets: ["latin"],
  weight: ["500", "600", "700", "800"],
  variable: "--font-outfit",
})
const mono = JetBrains_Mono({
  subsets: ["latin"],
  weight: ["400", "500"],
  variable: "--font-jetbrains-mono",
})

export const metadata: Metadata = {
  title: { default: "Postfly: open source webhook gateway", template: "%s · Postfly" },
  description:
    "Postfly verifies, stores, routes and retries every webhook, so none get lost on the way " +
    "to your services.",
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
