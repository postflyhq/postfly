# Postfly

Postfly is an open source, self-hosted webhook gateway. It receives webhooks on stable URLs,
verifies provider signatures, stores every request before acknowledging it, routes each event to
one or more destinations, delivers with retries, and lets users inspect and replay everything
from a web UI. It is receiving-first: sending webhooks to third parties is out of scope.

Deployment is one app container plus PostgreSQL. Protect that in every decision.

## Layout

- `backend/`: the Spring Boot app (Java 25, Maven, PostgreSQL 18). Code is packaged by feature
  under `org.postfly`, not by layer. It is not a pnpm workspace and has no `package.json`.
- `apps/web/`: the Next.js app. It is built as a static export and served by Spring Boot from
  the same origin. It has its own `AGENTS.md` with the Next.js rules; read it before changing
  the web app.
- `apps/www/`: the website, postfly.org: the homepage and the guides of `docs/`, on Next.js and
  Fumadocs. It is a static export of its own and no part of the image. Its `AGENTS.md` has the
  Next.js rules and where the docs of Fumadocs are.
- `packages/ui/`: shared shadcn/ui components and the theme CSS, imported as `@workspace/ui/...`.
- `packages/eslint-config/`, `packages/typescript-config/`: shared tooling config.
- `brand/`: the source logo files. `deploy/`: the Docker Compose files, and the load test in
  `deploy/loadtest/`. The root `Dockerfile` builds the web app, embeds it in the backend jar
  and produces one image.
- `design/website-reference/`: the approved design of the homepage of postfly.org.

Keep the names the shadcn CLI generated (`apps/web`, `packages/ui`, the config packages, the
`@workspace/*` scope).

## Commands

Backend, run in `backend/` with JDK 25. The tests need Docker, because they start PostgreSQL in a
container.

- `./mvnw verify`: compile, run the tests and check the formatting.
- `./mvnw spotless:apply`: format the Java code.
- `./mvnw spring-boot:run`: start the app on port 8080. It expects PostgreSQL on
  `localhost:5432` (see `CONTRIBUTING.md`). Without `POSTFLY_ENCRYPTION_KEY` it makes a key on its
  first start and keeps it in `backend/data/`.
- `./mvnw spring-boot:test-run`: start the app with a throwaway PostgreSQL container and a
  fixed test key.
- `./mvnw test -Dtest=OpenApiCopyTests -Dpostfly.openapi.write=true`: write the copy of the
  OpenAPI document that the web app's client is generated from, after a change of the API.

Web, run at the repository root. The pnpm version is pinned in `package.json`.

- `pnpm install`: install dependencies.
- `pnpm dev`: start the web app on port 3000 and the website on port 3001. The web app proxies
  `/api` to the backend on port 8080.
- `pnpm format`: format with Prettier. `pnpm format:check` only checks.
- `pnpm exec turbo run lint typecheck test build`: what CI runs. Lint fails on warnings.
- `pnpm --filter web test`: run the tests of the web app (Vitest).
- `pnpm --filter web generate:api`: generate the types of the API client again, after the
  copy of the OpenAPI document changed.
- `pnpm --filter web e2e`: build the export, start a throwaway Postfly with it on port 18080
  and run the end-to-end tests (Playwright). It needs JDK 25 and Docker, as the backend tests
  do, and once the browser: `pnpm --filter web exec playwright install chromium`.
- `pnpm --filter www e2e`: build the website, serve its export on port 18081 as Cloudflare
  serves it and run its end-to-end tests (Playwright). They use the browser of the web app's
  tests, one version of Playwright for both.
- `pnpm --filter www screenshots`: build the website and compare the homepage with its approved
  pictures, in the Docker image of Playwright. `--update-snapshots` draws them again.

Whole stack, built from the checkout:
`docker compose -f deploy/compose.yml -f deploy/compose.build.yml up --build`.

## Conventions

- **Small, focused changes.** One feature or one phase of work per pull request, in small
  commits with clear messages. Commit messages follow Conventional Commits
  (`feat(backend): ...`, `fix(web): ...`) and carry a DCO sign-off (`git commit -s`).
- **Tests are first-class.** Every behavior that a change promises has a test. Use
  Testcontainers for anything that touches the database. Don't mock the database in
  integration tests.
- **Tests stay on this machine.** A test that sends a request sends it to `StubDestination`,
  or to a program that it started itself (`ReceiverExamplesTests`). A URL in a test has
  `127.0.0.1` or a name that ends in `.test` as its host, never a real domain, so that a check
  that fails cannot send anything out. The delivery worker is off in the application that the
  tests share (`@IntegrationTest`). A test of the worker starts one of its own and stops it
  again.
- **The ingest path stays minimal.** No outbound calls, no parsing beyond what verification and
  deduplication need, one transaction.
- **Never lose the raw body.** Store and forward the exact bytes. Never re-serialize JSON before
  verifying or forwarding it.
- **Security defaults.** Constant-time signature comparison, encrypted secrets, no secrets or
  request bodies in logs, and an SSRF guard on every delivery attempt.
- **No new infrastructure.** No Redis, Kafka, RabbitMQ or separate frontend server. If something
  seems to need one, stop and ask.
- **Scope discipline.** If a feature is in the out-of-scope list below, don't build it, even
  partially. Propose it in the pull request description instead.
- Use `java.time` and UTC everywhere. Store timestamps as `timestamptz`.
- Public API names and JSON fields are `camelCase`. Database columns are `snake_case`.
- Update the docs in the same pull request as the behavior change. Every setting is listed in
  `docs/configuration.md`. A link between the guides names a heading as GitHub does
  (`deliveries.md#sending-again`). `DocsLinksTests` follows every one, so reword a heading
  together with the links to it. A guide links a file outside `docs/`, such as `SECURITY.md`,
  by its address on GitHub (`https://github.com/postflyhq/postfly/blob/main/SECURITY.md`),
  because the website publishes the guides alone. `DocsLinksTests` follows such a link too, and
  fails on a link of a guide that leads out of `docs/` by a path.
- A guide in `docs/` starts with front matter that has its `title` and a `description`, for the
  website that publishes the guides, and then with its heading, which is the title
  (`GuidesTests`). A description is one or two sentences, wrapped as YAML continues a line.
  The README lists every guide in its table, by its title and with a sentence.
- The website publishes the guides from `main`, also what no release has yet. A guide marks such
  a feature with a note of GitHub's Markdown: `> [!NOTE]`, then `> Coming in the next release:
  ...`. The pull request of the release takes the notes away: `GuidesTests` fails while one is
  left and `CHANGELOG.md` has the version that the pom has next.
- The README is for those who run Postfly: its start is the one of `docs/quickstart.md`
  (`DeployFilesTests`). How to build, test and change Postfly is in `CONTRIBUTING.md`, and how
  to report a vulnerability in `SECURITY.md`.
- A new issue starts with a form of `.github/ISSUE_TEMPLATE`, and a vulnerability goes to
  `SECURITY.md` instead. GitHub leaves out a form that it cannot read, so `IssueTemplatesTests`
  holds the forms to its schema. A form links a file by its address on GitHub, as a guide does:
  a relative link leads nowhere from an issue. The guides as a whole are read on the website:
  the chooser and the Compose file lead to their pages there.
- A guide says what Postfly does in the words of the web UI, and the tests hold it to the code:
  `ProvidersGuideTests` what `docs/providers.md` says about the verifiers,
  `DeployFilesTests` the commands of `docs/quickstart.md` and `docs/backup-and-upgrade.md`, the
  Caddy files of `docs/security.md` and the Ollama of `docs/ai.md`, and `AiGuideTests` and
  `RedactionGuideTests` the settings of `docs/ai.md` and what it shows of a body. What a
  provider or a tool does, such as the names in its dashboard, comes from its current
  documentation. A command or a file of a guide is tried as it stands, on a Compose project of
  its own, before it goes in.
- When unsure about a provider's signature format, a library version or an API, check the
  current official documentation instead of guessing. Use the latest stable versions.
- A new provider verifier follows `docs/adding-a-verifier.md`. Keep that guide accurate when
  the verifier interface or its test helpers change. An agent that adds one follows the skill
  `skills/add-postfly-provider`, which goes by that guide: keep the two in step. The contributor
  reads and checks everything that the agent writes before it is sent.

### Persistence

- Every table has an entity class and a `JpaRepository` interface, in the package of its
  feature. Flyway owns the schema. Hibernate only checks that the entities fit it
  (`ddl-auto: validate`).
- An entity has a `protected` no-argument constructor, a public constructor that takes what a
  new row needs, and getters. Setters and methods named for what they do (`rename`) exist only
  for what may change. Relations are lazy `@ManyToOne`.
- Ids are UUIDv7: `@UuidGenerator(style = VERSION_7)` where Hibernate inserts the row, the
  column default `uuidv7()` where SQL does.
- A statement that needs more than JPA offers stays SQL, as a native `@Query` on the
  repository. Those are the check of the encryption key and the event insert (both
  `ON CONFLICT DO NOTHING`), the pages of the list of events and of the audit log (they look
  into JSON and compare a pair of values), the delivery queue (`FOR UPDATE SKIP LOCKED`, guarded
  updates, the database's clock), the retries of failed deliveries (`INSERT ... SELECT` with
  `ON CONFLICT DO NOTHING`, and what a dry run of `bulk_retry` finds, by their condition), the
  lock reads (`FOR KEY SHARE`, `FOR NO KEY UPDATE` before a
  source, a destination or a connection is changed, and `FOR UPDATE SKIP LOCKED` before old
  events are deleted), the oldest events (`LIMIT`), the deletion of the oldest entries of the
  audit log (`LIMIT`, `FOR UPDATE SKIP LOCKED`), the lock for creating the first user
  (`LOCK TABLE`), the note that a session was used (it must not fail when the session is gone),
  the note of an acknowledgement on its attempt (`noteAck`), the count of failed sign-ins for
  an email address (a sum over groups), the counts of the activity (`width_bucket`, the parts
  of a period), the two changes of an API key (written back as an entity, the note of its
  use could undo its revocation), the count of the requests to a model on a day
  (`AiUsageRepository.reserve`, `ON CONFLICT DO UPDATE ... WHERE`), the latest delivery to a
  destination that succeeded and how many did (`lastSucceededAt`, `countSucceeded`: `LIMIT`,
  through the partial index `deliveries_succeeded`) and the explanation of a failure that is kept
  (`DeliveryExplanationRepository.keep`, `INSERT ... SELECT` with `ON CONFLICT DO UPDATE`). Don't
  turn one into changes of an entity.
- An entity that Hibernate never updates is `@Immutable`: `Event`, `Delivery`, `DeliveryAttempt`,
  `Session`, `SignInAttempt`, `ApiKey`, `AuditEntry`, `InstanceSetting`, `McpConfirmation`,
  `AiUsage` and `DeliveryExplanation`. A delivery changes only through the statements in
  `DeliveryRepository`, a session only through those in `SessionRepository`, an API key only through
  those in `ApiKeyRepository`, and an attempt only by the note of its acknowledgement.
- The limits of a destination hold in the claim (`DeliveryRepository.claimDue`), which takes no
  more of its deliveries than they leave room for: the deliveries under way at the instance
  (`max_concurrency`), and the ones that the instance claimed for it in the last 60 seconds
  (`rate_limit_per_minute`). The worker counts both in memory (`DeliveryWorker`), so each
  instance counts for itself. A delivery that a limit holds back is not touched: it stays due,
  with its attempts as they were. Nothing claims a delivery and puts it back.
- A destination that acknowledges later (`async_ack`) is told with every attempt where to
  (`Postfly-Ack-Url`) and with what (`Postfly-Ack-Token`, `AckToken`): a token of its own for
  each attempt, of which the delivery keeps the SHA-256 alone (`ack_token_hash`). The hash is
  stored before the request goes out (`holdAckToken`, guarded like the end of an attempt), and
  a claim that is no longer held sends nothing. A `202` leaves the delivery `AWAITING_ACK` until
  its `ack_deadline`. It holds no place of `max_concurrency`: that counts requests under way.
- The acknowledgement is `POST /ack/{deliveryId}` (`AckService`), with the token in
  `Authorization: Bearer`. It ends the wait by a statement guarded by the state, the attempt, the
  hash and the deadline (`endWait`), and notes it on the attempt, in one transaction. An id that no
  delivery has, a wrong token and the token of an attempt before are all `401`, compared in constant
  time, so that the address tells nothing about a delivery. The same acknowledgement again is
  answered as the first one was, another one is `409`. When the time is up, the attempt has failed
  and is tried again: the worker ends such waits at every look for abandoned deliveries
  (`endLateWaits`, `endLateWait`), and an acknowledgement that comes later ends its wait so before
  it is refused, so that its answer does not depend on when the worker looked. It is no part of the
  API and not in its document, and not in the audit log: the destination sends it, and its attempt
  has it. Its errors are in `docs/deliveries.md`, and `AckEndpointTests` holds every refusal to that
  table.
- The limit of acknowledgements (`AckLimit`, 600 a minute for an address, one of IPv6 by its
  network, as `ClientAddress` counts the sign-ins) is kept in memory, at each instance. A
  refusal asks nothing of the database.
- The longest timeout of a destination is a setting (`TimeoutLimit`,
  `POSTFLY_DELIVERY_MAX_TIMEOUT_MS`), which the service, the schema of the API, the tool of the
  MCP server and the buckets of the histogram of the attempts take from the bean. A claim lasts
  for the timeout of its destination and `LEASE_MARGIN`, so a long attempt is not taken back
  while it is under way.
- A value inside an entity, such as JSON or an encrypted value, is replaced and never edited in
  place. Its converter says so with `@Immutable`, which spares Hibernate a copy of the value for
  every row it reads. `PersistenceMappingTests` checks this rule and the one before it.
- A test that reads back what it stored clears the persistence context first
  (`entityManager.clear()`), so that it reads the database and not memory.

### Encryption key

- The key is found once, when Postfly starts (`EncryptionKeys`): `POSTFLY_ENCRYPTION_KEY`, or
  else the file `encryption.key` in `POSTFLY_DATA_DIR` (`KeyFile`), or else a new key, which is
  made only for a database that has no check of a key.
- A database remembers its key by a check of it (`KeyCheck`, a row in `instance_settings`). A
  start with a key that does not fit the check fails, and so does a start without a key on a
  database that has a check. Never make a key for such a database, and never replace or delete
  a key file that an earlier start wrote: a new key reads none of the stored secrets.
- A key file is written before its check, whole or not at all, and not over a file that is
  there. Instances that start at the same moment then end up with one key or do not start.
- A start that is refused says what happened and what to do about it
  (`InvalidEncryptionKeyException` has both, and its failure analyzer prints them). Nothing logs
  a key or puts one into a message.
- The tests get their key from `config/application.yml` on the test classpath, so no test
  writes a key file into the repository. A test of the key file works in a temporary folder,
  and a test that needs a database without a check creates a database
  (`EncryptionKeyStartTests`) or puts the check back (`EncryptionKeysTests`).

### Image and Compose files

- `deploy/compose.yml` starts Postfly with no editing and no `.env` file: no variable without
  a default, no `build`, and no file of the repository that it needs. People download this one
  file by itself. Its settings are ones that Postfly reads, and it does not set the encryption
  key.
- `deploy/compose.build.yml` goes on top of it and builds the image from the checkout, under a
  name of its own (`postfly:local`), so that a local build is never taken for the released
  image. CI and the load test build that way.
- The image has Postfly's data folder at `/data`, owned by the user that it runs as, and
  declares no `VOLUME`. The Compose file mounts the volume `postfly-data` there.
- The image of a release has the version of its tag: the build argument `VERSION` (`0.1.0`)
  becomes Maven's `revision`, which is the version of the pom and what Postfly shows
  (`postfly.version`). A build without it has the version in the pom, a `-SNAPSHOT`.
- A release is built for `linux/amd64` and `linux/arm64`. The stages that build the jar and the
  web UI run once, on the platform of the machine that builds (`--platform=$BUILDPLATFORM`):
  what they make is the same for both, and in an emulator a build takes many times as long.
  Only the last stage, which copies what they made, is made for each platform.
- `DeployFilesTests` holds these files, the Dockerfile and what the guides say about them to
  each other. CI starts the Compose files in a checkout that has no `.env` file.
- `deploy/quickstart-test.sh` does through the API what the quickstart has a new user do: on a
  Postfly with no admin yet, it creates one, a source that checks GitHub's signature and a
  destination, and sends a webhook that has to arrive byte for byte. The destination is a second
  source of the same Postfly (`http://postfly:8080`), so it needs no other container. CI runs it
  on the Compose files with no settings. Locally, start it on a Postfly of its own: the Compose
  file has the name `postfly`, the port 8080 and, with the build file, the image `postfly:local`.
