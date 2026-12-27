import { useState } from 'react'
import { ResponsiveContainer, Sankey, Tooltip, type SankeyLinkProps, type SankeyNodeProps } from 'recharts'
import type { SavingsFlow } from '../../api/wealth'
import { formatEuro } from '../../format'

interface FlowNode {
  name: string
  color: string
}

const NODE_WIDTH = 12
const LABEL_HEIGHT = 34
/** Between two nodes of a column, so that the labels of thin nodes do not overlap. */
const NODE_GAP = LABEL_HEIGHT - 2
const LEFT = 4

/**
 * Section 28 (mockup "Sparpläne"): where the Sparrate of the month flows, Sparrate → savings plans, Spartöpfe and
 * "noch frei", and on to the assets of each plan and the single pots. The backend splits the amounts (SavingRateFlow).
 */
export function SavingsFlowChart({ flow, colorOf }: { flow: SavingsFlow; colorOf: (assetId: number) => string }) {
  const [width, setWidth] = useState(0)
  const nodes: FlowNode[] = [{ name: 'Sparrate', color: 'var(--saving)' }]
  const links: { source: number; target: number; value: number }[] = []
  let columns = 1
  const add = (node: FlowNode, from: number, value: number) => {
    if (value <= 0) {
      return -1
    }
    nodes.push(node)
    links.push({ source: from, target: nodes.length - 1, value })
    if (from > 0) {
      columns = 2
    }
    return nodes.length - 1
  }
  flow.planList.forEach((plan) => {
    const index = add({ name: plan.name, color: 'var(--primary)' }, 0, plan.monthly)
    plan.parts.forEach((part) => add({ name: part.name, color: colorOf(part.assetId) }, index, part.monthly))
    add({ name: 'offen', color: 'var(--plan-rest)' }, index, plan.open)
  })
  const pots = add({ name: 'Spartöpfe', color: 'var(--saving)' }, 0, flow.pots)
  flow.potList.forEach((pot) => add({ name: pot.name, color: 'var(--saving)' }, pots, pot.monthly))
  add({ name: 'noch frei', color: 'var(--plan-rest)' }, 0, flow.free)
  if (links.length === 0) {
    return null
  }
  const leaves = nodes.length - 1 - flow.planList.length
  // Every label stands right of its node: the last column gets a third of the width, the others the way to the next one
  const right = Math.min(240, Math.max(100, width / 3))
  const step = (width - LEFT - right - NODE_WIDTH) / columns

  return (
    <div role="img" aria-label={`Fluss der Sparrate ${formatEuro(flow.rate)} im Monat`}>
      <ResponsiveContainer width="100%" height={Math.max(200, leaves * (LABEL_HEIGHT + 14))} onResize={setWidth}>
        <Sankey
          data={{ nodes, links }}
          nodePadding={NODE_GAP}
          nodeWidth={NODE_WIDTH}
          sort={false}
          margin={{ top: 18, right, bottom: 18, left: LEFT }}
          node={(props: SankeyNodeProps) => (
            <FlowNodeMark {...props} room={(props.x + NODE_WIDTH + step / 2 > width - right ? right : step - NODE_WIDTH) - 12} />
          )}
          link={(props: SankeyLinkProps) => <FlowLinkMark {...props} />}
        >
          <Tooltip formatter={(value) => formatEuro(Number(value))} />
        </Sankey>
      </ResponsiveContainer>
    </div>
  )
}

// The nodes keep the name and color the chart was given
const colorOfNode = (node: unknown) => (node as FlowNode).color

/** The name is cut with "…" when there is no room; the amount has its own line and stays visible. */
function FlowNodeMark({ x, y, width, height, payload, room }: SankeyNodeProps & { room: number }) {
  return (
    <g>
      <rect x={x} y={y} width={width} height={Math.max(2, height)} rx={3} fill={colorOfNode(payload)} />
      <foreignObject x={x + width + 6} y={y + height / 2 - LABEL_HEIGHT / 2} width={Math.max(0, room)} height={LABEL_HEIGHT}>
        <div className="w-flow-label" title={payload.name}>
          <strong>{payload.name}</strong>
          <span>{formatEuro(payload.value)}</span>
        </div>
      </foreignObject>
    </g>
  )
}

function FlowLinkMark({ sourceX, targetX, sourceY, targetY, sourceControlX, targetControlX, linkWidth, payload }: SankeyLinkProps) {
  return (
    <path
      d={`M${sourceX},${sourceY}C${sourceControlX},${sourceY} ${targetControlX},${targetY} ${targetX},${targetY}`}
      fill="none"
      stroke={colorOfNode(payload.target)}
      strokeOpacity={0.3}
      strokeWidth={Math.max(1, linkWidth)}
    />
  )
}
