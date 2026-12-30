import { FlightPanel } from "@/components/home/flight-panel"
import { Icon } from "@/components/home/icons"
import { ButtonLink, DISPLAY, WRAP } from "@/components/home/parts"
import { LINKS, SECTIONS } from "@/lib/links"
import { DESCRIPTION } from "@/lib/site"
import { cn } from "@workspace/ui/lib/utils"

/**
 * The senders that Postfly has a signature preset for. GitHub and Stripe are shown by their
 * logos: the files of their brand kits as they are (github.com/logos, the logo with its word, and
 * stripe.com/newsroom/brand-assets, the wordmark), in the colors that each allows on a light and
 * on a dark ground. Each logo is as tall as its words look as large as the others.
 */
const LOGOS = [
  {
    name: "GitHub",
    light: "/logos/github-lockup-black.svg",
    dark: "/logos/github-lockup-white.svg",
    size: { width: 416, height: 95 },
    className: "h-4",
  },
  {
    name: "Stripe",
    light: "/logos/stripe-wordmark-slate.svg",
    dark: "/logos/stripe-wordmark-white.svg",
    size: { width: 360, height: 151 },
    className: "h-[19px]",
  },
]

/** A preset, as tall as its words are in the design, also when it is a logo. */
const CHIP =
  "inline-flex h-[29px] items-center rounded-full border border-stone-200 bg-stone-100 px-2.5 dark:border-stone-800 dark:bg-stone-900"

export function Hero() {
  return (
    <section className="pt-9 pb-24">
      <div className={cn(WRAP, "flex flex-col items-center gap-4 text-center")}>
        <div className="inline-flex items-center gap-2 rounded-full border border-stone-200 bg-white px-3.5 py-1.5 text-[13px] font-medium text-stone-700 dark:border-stone-800 dark:bg-stone-900 dark:text-stone-300">
          <span aria-hidden="true" className="size-[7px] rounded-full bg-orange-500" />
          Open source webhook gateway · Apache-2.0
        </div>
        <h1 className={cn(DISPLAY, "m-0 text-[clamp(36px,5.2vw,70px)] leading-[1.02] font-bold")}>
          A safe landing for every <span className="text-orange-600">webhook.</span>
        </h1>
        <p className="m-0 max-w-[980px] text-[19px] leading-[1.5] text-stone-600 dark:text-stone-400">
          {DESCRIPTION}
        </p>
        <div className="mt-2 flex flex-wrap justify-center gap-3">
          <ButtonLink href={SECTIONS.start} look="primary">
            Get started
            <Icon name="arrow" className="size-[18px]" />
          </ButtonLink>
          <ButtonLink href={LINKS.github} look="light">
            <Icon name="github" className="size-[18px]" />
            View on GitHub
          </ButtonLink>
        </div>
      </div>
      <div className={cn(WRAP, "mt-8")}>
        <FlightPanel />
        <div className="mt-6 flex justify-center">
          <div className="flex flex-wrap items-center justify-center gap-2 text-[14px] text-stone-600 dark:text-stone-400">
            <span className="mr-1">Signature presets</span>
            {LOGOS.map(({ name, light, dark, size, className }) => (
              <span key={name} className={cn(CHIP, "px-3")}>
                <img
                  src={light}
                  alt={name}
                  {...size}
                  className={cn("w-auto dark:hidden", className)}
                />
                <img
                  src={dark}
                  alt={name}
                  {...size}
                  className={cn("hidden w-auto dark:block", className)}
                />
              </span>
            ))}
            <span className={cn(CHIP, "font-mono text-[13px] text-stone-800 dark:text-stone-200")}>
              Any HMAC-SHA256
            </span>
          </div>
        </div>
      </div>
    </section>
  )
}
