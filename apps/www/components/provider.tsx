"use client"

import { RootProvider } from "fumadocs-ui/provider/next"
import { usePathname } from "next/navigation"
import type { ReactNode } from "react"

import Search from "@/components/search"

export function Provider({ children }: { children: ReactNode }) {
  // The homepage is light, as the design draws it, whatever the theme of the docs. No key
  // switches the theme: a key that changes the page by itself surprises whoever presses it.
  const home = usePathname() === "/"

  return (
    <RootProvider
      search={{ SearchDialog: Search }}
      theme={{ forcedTheme: home ? "light" : undefined, hotKey: false }}
    >
      {children}
    </RootProvider>
  )
}
