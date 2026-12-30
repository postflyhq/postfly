import type { Nodes, Root } from "mdast"

/**
 * A link that starts from the file it is in, written from `./`. A guide links another one as
 * GitHub reads it (`deliveries.md#sending-again`), and Fumadocs takes a link for one to a file
 * only when it starts with `./` or `../` (`createRelativeLink`). An address, a path of the site
 * and a heading of the same page stay as they are.
 */
export function fromHere(url: string) {
  return /^(?:[a-z][a-z\d+.-]*:|\/|#|\.{1,2}\/|$)/i.test(url) ? url : `./${url}`
}

/** Every link of a guide to a file, written so that its page links the page of the file. */
export function remarkGuideLinks() {
  return (tree: Root) => rewrite(tree)
}

function rewrite(node: Nodes) {
  if (node.type === "link" || node.type === "definition") node.url = fromHere(node.url)
  if ("children" in node) node.children.forEach(rewrite)
}
