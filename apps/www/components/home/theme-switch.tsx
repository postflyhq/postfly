"use client"

import { useTheme } from "fumadocs-ui/provider/base"
import { useSyncExternalStore } from "react"

import { Icon } from "@/components/home/icons"
import { cn } from "@workspace/ui/lib/utils"

const nothing = () => () => {}

/**
 * The theme switch of the header: one button, which a click turns from light to dark or back.
 * The site has the theme of the reader's system until they click it. Its icon is the theme that
 * is shown, the sun or the moon, and it is pressed while the site is dark. The page as it is
 * built knows no reader, so only the browser says whether it is pressed.
 */
export function ThemeToggle({ className }: { className?: string }) {
  const { resolvedTheme, setTheme } = useTheme()
  const inBrowser = useSyncExternalStore(
    nothing,
    () => true,
    () => false
  )
  const dark = resolvedTheme === "dark"

  return (
    <button
      type="button"
      aria-label="Dark theme"
      aria-pressed={inBrowser ? dark : undefined}
      onClick={() => setTheme(dark ? "light" : "dark")}
      className={cn(
        "box-border flex size-10 cursor-pointer items-center justify-center rounded-[10px] border border-stone-300 bg-white p-0 text-stone-900 hover:opacity-88 dark:border-stone-700 dark:bg-stone-900 dark:text-stone-50",
        className
      )}
    >
      <Icon name="sun" className="size-[18px] dark:hidden" />
      <Icon name="moon" className="hidden size-[18px] dark:block" />
    </button>
  )
}
