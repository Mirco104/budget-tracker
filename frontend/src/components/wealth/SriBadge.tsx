/** R56: the risk class SRI 1 to 7; each level has its own color everywhere (section 28.0). */
export function SriBadge({ sri, own = false }: { sri: number; own?: boolean }) {
  return (
    <span className={`sri sri-${sri}`} title={own ? 'Risikoklasse selbst gewählt' : 'Risikoklasse aus dem Basisinformationsblatt'}>
      <span className="sri-bar" aria-hidden="true">
        {[1, 2, 3, 4, 5, 6, 7].map((level) => (
          <span key={level} className={level <= sri ? 'on' : undefined} />
        ))}
      </span>
      <span>
        SRI {sri}
        {own ? '*' : ''}
      </span>
    </span>
  )
}
