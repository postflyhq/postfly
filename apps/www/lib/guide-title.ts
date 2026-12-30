import type { Root } from "mdast"

/**
 * A guide starts with its title as a heading, for GitHub, which shows nothing of the front
 * matter. The page of a guide shows the title of its front matter, so the heading goes.
 */
export function remarkGuideTitle() {
  return (tree: Root) => {
    const first = tree.children[0]
    if (first?.type === "heading" && first.depth === 1) tree.children.shift()
  }
}
