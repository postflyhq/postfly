import { Faq } from "@/components/home/faq"
import { Features } from "@/components/home/features"
import { FinalCta } from "@/components/home/final-cta"
import { Footer } from "@/components/home/footer"
import { Header } from "@/components/home/header"
import { Hero } from "@/components/home/hero"
import { HowItWorks } from "@/components/home/how-it-works"
import { Inspector } from "@/components/home/inspector"
import { OpenSource } from "@/components/home/open-source"
import { SelfHosting } from "@/components/home/self-hosting"
import { ServiceRequest } from "@/components/home/service-request"

/**
 * The striped band at the very top, which scrolls away under the header: orange and black, with
 * the ground of the page in its gaps. In the dark theme, the ground is its black.
 */
const STRIPES =
  "h-1.5 bg-[repeating-linear-gradient(-45deg,var(--color-orange-500)_0_12px,transparent_12px_18px,var(--color-stone-900)_18px_30px,transparent_30px_36px)] dark:bg-[repeating-linear-gradient(-45deg,var(--color-orange-500)_0_12px,transparent_12px_24px)]"

/**
 * The homepage, as design/website-reference/index.html draws it, and dark in the dark theme.
 * Its lines have the browser's own height unless a part sets one. The top that the logo leads to
 * (`#top`) is the page itself, above the stripes and the header, not the first section.
 */
export default function HomePage() {
  return (
    <div
      id="top"
      className="min-w-[320px] bg-stone-50 leading-[normal] text-stone-900 [color-scheme:light] dark:bg-stone-950 dark:text-stone-50 dark:[color-scheme:dark]"
    >
      <div aria-hidden="true" className={STRIPES} />
      <Header />
      <main>
        <Hero />
        <HowItWorks />
        <Inspector />
        <Features />
        <SelfHosting />
        <ServiceRequest />
        <OpenSource />
        <Faq />
        <FinalCta />
      </main>
      <Footer />
    </div>
  )
}
