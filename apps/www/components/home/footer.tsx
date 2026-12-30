import Link from "next/link"

import { WRAP } from "@/components/home/parts"
import { LINKS } from "@/lib/links"
import { cn } from "@workspace/ui/lib/utils"

const COLUMNS = [
  {
    title: "Product",
    links: [
      ["Quickstart", LINKS.quickstart],
      ["Documentation", LINKS.docs],
      ["Providers", LINKS.providers],
      ["Changelog", LINKS.changelog],
    ],
  },
  {
    title: "Project",
    links: [
      ["GitHub", LINKS.github],
      ["Good first issues", LINKS.goodFirstIssues],
      ["Contributing", LINKS.contributing],
      ["Security policy", LINKS.security],
    ],
  },
]

export function Footer() {
  return (
    <footer className="bg-stone-950 text-stone-400 dark:border-t dark:border-stone-800">
      <div className={cn(WRAP, "flex flex-col gap-12 pt-[72px] pb-10")}>
        <div className="flex flex-wrap justify-between gap-x-16 gap-y-10">
          <div className="flex max-w-[320px] flex-col gap-4">
            <img
              src="/brand/postfly-logo-dark.svg"
              alt="Postfly"
              className="h-[30px] w-auto self-start"
            />
            <p className="m-0 text-[15px] leading-[1.6]">
              The open source webhook gateway. Receive, verify, store, route and deliver, on your
              own servers.
            </p>
          </div>
          <div className="flex flex-wrap gap-x-[72px] gap-y-8">
            {COLUMNS.map((column) => (
              <nav
                key={column.title}
                aria-label={column.title}
                className="flex flex-col gap-2.5 text-[15px]"
              >
                <span className="text-[13px] font-semibold tracking-[0.08em] text-stone-50 uppercase">
                  {column.title}
                </span>
                {column.links.map(([label, href]) =>
                  href!.startsWith("/") ? (
                    <Link key={label} href={href!} className="text-stone-300 no-underline">
                      {label}
                    </Link>
                  ) : (
                    <a key={label} href={href} className="text-stone-300 no-underline">
                      {label}
                    </a>
                  )
                )}
              </nav>
            ))}
          </div>
        </div>
        <div className="flex flex-wrap justify-between gap-x-6 gap-y-3 border-t border-stone-800 pt-6 text-[14px]">
          <span>© 2026 Postfly</span>
          <span>Released under the Apache-2.0 license</span>
        </div>
      </div>
    </footer>
  )
}
