import { Icon } from "@/components/home/icons"
import { CodeWindow, Eyebrow, Lead, SECTION, SectionTitle, WRAP } from "@/components/home/parts"
import { cn } from "@workspace/ui/lib/utils"

const NEEDS = ["Docker", "PostgreSQL 18+", "One open port"]

/** A key at the top of the file or of a service. */
const Key = ({ children }: { children: string }) => (
  <span className="text-orange-300">{children}</span>
)

/**
 * The Compose file, shorter than deploy/compose.yml: what it starts, and how. Its image, its
 * settings and its volumes are those of the file (`self-hosting.test.ts`). Its box is as wide as
 * its longest line, or else below the text, so that it scrolls sideways only on a phone.
 */
function ComposeFile() {
  return (
    <CodeWindow
      name="compose.yml"
      note="the entire deployment"
      className="box-content flex-[1_1_max-content] border border-stone-800"
    >
      <Key>name:</Key> postfly{"\n"}
      <Key>services:</Key>
      {"\n  "}
      <Key>postgres:</Key>
      {`
    image: postgres:18
    environment:
      POSTGRES_DB: postfly
      POSTGRES_USER: postfly
      POSTGRES_PASSWORD: \${POSTFLY_DATABASE_PASSWORD:-postfly}
    volumes:
      - pgdata:/var/lib/postgresql
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U postfly"]

  `}
      <Key>postfly:</Key>
      {`
    image: ghcr.io/postflyhq/postfly:latest
    depends_on:
      postgres: { condition: service_healthy }
    ports:
      - "8080:8080"
    environment:
      POSTFLY_DATABASE_URL: jdbc:postgresql://postgres/postfly
      POSTFLY_DATABASE_USERNAME: postfly
      POSTFLY_DATABASE_PASSWORD: \${POSTFLY_DATABASE_PASSWORD:-postfly}
    volumes:
      - postfly-data:/data   # encryption key lives here

`}
      <Key>volumes:</Key>
      {`
  pgdata:
  postfly-data:`}
    </CodeWindow>
  )
}

export function SelfHosting() {
  return (
    <section id="self-host" className="bg-stone-950 text-stone-200">
      <div className={cn(WRAP, SECTION, "flex flex-wrap items-center gap-14")}>
        <div className="flex min-w-0 flex-[1_1_420px] flex-col gap-5">
          <Eyebrow>Self-hosting</Eyebrow>
          <SectionTitle className="text-stone-50">
            The whole stack: one container and Postgres
          </SectionTitle>
          <Lead className="text-stone-400">
            The queue is a Postgres table. Backups, upgrades and monitoring work the way they
            already do for your database, and there&apos;s nothing else to babysit.
          </Lead>
          <div className="mt-2 flex flex-col gap-3">
            <span className="text-[13px] font-semibold tracking-[0.08em] text-stone-400 uppercase">
              Everything it needs
            </span>
            <div className="flex flex-wrap gap-2.5">
              {NEEDS.map((need) => (
                <span
                  key={need}
                  className="inline-flex items-center gap-1.5 rounded-full border border-stone-800 px-3.5 py-2 text-[14px] text-stone-300"
                >
                  <Icon name="check" className="size-[15px] text-orange-600" />
                  {need}
                </span>
              ))}
            </div>
          </div>
          <p className="mt-2 mb-0 text-[15px] leading-[1.6] text-stone-400">
            Runs wherever Docker runs: a small VPS, a home lab, or next to your services in
            Kubernetes. Several instances can share one database.
          </p>
        </div>
        <ComposeFile />
      </div>
    </section>
  )
}
