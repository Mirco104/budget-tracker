import { useState } from 'react'
import { formatEuro, formatPercent, parseDecimal } from '../../format'
import { Segmented } from '../ui/Segmented'
import { assetClassLabel } from './labels'
import type { Split } from './useSplit'
import { Ring } from './WealthUi'
import { CLASS_COLORS, limitSlices, seriesColor, type RingSlice } from './wealthHelpers'

type By = 'CLASS' | 'ASSET' | 'RISK'

const GROUPINGS: { value: By; label: string }[] = [
  { value: 'CLASS', label: 'Klasse' },
  { value: 'ASSET', label: 'Einzeln' },
  { value: 'RISK', label: 'Risiko' },
]

/** R82: the one-time investment as a ring by class, asset or risk, drawn from the input while typing. */
export function OnceEvaluation({ split, total }: { split: Split; total: number | null }) {
  const [by, setBy] = useState<By>('CLASS')
  const groups = new Map<string, RingSlice>()
  for (const row of split.rows) {
    const index = split.assets.findIndex((a) => a.id === row.assetId)
    const asset = split.assets[index]
    const value = parseDecimal(row.amount) ?? 0
    if (asset && value > 0) {
      const [label, color] =
        by === 'CLASS'
          ? [assetClassLabel(asset.assetClass), CLASS_COLORS[`C:${asset.assetClass}`]]
          : by === 'RISK'
            ? asset.sri === null
              ? ['Ohne Risikoklasse', CLASS_COLORS.N]
              : [`SRI ${asset.sri}`, `var(--sri-${asset.sri})`]
            : [asset.name, seriesColor(index)]
      groups.set(label, { label, color, value: (groups.get(label)?.value ?? 0) + value })
    }
  }
  const slices = limitSlices([...groups.values()].sort((a, b) => b.value - a.value), 'Anlagen')
  // An amount that is no number has its error next to the split
  const open = total === null ? 0 : (split.rest(total) ?? 0)
  if (open > 0) {
    slices.push({ label: 'offen', color: 'var(--plan-rest)', value: open })
  }
  const sum = slices.reduce((t, s) => t + s.value, 0)

  return (
    <section className="w-once-eval" aria-label="Auswertung">
      <div className="w-row">
        <h3>Auswertung</h3>
        <Segmented label="Auswertung nach" options={GROUPINGS} value={by} onChange={setBy} />
      </div>
      <Ring slices={slices} total={sum} label="Einmalanlage" sub={sum === 0 ? 'Noch nichts verteilt' : ''} shareOf="der Einmalanlage" size={230} />
      <ul className="w-alloc">
        {slices.map((s) => (
          <li key={s.label}>
            <span className="dot" style={{ background: s.color }} />
            <span className="nm">{s.label}</span>
            <span className="num">
              <span className="hint">{formatPercent((s.value / sum) * 100)}</span> {formatEuro(s.value)}
            </span>
          </li>
        ))}
      </ul>
    </section>
  )
}
