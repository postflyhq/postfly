import type { Blockquote, Nodes, Root } from "mdast"

/**
 * The alerts of GitHub's Markdown, a quote whose first line is a word such as `[!NOTE]`, and
 * the callout of Fumadocs that each one is on a page of the site, with the title that GitHub
 * gives it. A guide marks a feature that is not released yet with a note
 * (`> [!NOTE]`, then `> Coming in the next release: ...`).
 */
export const ALERTS = {
  NOTE: { type: "info", title: "Note" },
  TIP: { type: "idea", title: "Tip" },
  IMPORTANT: { type: "info", title: "Important" },
  WARNING: { type: "warning", title: "Warning" },
  CAUTION: { type: "error", title: "Caution" },
} as const

/** An element of MDX, `<Callout type="..." title="...">`, as remark-mdx writes one. */
export interface CalloutElement {
  type: "mdxJsxFlowElement"
  name: "Callout"
  attributes: { type: "mdxJsxAttribute"; name: string; value: string }[]
  children: Blockquote["children"]
}

/** The first line of an alert, which GitHub takes in capitals alone. */
const MARKER = /^\[!([A-Z]+)\][ \t]*(?:\r?\n|$)/

const attribute = (name: string, value: string) =>
  ({ type: "mdxJsxAttribute", name, value }) as const

/** The callout that a quote is, if it is an alert: the quote without its first line. */
export function calloutOf(quote: Blockquote): CalloutElement | undefined {
  const [first, ...rest] = quote.children
  if (first?.type !== "paragraph") return undefined
  const [text, ...words] = first.children
  const marker = text?.type === "text" ? MARKER.exec(text.value) : null
  if (!marker || text?.type !== "text" || !Object.hasOwn(ALERTS, marker[1]!)) return undefined
  const alert = ALERTS[marker[1] as keyof typeof ALERTS]
  const value = text.value.slice(marker[0].length)
  const line = value === "" ? words : [{ ...text, value }, ...words]
  return {
    type: "mdxJsxFlowElement",
    name: "Callout",
    attributes: [attribute("type", alert.type), attribute("title", alert.title)],
    children: line.length === 0 ? rest : [{ ...first, children: line }, ...rest],
  }
}

/** Every alert of a guide, a callout on its page. */
export function remarkGuideAlerts() {
  return (tree: Root) => rewrite(tree)
}

function rewrite(node: Nodes | CalloutElement) {
  if (!("children" in node)) return
  const children: (Nodes | CalloutElement)[] = node.children
  children.forEach((child, index) => {
    const callout = child.type === "blockquote" ? calloutOf(child) : undefined
    if (callout) children[index] = callout
    rewrite(callout ?? child)
  })
}