- A release is a tag such as `v0.1.0`, with its notes in `CHANGELOG.md`, in a section that
  starts with `## [0.1.0]` (`.github/scripts/release-notes.sh`). `release.yml` runs every check
  of CI on the tag (`ci.yml` is a reusable workflow too) and pushes
  `ghcr.io/<owner>/postfly:0.1.0`, the owner in lowercase, for both platforms. It starts that
  image with the Compose file alone on an amd64 and an arm64 runner, runs the quickstart test
  with `EXPECTED_VERSION`, and only then tags it `latest` and creates the GitHub release. A
  broken image never becomes the one that the Compose file starts.
- `CONTRIBUTING.md` says how to make a release. Every section of `CHANGELOG.md` is a release,
  the newest first, with its version and its day (`## [0.1.0] - 2026-12-23`) and with notes, so
  that a tag finds them (`ReleaseWorkflowTests`). There is no section for what is not released.
  GitHub draws every line break in the notes of a release as a break, so the script joins the
  lines of a paragraph or a list item. `CHANGELOG.md` wraps at 100 characters, as every file
  does.
- The release logs in to GHCR with `GITHUB_TOKEN`, and has no secret of its own. The jobs that
  publish have `packages: write`, the others read. `ReleaseWorkflowTests` holds the workflow to
  this, because it runs for the first time when it publishes.
- `.github/actions/maven-downloads` hands the Maven downloads of CI's cache to the image build,
  in CI and in a release. It fills the cache of the builder in use, so a job that sets up a
  builder of its own does that first.

### CI

- A pull request runs what its change can affect (`.github/scripts/ci-scope.sh`, the job
  `changes` of `ci.yml`). One that changes the website alone (`apps/www`) leaves out the
  backend, the end-to-end tests and the image, and `web` runs the tasks of the website alone
  (`--filter=www`). One that changes `backend/` alone leaves out the tasks and the checks of the
  website. Any other pull request, every push to `main` and a release run everything.
- A file of one part that the tests of another part read belongs to both, and changes
  everything: the `README.md` of `apps/www`, which `DocsLinksTests` follows, and its
  `package.json`, which `DeployFilesTests` looks for. So does every file outside `apps/www` and
  `backend/`. A test that starts to read a file of the website from the backend or the web app
  fails `CiScopeTests` until the script names the file. The website reads nothing of the backend
  (`deploy.test.ts`).
- GitHub counts a job that was left out as one that passed, for the checks that `main` requires.
  So a job is left out by the scope alone (`scope != 'website'`) and runs also when the scope is
  missing: its `if` starts with `!cancelled()`, in the place of the `success()` that GitHub would
  add. A step goes by `env.SCOPE != ...` alike. `CiScopeTests` holds the workflow to this.

### Health, metrics and the log

- Of the actuator, `/actuator/health` and its two groups are open, to anyone, and they say no
  more than their status. The metrics (`/actuator/prometheus`) are open to the token of
  `POSTFLY_METRICS_TOKEN` alone (`MetricsToken`), and closed while it is not set: neither a
  sign-in nor an API key reads them. Every other URL of the actuator is closed
  (`SecurityConfig`).
- A secret that is a setting, such as that token or the admin's password, is read as it is
  (`RawSettings`) and not through `application.yml`, where Spring would replace a `${...}` in
  it.
- Liveness asks whether Postfly runs and never asks the database: a restart does not bring a
  database back. Readiness asks the database too (`db`, in `application.yml`). The Compose file
  checks readiness. `HealthTests` cuts a Postfly off its database and lets it in again.
- A label of a metric names a source by its id, never by its slug, and has no URL and nothing
  that a request brought.
- A delivery is counted in the state that it enters (`DeliveryMetrics.entered`), by what puts
  it there, when the transaction that stores it commits. What stores deliveries or changes
  their state, as a new statement of `DeliveryRepository` can, counts them.
- What the limits of the destinations hold back (`postfly_delivery_deferrals_total`, by
  `reason`) is counted by the worker, once in a poll interval at most, for each destination that
  has deliveries due and is at a limit (`DeliveryRepository.heldBack`).
- The queue (`postfly_queue_due`, `postfly_queue_oldest_due_seconds`) is asked of the database
  at every scrape and never kept, as the stats are, so every instance answers for the whole
  queue.
- `@IntegrationTest` has the metrics of a real instance (`@AutoConfigureMetrics`): Spring
  Boot's tests would otherwise keep them in memory, and `/actuator/prometheus` would be
  missing.
- `POSTFLY_LOG_FORMAT=json` writes the log as Spring Boot's ECS JSON, from the first line on:
  `LogFormatPostProcessor` turns it on while the settings are read, before the log starts. A
  value that it does not know leaves the log as text, and `LogConfig` stops the start, once the
  log can say why.
- A line of the log has the ids that it is about in its log context (`LogContext`, the MDC of
  SLF4J), and the JSON log has them as fields: `sourceId`, `eventId`, `deliveryId` and
  `destinationId`. Nothing else goes there: no slug and nothing that a request brought. A
  webhook puts its source and its event, the worker the ids of the delivery that it sends, and
  a request of the API the id in its URL (`LogContextInterceptor`). `LogContextFilter` takes
  them away before and after every request. An attempt has a thread of its own.
- The log is set up once for a whole JVM, and the tests share theirs. `JsonLogTests` starts a
  Postfly as a process of its own to read its JSON log. A test reads the log context of a line
  with `LogLines`.

### API

- Everything under `/api/**` and `/ack/**` answers an error in one form:
  `{"error": {"code", "message", "details"}}` (`ApiError`). A controller throws
  `InvalidInputException` for a value that cannot be used and `ApiException` for anything else
  that is the caller's to fix. `ApiErrorResolver` writes the answer. The words of any other
  exception never go into a response.
- A fault of Postfly is a `500`, which is logged with its trace and noted as `error`
  (`AuditFaults`). An `ApiException` with a `502`, `503` or `504` says that a server that Postfly
  asked failed, such as the provider of a model (`AiErrors`): what asked it logs and notes that,
  in words of its own, and it is neither logged nor noted as a fault.
- A request that changes something needs the CSRF token: the value of the cookie `XSRF-TOKEN`,
  sent back in the header `X-XSRF-TOKEN`. A test sends both, as the web app does. Don't use
  Spring Security's `csrf()` test helper: it swaps the token store of the application that all
  tests share for one that keeps tokens in a servlet session.
- Nothing starts a servlet session (`HttpSession`). `SecurityConfig` has one set of rules for
  each kind of URL: `/in/**`, `/ack/**`, `/api/**`, `/mcp` and everything else.
- A sign-in is a row in `sessions`. The browser has its token in the cookie `postfly_session`,
  the row has only the SHA-256 of the token. `SessionAuthenticationFilter` signs a request in
  by the cookie, for `/api/**` only. Nothing about a sign-in is kept in memory, so that it
  counts at every instance and after a restart. A test that needs to be signed in signs in
  over HTTP and sends the cookie back (`TestAdmin`).
