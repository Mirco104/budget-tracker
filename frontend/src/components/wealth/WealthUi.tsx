import { useState, type ReactNode } from 'react'
import { formatEuro, formatEuroWhole, formatPercent } from '../../format'
import type { RingSlice } from './wealthHelpers'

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
  const offsets = slices.map((_, index) =>
    slices.slice(0, index).reduce((sum, s) => sum + (total > 0 ? s.value / total : 0), 0),
  )
  const focus = shown !== null ? slices[shown] : undefined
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
            key={index}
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
            strokeDashoffset={-CIRCUMFERENCE * offsets[index]}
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
        return circle
      })}
      {/* HTML, because SVG text does not wrap: a long name takes several lines in the hole of the ring */}
      <foreignObject x="75" y="85" width="150" height="130">
        <div className="w-ring-center">
          <span className="w-ring-name">{focus ? focus.label : label}</span>
          <strong className="num">{formatEuroWhole(focus ? focus.value : total)}</strong>
          <span>{focus ? `${formatPercent(total > 0 ? (focus.value / total) * 100 : 0)} ${shareOf}` : sub}</span>
        </div>
      </foreignObject>
    </svg>
  )
}

/** The slices of a ring below it, with share and amount. */
export function SliceList({ slices, total }: { slices: RingSlice[]; total: number }) {
  return (
    <ul className="w-alloc">
      {slices.map((s, index) => (
        <li key={index}>
          <span className="dot" style={{ background: s.color }} />
          <span className="nm">{s.label}</span>
          <span className="num">
            <span className="hint">{formatPercent((s.value / total) * 100)}</span> {formatEuro(s.value)}
          </span>
        </li>
      ))}
    </ul>
  )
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

