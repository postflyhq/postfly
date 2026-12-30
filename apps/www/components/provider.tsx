"use client"

import { RootProvider } from "fumadocs-ui/provider/next"
import type { ReactNode } from "react"

import Search from "@/components/search"
import { THEME } from "@/lib/theme"

export function Provider({ children }: { children: ReactNode }) {
  return (
    <RootProvider search={{ SearchDialog: Search }} theme={THEME}>
      {children}
    </RootProvider>
  )
}
