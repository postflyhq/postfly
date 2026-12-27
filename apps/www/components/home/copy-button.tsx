"use client"

import { useEffect, useRef, useState } from "react"

import { Icon } from "@/components/home/icons"

/** How long the button says that it copied. */
export const COPIED_FOR = 1600

/**
 * Copies a text, and says "Copied" for a moment when it has. The site is served over HTTPS,
 * so the browser gives the page its clipboard.
 */
export function CopyButton({ text, label }: { text: string; label: string }) {
  const [copied, setCopied] = useState(false)
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined)

  useEffect(() => () => clearTimeout(timer.current), [])

  async function copy() {
    try {
      await navigator.clipboard.writeText(text)
    } catch {
      return
    }
    setCopied(true)
    clearTimeout(timer.current)
    timer.current = setTimeout(() => setCopied(false), COPIED_FOR)
  }

  return (
    <>
      <button
        type="button"
        aria-label={label}
        onClick={copy}
        className="flex min-h-9 cursor-pointer items-center gap-1.5 rounded-lg border-0 bg-stone-800 px-3.5 text-[13px] font-semibold text-stone-50"
      >
        {copied ? (
          <span className="inline-flex items-center gap-1.5">
            <Icon name="check" className="size-4 text-emerald-400" />
            Copied
          </span>
        ) : (
          <span className="inline-flex items-center gap-1.5">
            <Icon name="copy" className="size-4" />
            Copy
          </span>
        )}
      </button>
      <span role="status" className="sr-only">
        {copied ? "Copied" : ""}
      </span>
    </>
  )
}