- A program is let in by an API key: `Authorization: Bearer pf_...`. The table `api_keys` has
  only the SHA-256 of the key, and the key is shown once, when it is created.
  `ApiKeyAuthenticationFilter` reads the header, for `/api/**` and `/mcp` only, and before the
  CSRF check. A request with that header is answered by its key alone: its cookie counts for
  nothing, and a wrong key is `401` whatever the request asks for. A request that a key let in
  needs no CSRF token. Nothing about a key is kept in memory, so a revocation holds at every
  instance from the next request on.
- A controller gets who a request comes from with `@AuthenticationPrincipal`: `SignedIn` for a
  user, `ApiKeyHolder` for a key. What takes a user and no key is named in `SecurityConfig`
  (`FOR_USERS_ONLY`): the API keys themselves, because a key that could create keys would
  outlive its own revocation.
- A key has scopes (`ApiKeyScope`): `read`, `write` or both, as they were made. A request that
  only reads (`GET`) takes `read`, and every other one `write`, but the requests with `POST`
  that change nothing, which are named in `ApiScopes.READS_BY_POST`. `ApiScopes` is the rule of
  every URL that takes a sign-in: a user who is signed in needs no scope, and a key that lacks
  one is answered `403` with `insufficient_scope` (`ApiRefusals`). Where anyone may ask, a key
  of any scope may ask too. A new key may only read, unless its request names its scopes. A
  key from before the scopes got both (the migration).
- What is done through the API is noted in the audit log (`AuditLog`, the table `audit_log`):
  every change that is done (`ok`), a refusal of a caller that Postfly let in (`denied`, such as
  `insufficient_scope`), every sign-in whose password was checked and was wrong (`denied`), and
  a change that Postfly failed at (`error`). A `401` of the rest of the API is not noted, nor a
  request that the API refused as one that cannot be used (`400`, `404`, `409`): anyone could
  send those.
- A change is noted by its service, in the transaction that makes it (`audit.ok`), so that there
  is no change without its entry. What is not done is noted on its own: a refusal by
  `ApiRefusals`, a fault by `AuditFaults`, after the transaction is gone. Who did it is the
  principal of the request (`Acting`: `SignedIn`, `ApiKeyHolder`), and Postfly itself (`system`)
  where there is no request.
- Every handler that changes something names its action (`@Audited`), which is what a refusal
  and a fault of it are noted as (`AuditedRequests`). A request that only reads is noted only
  when it is refused, as `read`, with its operation in the details. `AuditedHandlersTests` holds
  every handler to this, and `SecretSweepTests` and `ApiAccessDocumentTests` hold every request
  that they send to what the audit log got from it, once or not at all.
- The details of an entry have ids, counts and the names of fields (`AuditLog.changed`), never
  a value that was sent, a body, a secret or what a webhook brought. A sign-in that failed for an
  address that no account has is noted too, without the address, so that it takes as long as a
  wrong password of an account (`Credentials`).
- `GET /api/audit-log` lists the entries a page at a time, as the events are (`Cursor`). Its
  `event` gives the entries of an event and those of its deliveries, which are found by their
  event: a refused retry names the delivery alone. The details are named once, in
  `AuditLog`, and the guide to the API has the ones of each action: `SecretSweepTests` holds
  every entry to it. They are the one answer whose fields depend on what it is about, so
  `AuditDetails` has no field that is always there.
- Sign-ins that fail are counted in `sign_in_attempts`, for the address they come from and for
  the email address they name (`SignInAttempts`). An attempt is written down before its
  password is checked, outside any transaction, and counted after that. Don't turn this
  around: counting first lets every request through that arrives at the same moment. Every
  statement of `SignInAttemptRepository` has a transaction of its own, the reads too, so that a
  sign-in holds one database connection at a time. Requests that each keep one connection and
  wait for a second use up the pool and then wait for each other.
- No request body of the API is larger than 1 MiB. `ApiBodyLimitFilter` answers `413` before
  anything reads a larger one.
- The parameters of a request to the API are those of its query string, as `ApiQueryFilter`
  read them (`QueryString`) before anything asked for one. A query string that cannot be read,
  such as `?q=%zz`, is `400`. Nothing asks the server for a parameter: it fails on what it
  cannot read, with words that repeat the value, and it reads the body of a form as parameters.
  A request that a test builds for `MockMvc` never shows that, so what is about the server goes
  through the real one (`ApiQueryTests`, with `RawHttp`).
- PostgreSQL keeps no text and no `jsonb` with a NUL character, and fails when it is given one
  or asked for one. Where a text of a request is stored or searched for as it is, the character
  is refused (`QueryParams.text`, the filter rules). A webhook is stored whatever it has, so a
  dedupe key with the character is replaced by its hash (`DedupeKeys`).
- A request that creates or changes something with settings, such as a source, has its body
  read field by field (`JsonFields`), not into a record. A field that the URL does not take is
  refused, so that a misspelled field is not answered as if it had worked. No value is turned
  into another kind: `5` is not `"5"`. A change (`PATCH`) changes the fields that it names and
  leaves the others. `null` takes away what a thing can be without, and is refused for the
  rest. A URL that takes no fields, such as `/pause`, refuses a body that has some
  (`JsonFields.takesNone`).
- The few bodies that are read into a record (the setup and a sign-in) get no
  number and no `true` in the place of a text either (`JsonConfig`). Such a body is answered
  as one that cannot be read (`invalid_body`). A field that the record does not have is
  refused too, and answered as `JsonFields` answers it, by its name (`ApiErrorResolver`). Such
  a record says so in the document with `@Schema(additionalProperties = FALSE)`, which makes
  `RequestSchemaTests` try it.
- A change reads its row under a lock first (`lockById` of `SourceRepository`, of
  `DestinationRepository` and of `ConnectionRepository`), in one transaction with the write.
  Two changes at the same moment then happen one after the other, and the second one is
  checked against what the first one left.
- A setting that is a JSON object or a list, such as the retry policy or the filter rules of a
  connection, is replaced as a whole. What the new one leaves out gets its default, not what
  was there before. The headers of a destination are the one exception, see below.
- A connection keeps its source and its destination. A change that names another one is
  refused and told to create another connection.
- A list is narrowed by query parameters that are named for what they narrow it by
  (`/api/connections?source=<id>`). A list that takes parameters reads them with `QueryParams`:
  a parameter that the URL does not take is refused, so that a misspelled one is not answered
  with a list that looks narrowed. So is one that is there twice, and a value that cannot be
  one. A value that fits nothing gives an empty list.
- No URL of the API takes a query parameter that its handler does not declare for the document
  (`@Parameter(in = QUERY)` on the method). `ApiParametersInterceptor` refuses any other one
  before the handler runs, so that nothing is done for a request whose parameter was passed
  over: a replay with `connectionIds` in the query string went through every connection. A
  handler that takes none needs no check of its own. `ApiParametersTests` asks every operation
  of the document, so a new one needs no test of its own for this either.
- A list that grows without end, such as the events, is answered a page at a time:
  `{"items", "nextCursor"}`, with `limit` and `cursor` as parameters. A cursor is a place in
  the order of the list and not a number of rows to skip (`EventCursor`: the time and the id of
  the last event of the page before). Events that arrive or go while someone pages then
  neither repeat nor hide another one.
- A list of events reads no headers and no bodies (`EventSummary`), and one event is shown
  without its body. The body has a URL of its own (`/api/events/{id}/body`). It is answered
  byte for byte, as a file to save (`application/octet-stream`, `Content-Disposition:
  attachment`, a `Content-Security-Policy` that lets nothing run) and never as what its sender
  said it is: a body is whatever anyone sent to a source, and it is answered from the address
  that the admin is signed in at. Nothing of the request gets into the name of the file.
- The API shows a header with its value unless the header is one of `RedactedHeaders`
  (`POSTFLY_REDACTED_HEADERS`): the headers of an event, and those of the answer that a
  destination gave. Go through `RedactedHeaders.shown` wherever an answer has headers of
  either kind. This keeps values off the screen. It is not a wall against the admin.
- The header in which a source checks its signature is on no list: an `hmac` source names it
  in its options. A verifier says which headers these are (`signatureHeaders`), and the
  headers of an event are shown without them (`SourceService.signatureHeadersOf`, the
  `shown` that takes them), by what the source is like now. A list that was set to nothing
  still shows every value.
- `events` does not depend on `delivery`. What the API shows of the deliveries of an event
  comes through `EventDeliveries`, which `delivery` implements (`DeliveryHistory`).
- A request that only reads asks the database one question after the other, with no
  transaction around them, so that it holds one database connection at a time. What it shows
  can be a moment apart. An event that is deleted between two questions is left out.
- `GET /api/instance` says what the web app has to know of the instance: its version, its
  public URL (`POSTFLY_PUBLIC_URL`, `PublicUrl`), how many days it keeps an event
  (`POSTFLY_RETENTION_DAYS`, `RetentionSettings`) and whether it serves its MCP server
  (`POSTFLY_MCP_ENABLED`). Postfly shows that address, as the start of the URL of a source,
  and tells it a destination that acknowledges later, in `Postfly-Ack-Url`. Nothing sends to
  it or redirects to it, and no message repeats the setting: an address can have a password in
  it.
- The stats (`/api/stats`) are counted when they are asked for and never kept, so that they
  are right at every instance. Each number reads the deliveries that are in one or two states,
  through the partial index of those states (`deliveries_due`, `deliveries_inflight`,
  `deliveries_awaiting_ack`, `deliveries_failed`), and costs by what waits or failed. A
  number that takes reading every delivery, such as how many succeeded, does not go there:
  the web UI asks again and again.
  What counts as failed is what a bulk retry retries, a failed delivery that nothing repeats
  (`countFailedByDestination`, `countFailedByDestinationAndOutcome`, `findLatestFailed`,
  `retryFailed`, `lockEventsOfFailed`, `countFailed`, `findFailedIds`, `retryFailedAmong` and
  `lockEventsOfFailedAmong` of `DeliveryRepository` go by one condition).
- The diagnosis of a delivery (`GET /api/deliveries/{id}/diagnosis`, `DiagnosisService`) is
  worked out when it is asked for and never kept, with no model, from the attempts of the
  delivery and the other deliveries to its destination. Its category goes by the latest attempt
  (`FailureCategory.of`): what came of the acknowledgement first, then the status, then the words
  of what went wrong, which are Postfly's own and which it finds by the constants that wrote them
  (`DeliverySender`, `DestinationGuard`). The suggestions of a category are a fixed table, which
  `docs/deliveries.md` has too. Nothing of a diagnosis is what a destination answered: no word of
  an answer and no value of a header. The deliveries to a destination that succeeded are found
  through the partial index `deliveries_succeeded`, which only the worker writes to. A delivery
  without an attempt, or whose latest attempt did not fail, has none (`delivery_not_failed`).
- The failed deliveries by why they failed (`GET /api/deliveries/failed`) are those that the
  stats count as failed, counted by destination and by the status and the words of the latest
  attempt (`countFailedByDestinationAndOutcome`), and then joined by their category. A group is
  about its destination (`scope`) unless a delivery to it succeeded in its time, as for the
  diagnosis of one delivery.
- The activity (`/api/stats/activity`) counts the webhooks and the attempts of a period, in
  parts that begin at the hours and the days of the time zone that the request names
  (`Period`). It is counted when it is asked for and never kept, like the stats. Each count
  finds the rows of the period by their time, through an index (`events_time`, and
  `attempts_time`, which has the status too), and costs by what arrived and was tried in the
  period. `ActivityServiceTests` holds both counts to an index: a count that cannot use one,
  such as one that wraps the time in a function, fails there.
- Nothing sends a delivery again by changing it. A replay of an event and a retry of a failed
  delivery store new deliveries (`RedeliveryService`), each with the delivery that it repeats
  in `replay_of`. The deliveries and the attempts that there were stay as they are.
