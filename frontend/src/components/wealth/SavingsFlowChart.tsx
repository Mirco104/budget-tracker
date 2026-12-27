import { ResponsiveContainer, Sankey, Tooltip, type SankeyLinkProps, type SankeyNodeProps } from 'recharts'
import type { SavingsFlow } from '../../api/wealth'
import { formatEuro } from '../../format'

interface FlowNode {
  name: string
  color: string
}

/**
 * Section 28 (mockup "Sparpläne"): where the Sparrate of the month flows, Sparrate → savings plans, Spartöpfe and
 * "noch frei", and on to the assets of each plan and the single pots. The backend splits the amounts (SavingRateFlow).
 */
export function SavingsFlowChart({ flow, colorOf }: { flow: SavingsFlow; colorOf: (assetId: number) => string }) {
  const nodes: FlowNode[] = [{ name: 'Sparrate', color: 'var(--save)' }]
  const links: { source: number; target: number; value: number }[] = []
  const add = (node: FlowNode, from: number, value: number) => {
    if (value <= 0) {
      return -1
    }
    nodes.push(node)
    links.push({ source: from, target: nodes.length - 1, value })
    return nodes.length - 1
  }
  flow.planList.forEach((plan) => {
    const index = add({ name: plan.name, color: 'var(--primary)' }, 0, plan.monthly)
    plan.parts.forEach((part) => add({ name: part.name, color: colorOf(part.assetId) }, index, part.monthly))
    add({ name: 'offen', color: 'var(--surface-3)' }, index, plan.open)
  })
  const pots = add({ name: 'Spartöpfe', color: 'var(--save)' }, 0, flow.pots)
  flow.potList.forEach((pot) => add({ name: pot.name, color: 'var(--save)' }, pots, pot.monthly))
  add({ name: 'noch frei', color: 'var(--surface-3)' }, 0, flow.free)
  if (links.length === 0) {
    return null
  }
  const leaves = nodes.length - 1 - flow.planList.length

  return (
    <div className="w-flow" role="img" aria-label={`Fluss der Sparrate ${formatEuro(flow.rate)} im Monat`}>
      <ResponsiveContainer width="100%" height={Math.max(200, leaves * 34)}>
        <Sankey
          data={{ nodes, links }}
          nodePadding={14}
          nodeWidth={12}
          sort={false}
          margin={{ top: 8, right: 170, bottom: 8, left: 90 }}
          node={(props: SankeyNodeProps) => <FlowNodeMark {...props} />}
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

function FlowNodeMark({ x, y, width, height, payload }: SankeyNodeProps) {
  const first = payload.depth === 0
  return (
    <g>
      <rect x={x} y={y} width={width} height={Math.max(2, height)} rx={3} fill={colorOfNode(payload)} />
      <text
        className="w-flow-label"
        x={first ? x - 8 : x + width + 8}
        y={y + height / 2}
        textAnchor={first ? 'end' : 'start'}
        dominantBaseline="middle"
      >
        <tspan fontWeight={600}>{payload.name}</tspan>
        <tspan className="w-flow-value"> {formatEuro(payload.value)}</tspan>
      </text>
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
