import { Eyebrow, SECTION, SectionTitle, WRAP } from "@/components/home/parts"
import { cn } from "@workspace/ui/lib/utils"

/** The screenshots of the README, in pixels, which are twice what they show. */
export const SCREENSHOT = { width: 2560, height: 1650 }

/** What the screenshots show, as the README says it. */
export const SCREENSHOT_ALT =
  "The page of a Stripe webhook in Postfly: when it came, that its signature was checked, and its deliveries to two destinations, one of which succeeded while the other is being tried again, with why it fails"

/** A screenshot, as wide as its window. */
const SHOT = "block h-auto w-full"

/**
 * The page of an event in the web UI, as the README shows it (`app/screenshots`), in the theme
 * of the site. Each theme has its screenshot, and a browser loads only the one that it shows:
 * a lazy image that is not drawn is not loaded.
 */
function Screenshot() {
  return (
    <div className="overflow-hidden rounded-[20px] border border-stone-200 bg-white shadow-inspector dark:border-stone-800 dark:bg-stone-950">
      <div
        aria-hidden="true"
        className="flex gap-2 border-b border-stone-200 px-[18px] py-3.5 dark:border-stone-800"
      >
        {[0, 1, 2].map((dot) => (
          <span key={dot} className="size-2.5 rounded-full bg-stone-300 dark:bg-stone-700" />
        ))}
      </div>
      <img
        src="/screenshots/light.png"
        alt={SCREENSHOT_ALT}
        {...SCREENSHOT}
        loading="lazy"
        decoding="async"
        className={cn(SHOT, "dark:hidden")}
      />
      <img
        src="/screenshots/dark.png"
        alt={SCREENSHOT_ALT}
        {...SCREENSHOT}
        loading="lazy"
        decoding="async"
        className={cn(SHOT, "hidden dark:block")}
      />
    </div>
  )
}

/**
 * The size of the other titles where the title fits on one line in it, and smaller where it does
 * not: the title is 16.4 times as wide as its size, and 5.9 hundredths of the section's width
 * (`cqw`) leave it a little room. A size takes the height of the lines with it, so that is here
 * again.
 */
const ONE_LINE = "text-[min(clamp(34px,4vw,52px),5.9cqw)] leading-[1.05] whitespace-nowrap"

export function Inspector() {
  return (
    <section id="inspector" className={cn(WRAP, SECTION, "@container flex flex-col gap-14")}>
      <div className="flex flex-col gap-5">
        <Eyebrow>Inspector</Eyebrow>
        <SectionTitle className={ONE_LINE}>See every attempt. Replay any event.</SectionTitle>
      </div>
      <Screenshot />
    </section>
  )
}
