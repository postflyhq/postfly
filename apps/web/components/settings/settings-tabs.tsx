"use client"

import Link from "next/link"
import { usePathname } from "next/navigation"

import { tabsListVariants } from "@workspace/ui/components/tabs"
import { cn } from "@workspace/ui/lib/utils"

import { SETTINGS_TABS, settingsTabAt } from "@/lib/navigation"

/**
 * The pages of the settings, as tabs at their top. Each tab is a link to its page, not a tab of
 * Base UI: a page has an address of its own, and a tab of a page would have none.
 */
export function SettingsTabs() {
  const at = settingsTabAt(usePathname())
  return (
    <nav aria-label="Settings" className={tabsListVariants()}>
      {SETTINGS_TABS.map((tab) => {
        const current = tab === at
        return (
          <Link
            key={tab.href}
            href={tab.href}
            aria-current={current ? "page" : undefined}
            className={cn(
              "inline-flex h-full items-center justify-center rounded-md border border-transparent px-3 text-sm font-medium whitespace-nowrap text-foreground/60 transition-all hover:text-foreground focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/50 focus-visible:outline-1 focus-visible:outline-ring dark:text-muted-foreground dark:hover:text-foreground",
              current &&
                "bg-background text-foreground shadow-sm dark:border-input dark:bg-input/30 dark:text-foreground"
            )}
          >
            {tab.title}
          </Link>
        )
      })}
    </nav>
  )
}
