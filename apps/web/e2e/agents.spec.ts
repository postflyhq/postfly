import { expect, type Page, test } from "@playwright/test"

import { signIn } from "./support/admin"
import { copied, forget, scrollsSideways, SMALL_PHONE } from "./support/browser"
import { unique } from "./support/data"
import { allKeys } from "./support/settings"
import { chooseFrom } from "./support/shell"

const PATH = "/settings/agents"
/** What a key looks like: `pf_` and 43 letters and digits. */
const A_KEY = /^pf_[A-Za-z0-9]{43}$/

/** The page that connects an agent, and the question that creates a key for one. */
function agentsPage(page: Page) {
  const main = page.getByRole("main")
  const dialog = page.getByRole("dialog")
  return {
    section: main.getByRole("region", { name: "AI agents (MCP)" }),
    address: main.getByLabel("The address of the MCP server"),
    guide: main.getByRole("link", { name: "how to connect one" }),
    create: main.getByRole("button", { name: "Create a key for an agent" }),
    dialog,
    name: dialog.getByLabel("Name"),
    choice: (label: string) => dialog.getByRole("radio", { name: label }),
    send: dialog.getByRole("button", { name: "Create key" }),
    newKey: dialog.getByLabel("The new API key"),
    done: dialog.getByRole("button", { name: "Done" }),
    client: main.getByRole("combobox", { name: "Your agent" }),
    example: (client: string) => main.getByLabel(`How ${client} connects`),
    copyExample: main.getByRole("button", { name: /^Cop(y|ied) the example$/ }),
    warning: main.locator("p").filter({ hasText: "This instance has no MCP server" }),
  }
}

/** The names of the tools that the MCP server lists for a key, as an agent asks for them. */
async function toolsOf(page: Page, key: string): Promise<string[]> {
  const answer = await page.request.post("/mcp", {
    headers: {
      Authorization: `Bearer ${key}`,
      Accept: "application/json, text/event-stream",
    },
    data: { jsonrpc: "2.0", id: 1, method: "tools/list", params: {} },
  })
  expect(answer.status()).toBe(200)
  const listed = (await answer.json()) as { result: { tools: { name: string }[] } }
  return listed.result.tools.map((tool) => tool.name)
}

test.beforeEach(async ({ page }) => {
  await signIn(page)
})

test("is a tab of the settings, with the address of the MCP server", async ({ page, baseURL }) => {
  await page.goto("/settings")
  await page
    .getByRole("navigation", { name: "Settings" })
    .getByRole("link", { name: "AI agents" })
    .click()
  const agents = agentsPage(page)

  await expect(page).toHaveURL(PATH)
  await expect(page).toHaveTitle("AI agents · Postfly")
  await expect(agents.section).toBeVisible()
  await expect(agents.address).toHaveText(`${baseURL}/mcp`)
  await expect(agents.guide).toHaveAttribute("href", /\/docs\/agents\/mcp#connecting-an-agent$/)
  await expect(agents.guide).toHaveAttribute("target", "_blank")
})

test.describe("a key for an agent", () => {
  test("only reads unless it is to write, and gets in to the MCP server", async ({ page }) => {
    const name = unique("Claude Code")
    await page.goto(PATH)
    const agents = agentsPage(page)

    await agents.create.click()
    await expect(agents.dialog.getByRole("heading")).toHaveText("Create a key for an agent")
    await expect(agents.choice("Read only")).toBeChecked()
    await agents.name.fill(name)
    await agents.send.click()

    await expect(agents.dialog).toContainText(
      `Copy it now and keep it where ${name} runs, as POSTFLY_API_KEY.`
    )
    const key = (await agents.newKey.textContent()) ?? ""
    expect(key).toMatch(A_KEY)
    expect((await allKeys(page.request)).find((each) => each.name === name)?.scopes).toEqual([
      "read",
    ])
    const tools = await toolsOf(page, key)
    expect(tools).toContain("get_overview")
    expect(tools).not.toContain("bulk_retry")

    await agents.done.click()

    await expect(agents.dialog).toHaveCount(0)
    expect(await page.content()).not.toContain(key)
  })

  test("sees the tools that write when it may write", async ({ page }) => {
    const name = unique("Codex")
    await page.goto(PATH)
    const agents = agentsPage(page)

    await agents.create.click()
    await agents.name.fill(name)
    await agents.choice("Read and write").click()
    await agents.send.click()

    const key = (await agents.newKey.textContent()) ?? ""
    expect(key).toMatch(A_KEY)
    expect(await toolsOf(page, key)).toContain("bulk_retry")
    await agents.done.click()
  })
})

test.describe("the example of a client", () => {
  test.use({ permissions: ["clipboard-read", "clipboard-write"] })

  test("is the one of the client that is chosen, and copied by its button", async ({
    page,
    baseURL,
  }) => {
    await page.goto(PATH)
    const agents = agentsPage(page)

    await expect(agents.example("Claude Code")).toHaveText(
      `claude mcp add --transport http postfly '${baseURL}/mcp' \\\n` +
        `  --header "Authorization: Bearer $POSTFLY_API_KEY"`
    )

    await chooseFrom(page, agents.client, "Codex")

    await expect(agents.example("Codex")).toHaveText(
      `[mcp_servers.postfly]\nurl = "${baseURL}/mcp"\nbearer_token_env_var = "POSTFLY_API_KEY"`
    )
    await forget(page)
    await agents.copyExample.click()

    await expect(agents.copyExample).toHaveText("Copied the example")
    expect(await copied(page)).toBe(await agents.example("Codex").textContent())
  })
})

test("says when the instance has no MCP server", async ({ page }) => {
  await page.route("**/api/instance", async (route) => {
    const instance = (await (await route.fetch()).json()) as Record<string, unknown>
    await route.fulfill({ json: { ...instance, mcpEnabled: false } })
  })
  await page.goto(PATH)
  const agents = agentsPage(page)

  await expect(agents.warning).toContainText("POSTFLY_MCP_ENABLED=false")
  await expect(agents.create).toHaveCount(0)
  await expect(agents.address).toHaveCount(0)
})

test("fits the width of a phone", async ({ page }) => {
  await page.setViewportSize(SMALL_PHONE)
  await page.goto(PATH)
  const agents = agentsPage(page)

  for (const client of ["Claude Code", "Codex", "VS Code", "Cursor"]) {
    if (client !== "Claude Code") {
      await chooseFrom(page, agents.client, client)
    }
    await expect(agents.example(client)).toBeVisible()
    expect(await scrollsSideways(page), client).toBe(false)
  }
})
