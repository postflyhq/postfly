import { createMDX } from "fumadocs-mdx/next"
import type { NextConfig } from "next"

// postfly.org is files on Cloudflare, with no server of Next.js behind them.
const config: NextConfig = {
  output: "export",
  images: { unoptimized: true },
  transpilePackages: ["@workspace/ui"],
}

export default createMDX()(config)
