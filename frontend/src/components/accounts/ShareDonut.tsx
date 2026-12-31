import { formatEuro } from '../../format'

export interface Share {
  key: string
  value: number
  color: string
}

const LENGTH = 2 * Math.PI * 40
const GAP = 1.2

/**
 * R101, R116: the balance at the end of the month as a ring; the row under the mouse is picked, with its parts
 * ("goals" with "goals:4"). The list beside it says the same.
 */
export function ShareDonut({ shares, total, label, picked }: { shares: Share[]; total: number; label: string; picked: string | null }) {
  // Without money at the end of the month there is nothing to divide, the ring stays empty
  const shown = total > 0 ? shares.filter((s) => s.value > 0) : []
  const sum = shown.reduce((t, s) => t + s.value, 0)
  const parts = shown.map((share, i) => ({
    ...share,
    length: (share.value / sum) * LENGTH,
    start: (shown.slice(0, i).reduce((t, s) => t + s.value, 0) / sum) * LENGTH,
  }))
  return (
    <div className="share-donut" aria-hidden="true">
      <svg viewBox="0 0 100 100">
        {parts.length === 0 && <circle cx="50" cy="50" r="40" stroke="var(--surface-3)" />}
        {parts.map((p) => (
          <circle
            key={p.key}
            cx="50"
            cy="50"
            r="40"
            stroke={p.color}
            strokeDasharray={`${Math.max(p.length - (parts.length > 1 ? GAP : 0), 0.6)} ${LENGTH}`}
            strokeDashoffset={-p.start}
            opacity={picked === null || p.key === picked || p.key.startsWith(`${picked}:`) ? 1 : 0.25}
          />
        ))}
      </svg>
      <div>
        <b className={total < 0 ? 'num neg' : 'num'}>{formatEuro(total)}</b>
        <span className="hint">{label}</span>
      </div>
    </div>
  )
}