- A replay routes the event again, by what the connections are like now: the enabled ones,
  held against their filter rules by `ConnectionFilter`, which is also what an arriving event
  goes by. A retry repeats a delivery that was routed, so neither the filter rules nor
  `enabled` count for it.
- The test of filter rules (`POST /api/connections/test-filter`, `FilterPreview`) checks the
  rules as a connection's (`FilterPreview.checked`) and matches them as routing does
  (`FilterRules.matches`), against the headers and the body that each of the most recent events
  was stored with. `FilterPreviewRoutingTests` holds the two to each other. It reads the events
  20 at a time, the ids first (`EventService.eachRecent`), with no transaction, and saves
  nothing. It is the first request with `POST` that only reads (`ApiScopes.READS_BY_POST`): a
  key that may only read may ask for it, and it is noted only when it is refused, as a read is.
  The MCP server has it as the tool `test_filter`.
- A failed delivery is retried once: while no delivery repeats it. The unique index
  `deliveries_retry_of` holds that against two requests at the same moment, and it is what
  makes a bulk retry safe to ask for twice. A retry goes through `DeliveryRepository.retry`,
  `retryFailed` or `retryFailedAmong` and nothing else.
- What stores deliveries for an event that arrived earlier first keeps what they belong to
  from being deleted, in the order in which a deletion takes it: the source
  (`lockAgainstDeletion`), then the event, then the connections. Deleting a source takes its
  events and its connections with it. A transaction that held one of those and waited for
  another would wait for a deletion that waits for it. Old events are deleted without their
  source, so a retry keeps its events too (`lockIfPresent`, `lockEventsOfFailed`,
  `lockEventsOfFailedAmong`).
- Old events are deleted by `Retention`, 1,000 at a time, each batch in a transaction of its
  own. A batch locks in the same order: the sources, the events (`lockForDeletion`, which
  skips what something holds: a replay or a retry is not waited for, and the event waits for
  the next day), then the connections through which they have deliveries (`lockByEventIds`).
  A source or a connection that is deleted at the same moment is waited for before the batch
  holds what that deletion takes.
- The entries of the audit log that are older than `POSTFLY_AUDIT_RETENTION_DAYS` are deleted
  by `Retention` too, 1,000 at a time, the oldest first (`deleteNotedBefore`). Nothing refers to
  an entry, so a batch locks nothing first, and it leaves an entry that another instance is
  deleting to that one.
- `RetentionJob` deletes them every day at `POSTFLY_RETENTION_TIME`, in UTC, on the instances
  that send deliveries (`POSTFLY_WORKER_ENABLED`): the events, and then the entries, also when
  the events could not be deleted. The tests, whose worker is off, never delete by themselves:
  a test asks `Retention` with a moment of its own. Every instance checks the settings when it
  starts.
- A message for the caller is one or more whole sentences, with a full stop. It repeats a
  name that the request made up, such as that of an unknown field, only if the name is plain
  (`JsonFields.plainName`).
- No answer has a secret, but the one answer to the request that made it. Every other answer
  says whether there is one (`secretSet`) and shows its last characters (`secretHint`). What
  holds a secret on its way out hides it in `toString`. The log names a source or a
  destination by its id, never by its slug or its URL: a slug is the address that the webhooks
  of a source are sent to, and a URL can have a token in it.
- `SecretSweepTests` fills an instance with a secret of every kind, through the API, and looks
  for each one in every answer, in the log, in what the database keeps, in the audit log and in
  what the destinations are sent. It fails until a new operation is asked there. An agent calls
  every tool of the MCP server there too, and it fails until a new tool is called, and when what
  came from outside is in the answer of a tool but under `untrustedPayload`. A new kind of
  secret is noted there, with the places that may have it.
- The headers of a destination are secrets as a whole. An answer has their names
  (`headerNames`) and no part of a value. Because nobody can read them back, a change sets or
  removes them one by one (`DestinationHeaders.with`) and never replaces the set.
- A destination is saved with what the sender can send. `DestinationService` asks
  `DestinationSender` about a URL and about headers, and `DeliverySender` implements it, so
  that both go by one set of rules and `destinations` does not depend on `delivery`. A test
  request (`/test`) goes through the same sender and the same guard as a delivery. The guard
  is not asked when a destination is saved: what it decides depends on the addresses that a
  host has when a request is sent.
- What a reverse proxy says in `X-Forwarded-For` and `X-Forwarded-Proto` is read by
  `ForwardedRequestFilter`, for `/api/**` and `/ack/**` only, and only from the proxies in
  `POSTFLY_TRUSTED_PROXIES`. Code asks the request (`getRemoteAddr()`, `isSecure()`) and never
  reads these headers itself. The server's own handling of them stays off
  (`server.forward-headers-strategy: none`): it rewrites the headers of every request, and a
  webhook is stored with the headers that it came with.

### MCP server

- `/mcp` is the MCP server, for AI agents (`McpServers`, `POSTFLY_MCP_ENABLED`). It speaks both
  eras of the protocol at one address: a `POST` whose `MCP-Protocol-Version` is a revision
  after those with a handshake goes to the server of the latest revision, every other `POST` to
  the stateless server of the handshake, and any other method is `405`. Spring AI's starter
  serves one era, so both servers are built from its transports, and nothing of its
  auto-configuration is used. The server of the latest revision hands out no state of a request
  and refuses one that a client sends (`NoRequestState`): no tool asks a client for more, and
  the codec of the SDK would sign with a key of each process, which other instances lack.
- It lets in an API key alone (`mcpSecurity` in `SecurityConfig`): a sign-in counts for
  nothing, and a request needs no CSRF token. A request that has an `Origin` must come from
  the public URL (`McpOriginFilter`), so that no page elsewhere reaches it through a browser on
  the machine of an agent. Its errors are those of the API (`ApiErrorResolver`).
- A tool is an `McpTool` bean, and `ToolCalls` calls it for both servers. `tools/list` has the
  tools whose scope the key has. A call of another one is refused (`insufficient_scope`) and
  noted as `denied`. A tool runs as the agent (`McpAgent`, actor type `mcp`), so what it
  changes through a service is noted by that service, as for the API, and the call itself is
  noted as `mcp.tool_call`, with the names of its arguments and never their values.
- A tool does what a request of the API does, through the same service, and gives it its
  arguments as `JsonFields`, so that it checks what the API checks. Its schema has tight bounds,
  and the SDK holds the arguments to it before the tool runs: a call that does not fit is
  neither noted nor counted, as a request that the API cannot use, and the log of the SDK that
  would repeat it is off (`ToolInputValidator` in `application.yml`).
- A tool that changes something has the scope `write`, says what it does with the hints of the
  protocol (`Hints`: destructive, idempotent, open world), and answers the thing as it is now.
  An argument that names a thing by its id is called by the thing (`eventId`,
  `destinationId`), as the bodies of the API name it. A tool that creates a thing takes the
  fields of the API but its secrets, under their names (`WriteToolsTests`): no tool takes or
  answers a secret, and the web UI sets them.
- `bulk_retry` takes two calls. The first is a dry run: it changes nothing, and keeps what it
  found (`McpConfirmation`) with a random token, of which the table has the SHA-256 alone. The
  second gives the token back, and retries exactly the deliveries of the dry run that nothing
  repeats yet (`retryFailedAmong`): for the key that made the dry run, with its arguments, once
  and within 5 minutes. A token that does not fit is refused with the same words whatever is
  wrong with it (`confirmation_invalid`), and is used up. A dry run deletes those that expired.
  `BulkRetryToolTests` tries every way in which a token can be wrong.
- The limit of calls (`ToolCallLimit`, 120 a minute for a key) is kept in memory, at each
  instance: it keeps an agent in a loop from keeping the database busy, and guards nothing. A
  call that it refuses is not noted.
- A tool answers a summary in a line and the result as structured content. No result has a secret.
  What came from outside Postfly is under `untrustedPayload`, so that an agent reads it as data: the
  path, the query, the headers and the body of a webhook, what a destination answered
  (`DeliveryRows`), and what a model wrote from that answer (the words of the `aiExplanation` of
  `explain_failure`). A summary and the rest of a result have none of it. A body is cut at
  `POSTFLY_MCP_MAX_BODY_BYTES`, before a character and never inside one, and is in Base64 where it
  is no UTF-8 (`ShownBody`). The calls are counted in `postfly_mcp_tool_calls_total`, by tool and
  result (`ToolCallMetrics`).

### AI

- `org.postfly.ai` has the AI features. They are off unless `POSTFLY_AI_ENABLED` is `true`
  (`AiSettings`), and while they are off, Postfly reads none of the other settings `POSTFLY_AI_*`
  and nothing of the features starts: no bean can ask a model (`AiDisabledTests`). With them on,
  a setting that cannot be used stops the start (`InvalidAiSettingException`), with words that
  never repeat the base URL.
- Spring AI's modules of OpenAI and Anthropic are on the classpath without their Boot starters,
  so no auto-configuration can start a model from stray properties. `AiDisabledTests` fails when
  one of Spring AI is there.
- A feature asks a model through `AiClient` and nothing else (`DefaultAiClient`, on Spring AI's
  `ChatClient`). `AiConfig` makes the model, while the features are on, with every setting that
  it has: an SDK that is given no base URL or no key looks for them in variables of its own, such
  as `OPENAI_API_KEY`. The SDKs try nothing again by themselves (`maxRetries(0)`) and report to no
  registry. Neither the model nor the `ChatClient` is a bean.
- An answer is JSON held to the schema of its feature (`AnswerSchema`): the provider is given it
  as structured output, and Postfly checks the answer itself. An answer that cannot be used is
  asked for once more, with the same prompt, so that what was sent is what the disclosure shows.
  An error is said in Postfly's words (`AiException`, `ModelErrors`), never in those of the
  provider, which can repeat a part of the key.
- A system prompt is a file, `ai/prompts/<name>.v<n>.md` (`SystemPrompt`): a change of its text is
  a new version. What came from outside goes into the message in blocks that start and end with a
  random word (`UserContent`), and the message says that they are data only. The texts of a
  prompt go as they are, never through a template. The log of Spring AI and of the SDKs is at
  `warn`: their lines of debug have prompts in them.
- `POSTFLY_AI_DAILY_REQUEST_LIMIT` is held against a count in the database (`ai_usage`, a row for
  each day of UTC), for all instances together and across restarts.
- A question of a feature goes through its guards (`AiGuards`, `AiRequests`): 20 a minute for
  each feature at an instance (`AiFeatureLimit`, in memory), then a place of the daily limit for
  each request, the one asked again too, taken by one statement before it goes (`reserve`). A
  feature asks outside any transaction, so that no connection is held while the model thinks.
- A question that went is noted as `ai.request` when it is over, whatever came of it, by whoever
  asked it: the feature, the provider and the model of the settings, the version of the prompt,
  the requests, the time and the tokens, and never what was sent or answered. It changes nothing
  of Postfly, so its entry has a transaction of its own. One that a limit held back asked no
  model, and is counted in the metrics alone (`AiMetrics`). These are there only while the
  features are on: `MetricsDocumentationTests` reads them from a registry of their own
  (`AiMeters`).
- `GET /api/ai/status` answers while the features are off too, and asks no model. It shows the
  host of the base URL alone (`baseUrlHost`): a gateway can have a token in the path.
- A request of the API that asks the model names `ai.request` (`@Audited`), so that a refusal is
  noted as the question would be. It answers `409` (`ai_disabled`) while the features are off,
  and an `AiException` as `AiErrors` says: a limit of Postfly is `429`, and a provider that failed
  `502`, `503` or `504`. `POST /api/ai/test` asks for a word, with no data of a webhook, and
  answers what went to the model (`AiDisclosure`), which is made of the prompt that went and never
  built again.
