import { useState, type ReactNode } from 'react'
import { parseDecimal } from '../../format'
import { Segmented } from '../ui/Segmented'
import { assetClassLabel } from './labels'
import type { Split } from './useSplit'
import { Ring, SliceList } from './WealthUi'
import { CLASS_COLORS, limitSlices, seriesColor, type RingSlice } from './wealthHelpers'

type By = 'CLASS' | 'ASSET' | 'RISK'

const GROUPINGS: { value: By; label: string }[] = [
  { value: 'CLASS', label: 'Klasse' },
  { value: 'ASSET', label: 'Einzeln' },
  { value: 'RISK', label: 'Risiko' },
]

interface Props {
  split: Split
  /** The amount to distribute, null while it is not entered. */
  total: number | null
  /** The name in the middle of the ring, e.g. "Sparplan". */
  label: string
  /** What a share belongs to, e.g. "des Sparplans". */
  shareOf: string
}

/**
 * R107: every split of an amount to assets stands next to the same evaluation, in "Sparplan" (new and changed) and in
 * "Einmalanlage planen". One building block on purpose: change it here for both, never build a second one.
 */
export function SplitWithEvaluation({ children, ...evaluation }: Props & { children: ReactNode }) {
  return (
    <div className="w-split-eval">
      <div className="w-split-eval-in">{children}</div>
      <SplitEvaluation {...evaluation} />
    </div>
  )
}

/** R82: the split as a ring by class, asset or risk, drawn from the input while typing; the rest is "offen". */
function SplitEvaluation({ split, total, label, shareOf }: Props) {
  const [by, setBy] = useState<By>('CLASS')
  const groups = new Map<string, RingSlice>()
  for (const row of split.rows) {
    const index = split.assets.findIndex((a) => a.id === row.assetId)
    const asset = split.assets[index]
    const value = parseDecimal(row.amount) ?? 0
    if (asset && value > 0) {
      const [group, color] =
        by === 'CLASS'
          ? [assetClassLabel(asset.assetClass), CLASS_COLORS[`C:${asset.assetClass}`]]
          : by === 'RISK'
            ? asset.sri === null
              ? ['Ohne Risikoklasse', CLASS_COLORS.N]
              : [`SRI ${asset.sri}`, `var(--sri-${asset.sri})`]
            : [asset.name, seriesColor(index)]
      groups.set(group, { label: group, color, value: (groups.get(group)?.value ?? 0) + value })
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
    <section className="w-split-eval-result" aria-label="Auswertung">
      <div className="w-row">
        <h3>Auswertung</h3>
        <Segmented label="Auswertung nach" options={GROUPINGS} value={by} onChange={setBy} />
      </div>
      <Ring slices={slices} total={sum} label={label} sub={sum === 0 ? 'Noch nichts verteilt' : ''} shareOf={shareOf} size={230} />
      <SliceList slices={slices} total={sum} />
    </section>
  )
}
