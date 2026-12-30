import { useEffect, useRef, type ReactNode } from 'react'
import { Icon } from './ui/Icon'

// The parts both setups share: the one of the budget (US40) and the one of the wealth part (US50)

export interface SetupStep {
  label: string
  icon: ReactNode
  href: string
}

/**
 * The steps on top; every step up to maxJump can be opened. On a narrow screen the current one scrolls into view, and a
 * change of the step leads the focus to the heading of the new one.
 */
export function SetupStepper({ steps, step, maxJump, onGo }: {
  steps: SetupStep[]
  step: number
  maxJump: number
  onGo: (step: number) => void
}) {
  const nav = useRef<HTMLElement>(null)
  const before = useRef(step)
  useEffect(() => {
    const now = nav.current?.querySelector<HTMLElement>('[aria-current]')
    if (nav.current && now) {
      nav.current.scrollLeft = now.offsetLeft - nav.current.offsetLeft - (nav.current.clientWidth - now.offsetWidth) / 2
    }
    if (before.current !== step) {
      before.current = step
      nav.current?.parentElement?.querySelector<HTMLElement>('.setup-lead h1')?.focus({ preventScroll: true })
    }
  }, [step])
  return (
    <nav ref={nav} className="setup-steps" aria-label="Schritte der Einrichtung">
      {steps.map(({ label, icon, href }, i) =>
        i !== step && i <= maxJump ? (
          <a key={label} className="done" href={href} onClick={(e) => { e.preventDefault(); onGo(i) }}>
            <span className="step-icon">{icon}</span>
            {label}
          </a>
        ) : (
          <span key={label} className={i === step ? 'now' : i < step ? 'done' : undefined} aria-current={i === step ? 'step' : undefined}>
            <span className="step-icon">{icon}</span>
            {label}
          </span>
        ),
      )}
    </nav>
  )
}

/** Decision 88: with an icon the lead is one line; the explanation folds behind "Mehr dazu". */
export function SetupLead({ title, icon, optional = false, info, terms, children }: {
  title: string
  icon?: ReactNode
  optional?: boolean
  info?: string
  /** Words of the step that are easy to mix up, with one line each (decision 141). */
  terms?: { term: string; text: string }[]
  children?: ReactNode
}) {
  if (icon !== undefined) {
    return (
      <div className="setup-lead with-icon">
        <span className="setup-step-icon" aria-hidden="true">
          {icon}
        </span>
        <div>
          <h1 tabIndex={-1}>{title}</h1>
          {optional && <p className="hint">Optional</p>}
          {(info || terms || children) && (
            <details className="setup-more">
              <summary>
                <Icon name="info" size={16} /> Mehr dazu
              </summary>
              {info && <p>{info}</p>}
              {terms && (
                <dl>
                  {terms.map(({ term, text }) => (
                    <div key={term}>
                      <dt>{term}</dt>
                      <dd>{text}</dd>
                    </div>
                  ))}
                </dl>
              )}
              {children && <p className="tx-meta">{children}</p>}
            </details>
          )}
        </div>
      </div>
    )
  }
  return (
    <div className="setup-lead">
      <h1 tabIndex={-1}>{title}</h1>
      {info && <p className="setup-info">{info}</p>}
      {children && <p className="tx-meta">{children}</p>}
    </div>
  )
}

/** What the setup goes through, on its first page. */
export function SetupOutline({ rows }: { rows: { icon: ReactNode; title: string; text: string }[] }) {
  return (
    <div className="card setup-outline">
      <h3>Das richten wir zusammen ein</h3>
      <dl>
        {rows.map(({ icon, title, text }) => (
          <div key={title}>
            <dt>
              <span className="step-icon" aria-hidden="true">
                {icon}
              </span>
              {title}
            </dt>
            <dd>{text}</dd>
          </div>
        ))}
      </dl>
    </div>
  )
}
