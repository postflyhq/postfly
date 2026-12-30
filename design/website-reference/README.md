# postfly.org: design reference

`index.html` is the **approved design** of the postfly.org homepage. Open it in a browser; it is self-contained apart from Google Fonts. Treat it as the source of truth for:

- copy (every word), section order and layout
- colors, font families, sizes and weights, spacing, borders and radii
- the hero flow animation: structure, colors and timing
- the copy-to-clipboard button

Build it as described in `IMPLEMENTATION_PLAN.md`, **Phase 10**. The page is plain HTML with inline styles, so read exact values straight from the source.

## Files

| File | What it is |
|---|---|
| `index.html` | The full homepage, including the animation (CSS keyframes) and the copy button (a small script at the end). |
| `brand/postfly-logo-light.svg` | Logo for light backgrounds: header, flow-diagram hub. |
| `brand/postfly-logo-dark.svg` | Logo for dark backgrounds: footer. |
| `brand/postfly-mark.svg` | Bird only. The closing CTA inlines it as SVG. **The bird uses the same colors on light and dark backgrounds**; only the wordmark color changes. |

## Design tokens used on the page

| Token | Value |
|---|---|
| Page background | `#FAFAF9` (stone-50); alternate sections `#FFFFFF` |
| Text | `#1C1917` (stone-900); secondary `#57534E` (stone-600); muted `#A8A29E` on dark |
| Dark bands and code blocks | `#0C0A09` and `#1C1917`, borders `#292524` |
| **Primary button** | background `#EA580C`, **white** text, Outfit 600 15px, height 44px, radius 10px |
| Headline accent ("webhook.") | `#EA580C` |
| Eyebrow and link text | `#C2410C` |
| Headings | **Outfit 700**, letter-spacing −0.015em (Outfit is the logo wordmark's font) |
| Body | Inter 400/500/600 |
| Code | JetBrains Mono 400/500 |
| Max content width | 1200px with 32px side padding (20px under 640px) |
| Header | About **56px** tall: 8px vertical padding, 26px logo, 14px nav links, 40px-tall header buttons. **Pinned** (`position: sticky; top: 0`) with a frosted-glass look: background `rgba(250,250,249,.72)`, `backdrop-filter: saturate(180%) blur(16px)`, bottom border `rgba(214,211,209,.6)`. The striped top border scrolls away; the header stays. |

## Mobile

The page is fully responsive. Check it at 390px wide, a typical phone.

- **Header, under 960px:** the nav links and buttons are replaced by a 44×44 **hamburger** button.
  - It opens a panel under the header: five 48px-tall links, then full-width "Star on GitHub" and "Get started" buttons.
  - The icon becomes ✕ while open, and `aria-expanded` follows.
  - Tapping any link closes the panel.
  - In the reference, a small script at the end of `index.html` does this; in Next.js, use component state.
- **Hero animation, under 760px:** the wide diagram is swapped for a **vertical version**, the second copy inside `.only-narrow`:
  - Senders in a row on top (short names: Stripe, GitHub, HMAC, Unknown), the Postfly hub in the middle, services in a row at the bottom (billing, ledger, ci-runner, slack).
  - It uses a 340×470 stage with the same packets, flashes and 8s timeline. Nothing scrolls sideways.
- **Under 640px:**
  - Section padding drops from 104px to 64px.
  - The animation panel's padding becomes 16px 14px 20px.
  - The closing CTA's inner padding becomes 48px 20px.
  - Card grids collapse to one column.
- The headline scales between 36px and 70px.

## Hero animation ("Webhooks in flight")

- **Stage:** a 1136×340 coordinate system. Connectors and moving packets are **one SVG** with `viewBox="0 0 1136 340"`. Cards are HTML, absolutely positioned in percentages, and sized with container-query units (`cqw`) so the whole stage scales together. Below 760px the stage keeps `min-width: 760px` and scrolls sideways.
- **Packets** are SVG paths with a moving dash:
  - `stroke-dasharray: 22px 3000px`, animating `stroke-dashoffset` from `22px` to `-<path length>`.
  - The path length is in the `--l` custom property.
  - Timing: `8s cubic-bezier(.45,0,.25,1) infinite both`, travelling during the first 20% of the loop.
  - Each packet starts at its own `animation-delay`.
- **Flashes:** card and step highlights are absolutely positioned overlays (`.hit`) that fade in and out on the same 8s loop. Pop-up labels (`.pop`) stay visible a little longer.
- **Reduced motion:** under `prefers-reduced-motion: reduce`, all of these animations are off.

**Timeline** (seconds within the 8s loop; a packet arrives 1.6s after it leaves):

| t | What happens |
|---|---|
| 0.0 | Stripe card flashes and an `invoice.paid` packet leaves |
| 1.6 / 1.8 / 2.0 / 2.2 | Hub steps light up in turn: Verify → Store → Route → Deliver |
| 2.0 | GitHub `push` packet leaves |
| 2.2 | Packets leave for `billing-api` and `ledger-worker` (fan-out) |
| 3.6 | Unknown sender's **red** forged packet leaves; GitHub arrives, steps light up 3.6–4.2 |
| 3.8 | `billing-api` flashes green; `ledger-worker` flashes amber with "503 · retrying" |
| 4.2 | Packet leaves for `ci-runner` (arrives 5.8, green) |
| 4.6 | Deliver step flashes amber; retry packet leaves for `ledger-worker` (arrives 6.2, green) |
| 5.2 | Verify step flashes **red**; "Forged request rejected · 401" appears in the hub |
| 5.4 | "Any HMAC sender" `order.created` packet leaves; steps light up 7.0–7.6 |
| 7.6 | Packet leaves for `slack-alerts` (arrives at 1.2 of the next loop, green) |

## Mock content

- The dashboard preview card (event IDs, timings, filter rule), the HTTP request sample and the flow diagram's service names are illustrative. Keep them as they are.
- `href="#docs"`, `#github`, `#issues` and so on are placeholders: wire them to real routes and URLs.
- `ghcr.io/<owner>/postfly` uses the maintainer's GitHub username.
