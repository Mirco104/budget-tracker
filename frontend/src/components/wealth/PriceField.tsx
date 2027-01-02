import type { ReactNode } from 'react'
import { InfoTip } from '../ui/InfoTip'

/** #355: the price of today of an asset; only one the app does not fetch itself is typed, and it may stay empty. */
export function PriceField({ automatic = false, children }: { automatic?: boolean; children: ReactNode }) {
  return (
    <div className="field">
      <span className="w-price-label">
        {automatic ? 'Aktueller Kurs, automatisch' : 'Aktueller Kurs (optional)'}{' '}
        <InfoTip label="Aktueller Kurs">Daraus rechnet die App den aktuellen Wert und den Gewinn.</InfoTip>
      </span>
      {children}
    </div>
  )
}
