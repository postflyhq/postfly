import Link from "next/link"

/** A stand-in, until the homepage of the design reference takes its place. */
export default function HomePage() {
  return (
    <main className="flex flex-1 flex-col items-center justify-center gap-4 p-8 text-center">
      <h1 className="font-display text-4xl font-bold">Postfly</h1>
      <p className="text-fd-muted-foreground">Open source, self-hosted webhook gateway.</p>
      <Link href="/docs" className="font-medium underline">
        Documentation
      </Link>
    </main>
  )
}