- `@AiIntegrationTest` is an application with the features on, with a database of its own, whose
  model is a fake of the API of OpenAI on this machine (`ModelFake`). Its tests share the limit of
  a feature, 20 questions a minute, so each asks as seldom as it can. `AiSecretsTests` sends a
  webhook and an answer with a secret of every kind through the redaction to the fake, and looks
  for each secret in what the fake got.
- What goes to a model of a webhook or of the answer of a destination goes through `Redactor`
  (`org.postfly.ai.redact`) and nothing else. No header that carries a secret goes: those of
  `POSTFLY_REDACTED_HEADERS`, those in which the source checks its signature, and every one whose
  name has a word of `SECRET_WORDS`, also when the list is set to nothing. Neither does the path
  of a webhook, which is the address of its source, nor its query string. Nothing gives it a
  secret of a source or of a destination, or the headers that a destination is sent with.
- A body goes as its shape (`JsonShape`: the paths of its JSON with the types of their values),
  unless `POSTFLY_AI_INCLUDE_VALUES` is `true`. Then its values go masked (`Masks`), with the
  places of `POSTFLY_AI_REDACT_PATHS` replaced as a whole (`JsonValues`). What a destination
  answered is always masked, and cut at 1 KB. A text is masked before it is cut, never after: a
  key that is cut can be too short to be found, and its start would go.
- A feature that holds an answer to more than its schema gives `AiClient` an `AnswerCheck`. An
  answer that fails it is asked for once more with the prompt that the check makes, which says
  what was wrong: one question of two requests at most, noted once, by its first prompt. The
  feature shows every prompt that went.
- The suggestion of filter rules (`org.postfly.ai.filters`, `POST /api/ai/filters/suggest`) is
  there only while the features are on (`@Conditional(AiEnabled.class)`); its controller checks
  what the request names first, also while they are off. The model is told the description, the
  name of the verifier, and what the 50 most recent webhooks of the source were like together
  (`WebhookSample`): the names of the headers but those that never go, the paths of the bodies
  with their types, and how many webhooks had each. A value goes only with
  `POSTFLY_AI_INCLUDE_VALUES`, masked, but the type of event that the verifier names
  (`SignatureVerifier.eventType`), which goes masked when it is a short name (`EVENT_TYPE`).
  The rules are checked as a connection's (`AnswerCheck`, `FilterPreview.checked`), and a second
  answer that fails is `502` with what was wrong. Nothing is saved: the rules come with their
  preview, and a connection has them when they are saved as its own.
- The explanation of a failure (`org.postfly.ai.explain`, `POST /api/deliveries/{id}/explain`)
  is there only while the features are on; its controller finds the delivery and its diagnosis
  first, also while they are off. It changes nothing of Postfly, so it is a read by `POST`
  (`ApiScopes.READS_BY_POST`) that names `ai.request`, and is noted as a question is.
  `AuditedHandlersTests` lets such a read through. The model is told the diagnosis, the latest 10
  attempts through `Redactor`, with an address in their texts as its scheme and its host alone
  (`withoutPaths`), the host and the settings of the destination, how the deliveries to it went
  in the 24 hours before (`DiagnosisService.recent`), and the body of the webhook as the
  redaction gives it. Never the headers of the destination, the rest of its URL or its signing
  secret. The answer is kept for the number of attempts of the delivery, with every prompt that
  went (`delivery_explanations`, a row for each delivery, which goes with it), and answered as
  `cached` until another attempt or `regenerate` asks the model again.

### Skills

- `skills/` has the skills for coding agents, in the format of Agent Skills: a folder for each,
  with its `SKILL.md`, which starts with the name of the folder and a description that says when
  to use it (`SkillsTests`). A skill is installed alone, away from the repository: it links its
  own files by their paths, and a guide by its page on postfly.org, which `SkillsTests` follows
  to the file and the heading of the guide.
- `skills/add-postfly-provider` is for contributors: it adds a verifier for a provider, from
  the name of the provider and the URL of its documentation, by `docs/adding-a-verifier.md`,
  and writes the description of the pull request from its template (`assets/pull-request.md`).
- `skills/postfly` is for those who use Postfly: connecting to it, setting up a provider,
  writing a receiver, triggering an AI agent, and finding out why webhooks fail. Its table of
  tools is held to the MCP server (`McpSkillTests`), and its headers to what Postfly sends
  (`ReceiverExamplesTests`, `AgentReceiverExamplesTests`).
- `skills/postfly/examples` has a receiver of deliveries in TypeScript, Python, Java and Go, each
  one file with nothing but its standard library. `ReceiverExamplesTests` runs each as a program
  and sends it requests that Postfly's own code builds and signs (`OutboundHeaders`,
  `DeliverySignature`): it must take them, refuse every changed one, and do the work of a
  delivery once. The Backend job of CI sets up the languages, and there a missing one fails the
  test. Elsewhere a language that is missing, or older than its receiver needs, is left out.
- It has a receiver that hands a delivery to an AI agent too, in TypeScript and Python, for a
  destination that acknowledges later. It runs the agent once for each `Postfly-Delivery-Id`,
  not for each `Idempotency-Key`, so that a replay runs the agent again, and acknowledges only
  at the public URL that it is given: the signature is of the body, not of the headers.
  `AgentReceiverExamplesTests` runs each against the Postfly of the tests, with a command in the
  place of the agent, as `ReceiverExamplesTests` runs the others. The guides of GitHub and
  Stripe in `docs/agents/` start them.

### OpenAPI

- The API describes itself at `/api/openapi.json` (springdoc, and as YAML at
  `/api/openapi.json.yaml`), to whoever is signed in or has a key, like the rest of `/api/**`.
  Nothing else of springdoc is served: no Swagger UI, nothing under `/v3`.
- What an answer looks like is read from the record that the handler returns. Every field of
  an answer is always there (`DocumentRules` says so for all of them), and one that can be
  `null` says so with `@Nullable` (JSpecify). A field whose value has no class of its own, such
  as the filter rules, points at a declared schema with `@Schema(ref = ...)`.
- What a request takes is declared, because no class stands for a body that is read field by
  field. A feature declares its schemas in an `ApiSchemas` bean (`SourceSchemas`), builds them
  with `ApiSchema`, and the handler names one with swagger's `@RequestBody` on the method. Not
  with `@Schema` on the parameter: that rewrites the schema of every `JsonNode`. A body that
  takes no fields is hidden (`@Parameter(hidden = true)`). A query parameter is declared with
  `@Parameter` on the handler, which is also what makes the URL take it.
- The id of an operation is the name of its handler, so every handler has a name of its own
  (`listSources`, not `list`). The web app's client calls them by these names.
- Who an operation lets in is written by `ApiAccessDocument`, from the rules of
  `SecurityConfig`, and the scope that a key needs from `ApiScopes`. `ApiAccessDocumentTests`
  asks every operation of the document in every way that there is, also with a key and a
  session that count no longer and with a key of each scope, so a new operation needs no test
  of its own for who gets in.
- The errors are described once, as the `default` answer of every operation (`ApiError`), and
  the document has no texts that explain: the guides in `docs/` do that.
- `docs/api.md` is the guide to the API: how to get in, the rules of every request, the table
  of errors, and the fields with what they are by themselves. `ApiGuideTests` holds its
  requests, its fields, its numbers and its examples to the API, and `VerifierGuideTests` what
  it says about the verifiers. An error that any test gets and the table of errors does not
  list fails that test (`DocumentCheckConfiguration`), so a new error code goes into the table,
  and a new operation or field into its section.
- The document is held to the API by tests, not by review. Every request that an integration
  test sends is checked against it (`DocumentCheckConfiguration`, a part of
  `@IntegrationTest`): an answer that the document does not describe fails the test that got
  it. `RequestSchemaTests` sends what the schema of each body takes and refuses, field by
  field, so an operation with a body is added to its table. The `*SchemasTests` of a feature
  keep the fields of its schemas the same as those that its service reads. `SchemaCheck` knows
  the keywords that the document uses and fails on any other, so teach it a new one.
- `apps/web/lib/api/openapi.json` is a copy of the document, in the repository so that the web
  app builds without a running backend. `OpenApiCopyTests` fails while it is stale and writes
  it again (see the commands). Never edit it by hand.
- The types of the web app's API client (`apps/web/lib/api/schema.d.ts`) are generated from
  that copy. CI generates them again and fails when the result is not what is committed. So a
  change of the API is three steps: the code, the copy, the types.

### Web

- Add shadcn components with the CLI, run from `apps/web` (`pnpm dlx shadcn@latest add badge`),
  never by copying from the website. Run `pnpm format` afterwards.
- Shared primitives live in `packages/ui`. Change a generated component only when there is a
  reason, and say why in the pull request.
- No other component or CSS framework (no MUI, Chakra, Bootstrap or styled-components).
- No server-only Next.js features: route handlers, server actions, middleware, ISR or dynamic
  route segments. The app must stay a static export, so use query parameters
  (`/events/view?id=...`) where a dynamic segment would otherwise go.
- Declare every environment variable the web app reads in `turbo.json`. Turborepo does not pass
  undeclared variables to tasks.
- The web app talks to the API through the client in `apps/web/lib/api/client.ts` (`api`) and
  nothing else: no `fetch` of `/api/...` by hand. The client has the types of the OpenAPI
  document, and it sends the CSRF token back with every request that changes something. It
  reads the token from the cookie when the request is sent and never keeps it, because a
  sign-in and a sign-out replace the token.
- `schema.d.ts` is generated. Never edit it, and take a type of the API from it
  (`components["schemas"]["SourceView"]`) instead of writing the type again.
- The types do not catch a field that a request body does not have, such as a misspelled one.
  The API refuses it and names it, so show the error of the API to the user: `messageOf` has
  its words, or says that Postfly could not be reached. The words of any other error are
  never shown.
- A component asks the API through `$api` (`lib/api/query.ts`): `$api.useQuery` for what it
  shows and `$api.useMutation` for what it changes, on top of the client. No `useEffect` that
  fetches. A request that the API refused is not sent again, one that got no answer is, twice.
  What the API refused is not asked for again either when the window gets the focus back
  (`asksOnFocus`): the answer would be the same.
- What waits for the API has gray bars in its place (`Skeleton`), in a box with
  `role="status"` and a name that says what loads (`Loading the source`), by which a test finds
  it: a page until it has its thing, a list until it has its rows, and the choices of a form
  until it has them. A page that reads its address has the same bars as the fallback of its
  `Suspense`. The bars go when the API has answered, also when it refused or did not answer. The
  component that asks the question shows them: one that appears after a failure and asks the
  same question asks it again (`retryOnMount`), and brings the bars back.
- The pages for the signed-in admin are in `app/(app)/`, inside `AppShell`: the sidebar (the
  shadcn block `sidebar-07`), a header with the breadcrumbs, and the page. It asks who is
  signed in (`useSession`), shows gray bars and no page until it knows, and sends a visitor
  away by `redirectFor`: to `/setup` while the instance has no admin, to `/login?next=...`
  if nobody is signed in. This is for the visitor and protects nothing: the pages are files,
  and `/api/**` lets nobody in.
- When any request is answered with `unauthenticated`, the question who is signed in is asked
  again (`createQueryClient`), so a sign-in that ran out leads to the sign-in page from
  wherever it is noticed. A page needs no handling of its own for that.
- The pages before the sign-in are in `app/(auth)/`: `/login` and `/setup`, both forms of
  `login-form.tsx` (the shadcn block `login-01`). Each says for itself who may stay
  (`signInRedirect`, `setupRedirect`): the setup is there only while the instance has no
  admin, and whoever is signed in is sent on.
- After a sign-in the page goes to `safeNext(next)` and nowhere else. Anyone can write the
  `next` of a link to the sign-in page, so nothing but a path of this app gets through, and
  what is gone to is the path as a browser reads it. `guard.test.ts` has the addresses that
  must not get through. Add to them, never take one away.
