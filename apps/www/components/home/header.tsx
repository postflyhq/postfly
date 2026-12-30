"use client"

import Link from "next/link"
import { useRef, useState, type ComponentProps } from "react"

import { Icon } from "@/components/home/icons"
import { ButtonLink, WRAP } from "@/components/home/parts"
import { ThemeToggle } from "@/components/home/theme-switch"
import { HOME, LINKS, SECTIONS } from "@/lib/links"
import { toTop } from "@/lib/top"
import { cn } from "@workspace/ui/lib/utils"

/** The theme switch up to 960 pixels wide, as the menu button next to it. */
const NEXT_TO_MENU =
  "upto-960:size-11 upto-960:border-stone-200 upto-960:bg-white/70 dark:upto-960:border-stone-800 dark:upto-960:bg-stone-900/70"

const NAV = [
  { href: SECTIONS.how, label: "How it works" },
  { href: SECTIONS.features, label: "Features" },
  { href: SECTIONS.selfHost, label: "Self-hosting" },
  { href: SECTIONS.faq, label: "FAQ" },
  { href: LINKS.docs, label: "Docs" },
]

/** A link of the header: a page of the site, or a section of the homepage. */
function NavLink({ href, className, ...props }: { href: string } & ComponentProps<"a">) {
  return href.includes("#") ? (
    <a href={href} className={className} {...props} />
  ) : (
    <Link href={href} className={className} {...props} />
  )
}

/**
 * The header of the site, at the top of the homepage and of the docs, where it stays while the
 * page scrolls. It has the theme switch, the one of the site, at every width. Up to 960 pixels
 * wide, a menu button takes the place of its links and other buttons, and opens them in a panel
 * below it. Its links and buttons are in `wrap`: the column of the homepage, or that of the
 * docs.
 */
export function Header({ wrap = WRAP }: { wrap?: string }) {
  const [open, setOpen] = useState(false)
  const button = useRef<HTMLButtonElement>(null)
  const close = () => setOpen(false)

  return (
    <header
      className="sticky top-0 z-50 border-b border-stone-300/60 bg-stone-50/72 backdrop-blur-[16px] backdrop-saturate-[180%] dark:border-stone-800 dark:bg-stone-950/72"
      onKeyDown={(event) => {
        if (event.key === "Escape" && open) {
          close()
          button.current?.focus()
        }
      }}
    >
      <div className={cn(wrap, "flex items-center justify-between gap-x-8 gap-y-3 py-2")}>
        <a href={HOME} className="flex py-1.5" onClick={(event) => toTop(event, window)}>
          <img
            src="/brand/postfly-logo-light.svg"
            alt="Postfly"
            className="block h-[26px] w-auto dark:hidden"
          />
          <img
            src="/brand/postfly-logo-dark.svg"
            alt="Postfly"
            className="hidden h-[26px] w-auto dark:block"
          />
        </a>
        <nav
          aria-label="Main"
          className="flex items-center gap-x-[26px] gap-y-1 text-[14px] font-medium upto-960:hidden"
        >
          {NAV.map(({ href, label }) => (
            <NavLink
              key={label}
              href={href}
              className="py-2 text-stone-700 no-underline dark:text-stone-300"
            >
              {label}
            </NavLink>
          ))}
        </nav>
        <div className="flex gap-2.5">
          <ThemeToggle className={NEXT_TO_MENU} />
          <div className="flex gap-2.5 upto-960:hidden">
            <ButtonLink href={LINKS.github} look="light" small>
              <Icon name="github" className="size-[18px]" />
              Star on GitHub
            </ButtonLink>
            <ButtonLink href={SECTIONS.start} look="primary" small>
              Get started
            </ButtonLink>
          </div>
          <button
            ref={button}
            type="button"
            aria-label="Menu"
            aria-controls="mobile-menu"
            aria-expanded={open}
            onClick={() => setOpen(!open)}
            className="hidden size-11 cursor-pointer items-center justify-center rounded-[10px] border border-stone-200 bg-white/70 p-0 text-stone-900 dark:border-stone-800 dark:bg-stone-900/70 dark:text-stone-50 upto-960:inline-flex"
          >
            <Icon name={open ? "close" : "menu"} className="size-[22px]" />
          </button>
        </div>
      </div>
      <div hidden={!open}>
        <div
          id="mobile-menu"
          className="hidden border-t border-stone-300/60 dark:border-stone-800 upto-960:block"
        >
          <nav aria-label="Mobile" className={cn(wrap, "flex flex-col pt-1 pb-5")}>
            {NAV.map(({ href, label }) => (
              <NavLink
                key={label}
                href={href}
                onClick={close}
                className="box-content flex min-h-12 items-center border-b border-stone-200 text-[16px] font-medium text-stone-900 no-underline dark:border-stone-800 dark:text-stone-100"
              >
                {label}
              </NavLink>
            ))}
            <div className="mt-4 flex flex-col gap-2.5">
              <ButtonLink
                href={LINKS.github}
                look="light"
                onClick={close}
                className="justify-center"
              >
                <Icon name="github" className="size-[18px]" />
                Star on GitHub
              </ButtonLink>
              <ButtonLink
                href={SECTIONS.start}
                look="primary"
                onClick={close}
                className="justify-center"
              >
                Get started
              </ButtonLink>
            </div>
          </nav>
        </div>
      </div>
    </header>
  )
}
