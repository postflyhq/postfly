import { defineConfig } from "vitest/config"

export default defineConfig({
  // tsconfig.json leaves JSX to Next.js (`preserve`), so the tests compile it themselves, and
  // find `@/` where tsconfig.json says.
  oxc: { jsx: { runtime: "automatic" } },
  resolve: { tsconfigPaths: true },
  test: {
    environment: "node",
    include: ["{app,components,lib}/**/*.test.{ts,tsx}"],
  },
})