- Going from one of these areas to the other (in after a sign-in, out for a sign-in or after
  a sign-out) is a whole new page (`window.location`), not a step of the router of Next.js.
  Nothing that the admin saw stays in memory, and the address is the one that was written:
  the router turned `/login?next=/events` into `next=%2Fevents`.
- A form sends what was typed and shows what the API says about it, at the field that the API
  names (`fieldOf`) or below the fields. It has no rules of its own about what a value must be
  like. What the API cannot see, such as a password that was typed twice, the form checks.
  Its button is off while the answer is on its way.
- A list is a `DataTable` (`components/data-table.tsx`, on TanStack Table). The API sorts,
  narrows and pages every list, so the table uses none of the features of TanStack Table: it
  says which columns there are. The columns are a constant and the rows a memo, or the table
  works out every row again with each look.
- What narrows a list is in the address of the page (`lib/events/filters.ts`): a reload, a
  link and the way back from the sign-in page lead to the same list. It is read with
  `useSearchParams`, inside a `Suspense`, and changed with `history.replaceState`
  (`useEventFilters`), so the way back leads off the list and not through every filter that
  was tried. A filter of the API goes to the API as the address has it, and the page shows
  what the API says about it.
- The list of events asks the API again every 5 seconds (`REFRESH_INTERVAL`) until it is
  paused, and a pause holds also when the window gets the focus back. Neither asks again for
  what the API refused. A later page of the list starts at the cursor of the API, which is
  kept in memory and not in the address.
- The page of one thing has the id of the thing in its address (`/events/view?id=...`,
  `eventPath`, `sourcePath`). What it shows in the breadcrumbs, with the way back to its list,
  comes from `lib/navigation.ts` (`BELOW`), as the pages of the sidebar do. A thing with a
  name is called by it there (`named` of a `Crumb`), with the question of its page, so that
  the thing is asked for once.
- The page of an event asks the API again every 5 seconds only while a delivery of the event
  is under way (`isUnderWay`), and not for what the API refused. What sends something again,
  a replay or a retry, asks again when it has its answer (`useEventRefresh`): for the event,
  and for the stats, which the sidebar shows.
- The deliveries of an event have numbers, in the order in which they were stored
  (`storyOf`), and a delivery that repeats another one says which. `Retry` is there for a
  failed delivery that nothing repeats (`canRetry`), which is when the API takes a retry. The
  page asks, and the API decides: its words are shown when it refuses.
- An attempt that its destination acknowledged later shows the acknowledgement on a line of its
  own (`ackOf`): when, the words of its result (`ACK_WORDS`, whose test fails when the API has a
  result that they lack), and the message of the destination, as text and as nothing else.
- A delivery whose latest attempt failed (`hasDiagnosis`) shows its diagnosis
  (`DeliveryDiagnosis`), which its card gives a `key` of the number of attempts: it is asked for
  when the card appears and after each attempt, and not with every look at the event. While
  `/api/ai/status` says that the features are on, `Explain this failure` below it asks the model
  (`ExplainFailure`), on a click alone: a question costs a request of the daily limit. The answer
  is shown as the `AI explanation`, its words as text and nothing else, with what went to the
  model (`SentToModel`, which the suggestion of filter rules shares), and stays on the screen
  while `Regenerate` asks again. Each question asks for the status again.
- The failed deliveries are a row for each destination, as `/api/stats` counts them and in
  its order. The sidebar asks for the stats every 5 seconds, and the page shows what it gets,
  so that nothing asks twice. A destination is asked for by the question of its page
  (`useDestination`), so that one that is new since the page opened has its name too. Each row
  says why its deliveries failed, by the groups of `/api/deliveries/failed`, which are asked for
  again only when what the stats say of the failed deliveries changes (`failedSeen`, in the key
  of the question).
- The dashboard is the page that a visitor starts at (`HOME_PATH`), and the first item of the
  sidebar: the address of Postfly alone, the logo, and a sign-in that names no page lead
  there. It has how many deliveries are in each state that asks for a look, as `/api/stats`
  counts them, from what is being sent right now to what failed (`nowNumbers`): in flight,
  awaiting ack, pending, retrying, failed. Each number is a link to where its deliveries
  are: the failed ones to their page, which counts them alike, and the others to the events
  with a delivery in the state. It shows what the sidebar asks for, as the failed deliveries do.
- The activity of the dashboard is counted by the API in the hours and the days of the time
  zone of the browser (`browserTimeZone`), for the period that the address names
  (`?period=7d`, `usePeriod`, changed as the filters of the events are). What the page writes
  of a part goes by the time zone of the answer. It is asked for again every 30 seconds
  (`ACTIVITY_REFRESH`), and not when the API refused it.
- The success rate of the dashboard is that of the attempts, as the API counts them
  (`successRate`): 100% only when every attempt succeeded, and 0% only when none did. What
  the attempts came to (`RESULTS`) has the colors of the states, emerald, amber and red, and
  each has its icon and its words beside the chart, as a state has. The API has no result that
  `RESULTS` lacks: `activity.test.ts` reads them from the document.
- A chart is the shadcn `chart`, on Recharts. A series has a `chart-*` token, or the color of
  a state where it is one. Tailwind writes the variable of such a color out only for a class
  that uses it, so the icon of the result (`RESULT_LOOKS`) has the class, and a test holds the
  bars to the color of their icons. One series has no legend, more have one, in the order of
  the list beside the chart and not by name (`itemSorter`). The numbers that a chart draws are
  a table as well, which a screen reader reads in the place of the chart (`aria-hidden`). The
  table is inside a box that is `sr-only`: a table is as wide as its cells, and by itself it
  makes the page wider than a phone. Recharts writes the color of the words of its axes into
  their style, where the classes of `ChartContainer` do not reach: an axis gets the color of
  muted text by its `tick` (`AXIS_TEXT`).
- A retry of what failed at a destination asks first: for all of it, or for what failed in a
  while that the list of events knows (`RETRY_RANGES`), back from the click (`bulkRetryOf`).
  The question is not in the row, so that it stays while it is asked, also when the row goes
  because the deliveries were retried elsewhere. It says what the API answered
  (`retriedMessage`), also that nothing was retried, and asks for the stats again, after a
  refusal too.
- The body of an event is shown as text and as nothing else (`bodyView`): never as HTML, in
  a frame or as a picture, whatever its sender called it. It is loaded only up to
  `SHOWN_BODY_LIMIT`, the size of the largest webhook that Postfly takes by default. A body
  that is larger or no text is there to save. The link that saves it (`bodyUrl`) is the one
  address of the API that a page links to, because a download is no request of the client.
- `prettyJson` changes the space between the parts of a JSON text and nothing else. Don't
  write out what `JSON.parse` read: a long number comes back as another number, and a name
  that is there twice comes back once.
- A thing that the admin makes has three pages: its list (`/sources`), the form of a new one
  (`/sources/new`) and a page of its own (`/sources/view?id=...`), with its settings as a form
  and the way to delete it. A new thing is shown on its own page as soon as it is made.
- The form of a thing keeps what was typed (`SourceForm`), and `lib/sources/form.ts` makes
  the request of it. A new thing is sent as it was typed (`newSource`). A change names the
  fields that are not what they were when the typing began, and no others (`sourceChange`,
  against the `before` of the draft), so that what somebody else changed meanwhile stays.
  What the API says about a field that is not on the screen is shown below the fields
  (`hasPlace`). A number that was typed goes as a number when it is a whole one, and as the
  text that was typed otherwise (`numberOr`), so that the API says what is wrong with it. A
  number that can have a part after the point, such as the jitter, goes by `decimalOr`.
- The API takes the name of a verifier as a text, so the verifiers that the web app offers
  are a list of its own (`lib/sources/verifiers.ts`). `verifiers.test.ts` holds the list, the
  hashes, the encodings and the defaults against the code of the backend. A source with a
  verifier that the list does not have is shown with the name of the API, and keeps it.
- The request to try a source with (`curlExample`) is one that the source stores: it is
  signed as the verifier expects, with `openssl`, by a secret that its reader puts in. What
  comes from the source is one quoted word for the shell (`quoted`), whatever is in it. An
  end-to-end test runs the example of every verifier against the Postfly of the tests.
- The headers of a destination are on the screen by their names alone. A header that it has
  gets a new value or is taken away, and a header is added, each by itself (`headersOf`), as
  the API changes them. Two headers that the form gives one name are the form's to refuse
  (`namedTwice`): a JSON object keeps one of them without a word. When the API cannot read the
  headers (`headerNames: null`), the one change that the form offers is to take them all away.
- A destination is paused and resumed by a button of its page, at once and without a
  question, and not by its settings: the other button undoes it. A test request goes to the
  destination as it is saved. What came of it is shown as it came, the start of the answer as
  text and as nothing else.
- A new connection gets its source and its destination from lists of their names, and starts
  with those that its address names (`newConnectionPath`), as the list is narrowed by its
  address (`connectionsPath`). A connection without a name is called by its ends
  (`connectionTitle`), with the questions of their pages (`useEndNames`). Its retry policy is
  on the screen as Postfly gives it, and a field that is emptied is left to Postfly.
- A filter rule is a row of fields (`lib/connections/rules.ts`): where it looks, the
  condition, the type of the value and the value. The API never takes a number for a text, so
  the type is chosen and never guessed, and a value that is to be a number and is none is the
  form's to refuse (`rulesProblem`): the API would take it as a text that matches nothing. A
  rule that the fields cannot show, such as a list of texts and numbers, is shown as JSON and
  kept as it came, and so is a rule whose row was not changed. PostgreSQL orders the names of
  a JSON object its own way, so the form holds what was typed against what the API gave
  whatever the order of their names (`sameJson`).
- The rules of a form are tested against the recent events of the source while they are typed
  (`RulesTest`), once the typing has stopped for `PREVIEW_DELAY` (`useSettled`), with the last
  answer on the screen while the next one is on its way. A rule that the form refuses, or a form
  without a source, is said and not sent (`previewAsk`). The events of the answer open in a tab
  of their own, so that the form keeps what was typed.
- While `/api/ai/status` says that the features are on, the rules have a description above
  them (`DescribeFilter`), and `Suggest rules` puts the rules of the model in the rows
  (`withSuggestion`), in the form as it is when the answer comes. They are sent as they came
  until a row is changed, and saved with the form or not at all. The suggestion is shown as
  `AI-generated`, with its words and what went to the model as text and nothing else, and the
  rows before can be put back. One that the rules cannot do (`unsupported`) changes no row.
- The settings page has the API keys first, at `#api-keys`, so that the item of the user menu
  finds them at the top, also before the page is there. A new key is a secret, shown once. A
  revoked key stays in the list, as the API keeps it, without the button that revokes it.
- The settings are pages with tabs at their top (`SETTINGS_TABS`, `SettingsTabs`). A tab is a
  link to a page of its own, not a tab of Base UI, which would have no address. `/settings` has
  the API keys and the instance, `/settings/ai` the AI features, `/settings/agents` how an AI
  agent connects, and `/settings/activity` the audit log: a list as the events are, with its
  filters in the address (`lib/audit/filters.ts`, `useAddressFilters`) and a page at a time by
  the cursor of the API. The words of the actions, the actors and the results are in
  `lib/audit/entries.ts`, and its test fails when the API has one that they lack.
- The page of the AI features (`AiFeatures`) has what `/api/ai/status` says, and what goes to
  the model of a webhook by the settings, in plain words (`lib/settings/ai.ts`). `Test
  connection` asks the model through the API (`TestAi`), and shows what it answered and what was
  sent to it (`sent`), as text and as nothing else: the model writes whatever it writes. A test
  counts for the daily limit, so the status is asked for again afterwards. While the features
  are off, the page shows how to run Ollama next to Postfly: code blocks of `docs/ai.md`, word
  for word (`ai.test.ts`), so a change goes into both.
