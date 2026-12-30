import { cn } from "@workspace/ui/lib/utils"
import Link from "next/link"
import type { ComponentProps, ReactNode } from "react"

/*
 * The parts that the sections of the homepage share, with the sizes of the design. A size is
 * written in pixels (`text-[15px]`): Tailwind's named sizes bring a line height of their own,
 * and the design has the browser's, unless it says otherwise. In the dark theme (`dark:`) they
 * have the colors of the design's dark sections.
 */

/** The width of the page's content: 1200 pixels, with room at the sides. */
export const WRAP = "mx-auto box-border max-w-[1200px] px-8 upto-640:px-5"

/** The room above and below a section. */
export const SECTION = "py-[104px] upto-640:py-16"

/** Cards side by side, as many as fit, and one below the other on a phone. */
export const GRID = "grid grid-cols-[repeat(auto-fit,minmax(min(300px,100%),1fr))] gap-5"

export const CARD =
  "flex flex-col gap-3 rounded-2xl border border-stone-200 bg-white p-7 dark:border-stone-800 dark:bg-stone-900"

/** A block of code on a dark ground, which scrolls sideways when it is wider than its box. */
export const CODE =
  "m-0 overflow-x-auto px-6 py-[22px] font-mono text-[13px] leading-[1.75] whitespace-pre text-stone-200"

/** Headings are Outfit, the font of the wordmark. */
export const DISPLAY = "font-display tracking-display"

/** How a button looks, and how in the dark theme, where the dark one is the light one. */
const LOOKS = {
  primary: "bg-orange-600 text-white",
  light:
    "border border-stone-300 bg-white text-stone-900 dark:border-stone-700 dark:bg-stone-900 dark:text-stone-50",
  dark: "bg-stone-900 text-stone-50 dark:bg-stone-50 dark:text-stone-900",
  outline:
    "border border-stone-300 bg-transparent text-stone-900 dark:border-stone-700 dark:text-stone-50",
}

/**
 * A link that looks like a button. A page of the site is a link of Next.js. Another site, and
 * a section of the homepage, is a plain link: the browser goes there, or only scrolls.
 */
export function ButtonLink({
  href,
  look,
  small = false,
  className,
  children,
  ...props
}: {
  href: string
  look: keyof typeof LOOKS
  small?: boolean
} & Omit<ComponentProps<"a">, "href">) {
  const classes = cn(
    "box-border inline-flex min-h-11 items-center gap-2 rounded-[10px] px-5 font-display text-[15px] font-semibold no-underline hover:opacity-88",
    small && "min-h-10 px-4 text-[14px]",
    LOOKS[look],
    className
  )

  return href.startsWith("/") && !href.includes("#") ? (
    <Link href={href} className={classes} {...props}>
      {children}
    </Link>
  ) : (
    <a href={href} className={classes} {...props}>
      {children}
    </a>
  )
}

export function Eyebrow({ className, children }: { className?: string; children: ReactNode }) {
  return (
    <div
      className={cn(
        "text-[13px] font-semibold tracking-[0.08em] text-orange-700 uppercase dark:text-orange-400",
        className
      )}
    >
      {children}
    </div>
  )
}

export function SectionTitle({ className, children }: { className?: string; children: ReactNode }) {
  return (
    <h2
      className={cn(DISPLAY, "m-0 text-[clamp(34px,4vw,52px)] leading-[1.05] font-bold", className)}
    >
      {children}
    </h2>
  )
}

export function Lead({ className, children }: { className?: string; children: ReactNode }) {
  return (
    <p
      className={cn("m-0 text-[18px] leading-[1.6] text-stone-600 dark:text-stone-400", className)}
    >
      {children}
    </p>
  )
}

/** A box of code on a dark ground, with its name and a note above it. */
export function CodeWindow({
  name,
  note,
  className,
  children,
}: {
  name: string
  note: string
  className?: string
  children: ReactNode
}) {
  return (
    <div className={cn("min-w-0 overflow-hidden rounded-2xl bg-stone-900", className)}>
      <div className="flex items-center justify-between border-b border-stone-800 px-5 py-3">
        <span className="font-mono text-[13px] text-stone-300">{name}</span>
        <span className="text-[12px] text-stone-400">{note}</span>
      </div>
      <pre className={CODE}>{children}</pre>
    </div>
  )
}
