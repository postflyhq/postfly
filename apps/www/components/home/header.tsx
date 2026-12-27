"use client"

import Link from "next/link"
import { useRef, useState, type ComponentProps } from "react"

import { Icon } from "@/components/home/icons"
import { ButtonLink, WRAP } from "@/components/home/parts"
import { LINKS, SECTIONS } from "@/lib/links"
import { cn } from "@workspace/ui/lib/utils"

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
 * The header stays at the top while the page scrolls. Up to 960 pixels wide, a menu button
 * takes the place of its links and buttons, and opens them in a panel below it.
 */
export function Header() {
  const [open, setOpen] = useState(false)
  const button = useRef<HTMLButtonElement>(null)
  const close = () => setOpen(false)

  return (
    <header
      className="sticky top-0 z-50 border-b border-stone-300/60 bg-stone-50/72 backdrop-blur-[16px] backdrop-saturate-[180%]"
      onKeyDown={(event) => {
        if (event.key === "Escape" && open) {
          close()
          button.current?.focus()
        }
      }}
    >
      <div className={cn(WRAP, "flex items-center justify-between gap-x-8 gap-y-3 py-2")}>
        <a href={SECTIONS.top} className="flex py-1.5">
          <img
            src="/brand/postfly-logo-light.svg"
            alt="Postfly"
            className="block h-[26px] w-auto"
          />
        </a>
        <nav
          aria-label="Main"
          className="flex items-center gap-x-[26px] gap-y-1 text-[14px] font-medium upto-960:hidden"
        >
          {NAV.map(({ href, label }) => (
            <NavLink key={label} href={href} className="py-2 text-stone-700 no-underline">
              {label}
            </NavLink>
          ))}
        </nav>
        <div className="flex gap-2.5 upto-960:hidden">
          <ButtonLink href={LINKS.github} look="light" small>
            <Icon name="star" className="size-[18px]" />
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
          className="hidden size-11 cursor-pointer items-center justify-center rounded-[10px] border border-stone-200 bg-white/70 p-0 text-stone-900 upto-960:inline-flex"
        >
          <Icon name={open ? "close" : "menu"} className="size-[22px]" />
        </button>
      </div>
      <div hidden={!open}>
        <div id="mobile-menu" className="hidden border-t border-stone-300/60 upto-960:block">
          <nav aria-label="Mobile" className={cn(WRAP, "flex flex-col pt-1 pb-5")}>
            {NAV.map(({ href, label }) => (
              <NavLink
                key={label}
                href={href}
                onClick={close}
                className="box-content flex min-h-12 items-center border-b border-stone-200 text-[16px] font-medium text-stone-900 no-underline"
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
                <Icon name="star" className="size-[18px]" />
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
