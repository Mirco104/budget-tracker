import type { ReactNode } from 'react'

/** #348: one of the two parts under Einstellungen › Einrichtung, Budget or Vermögen, with the button that sets it up again. */
export function SetupArea({ title, action, children }: { title: string; action: ReactNode; children: ReactNode }) {
  return (
    <section className="setup-area" aria-label={title}>
      <div className="setup-area-head">
        <h2>{title}</h2>
        {action}
      </div>
      {children}
    </section>
  )
}