- The page of the agents (`ConnectAgent`) has the address of the MCP server, a key for an
  agent (`CreateKey` with `forAnAgent`, which may only read unless its reader chooses more),
  and how each client connects (`lib/settings/agents.ts`). Those examples are code blocks of
  `docs/agents/mcp.md`, word for word (`agents.test.ts`), so a change goes into both. While the
  instance serves no MCP server (`mcpEnabled`), the page says so and offers nothing else.
- The page of an event shows what the audit log has about the event and its deliveries
  (`EventActivity`, with `event` of the API), a delivery by its number. A replay or a retry
  asks for it again, as for the event (`useEventRefresh`).
- A secret is on the screen once, in the answer to the request that made it, and kept
  nowhere: its mutation has `gcTime: 0` and is `reset` when its question opens or closes.
- A secret that was typed is gone from the memory of the page when it is saved or taken back.
  A form that only empties its fields does not do that: React keeps what a form had the last
  time it was drawn. So the form of the settings ends by starting over as a new form
  (`startOver`, a new `key`), and no request with a secret is kept (`gcTime: 0`).
- A test looks for a secret in the whole page afterwards (`page.content()`), and in the memory
  of its scripts (`inMemory`, a heap snapshot of Chromium). It first finds the secret there
  while it is in use, so that a check that finds nothing has looked.
- What cannot be taken back asks first, in an `AlertDialog`, which a click next to it does
  not close. What is shown once is in a `Dialog` with `disablePointerDismissal` and without
  the cross. What a deleted thing takes with it is asked for again (`GONE_WITH_IT`), and what
  the cache has of the thing itself goes when its page does, so that nothing asks for it.
- `Problem` stands in the place of what the API did not give: the words of the API, and
  `Try again` only when the API did not answer. `Section`, `CodeBlock` (a text for a program,
  with its `CopyButton`), `SubmitButton`, `Warning` (what keeps a thing from doing its work,
  such as a pause), `GuideLink` (a guide, in a tab of its own), `Choose` (one of a few things,
  with a label of its own) and `EnabledStatus` are other parts that the pages share.
- A box with lines that do not wrap, such as the command in a `CodeBlock`, scrolls by itself
  and does not count for the width of anything around it (`contain-inline-size`). Without
  that, every grid and every row around it would have to be told not to grow with it. A line
  that is cut off instead (`truncate`) counts with all of its length too, so it has a width
  that fits a phone (`max-w-60`). A page is never wider than its window: `scrollsSideways` in
  a test at the width of a phone.
- A list whose rows have a button at the end, such as the failed deliveries and the API keys,
  fits a phone without scrolling sideways, so that every button is in view. Its test makes the
  widest row the list can have and tries it at `SMALL_PHONE`, 360 pixels wide. Chromium on
  Linux, where CI runs, draws text a few pixels wider than on a Mac. A row that only just fits
  on a Mac scrolls there.
- What copies a text is a `CopyButton`. `copyText` also copies where the browser gives a page
  no clipboard, which is every page that is not served over HTTPS, as a self-hosted Postfly
  often is.
- A link that looks like a button is a link with the classes of the button: `LinkButton`
  for a page of the app, `cn(buttonVariants({...}))` on an `<a>`. Never a `Button` that
  renders a link: Base UI makes a button of whatever it renders. Through `cn`, because the
  variants by themselves leave two colors for the border.
- Nothing reads the clock while it renders. What goes by the time, such as "the last hour",
  takes it from `useMinute`, an outside store that moves on once a minute.
- A state of a delivery is shown by `DeliveryStateBadge`: an icon, words and a color, never a
  color alone. `lib/deliveries/states.ts` has the states, in the order in which they ask for
  a look, and its test fails when the API has a state that the web app does not know.
- A page of the sidebar is an item in `lib/navigation.ts`. Which item is marked, the
  breadcrumbs and the title in the sidebar come from there. `navigation.test.ts` looks for
  the file of every page.
- A link to a guide is there too (`*_GUIDE`, `GUIDES`): to its page on the website, whose
  address is the `url` of the pom (`DOCS_URL`), and to a heading by the name that GitHub and
  the site give it. `navigation.test.ts` looks for the heading in the guide.
- Nothing reads a cookie when the pages are built. What depends on one, such as whether the
  sidebar is open, is read in the browser as an outside store (`useSidebarOpen`), so that the
  page as it was built and the page in the browser do not disagree.
- `use-mobile.ts` in `packages/ui` is not as the CLI generated it: it reads the media query
  as an outside store, because the lint rules refuse an effect that sets state. Keep that
  when the CLI offers to overwrite the file.
- Logic is a function in `lib/` with a test, a `*.test.ts` file next to it, run by Vitest. A
  test sends nothing: it gives the client a `fetch` of its own (`createApi`). What must not
  compile is marked `@ts-expect-error` in a test, and `typecheck` fails when it compiles.
- What takes a browser is a test in `apps/web/e2e/`, run by Playwright against the export as
  the backend serves it. All tests share one Postfly with one admin and run one after the
  other, so a test leaves what it finds: it creates what it needs and counts from what was
  there. A test signs in through the API (`signIn`), each for itself, unless it is about the
  sign-in page. It finds what it looks at as a user would, by role and name, and the parts of
  the frame through `shell()`.
- The Postfly of the end-to-end tests starts without an admin. The tests in
  `admin.setup.ts` go through the setup page, in their order, before all others. Postfly
  refuses an address after 10 sign-ins that failed, and every test comes from one address:
  one test fails two sign-ins for real, and any other one gives the page an answer of its
  own (`page.route`).
- One test goes the whole way through the pages (`scenario.spec.ts`): the sign-in page, the
  forms of a source, a destination and a connection, webhooks sent with the `curl` command of
  the source, a destination that stops and starts again at its port (`startDestination(port)`),
  the retries, and a replay.
- A test makes what it looks at through the API (`e2e/support/data.ts`): sources, webhooks,
  and deliveries to a destination on this machine (`startDestination`), which answers by the
  path that it is asked at and keeps what it was sent (`received`). A test that waits for
  time to pass moves the clock of the page (`page.clock`) and does not sleep. A request that
  is on its way when the clock moves is not sent a second time, so a test that counts
  requests moves the clock until the count is there (`toPass`).
- A test clicks into a menu or a list of options only when that has stopped moving
  (`atRest`). Playwright scrolls a long page to bring something that still moves into view,
  and the menu then closes. A user cannot do that: an open menu holds the page still.
- While a dialog is open, the page behind it is hidden from the roles: a test looks at the
  page (`getByRole("main")`) when the dialog has closed. There, a check that something is gone
  passes without looking. What a test must see behind an open dialog it finds without the
  roles (`rowBehind`). The button of a `Select` has an arrow in its text, so what is chosen is
  read from its value (`chosen`). Every `Field` is a `group` without a name, so a test finds a
  group of its own by its name (`Rule 1`).
- A test chooses from a `Select` with `chooseFrom`, which waits until no other list of
  options is there: the list of the choice before closes with a movement, and two lists at
  once fail a test that looks for one.
- `e2e/support/browser.ts` has what the tests share about the browser. All tests have one
  clipboard: a test puts something else there (`forget`) before it copies, so that what it
  finds is what it copied.
- `block-leftovers.test.ts` looks for the sample data of the shadcn blocks, and
  `static-export.test.ts` for what needs a server of Next.js. CI fails on a warning of the
  build of the export.

### Website

- `apps/www` is postfly.org, files on Cloudflare with no server of Next.js behind them
  (`output: "export"`). The build writes every address as a file: a dynamic segment has
  `generateStaticParams` and `dynamicParams = false`, and a route handler is a `GET` with
  `revalidate = false`, which the build answers once, such as the index of the search at
  `/api/search`. Nothing else that needs a server is there (`static-export.test.ts`).
- The guides are the files of `docs/`, read where they are (`dir: "../../docs"` in
  `lib/source.ts`) and never copied into `apps/www`. A guide can be in a folder, such as
  `docs/agents/mcp.md`: its page is `/docs/agents/mcp`, the sidebar names it by that path, and a
  link from it to a guide outside the folder starts with `../`, as GitHub reads it. What lists
  the guides lists the folders too. A file outside `apps/www` finds none of
  its packages, which pnpm installs in `apps/www/node_modules`, so a compiled guide imports
  nothing: a guide is Markdown without components, and the Markdown that Fumadocs renders
  again for each page is off (`includeProcessedMarkdown: false`).
- A guide starts with its title as a heading, for GitHub. Its page shows the title of the front
  matter and leaves that heading out (`remarkGuideTitle`). A link to another guide names its
  file, as GitHub reads it (`deliveries.md#sending-again`), and goes to its page
  (`createRelativeLink`). Fumadocs takes only a link that starts with `./` or `../` for one to
  a file, so `remarkGuideLinks` writes such a link from `./`. `guide-links.test.ts` asks
  Fumadocs about every link between the guides.
- An alert of GitHub's Markdown in a guide (`> [!NOTE]`, and `TIP`, `IMPORTANT`, `WARNING` and
  `CAUTION`) is a callout of Fumadocs on its page, with the title that GitHub gives it
  (`remarkGuideAlerts`). Any other quote stays a quote.
- What the build or a test reads outside `apps/www`, such as `docs/`, is an input of its task
  in `apps/www/turbo.json`. Turborepo would otherwise answer with a result of the files that
  were. What the build reads is a build watch path in `apps/www/README.md` too, or Cloudflare
  does not build the site again when it changes (`deploy.test.ts`).
- The fonts are files of the site (`next/font/google`): no page asks Google for anything. Their
  stacks are those of the design, and next/font adds no fallback of its own (`fallback: []`):
  its fallback is Arial, which would draw a character that a font lacks, such as →, before the
  fonts that the design names.
- The homepage is `design/website-reference/index.html`, as components in `components/home/`.
  Its colors are the design's, in the `@theme` of `app/global.css`: Tailwind's own stone and
  orange are other colors (`orange-600` is not `#EA580C`). Its text sizes are `text-[15px]`,
  because a named size sets a line height too, and its lines have the browser's height unless
  the design sets one (`leading-[normal]` on the page). `upto-960:` and its kin are
  `max-width` as the design's queries are: Tailwind's `max-*` leaves out the width itself.
  The design measures some boxes without their borders, and those are `box-content`. The
  Inspector section is the maintainer's own: its title alone, on one line at every width (as
  large as the other titles where it fits, smaller where it does not), and below it the
  screenshot of the README, as wide as the column. The design's text there and its drawing of
  the page of an event are not on the homepage.
- Orange words, and the orange icons beside words, are the orange of the primary buttons
  (`orange-600`, `#EA580C`) in both themes, on the homepage and in the docs, where it is the
  primary color of Fumadocs (`--color-fd-primary`). The design has `#C2410C` for them, and this
  is the maintainer's decision: on light it has 3.0:1 to 3.6:1, below the 4.5:1 that WCAG asks
  of text, and on dark 4.9:1 or more. The flight panel, a picture, has the colors of what it
  shows, and code has colors of its own (`orange.test.ts`).
- What moves on the homepage is CSS (`flight-*` in `app/global.css`), and the times and paths
  are those of the design (`flight-panel.test.ts`). The Compose file that it shows is
  shorter than `deploy/compose.yml` and has its image, settings and volumes
  (`self-hosting.test.ts`). Its box is as wide as its longest line (`max-content`), and goes
  below the text where that does not fit beside it, so that it scrolls sideways only on a
  phone. Its links lead to a section of the page, a guide or the repository (`page.test.ts`).
  The logo leads to the homepage (`/`, `HOME`): on the homepage a click scrolls to the very top
  and takes the section out of the address, and the browser follows it from any other page and
  into another tab (`toTop`, in `lib/top.ts`).
