import { useEffect, useState } from 'react'
import { ResponsiveContainer, Sankey, Tooltip, type SankeyLinkProps, type SankeyNodeProps } from 'recharts'
import type { Plan, PlanGroup } from '../api/types'
import { formatEuro } from '../format'
import { TOOLTIP } from '../pages/evaluation/chart'

export type FlowKind = 'income' | 'fixed' | 'budget' | 'saving' | 'reserve' | 'rest'
type Kind = FlowKind | 'total'

const COLOR: Record<Kind, string> = {
  income: 'var(--income)',
  total: 'var(--income)',
  fixed: 'var(--plan-fixed)',
  budget: 'var(--plan-budget)',
  saving: 'var(--saving)',
  reserve: 'var(--alloc-10)',
  rest: 'var(--plan-rest)',
}

// A node with its name and amount next to it; the income on the left, all others on the right of their bar. The total
// between income sources and groups carries its label above the bar
function Node({ x, y, width, height, payload: raw }: SankeyNodeProps) {
  const payload = raw as unknown as { name: string; kind: Kind; value: number }
  const left = payload.kind === 'income'
  if (payload.kind === 'total') {
    return (
      <g>
        <rect x={x} y={y} width={width} height={Math.max(height, 1.5)} fill={COLOR.total} rx={2} />
        <text x={x + width / 2} y={y - 6} textAnchor="middle" className="sankey-label">
          {payload.name} <tspan className="sankey-value">{formatEuro(payload.value)}</tspan>
        </text>
      </g>
    )
  }
  return (
    <g>
      <rect x={x} y={y} width={width} height={Math.max(height, 1.5)} fill={COLOR[payload.kind]} rx={2} />
      <text
        x={left ? x - 6 : x + width + 6}
        y={y + Math.max(height, 1.5) / 2}
        textAnchor={left ? 'end' : 'start'}
        dominantBaseline="middle"
        className="sankey-label"
      >
        {payload.name} <tspan className="sankey-value">{formatEuro(payload.value)}</tspan>
      </text>
    </g>
  )
}

// A link as a band in the color of its target, so each flow can be followed to its group
function Link({ sourceX, targetX, sourceY, targetY, sourceControlX, targetControlX, linkWidth, payload }: SankeyLinkProps) {
  const target = payload.target as unknown as { kind: Kind }
  return (
    <path
      d={`M${sourceX},${sourceY} C${sourceControlX},${sourceY} ${targetControlX},${targetY} ${targetX},${targetY}`}
      fill="none"
      stroke={COLOR[target.kind]}
      strokeOpacity={0.3}
      strokeWidth={Math.max(linkWidth, 1)}
    />
  )
}

/** A group of the Sankey (Fixkosten, Variable Kosten, …) with the parts it splits into. */
export interface SankeyGroup {
  name: string
  kind: FlowKind
  value: number
  children: { name: string; value: number }[]
}

type Flow = SankeyGroup

/** The groups of the plan with their categories (saving items by name), in the order on screen. */
function flowsOf(plan: Plan): Flow[] {
  const groups: { group: PlanGroup; name: string; kind: FlowKind; value: number }[] = [
    { group: 'FIXED', name: 'Fixkosten', kind: 'fixed', value: plan.fixed },
    { group: 'BUDGET', name: 'Variable Kosten', kind: 'budget', value: plan.budgets },
    { group: 'SAVING', name: 'Sparen', kind: 'saving', value: plan.saving },
  ]
  const flows: Flow[] = groups
    .filter((g) => g.value > 0)
    .map((g) => ({
      name: g.name,
      kind: g.kind,
      value: g.value,
      children: (g.group === 'SAVING'
        ? plan.items.filter((i) => i.group === 'SAVING').map((i) => ({ name: i.name, value: i.monthlyShare }))
        : plan.categories.filter((c) => c.group === g.group).map((c) => ({ name: c.categoryName, value: c.total }))
      )
        .filter((c) => c.value > 0)
        .sort((a, b) => b.value - a.value),
    }))
  if (plan.unplanned > 0) {
    flows.push({ name: 'Nicht verplant', kind: 'rest', value: plan.unplanned, children: [] })
  }
  return flows
}

const NARROW = '(max-width: 600px)'

// Field test after 0.3.0: on a phone held upright the Sankey has no room for its labels
function useNarrow(): boolean {
  const [narrow, setNarrow] = useState(() => mediaQuery()?.matches ?? false)
  useEffect(() => {
    const query = mediaQuery()
    if (query === null) {
      return
    }
    const change = (event: MediaQueryListEvent) => setNarrow(event.matches)
    query.addEventListener('change', change)
    return () => query.removeEventListener('change', change)
  }, [])
  return narrow
}

function mediaQuery(): MediaQueryList | null {
  return typeof window.matchMedia === 'function' ? window.matchMedia(NARROW) : null
}

/**
 * Field test after 0.3.0: the same flows as a list for narrow screens, each group with a bar of its share of the income
 * and its categories below. Only the sums of the plan are shown; the width of a bar is display only.
 */
