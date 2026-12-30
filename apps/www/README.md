# postfly.org

The website of Postfly: the homepage, the guides of [`docs/`](../../docs) and the API reference,
in Next.js and [Fumadocs](https://fumadocs.dev). It is a static export, files with no server
behind them, on Cloudflare Workers. The rules for changing it are in the
[`AGENTS.md`](../../AGENTS.md) at the root, under "Website".

## Running it

```sh
pnpm install
pnpm --filter www dev
```

The site runs on <http://localhost:3001>. `pnpm dev` at the root starts it together with the web
app.

`pnpm --filter www build` writes the export to `apps/www/out/`. To see it as Cloudflare serves
it, with the same addresses, redirects and 404 page:

```sh
cd apps/www
npx wrangler@4 dev
```

It runs on <http://localhost:8787>.

## Deploying

Cloudflare builds the site from GitHub and deploys it (Workers Builds): every push to `main`
goes live at <https://postfly.org>, and a pull request that changes the site gets a preview,
with its address in a comment on the pull request. GitHub has no token of Cloudflare.
[`wrangler.jsonc`](wrangler.jsonc) says what is deployed: the files of `out/`, and no Worker
script.

This is set up once, in the Cloudflare dashboard.

### The Worker

**Workers & Pages** is a page of the account, not of the domain:
<https://dash.cloudflare.com/?to=/:account/workers-and-pages>. There, select **Create
application**, then **GitHub**, and choose `postflyhq/postfly`. If Cloudflare asks, install its
GitHub app for `postflyhq`, for that repository alone. These are the settings:

| Setting | Value |
|---|---|
| Project name | `postfly-www` |
| Production branch | `main` |
| Root directory | `apps/www` |
| Build command | `pnpm install --frozen-lockfile && pnpm exec turbo run build --filter=www` |
| Deploy command | `npx wrangler@4 deploy` |
| Preview command | `npx wrangler@4 preview` |

The project name is the `name` of `wrangler.jsonc`, and a build fails while they differ.

The form of the setup has the name, the build command and the deploy commands (the preview
command can be called the deploy command of a non-production branch there). Turn on **Enable
Preview builds**, and leave **Protect with Cloudflare Access** off: the site is public. Under
**Advanced settings**, the root directory is the directory that the build and deploy commands
run from, and the API token is the one that Cloudflare creates for its builds (**Create new
token**), which stays in Cloudflare. The production branch is the default branch of the
repository, `main`. **Save and Deploy** builds `main` once, which fails while `main` has no
`apps/www` and does no harm. The rest is in the Worker `postfly-www`, under **Settings >
Build**, where the settings of the form can be changed too:

- **Build settings**: **Root directory** `apps/www`.
- **Build variables and secrets**: `SKIP_DEPENDENCY_INSTALL` with the value `1`, and
  `NODE_VERSION` with the value `26`, the Node.js of CI. Cloudflare's own install looks for a
  lockfile in `apps/www`, where there is none. The build command installs the workspace
  instead, with the pnpm of `packageManager` in the root `package.json`.
- **Branch control**: the production branch `main`, and **Enable Preview Builds** on.
- **Build watch paths**: the paths below under **Include paths**, and no **Exclude paths**. A
  push that changes none of them, such as one to the backend alone, builds nothing.

  - `apps/www/*`
  - `packages/*`
  - `docs/*`
  - `deploy/compose.yml`
  - `.github/assets/screenshot-light.png`
  - `.github/assets/screenshot-dark.png`
  - `apps/web/lib/api/openapi.json`
  - `package.json`
  - `pnpm-lock.yaml`
  - `pnpm-workspace.yaml`
  - `.npmrc`
  - `turbo.json`

### The domain

1. In the Worker `postfly-www`, in its tab **Domains**, add a **Custom domain**: `postfly.org`.
   Cloudflare creates its DNS record and its certificate. A resolver that was asked for the
   name before may keep the answer that there is none for 30 minutes, and some keep it longer,
   such as that of a mobile network. Another resolver tells whether the site is there:
   `dig +short postfly.org @1.1.1.1`.
2. In the DNS records of `postfly.org`, add an `A` record for `www` with the address `192.0.2.0`,
   **Proxied**. The address is a placeholder: no request goes there, and the redirect below
   answers it.
3. In the **Redirect Rules** of `postfly.org`, create a rule named `www to postfly.org`:
   - When incoming requests match a **Wildcard pattern**, with the request URL
     `http*://www.postfly.org/*`.
   - Then redirect to the target URL `https://postfly.org/${2}`, with the status code `301`
     and **Preserve query string** on.

### Checking it

From the root of the repository:

```sh
curl -sI https://postfly.org/docs/quickstart            # 200
curl -sI 'https://www.postfly.org/docs/quickstart?a=1'  # 301 to the same on postfly.org
curl -s https://postfly.org/compose.yml | diff - deploy/compose.yml && echo same
```
