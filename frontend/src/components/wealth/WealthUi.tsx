import { useState, type ReactNode } from 'react'
import { formatEuroWhole, formatPercent } from '../../format'

/** Section 28, as in the mockup: the icons of the wealth part, drawn like the other inline icons of the app. */
const PATHS = {
  bank: 'M3 10l9-6 9 6M5 10v8M10 10v8M14 10v8M19 10v8M3 20h18',
  etf: 'M4 18l4-6 4 3 4-7 4 4',
  coin: 'M12 4a8 8 0 1 0 0 16a8 8 0 1 0 0-16M10 9h3a1.5 1.5 0 0 1 0 3h-3h3.5a1.5 1.5 0 0 1 0 3H10V9',
  house: 'M4 11l8-6 8 6v9H4zM10 20v-5h4v5',
  car: 'M5 16h14l-1.5-5h-11zM6.5 17a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0M14.5 17a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0',
  debt: 'M12 4v16M8 8h6a2 2 0 0 1 0 4h-4a2 2 0 0 0 0 4h6',
  plan: 'M4 7a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2zM4 10h16M9 3v4M15 3v4',
  tiles: 'M3 4.5A1.5 1.5 0 0 1 4.5 3h4A1.5 1.5 0 0 1 10 4.5v4A1.5 1.5 0 0 1 8.5 10h-4A1.5 1.5 0 0 1 3 8.5zM14 4.5A1.5 1.5 0 0 1 15.5 3h4A1.5 1.5 0 0 1 21 4.5v4a1.5 1.5 0 0 1-1.5 1.5h-4A1.5 1.5 0 0 1 14 8.5zM3 15.5A1.5 1.5 0 0 1 4.5 14h4a1.5 1.5 0 0 1 1.5 1.5v4A1.5 1.5 0 0 1 8.5 21h-4A1.5 1.5 0 0 1 3 19.5zM17.5 14v7M14 17.5h7',
  chevron: 'M9 6l6 6-6 6',
} as const

export type WealthIconName = keyof typeof PATHS

export function WealthIcon({ name, size = 20 }: { name: WealthIconName; size?: number }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={name === 'chevron' ? 2.4 : 1.8}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d={PATHS[name]} />
    </svg>
  )
}

/** Series colors of the wealth part: the first ten, then a hue per further position. */
export function seriesColor(index: number): string {
  return index < 10 ? `var(--alloc-${index + 1})` : `hsl(${(index * 47 + 20) % 360} 42% 55%)`
}

export interface RingSlice {
  label: string
  value: number
  color: string
}

interface RingProps {
  slices: RingSlice[]
  total: number
  /** Center text without a highlighted slice, e.g. "Depotwert" and "4 Positionen". */
  label: string
  sub: string
  /** What a share is of, e.g. "des Depots" or "der Auswahl". */
  shareOf: string
  /** A slice highlighted from outside, e.g. while the pointer is on a row of the table. */
  active?: number | null
  onActive?: (index: number | null) => void
  size?: number
}

const RADIUS = 106
const CIRCUMFERENCE = 2 * Math.PI * RADIUS

/** Section 28, as in the mockup: a ring with the total in the middle; a slice shows its name, value and share. */
export function Ring({ slices, total, label, sub, shareOf, active = null, onActive, size = 300 }: RingProps) {
  const [hover, setHover] = useState<number | null>(null)
  const [pinned, setPinned] = useState<number | null>(null)
  const shown = hover ?? active ?? pinned
  const highlight = (index: number | null) => {
    setHover(index)
    onActive?.(index ?? pinned)
  }
  let offset = 0
  const focus = shown !== null ? slices[shown] : undefined
  const name = focus ? (focus.label.length > 22 ? `${focus.label.slice(0, 21)}…` : focus.label) : label
  return (
    <svg
      className={shown !== null ? 'w-ring has' : 'w-ring'}
      viewBox="0 0 300 300"
      style={{ width: size }}
      role="group"
      aria-label={`Aufteilung ${label}`}
      onMouseLeave={() => highlight(null)}
    >
      {slices.length === 0 && <circle cx="150" cy="150" r={RADIUS} fill="none" stroke="var(--line)" strokeWidth="48" />}
      {slices.map((slice, index) => {
        const share = total > 0 ? slice.value / total : 0
        const dash = Math.max(0, CIRCUMFERENCE * share - (slices.length > 1 ? 2 : 0))
        const circle = (
          <circle
            key={slice.label}
            className={shown === index ? 'on' : undefined}
            tabIndex={0}
            role="button"
            aria-label={`${slice.label} ${formatPercent(share * 100)}`}
            cx="150"
            cy="150"
            r={RADIUS}
            fill="none"
            stroke={slice.color}
            strokeWidth="48"
            strokeDasharray={`${dash} ${CIRCUMFERENCE}`}
            strokeDashoffset={-CIRCUMFERENCE * offset}
            transform="rotate(-90 150 150)"
            onMouseEnter={() => highlight(index)}
            onFocus={() => highlight(index)}
            onBlur={() => highlight(null)}
            onClick={() => setPinned(pinned === index ? null : index)}
            onKeyDown={(event) => {
              if (event.key === 'Enter' || event.key === ' ') {
                event.preventDefault()
                setPinned(pinned === index ? null : index)
              }
            }}
          />
        )
        offset += share
        return circle
      })}
      <text x="150" y="128" fontSize="13" fill="var(--muted)" textAnchor="middle">
        {name}
      </text>
      <text x="150" y="156" fontSize="22" fontWeight="700" fill="var(--ink)" textAnchor="middle" className="num">
        {formatEuroWhole(focus ? focus.value : total)}
      </text>
      <text x="150" y="180" fontSize="13" fill="var(--muted)" textAnchor="middle">
        {focus ? `${formatPercent(total > 0 ? (focus.value / total) * 100 : 0)} ${shareOf}` : sub}
      </text>
    </svg>
  )
}

/** The largest slices and one grey "Weitere n …" for the rest, as in the mockup (at most 10). */
export function limitSlices(slices: RingSlice[], noun: string, limit = 10): RingSlice[] {
  const positive = slices.filter((s) => s.value > 0)
  if (positive.length <= limit) {
    return positive
  }
  const rest = positive.slice(limit)
  return [
    ...positive.slice(0, limit),
    { label: `Weitere ${rest.length} ${noun}`, value: rest.reduce((sum, s) => sum + s.value, 0), color: 'var(--line-strong)' },
  ]
}

export function Tile({ label, value, note, big = false }: { label: string; value: ReactNode; note?: ReactNode; big?: boolean }) {
  return (
    <div className={big ? 'w-tile big' : 'w-tile'}>
      <div className="l">{label}</div>
      <div className="v">{value}</div>
      {note !== undefined && <div className="n">{note}</div>}
    </div>
  )
}

/** Positive values in the income color, negative ones in the warning color (as in the mockup). */
export function toneClass(value: number | null): string {
  return value === null || value >= 0 ? 'pos' : 'neg'
}