- The site has the theme of the reader's system until they click the theme switch of the
  header (`ThemeToggle`), which turns it from light to dark or back, and keeps that. There are
  the two themes and no third. The switch is one button, in the header at every width and not
  in the menu of a phone, pressed while the site is dark (`aria-pressed`), which the page as
  it is built does not say: it knows no reader (`theme-switch.test.ts`). Nothing forces a
  theme and no key changes it (`THEME` in `lib/theme.ts`), and the layout of the docs has no
  switch of its own.
- The theme is a class of the page (`.dark`), and `dark:` goes by that class, not by the
  system. Light is the design. Dark has the colors of the design's dark sections: stone-950 and
  stone-900 for the grounds, stone-800 for the borders, and stone-400 for the words that light
  has in stone-600. A part that has a light color has its dark one in the same class list
  (`dark.test.ts`). The brand's stripes are orange and black, and their gaps are
  `transparent`, the ground below them, which is the design's white in the light theme. In the
  dark theme the ground is their black: orange and black stripes in turn, each as wide as the
  orange of the light theme, and no white. The flight panel has the colors of
  `.github/assets/postfly-flow-dark.svg` (`flight-panel.test.ts`). The tokens of Fumadocs
  (`--color-fd-*`) are steps of the same palette, the dark ones in `.dark`.
- The docs have the header of the site above the layout of Fumadocs, which starts below a band
  of the header's height (`--fd-banner-height` in `app/docs/layout.tsx`). A change of the
  header's height changes the band. There the header is as wide as the layout of Fumadocs
  (`--fd-layout-width`), and its logo starts where the content of the sidebar does
  (`ALONG_THE_DOCS`), not in the column of the homepage.
- The sidebar has the guides in groups (`GROUPS` in `lib/sidebar.ts`), and so has the list of
  the guides at `/docs`. Every guide is in one group (`sidebar.test.ts`), so a new guide goes
  into one. The groups are code and not a `meta.json`, which would be a file of `docs/`.
- The API reference is made by the build from the copy of the OpenAPI document in
  `apps/web/lib/api/` (`lib/openapi.ts`, fumadocs-openapi), never copied by hand: a page for
  each operation at `/docs/reference/<tag>/<operation>`, in a folder for each tag, after the
  guide to the API. A change of the API changes the reference with the copy, and
  `openapi.test.ts` holds the pages to the operations of the document. The site's copy
  (`forTheSite`) differs in two things: its examples send to `http://localhost:8080`, as
  `docs/api.md` does, not to the address of the site, and go in by an API key where an
  operation takes one, as a program does. It has no playground: a page sends nothing.
- fumadocs-openapi writes the methods in Tailwind's 600 steps and the star of a required field
  in red-400, too light for text on the light docs. There they are the 700 steps, and in the
  sidebar, with the tint of the open page, the 800 steps (`app/global.css`).
- A guide is Markdown for agents too (`markdownOf`, on `guideText`): its own Markdown without
  the front matter, the address of its page below its title, and a link to another guide goes
  to its page. The build writes it for every guide at `/llms.mdx/docs/<guide>.md`
  (`app/llms.mdx`), where Fumadocs has it in a static export: the addresses below `/docs/` are
  those of the pages. The page of a guide copies it (`MarkdownCopyButton`) and links it (`View
  as Markdown`). Fumadocs writes no Markdown of an operation.
- `/llms.txt` lists the pages for agents, as llmstxt.org lays it out: a section for each group
  of the sidebar, and a link to the Markdown of each guide with its description, or to the page
  of an operation with its method and path (`listsOf`, on `llms()` of Fumadocs).
  `/llms-full.txt` has the Markdown of every guide (`llms.test.ts`).
- `/compose.yml` is `deploy/compose.yml` byte for byte, which a route handler returns
  (`app/compose.yml/route.ts`). There is one Compose file, and nothing copies it. CI holds the
  file of the export to it (`cmp`), and fails on a warning of the build of the site, as it does
  for the web app: a warning is about something that may not work as a file. The quickstart and
  the README download it from there, the address of the site in the pom (`DeployFilesTests`),
  and the homepage shows the commands of the quickstart (`deploy.test.ts`).
- Cloudflare builds the site from GitHub and deploys `out/` as a Worker with static assets
  and no script (Workers Builds, `wrangler.jsonc`): `main` goes live, and a pull request gets a
  preview. GitHub has no token of Cloudflare. The settings in the dashboard are in
  `apps/www/README.md`, and `deploy.test.ts` holds them to `wrangler.jsonc`, the package and
  the Node.js of CI. Wrangler is no dependency: the build runs `npx wrangler@4`, which every
  install of the workspace would otherwise download with its runtime.
- A picture that code draws is a route whose name has the extension of a picture, such as
  `og.png`, which a static host serves as one. A picture of the metadata that code draws
  (`opengraph-image.tsx`) would be a file without an extension.
- The image has nothing of the site: `.dockerignore` leaves `apps/www` out, and the image
  builds the web UI alone (`DeployFilesTests`).
- What takes a browser is a test in `apps/www/e2e/`, run by Playwright against the export as
  Cloudflare serves it, by the settings of `wrangler.jsonc` (`e2e/support/serve.ts`): a page
  without `.html`, and the nearest `404.html` as a 404. The tests read the site alone and run
  side by side. No page asks another address for anything, and a test fails when one does
  (`test` of `e2e/support/site.ts`). CI runs them in the job `web`, after the build of the site.
- They try what only a browser can tell. The first screen at 1440×900 has the headline, the
  subheading, the buttons and the whole panel. No width from 360 to 1920 scrolls sideways. The
  menu of a phone opens and closes by a click, a tap on one of its links and the keyboard. The
  panel has its diagram downwards up to 760 pixels, moves on one loop of 8 seconds and stands
  still for whoever asks for less motion. Every link of the site leads to a page or a file that
  is there, and to a part of the page that is there. The search finds a guide in the index that
  the build wrote. The copy button, the theme switch and the logo are used as a reader uses
  them.
- Lighthouse asks the homepage what it asks of a page on a phone (`lighthouse.spec.ts`, by
  `npx lighthouse@<version>`: it is no dependency, as Wrangler is none). Its accessibility is
  held at 90, with no audit failing but the contrast of the orange, at 3:1 or more, which is the
  maintainer's decision. Its performance depends on how fast the machine is and on what else
  runs, so the test only reports it: 94 to 95 on a Mac by itself, and the plan asks for 90.
- The homepage is held to pictures of itself in the light theme, at the two sizes of the
  design, 1440×900 and 390×844, as long as the page (`e2e/screenshots/`). The maintainer
  approved them beside pictures of the design. Chromium draws text a little differently on every
  system and with every set of fonts, so the pictures are made and compared in the Docker image
  of the version of Playwright that the site has, for linux/amd64 and without a network
  (`e2e/screenshots.sh`), in CI too. Elsewhere `screenshots.spec.ts` is skipped. A change of how
  the homepage looks draws them again (`pnpm --filter www screenshots --update-snapshots`), and
  they go in when the maintainer has approved them. Never edit them by hand.

### Brand

- Use the logo files in `brand/` as they are. Don't redraw, recolor or re-typeset the logo.
- The bird has the same colors in every file and on every background. The two logo files
  differ in the color of the wordmark and in nothing else, and one mark (`postfly-mark.svg`) is
  for both themes.
- `postfly-app-icon-512.png`, `apple-icon.png` and `postfly-avatar-1024.png` are pictures of
  `postfly-app-icon.svg`: the first as it is drawn, 512 pixels wide, the other two without the
  round corners and without transparency, 180 and 1024 pixels wide. The avatar is the picture
  of the organization on GitHub. A change of the SVG makes all three again. `logo.test.ts`
  reads the colors of the bird out of the pictures and out of `favicon.ico`.
- The web app and the website have copies of these files: the logos and the mark in
  `public/brand/`, and the mark, `favicon.ico` and `apple-icon.png` as their icons in `app/`.
  A file in `brand/` is replaced together with its copies. The `logo.test.ts` of each compares
  them byte for byte, which is why their tests are run again when `brand/` changes
  (`turbo.json`).
- `design/website-reference/` is the approved design of the homepage of postfly.org, as the
  maintainer handed it over. `index.html` is the source of truth for its words, its layout, its
  colors, fonts and spacing, and its animation, and the README there lists the tokens and the
  timeline. Read exact values from its source, and never edit it. Its `brand/` has the logos
  of `brand/`, byte for byte and without content credentials (`logo.test.ts`).
- `.github/assets/postfly-flow.svg` is the animated diagram at the top of the README, and
  `postfly-flow-dark.svg` the same one for a dark theme, chosen as the screenshot is. Use them
  as they are, as images (`<img>` in a `<picture>`): GitHub plays the CSS animations of an SVG
  in an image, and strips an `<svg>` or a `<style>` that is pasted into Markdown. Don't edit
  them by hand. They differ in their colors and in nothing else (`DocsLinksTests`), so a new
  diagram comes as both. An image in a guide is a file in the repository, and `DocsLinksTests`
  looks for each one.
- The screenshot of the README (`.github/assets/screenshot-light.png` and `-dark.png`, chosen
  by the theme of the reader) is the page of an event, as `e2e/readme-screenshot.spec.ts`
  makes it. Never edit it by hand. When that page looks different, take it again with
  `POSTFLY_SCREENSHOTS=1 pnpm --filter web e2e readme-screenshot`. The homepage of the website
  shows the same files, each in its theme, and has no copy of them: the build writes them as
  `/screenshots/light.png` and `dark.png` (`app/screenshots/[file]/route.ts`,
  `inspector.test.ts`).
- The website names the senders of its signature presets, as the design does, and shows no
  logo of them: Stripe lets a project that is not its partner write its name, and show no logo of
  it (stripe.com/legal/marks, `hero.test.ts`). GitHub's mark is on the buttons that lead to the
  repository, which GitHub allows as a social button (brand.github.com/foundations/logo).
- No hard-coded hex colors in components. Use the theme tokens from
  `packages/ui/src/styles/globals.css` or Tailwind's `orange` and `stone` classes.
- Orange is for Postfly and for what the admin does, never for a state. A state has a color
  of its own from Tailwind (`DeliveryStateBadge`): stone for pending and filtered, sky for in
  flight, violet for awaiting ack, amber for retrying, emerald for succeeded, red for failed.
  Text on a tint of its own color takes the dark step (`text-red-800` on `bg-red-50`): the
  `destructive` token on its tint has a contrast of 4:1, and text needs 4.5:1. The end-to-end
  tests measure it.
- Orange fills use the `primary` token: the orange of the website's buttons (`#EA580C`,
  orange-600), with white text on top, in both themes. That is 3.6:1, below what WCAG asks of
  text, and the maintainer's decision, as on the website. Orange text and links use
  `text-orange-700 dark:text-orange-400`, because the primary orange is too light for text on
  a white background.

## Code style

- **Maximum 100 characters per line** in every hand-written file: code, config and Markdown.
- Prettier enforces this in the web workspace (`printWidth: 100` in `.prettierrc`). Run
  `pnpm format` before committing.
- Spotless enforces it for Java in `backend/` (google-java-format, AOSP style: 4-space indent).
  `./mvnw verify` fails on unformatted code; `./mvnw spotless:apply` fixes it.
- Exceptions: lines that cannot be broken (URLs, long Tailwind class strings, Markdown table
  rows) and generated or tool-managed content (lockfiles, the copy of the OpenAPI document
  and the client generated from it, the Next.js block in the `AGENTS.md` of each app), and
  the design reference as it was handed over.

## Out of scope for v0.1

- Multi-tenancy, teams, roles beyond admin, SSO
- Sending webhooks to third parties (an outbound webhook platform)
- Payload transformations (JavaScript, JSONata)
- Rate limits across instances (each instance counts for itself), circuit breakers
- Alerting (email, Slack)
- A local CLI tunnel (`postfly listen`)
- Object storage for large payloads, full-text body search
- Verification challenge handlers (for example Slack `url_verification`, Meta `hub.challenge`)
- Horizontal scaling guarantees beyond "multiple instances can share one database safely"
