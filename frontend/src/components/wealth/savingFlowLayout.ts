// R81: the places of the flow "Sparen → savings plans and Zur Seite legen → assets, Sparraten and Spartöpfe". Groups and
// their targets stand in the same order in every column, so no band crosses another. Display only.

export interface FlowLeaf {
  name: string
  value: number
  color: string
}

export interface FlowGroup {
  name: string
  color: string
  leaves: FlowLeaf[]
}

export interface FlowNode {
  name: string
  value: number
  color: string
  x: number
  y: number
  height: number
  /** The box of the label right of the node. */
  labelWidth: number
}

export interface FlowBand {
  /** The left end (x, y) and the right end (x, y) of the upper edge. */
  from: [number, number]
  to: [number, number]
  height: number
  color: string
}

export interface FlowLayout {
  height: number
  narrow: boolean
  root: FlowNode
  groups: FlowNode[]
  leaves: FlowNode[]
  bands: FlowBand[]
}

export const NODE_WIDTH = 11
/** A target is at least this high with its gap, so the names of thin bands do not overlap. */
const SLOT = 38
/** On a phone a name may take two lines. */
const NARROW_SLOT = 50
const TOTAL_HEIGHT = 220
const GROUP_GAP = 12
const LABEL_GAP = 7

export function flowLayout(groups: FlowGroup[], width: number): FlowLayout {
  const narrow = width < 520
  const shown = groups
    .map((g) => ({ ...g, leaves: g.leaves.filter((l) => l.value > 0) }))
    .filter((g) => g.leaves.length > 0)
  const sum = (items: { value: number }[]) => items.reduce((t, i) => t + i.value, 0)
  const total = shown.reduce((t, g) => t + sum(g.leaves), 0)
  const scale = total > 0 ? TOTAL_HEIGHT / total : 0
  const labels = narrow ? 112 : 200
  const x2 = width - labels - NODE_WIDTH
  const x1 = x2 * (narrow ? 0.5 : 0.47)

  let y = 4
  const placed = shown.map((group, index) => {
    if (index > 0) {
      y += GROUP_GAP
    }
    const start = y
    const leaves: FlowNode[] = group.leaves.map((leaf) => {
      const height = Math.max(2, leaf.value * scale)
      const slot = Math.max(narrow ? NARROW_SLOT : SLOT, height + 8)
      const node = { ...leaf, x: x2, y: y + (slot - height) / 2, height, labelWidth: labels - LABEL_GAP }
      y += slot
      return node
    })
    const height = leaves.reduce((t, l) => t + l.height, 0)
    const node: FlowNode = {
      name: group.name,
      color: group.color,
      value: sum(group.leaves),
      x: x1,
      y: (start + y - height) / 2,
      height,
      labelWidth: x2 - x1 - NODE_WIDTH - 2 * LABEL_GAP,
    }
    return { node, leaves }
  })
  const height = y + 4
  const rootHeight = placed.reduce((t, g) => t + g.node.height, 0)
  const root: FlowNode = {
    name: 'Sparen',
    color: 'var(--saving)',
    value: total,
    x: 0,
    y: (height - rootHeight) / 2,
    height: rootHeight,
    labelWidth: x1 - NODE_WIDTH - 2 * LABEL_GAP,
  }

  const bands: FlowBand[] = []
  let left = root.y
  for (const { node, leaves } of placed) {
    bands.push({ from: [NODE_WIDTH, left], to: [node.x, node.y], height: node.height, color: node.color })
    left += node.height
    let inner = node.y
    for (const leaf of leaves) {
      bands.push({ from: [node.x + NODE_WIDTH, inner], to: [leaf.x, leaf.y], height: leaf.height, color: leaf.color })
      inner += leaf.height
    }
  }
  return { height, narrow, root, groups: placed.map((g) => g.node), leaves: placed.flatMap((g) => g.leaves), bands }
}
