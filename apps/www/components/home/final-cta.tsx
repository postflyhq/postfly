import { Fragment } from "react"

import { CopyButton } from "@/components/home/copy-button"
import { ButtonLink, CODE, DISPLAY, SECTION, WRAP } from "@/components/home/parts"
import { LINKS, QUICKSTART } from "@/lib/links"
import { cn } from "@workspace/ui/lib/utils"

/**
 * The striped border of the brand, as wide as the box is round: orange and black, with the ground
 * in its gaps. In the dark theme, the ground is its black.
 */
const STRIPES =
  "bg-[repeating-linear-gradient(-45deg,var(--color-orange-500)_0_16px,transparent_16px_24px,var(--color-stone-900)_24px_40px,transparent_40px_48px)] dark:bg-[repeating-linear-gradient(-45deg,var(--color-orange-500)_0_16px,transparent_16px_32px)]"

export function FinalCta() {
  return (
    <section id="start" className={cn(WRAP, SECTION)}>
      <div className={cn("rounded-[26px] p-2", STRIPES)}>
        <div className="flex flex-col items-center gap-6 rounded-[19px] bg-stone-50 px-8 py-[72px] text-center dark:bg-stone-950 upto-640:px-5 upto-640:py-12">
          <img src="/brand/postfly-mark.svg" alt="Postfly bird" className="size-[72px]" />
          <h2
            className={cn(
              DISPLAY,
              "m-0 max-w-[700px] text-[clamp(34px,4.4vw,56px)] leading-[1.05] font-bold"
            )}
          >
            Point your next webhook at&nbsp;Postfly
          </h2>
          <p className="m-0 max-w-[560px] text-[18px] leading-[1.6] text-stone-600 dark:text-stone-400">
            Two commands to a running gateway on your own machine. No config files to edit, no keys
            to generate.
          </p>
          <div className="w-full max-w-[640px] overflow-hidden rounded-[14px] bg-stone-900 text-left">
            <div className="flex items-center justify-between gap-3 pt-2 pr-2 pl-6">
              <span className="text-[13px] font-medium text-stone-400">Quickstart</span>
              <CopyButton text={QUICKSTART.join("\n")} label="Copy the install commands" />
            </div>
            <pre className={cn(CODE, "pt-3")}>
              {QUICKSTART.map((command, index) => (
                <Fragment key={command}>
                  {index > 0 && "\n"}
                  <span className="text-orange-400">$</span>
                  {` ${command}`}
                </Fragment>
              ))}
            </pre>
          </div>
          <div className="flex flex-wrap justify-center gap-3">
            <ButtonLink href={LINKS.quickstart} look="primary">
              Read the quickstart
            </ButtonLink>
            <ButtonLink href={LINKS.github} look="outline">
              View on GitHub
            </ButtonLink>
          </div>
        </div>
      </div>
    </section>
  )
}
