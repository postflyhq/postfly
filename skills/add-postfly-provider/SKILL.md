---
name: add-postfly-provider
description: Add a verifier for another webhook provider to Postfly, the open source webhook
  gateway, from the name of the provider and the URL of its webhook documentation, with its
  fixture tests, its place in the web app, its guide and the description of the pull request.
  Use when asked, in a checkout of github.com/postflyhq/postfly, to add support for a provider,
  such as to add a Linear verifier.
---

# Adding a provider to Postfly

A verifier checks that a webhook comes from the provider that a source expects, by its
signature. You add one for a provider: a class in the backend and its tests, its place in the
web app, and its section of the guides. You work in a checkout of the repository, for a
contributor who reads and checks everything that you write before anyone else sees it.

You need:

- **The name of the provider and the URL of its documentation of webhooks.** Ask for what was
  not given.
- **The tools of the repository:** JDK 25 and Docker for the backend, Node.js 26 and pnpm for
  the web app, as
  [CONTRIBUTING.md](https://github.com/postflyhq/postfly/blob/main/CONTRIBUTING.md) says. The
  backend tests also run the receivers of `skills/postfly/examples` with Python 3.10 or later
  and Go, and skip those that are not installed.

Read these files of the checkout first, whole:

- `AGENTS.md`: the rules of the repository. They hold for everything you write.
- `docs/adding-a-verifier.md`: the steps, which this skill follows, with an example verifier.
  It is also at
  [postfly.org/docs/adding-a-verifier](https://postfly.org/docs/adding-a-verifier).
- The verifier that is most like the provider's, in
  `backend/src/main/java/org/postfly/sources/verify/`: `GitHubVerifier` signs the body alone,
  `StripeVerifier` signs a timestamp too and has the id of a webhook in its body. Read its
  tests as well.

## 1. Read the documentation of the provider

Fetch the page that you were given, and the pages that it links about signatures, timestamps,
retries and ids. Work from those pages alone: not from memory, not from another project's code
and not from an SDK of the provider. Quote their words: when a tool of yours gives a summary of
a page, read the page itself, such as with `curl`. Write down each of these with the link that
says it:

| What | For the imaginary Acme of the guide |
|---|---|
| The header of the signature, and how its value is written | `Acme-Signature: v1=<hex>` |
| What is signed, and how the parts are joined | The timestamp, a colon and the body |
| The hash, and what its key is | HMAC-SHA256, with the secret of the endpoint |
| The timestamp: where it is, in what unit, and how old a request may be | `Acme-Timestamp`, in seconds, 5 minutes |
| What identifies a webhook, so that one that is sent again is known, and whether a retry keeps it | The header `Acme-Event-Id`, the same in a retry |
| Where the provider names the type of a webhook, if it does | The header `Acme-Event`, such as `order.created` |
| Test values that the provider publishes: a secret, a body and their signature | None |
| Where the user enters the URL and finds the secret, in the words of the provider's dashboard | **Settings**, **Webhooks** |

Only a timestamp that the signature covers counts: one in a signed header, or one in the signed
body, where some providers put it. A timestamp in a header that is not signed can be changed by
anyone, so the verifier does not read it.

When the documentation does not say how the signature is made (the first three rows), stop and
ask the contributor. Do not guess: a verifier that guesses refuses real webhooks or takes forged
ones. When it leaves out something else, such as whether a retry keeps its id, ask too. If
nobody can answer, go on: write in the comment of the class and in the guide that the
documentation does not say, and ask it in the pull request.

## 2. Decide whether it needs a verifier

The verifier `hmac` checks an HMAC of the body alone, in one header, in hex or Base64, with or
without a prefix
([Do you need one?](https://postfly.org/docs/adding-a-verifier#do-you-need-one)). When that is
all the provider does, say so to the contributor: the provider is set up with `hmac`, and needs
no verifier of its own. Go on only if they still want one.

A provider whose signature fits `hmac` needs a verifier all the same when it asks for more: a
timestamp to check, or its id in the body. The guide lists these cases.

## 3. Write the verifier, its fixture and its tests

Follow steps 2 to 4 of `docs/adding-a-verifier.md`:

- **The verifier:** `backend/src/main/java/org/postfly/sources/verify/<Provider>Verifier.java`,
  with the links of the documentation in its comment. Its name is the provider's in lower case,
  such as `linear`: the value of `verifier` in the API.
- **The rules of the guide hold, every one:** the bytes that were sent, a comparison in
  constant time (`Hmac.matches`), no secret means every request is refused, the signature
  before anything else, one scheme, `rejected(...)` and never an exception, a reason without
  anything of the request, no network and no state, and the time from the `Clock`. A value in
  the body is read as `StripeVerifier` reads its id: as far as needed, without building the
  whole document.
- **The fixture:** a body as the provider sends it, in
  `backend/src/test/resources/fixtures/<provider>/`, with a made-up secret. Its signature comes
  from the provider's test values, or from OpenSSL as the documentation describes the
  signature, and never from your code. Put the command into the comment of the test.
- **The tests:** `<Provider>VerifierTests`, with every case that the guide lists, among them a
  changed body, another secret, a missing header and, for a timestamp, a request just inside
  and one just outside the tolerance.
- **The tests that already exist:** the name in `VerifierRegistryIntegrationTests`, the cases
  in `ProviderWebhookTests` (a timestamp in the body goes into the body with the current time,
  before it is signed), and the verifier in `VerifierConfigCheckTests`, also one without
  options: that class lists the verifiers without options and every verifier.
- **The tests that name every verifier,** such as the message of `SourceEndpointTests` and
  `SourceChangeTests` that lists them. This finds every line that names the verifiers, in the
  code, the tests and the guides: `git grep -n -i -E 'github.*stripe|stripe.*github'`.

## 4. Add it to the web app

Follow step 5 of `docs/adding-a-verifier.md`, in `apps/web/`:

- `lib/sources/verifiers.ts`: `VERIFIERS`, `NAMES` and, for an id of the provider,
  `DEDUPE_NOTES`. Its test has the number of the verifiers and lists of them.
- `components/sources/verifier-notes.tsx`: the words of the form.
- `lib/sources/form.ts`: a case in `optionsOf`, `{}` for a verifier without options, with its
  test. The fields of the options, if it has any.
- `lib/sources/example.ts`: the `curl` command, with its case in `example.test.ts`, and the
  words of `SIGNED_AS` in `components/sources/send-to.tsx`.
- `e2e/sources.spec.ts`: the test that runs every example against a real Postfly, and the
  lists of the verifiers that the form offers. An example whose body has the time is matched by
  a pattern there.

## 5. Write its guide

Follow step 6 of `docs/adding-a-verifier.md`:

- **`docs/providers.md`:** a row in the table at its start, and a section with
  `### The source in Postfly`, `### The webhook at <Provider>`, with the words of the
  provider's dashboard and a link to its documentation, `### What Postfly checks` and
  `### Good to know`. Take GitHub's section as the model where the user makes the secret, and
  Stripe's where the provider makes it. Hold the headers in its row to the constants of the
  verifier in `ProvidersGuideTests`, as the rows of GitHub and Stripe are held.
- **`docs/api.md`:** the values of `verifier`, the table **Verifiers**, and the row
  `provider_id` of the dedupe modes, held by `VerifierGuideTests`.
- **`docs/configuration.md`:** the headers in which a source checks its signature, held by
  `SignatureHeadersDocumentationTests`. Leave the default of `POSTFLY_REDACTED_HEADERS` as it
  is, and ask in the pull request whether it should name the new header.
- **The other places that name the verifiers:** the start of `docs/adding-a-verifier.md`, the
  description of `docs/providers.md`, the line of that guide in the table of the README, and
  the table of senders in `skills/postfly/SKILL.md`. The `git grep` of step 3 finds them. The
  rest of the README is about a release: leave it.
- **A note of what is new.** The website publishes the guides from `main` before a release, so
  mark a new section, or a table with a new row, with `> [!NOTE]` and
  `> Coming in the next release: ...`, as `AGENTS.md` says.
- Some tests of the guides look for a phrase within one line. When you rewrap a paragraph, keep
  such a phrase together.
- Leave the homepage of the website and `CHANGELOG.md` alone: the maintainer changes them.

## 6. Run the checks

Run the commands of step 7 of `docs/adding-a-verifier.md`: the formatting and `./mvnw verify`
in `backend/`, and `pnpm format`, `pnpm exec turbo run lint typecheck test build` and
`pnpm --filter web e2e` at the root. Each must pass. Fix what fails, and never leave out, skip
or weaken a test to make it pass. Run the end-to-end tests after `./mvnw verify` has ended, not
beside it: they start a Postfly from `backend/` too.

## 7. Hand it over

- Commit on a branch of its own, with a message such as `feat: add the Linear verifier`,
  signed off (`git commit -s`).
- Write the description of the pull request from
  [the template](assets/pull-request.md), into a file or the conversation, with what the
  documentation leaves out among its questions. Push and open the pull request only when the
  contributor asks: they review it first.
- Tell the contributor what to check by hand: the table of step 1 against the documentation,
  the verifier against the rules of step 3, and where the signature of the fixture came from.
  The last sentence of the description says that they did: it is theirs to make true.