function FlowList({ total, sources, flows, label }: SankeyProps & { flows: Flow[] }) {
  const base = Math.max(total.value, flows.reduce((sum, f) => sum + f.value, 0), 0.01)
  return (
    <div className="plan-flow" role="list" aria-label={label}>
      <div className="plan-flow-income">
        <span>{total.name}</span>
        <strong>{formatEuro(total.value)}</strong>
      </div>
      {sources.length > 1 && (
        <ul className="plan-flow-children plan-flow-sources">
          {sources.map((source, index) => (
            <li key={`${index}:${source.name}`}>
              <span>{source.name}</span>
              <span>{formatEuro(source.value)}</span>
            </li>
          ))}
        </ul>
      )}
      {flows.map((flow) => (
        <div key={flow.name} className="plan-flow-group" role="listitem">
          <div className="plan-flow-head">
            <span>{flow.name}</span>
            <strong>{formatEuro(flow.value)}</strong>
          </div>
          <div className="plan-flow-bar" aria-hidden="true">
            <span style={{ width: `${(flow.value / base) * 100}%`, background: COLOR[flow.kind] }} />
          </div>
          {flow.children.length > 0 && (
            <ul className="plan-flow-children">
              {flow.children.map((child, index) => (
                <li key={`${index}:${child.name}`}>
                  <span>{child.name}</span>
                  <span>{formatEuro(child.value)}</span>
                </li>
              ))}
            </ul>
          )}
        </div>
      ))}
    </div>
  )
}

interface SankeyProps {
  /** The money that flows: its name and amount, e.g. "Einkommen" in the plan. */
  total: { name: string; value: number }
  /** Where the total comes from; with more than one they stand left of it, e.g. the income per category. */
  sources: { name: string; value: number }[]
  /** Name of the diagram for screen readers. */
  label: string
}

/**
 * A flow of money as a Sankey diagram: sources → total → groups → their parts. Only the amounts given are shown;
 * nothing is calculated here. On a narrow screen the same flows show as a list (field test 24.11.2026).
 */
export function FlowSankey({ total, sources, groups, label, empty }: SankeyProps & {
  groups: SankeyGroup[]
  empty: string
}) {
  const narrow = useNarrow()
  const flows = groups.filter((g) => g.value > 0)
  if (flows.length === 0) {
    return <p className="hint">{empty}</p>
  }
  if (narrow) {
    return <FlowList total={total} sources={sources} flows={flows} label={label} />
  }
  // The order of the nodes is the order on screen (sort off): groups top down, their parts in the same order
  const withSources = sources.length > 1
  const nodes: { name: string; kind: Kind }[] = []
  const links: { source: number; target: number; value: number }[] = []
  if (withSources) {
    for (const source of sources) {
      nodes.push({ name: source.name, kind: 'income' })
    }
  }
  const totalAt = nodes.length
  nodes.push({ name: total.name, kind: withSources ? 'total' : 'income' })
  if (withSources) {
    sources.forEach((source, index) => links.push({ source: index, target: totalAt, value: source.value }))
  }
  for (const flow of flows) {
    const at = nodes.length
    nodes.push({ name: flow.name, kind: flow.kind })
    links.push({ source: totalAt, target: at, value: flow.value })
    for (const child of flow.children.filter((c) => c.value > 0)) {
      nodes.push({ name: child.name, kind: flow.kind })
      links.push({ source: at, target: nodes.length - 1, value: child.value })
    }
  }
  // Room for every label: the right column holds all parts, so its count sets the height (labels at least 18 px apart)
  const parts = flows.reduce((sum, flow) => sum + flow.children.filter((c) => c.value > 0).length, 0)
  const height = Math.max(260, (parts + flows.length) * 22, flows.length * 40, sources.length * 34)
  // Room for the longest label left and right, about 6 px per character; the rest is left for the labels in between
  const room = (labels: { name: string; value: number }[]) =>
    Math.max(...labels.map((l) => `${l.name} ${formatEuro(l.value)}`.length * 6 + 12))
  const last = parts > 0 ? flows.flatMap((flow) => flow.children.filter((c) => c.value > 0)) : flows
  return (
    <div className="plan-sankey" role="img" aria-label={label}>
      <ResponsiveContainer width="100%" height={height}>
        <Sankey
          data={{ nodes, links }}
          node={(props: SankeyNodeProps) => <Node {...props} />}
          link={(props: SankeyLinkProps) => <Link {...props} />}
          nodePadding={18}
          nodeWidth={12}
          // Fixed order without crossings; "Nicht verplant" stays next to the groups instead of moving to the right edge
          sort={false}
          iterations={0}
          align="left"
          margin={{ top: withSources ? 24 : 8, right: room(last), bottom: 8, left: room(withSources ? sources : [total]) }}
        >
          <Tooltip {...TOOLTIP} formatter={(value) => formatEuro(Number(value))} />
        </Sankey>
      </ResponsiveContainer>
    </div>
  )
}

/**
 * US40: the plan of a month as a Sankey diagram, income → fixed costs, budgets, saving and not planned → categories
 * (saving items by name). Only the sums of the plan (P4) are shown.
 */
export function PlanSankey({ plan }: { plan: Plan }) {
  return (
    <FlowSankey
      total={{ name: 'Einkommen', value: plan.income }}
      sources={[]}
      groups={flowsOf(plan)}
      label="Wohin dein Einkommen im Plan fließt"
      empty="Noch nichts geplant."
    />
  )
}
