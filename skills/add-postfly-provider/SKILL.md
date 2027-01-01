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
  [CONTRIBUTING.md](https://github.com/postflyhq/postfly/blob/main/CONTRIBUTING.md) says.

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
and not from an SDK of the provider. Write down each of these with the link that says it:

| What | For the imaginary Acme of the guide |
|---|---|
| The header of the signature, and how its value is written | `Acme-Signature: v1=<hex>` |
| What is signed, and how the parts are joined | The timestamp, a colon and the body |
| The hash, and what its key is | HMAC-SHA256, with the secret of the endpoint |
| The timestamp: where it is, in what unit, and how old a request may be | `Acme-Timestamp`, in seconds, 5 minutes |
| What identifies a webhook, so that one that is sent again is known | The header `Acme-Event-Id` |
| Test values that the provider publishes: a secret, a body and their signature | None |
| Where the user enters the URL and finds the secret, in the words of the provider's dashboard | **Settings**, **Webhooks** |

When the documentation does not say one of these, stop and ask the contributor. Do not guess:
a verifier that guesses refuses real webhooks or takes forged ones.

## 2. Decide whether it needs a verifier

The verifier `hmac` checks an HMAC of the body alone, in one header, in hex or Base64, with or
without a prefix
([Do you need one?](https://postfly.org/docs/adding-a-verifier#do-you-need-one)). When that is
all the provider does, say so to the contributor: the provider is set up with `hmac`, and needs
no verifier of its own. Go on only if they still want one.

## 3. Write the verifier, its fixture and its tests

Follow steps 2 to 4 of `docs/adding-a-verifier.md`:

- **The verifier:** `backend/src/main/java/org/postfly/sources/verify/<Provider>Verifier.java`,
  with the links of the documentation in its comment. Its name is the provider's in lower case,
  such as `linear`: the value of `verifier` in the API.
- **The rules of the guide hold, every one:** the bytes that were sent, a comparison in
  constant time (`Hmac.matches`), no secret means every request is refused, the signature
  before anything else, one scheme, `rejected(...)` and never an exception, a reason without
  anything of the request, no network and no state, and the time from the `Clock`.
- **The fixture:** a body as the provider sends it, in
  `backend/src/test/resources/fixtures/<provider>/`, with a made-up secret. Its signature comes
  from the provider's test values, or from OpenSSL as the documentation describes the
  signature, and never from your code. Put the command into the comment of the test.
- **The tests:** `<Provider>VerifierTests`, with every case that the guide lists, among them a
  changed body, another secret, a missing header and, for a timestamp, a request just inside
  and one just outside the tolerance. Then the name in `VerifierRegistryIntegrationTests`, the
  cases in `ProviderWebhookTests`, and the options, if there are any, in
  `VerifierConfigCheckTests`.

## 4. Add it to the web app

Follow step 5 of `docs/adding-a-verifier.md`, in `apps/web/`: the name in
`lib/sources/verifiers.ts` and the number in its test, the words of
`components/sources/verifier-notes.tsx`, the fields of its options if it has any, and the
`curl` command of `lib/sources/example.ts`, with its case in `example.test.ts` and in the test
of `e2e/sources.spec.ts` that runs every example against a real Postfly.

## 5. Write its guide

- **`docs/providers.md`:** a row in the table at its start, and a section as the one of
  GitHub: `### The source in Postfly`, `### The webhook at <Provider>`, with the words of the
  provider's dashboard and a link to its documentation, `### What Postfly checks` and
  `### Good to know`. Hold the headers in its row to the constants of the verifier in
  `ProvidersGuideTests`, as the rows of GitHub and Stripe are held.
- **`docs/api.md`:** the values of `verifier`, the table **Verifiers**, and the row
  `provider_id` of the dedupe modes.
- **The other places that name the verifiers:** the start of `docs/adding-a-verifier.md`, the
  description of `docs/providers.md`, and the README. `grep -rn "Stripe" README.md docs` finds
  them.
- **A note of what is new.** The website publishes the guides from `main` before a release, so
  a section about the new verifier starts with `> [!NOTE]` and
  `> Coming in the next release: ...`, as `AGENTS.md` says.
- Leave the homepage of the website and `CHANGELOG.md` alone: the maintainer changes them.

## 6. Run the checks

Run the commands of step 6 of `docs/adding-a-verifier.md`: the formatting and `./mvnw verify`
in `backend/`, and `pnpm format`, `pnpm exec turbo run lint typecheck test build` and
`pnpm --filter web e2e` at the root. Each must pass. Fix what fails, and never leave out, skip
or weaken a test to make it pass.

## 7. Hand it over

- Commit on a branch of its own, with a message such as `feat: add the Linear verifier`,
  signed off (`git commit -s`).
- Write the description of the pull request from
  [the template](assets/pull-request.md), into a file or the conversation. Push and open the
  pull request only when the contributor asks: they review it first.
- Tell the contributor what to check by hand: the table of step 1 against the documentation,
  the verifier against the rules of step 3, and where the signature of the fixture came from.
