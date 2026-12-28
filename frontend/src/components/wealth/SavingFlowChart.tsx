import { useEffect, useRef, useState } from 'react'
import type { SavingsFlow, SavingsPlan } from '../../api/wealth'
import { formatEuro } from '../../format'
import { useWealthLevel } from '../../useWealthLevel'
import { flowLayout, NODE_WIDTH, type FlowBand, type FlowNode } from './savingFlowLayout'

function bandPath({ from: [xa, ya], to: [xb, yb], height: h }: FlowBand): string {
  const q = (xa + xb) / 2
  return `M${xa},${ya}C${q},${ya} ${q},${yb} ${xb},${yb}V${yb + h}C${q},${yb + h} ${q},${ya + h} ${xa},${ya + h}Z`
}

const LABEL_HEIGHT = 52

/** HTML, because SVG text does not wrap or shorten. */
function Label({ node }: { node: FlowNode }) {
  return (
    <foreignObject x={node.x + NODE_WIDTH + 7} y={node.y + (node.height - LABEL_HEIGHT) / 2} width={Math.max(0, node.labelWidth)} height={LABEL_HEIGHT}>
      <div className="w-flow-label" title={node.name}>
        <strong>{node.name}</strong>
        <span className="num">{formatEuro(node.value)}</span>
      </div>
    </foreignObject>
  )
}

/**
 * R81: Sparen → each savings plan and "Zur Seite legen" → assets, Sparraten and Spartöpfe. With Gesamtwert a savings plan
 * ends in its depot.
 */
export function SavingFlowChart({ flow, plans, colorOf }: {
  flow: SavingsFlow
  plans: SavingsPlan[]
  colorOf: (assetId: number) => string
}) {
  const total = useWealthLevel() === 'TOTAL'
  const box = useRef<HTMLDivElement>(null)
  const [width, setWidth] = useState(0)

  useEffect(() => {
    const element = box.current
    if (!element) {
      return
    }
    const measure = () => setWidth(element.clientWidth)
    measure()
    const observer = new ResizeObserver(measure)
    observer.observe(element)
    return () => observer.disconnect()
  }, [])

  const depotOf = (itemKey: string) => {
    const plan = plans.find((p) => p.itemKey === itemKey)
    // A Sparrate on a depot account has no other depot
    return plan?.depotName ?? plan?.accountName ?? 'Depot'
  }
  const saving = 'var(--saving)'
  const groups = [
    ...flow.planList.map((plan) => ({
      name: plan.name,
      color: 'var(--primary)',
      leaves: total
        ? [{ name: depotOf(plan.itemKey), value: plan.monthly, color: 'var(--primary)' }]
        : [
            ...plan.parts.map((p) => ({ name: p.name, value: p.monthly, color: colorOf(p.assetId) })),
            { name: 'offen', value: plan.open, color: 'var(--plan-rest)' },
          ],
    })),
    {
      name: 'Zur Seite legen',
      color: saving,
      leaves: [
        // A Sparrate with a saving goal fills its Spartopf and stands there
        ...flow.rateList.filter((r) => r.goalName === null).map((r) => ({ name: r.name, value: r.monthly, color: saving })),
        ...flow.potList.map((p) => ({ name: p.name, value: p.monthly, color: saving })),
      ],
    },
  ]
  const layout = width > 0 ? flowLayout(groups, width) : null
  const nodes = layout ? [layout.root, ...layout.groups, ...layout.leaves] : []

  return (
    <div ref={box} className="w-saving-flow">
      {layout && (
        <svg
          viewBox={`0 0 ${width} ${layout.height}`}
          width={width}
          height={layout.height}
          role="img"
          aria-label={`Fluss der Sparraten: ${[...layout.groups, ...layout.leaves].map((n) => `${n.name} ${formatEuro(n.value)}`).join(', ')}`}
        >
          {layout.bands.map((band, i) => (
            <path key={i} d={bandPath(band)} fill={band.color} opacity={0.28} />
          ))}
          {nodes.map((n, i) => (
            <rect key={i} x={n.x} y={n.y} width={NODE_WIDTH} height={n.height} rx={3} fill={n.color} />
          ))}
          {nodes.map((n, i) => (
            <Label key={i} node={n} />
          ))}
        </svg>
      )}
    </div>
  )
}
