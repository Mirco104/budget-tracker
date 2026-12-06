import type { ReactNode } from 'react'
import type { IstStage } from '../../api/types'
import { SETTINGS_ROUTES } from '../../router'
import { formatMonth, formatMonthShort } from '../../format'

/** A card with a heading and a short line below it, as in the mockup of the Auswertung. */
export function Card({ title, note, children, action }: {
  title: ReactNode
  note?: ReactNode
  children: ReactNode
  action?: ReactNode
}) {
  return (
    <section className="card eval-card">
      <div className="eval-card-head">
        <div>
          <h3>{title}</h3>
          {note && <p className="hint">{note}</p>}
        </div>
        {action}
      </div>
      {children}
    </section>
  )
}

/** A tile with a colored mark, its value and a note below it. */
export function Tile({ label, value, color, children }: {
  label: ReactNode
  value: ReactNode
  color: string
  children?: ReactNode
}) {
  return (
    <div className="eval-tile" style={{ borderTopColor: color }}>
      <dt>{label}</dt>
      <dd>{value}</dd>
      {children && <dd className="tile-note">{children}</dd>}
    </div>
  )
}

// The short form replaces the long one on narrow screens (CSS), so the columns fit into 360 px
export function MonthLabel({ month }: { month: string }) {
  return (
    <>
      <span className="month-long">{formatMonth(month)}</span>
      <span className="month-short">{formatMonthShort(month)}</span>
    </>
  )
}

const NEXT_STAGE: Record<1 | 2 | 3, string> = {
  1: 'Trägst du deinen Kontostand ein (Stufe 2), siehst du hier zusätzlich den Rückblick: was du im Schnitt wirklich eingenommen, ausgegeben und gespart hast, im Vergleich zu deinem Plan.',
  2: 'Mit Buchungen (Stufe 3) kommt die Seite Ausgaben dazu: wo dein Geld hingeht, an welchen Tagen und welche Ausgaben am größten waren.',
  3: 'Mit Kategorien an deinen Buchungen (Stufe 4) kommt die Seite Kategorien dazu: jede Kategorie mit ihrem Verlauf, ihrem Budget und ihren Buchungen.',
}

/** R41: at the end of the last sub page of stages 1 to 3, what the next stage adds. */
export function NextStageHint({ stage }: { stage: IstStage }) {
  if (stage === 4) {
    return null
  }
  return (
    <p className="hint next-stage">
      {NEXT_STAGE[stage]} <a href={SETTINGS_ROUTES.stage}>Stufe ändern</a>
    </p>
  )
}
