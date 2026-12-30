import type { SavingsFlow, SavingsPlan } from '../../api/wealth'
import { formatEuro } from '../../format'
import { Segmented } from '../ui/Segmented'
import { SavingFlowChart } from './SavingFlowChart'
import { savingSlices } from './savingPie'
import { Ring, SliceList } from './WealthUi'

export type SavingView = 'bars' | 'flow' | 'pie'

const VIEWS: { value: SavingView; label: string }[] = [
  { value: 'bars', label: 'Balken' },
  { value: 'flow', label: 'Fluss' },
  { value: 'pie', label: 'Kuchen' },
]

/** R81: what is saved in the month, as a bar (Investieren and Auf Konten), as a flow or as a pie; reserves stand beside it (R106). */
export function SavingSummary({ flow, plans, colorOf, view, onView }: {
  flow: SavingsFlow
  plans: SavingsPlan[]
  colorOf: (assetId: number) => string
  view: SavingView
  onView: (view: SavingView) => void
}) {
  const parts = [
    { name: 'Investieren', value: flow.plans, color: 'var(--primary)' },
    { name: 'Auf Konten', value: flow.accounts, color: 'var(--saving)' },
  ].filter((p) => p.value > 0)
  return (
    <section className="card">
      <div className="w-row">
        <div>
          <span className="hint">Sparen im Monat</span>
          <strong className="w-saving-sum num">{formatEuro(flow.rate)}</strong>
          {flow.reserves > 0 && <span className="hint">{formatEuro(flow.reserves)} für Rücklagen eingeplant</span>}
        </div>
        <Segmented label="Ansicht" options={VIEWS} value={view} onChange={onView} />
      </div>
      {view === 'flow' ? (
        <SavingFlowChart flow={flow} plans={plans} colorOf={colorOf} />
      ) : view === 'pie' ? (
        <SavingPie flow={flow} />
      ) : (
        <>
          <div className="w-saving-bar" aria-hidden="true">
            {parts.map((p) => (
              <i key={p.name} style={{ flex: p.value, background: p.color }} />
            ))}
          </div>
          <div className="w-saving-keys">
            {parts.map((p) => (
              <span key={p.name}>
                <span className="w-pdot" style={{ background: p.color }} />
                {p.name} <b className="num">{formatEuro(p.value)}</b>
              </span>
            ))}
          </div>
        </>
      )}
    </section>
  )
}

/** R106: the saving of the month by savings plan and Sparrate, without the reserves. */
function SavingPie({ flow }: { flow: SavingsFlow }) {
  const slices = savingSlices(flow)
  const total = slices.reduce((sum, s) => sum + s.value, 0)
  return (
    <div className="w-saving-pie">
      <Ring slices={slices} total={total} label="Gespart" sub="im Monat" shareOf="vom Gesparten" size={230} />
      <SliceList slices={slices} total={total} />
    </div>
  )
}
