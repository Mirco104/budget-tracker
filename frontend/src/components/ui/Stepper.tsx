interface Props<T extends string> {
  steps: { value: T; label: string }[]
  current: T
  /** A step before the current one can be opened again; later ones cannot. */
  onSelect: (value: T) => void
}

/** Decision 103: the steps of a flow as a bar, done steps can be opened again. */
export function Stepper<T extends string>({ steps, current, onSelect }: Props<T>) {
  const index = steps.findIndex((step) => step.value === current)
  return (
    <ol className="stepper" aria-label="Schritte">
      {steps.map((step, i) => {
        const state = i < index ? 'done' : i === index ? 'current' : 'todo'
        return (
          <li key={step.value} className={`stepper-step ${state}`} aria-current={state === 'current' ? 'step' : undefined}>
            {state === 'done' ? (
              <button type="button" className="stepper-label" onClick={() => onSelect(step.value)}>
                {i + 1}. {step.label}
              </button>
            ) : (
              <span className="stepper-label">
                {i + 1}. {step.label}
              </span>
            )}
          </li>
        )
      })}
    </ol>
  )
}
