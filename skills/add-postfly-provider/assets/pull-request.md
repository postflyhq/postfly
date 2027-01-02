Adds a verifier for <Provider>: <what it checks, in one sentence>.

## The documentation of <Provider>

- <link>: <what it says about the signature>
- <link>: <what it says about the timestamp, if there is one>
- <link>: <what identifies a webhook>

## What the verifier checks

- **The signature:** <the header, what is signed, the hash and the key>
- **The timestamp:** <where it is, and how old a request may be>, or: there is none.
- **A webhook sent twice:** <what identifies it>
- **The type of a webhook:** <where the provider names it>, or: it names none.

## Where the signature of the fixture comes from

<The test values of <Provider> at <link>>, or: <the OpenSSL command, as the documentation
describes the signature>.

## Checks

- `./mvnw verify` in `backend/`: <passed>
- `pnpm exec turbo run lint typecheck test build`: <passed>
- `pnpm --filter web e2e`: <passed>

## Questions for the review

- <What the documentation of <Provider> leaves out, and what the verifier does meanwhile>, or:
  none.

This pull request was written with a coding agent and the skill `add-postfly-provider`. I have
read every line of it, and checked it against the documentation of <Provider>.
