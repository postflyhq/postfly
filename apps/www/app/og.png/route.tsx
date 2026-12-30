import { readFile } from "node:fs/promises"
import { join } from "node:path"
import { ImageResponse } from "next/og"

import { SHARED_IMAGE } from "@/lib/site"

/*
 * The picture that a link to the site shows where it is shared: the logo and the headline of
 * the homepage on its background, under the striped band of its closing section. The build
 * draws it once, as a file with the extension of a picture, which a static host serves as one.
 * The colors are Tailwind's (`tw`): next/og has the palette in which the design's stone and
 * orange are, step for step.
 */

export const revalidate = false

const LOGO_HEIGHT = 64
const LINES = ["A safe landing for", "every"]
/** In orange, after a space that the end of a line of next/og would not drop. */
const LAST = "\u00a0webhook."

/** The bands of the stripes across the band, each as wide as a stripe of 45° is. */
const BANDS = ["bg-orange-500", "bg-stone-50", "bg-stone-900", "bg-stone-50"]
const WIDTHS = [16, 8, 16, 8].map((width) => width * Math.SQRT2)
const STRIPES = Array.from({ length: 80 }, (_, index) => index % 4)

/**
 * Outfit in the weight of the headline, with only its letters. next/og reads TrueType, which
 * Google Fonts sends to a client that it does not know.
 */
async function outfit(text: string) {
  const query = `family=Outfit:wght@700&text=${encodeURIComponent(text)}`
  const css = await fetch(`https://fonts.googleapis.com/css2?${query}`, {
    cache: "force-cache",
  }).then((response) => response.text())
  const file = /src: url\((.+?)\) format\('(?:opentype|truetype)'\)/.exec(css)?.[1]
  if (file === undefined) throw new Error("Google Fonts sent no TrueType file of Outfit.")
  return fetch(file, { cache: "force-cache" }).then((response) => response.arrayBuffer())
}

export async function GET() {
  const logo = await readFile(join(process.cwd(), "public/brand/postfly-logo-light.svg"), "utf8")
  const [width, height] = /viewBox="0 0 ([\d.]+) ([\d.]+)"/.exec(logo)?.slice(1).map(Number) ?? []
  if (!width || !height) throw new Error("The logo has no size.")
  const font = await outfit(LINES.join(" ") + LAST)

  return new ImageResponse(
    <div tw="flex h-full w-full flex-col bg-stone-50" style={{ fontFamily: "Outfit" }}>
      <div tw="flex h-4 w-full overflow-hidden">
        <div tw="flex h-full" style={{ marginLeft: -24 }}>
          {STRIPES.map((band, index) => (
            <div
              key={index}
              tw={`h-full ${BANDS[band]}`}
              style={{ width: WIDTHS[band], flexShrink: 0, transform: "skewX(-45deg)" }}
            />
          ))}
        </div>
      </div>
      <div tw="flex flex-1 flex-col justify-between px-20 pt-[72px] pb-20">
        <img
          src={`data:image/svg+xml;base64,${Buffer.from(logo).toString("base64")}`}
          alt=""
          width={Math.round((width / height) * LOGO_HEIGHT)}
          height={LOGO_HEIGHT}
        />
        <div
          tw="flex flex-col text-[100px] leading-[1.02] font-bold text-stone-900"
          style={{ letterSpacing: "-0.015em" }}
        >
          <span>{LINES[0]}</span>
          <span tw="flex">
            {LINES[1]}
            <span tw="text-orange-600">{LAST}</span>
          </span>
        </div>
      </div>
    </div>,
    {
      width: SHARED_IMAGE.width,
      height: SHARED_IMAGE.height,
      fonts: [{ name: "Outfit", data: font, weight: 700 }],
    }
  )
}
