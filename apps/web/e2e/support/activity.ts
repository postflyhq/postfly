import type { Locator, Page } from "@playwright/test"

import { chooseFrom } from "./shell"

/** The page of the activity, the audit log, as a test finds its parts. */
export function activityPage(page: Page) {
  const main = page.getByRole("main")
  const table = main.getByRole("table", { name: "Activity" })
  const rows = table.locator("tbody tr")
  return {
    tabs: page.getByRole("navigation", { name: "Settings" }),
    region: main.getByRole("region", { name: "Activity" }),
    table,
    rows,
    /** The rows whose thing has this id. */
    about: (id: string) => rows.filter({ has: page.locator(`[title="${id}"]`) }),
    /** A cell of a row: 0 the time, 1 who, 2 the action, 3 the thing, 4 the result. */
    cell: (row: Locator, index: number) => row.locator("td").nth(index),
    /** The words of the action of a row, without what its cell has below them. */
    actionOf: (row: Locator) => row.locator("td").nth(2).locator("span > span").first(),
    who: main.getByRole("combobox", { name: "Who" }),
    action: main.getByRole("combobox", { name: "Action" }),
    result: main.getByRole("combobox", { name: "Result" }),
    time: main.getByRole("combobox", { name: "Time" }),
    choose: (filter: Locator, option: string) => chooseFrom(page, filter, option),
    /** What a filter shows as chosen. Its button has an arrow next to that. */
    chosen: (filter: Locator) => filter.locator('[data-slot="select-value"]'),
    clear: main.getByRole("group", { name: "Filters" }).getByRole("button", {
      name: "Clear filters",
    }),
    older: main.getByRole("button", { name: "Older" }),
    newer: main.getByRole("button", { name: "Newer" }),
    loading: page.getByRole("status", { name: "Loading the activity" }),
    problem: main.getByRole("alert"),
  }
}
