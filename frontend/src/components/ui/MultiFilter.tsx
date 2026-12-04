import { useEffect, useId, useRef, useState } from 'react'
import { Icon } from './Icon'

interface Option {
  value: string
  label: string
  /** Shown indented, e.g. a subcategory below its category. */
  indent?: boolean
}

interface Props {
  /** The name of the filter, e.g. "Kategorie"; the button shows it with the number of chosen values. */
  label: string
  /** The text of the button while nothing is chosen, e.g. "Alle Kategorien". */
  allLabel: string
  options: Option[]
  /** The hits per option value; an option without hits is left out unless it is chosen. */
  counts?: Map<string, number>
  value: string[]
  onChange: (value: string[]) => void
}

/**
 * Decision 107: a filter of which several values can be chosen at once. A button opens a list of check boxes with the
 * hits per value; a click outside or Escape closes it.
 */
export function MultiFilter({ label, allLabel, options, counts, value, onChange }: Props) {
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLDivElement>(null)
  const id = useId()

  useEffect(() => {
    if (!open) {
      return
    }
    const close = (event: MouseEvent) => {
      if (ref.current && !ref.current.contains(event.target as Node)) {
        setOpen(false)
      }
    }
    const escape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpen(false)
      }
    }
    document.addEventListener('mousedown', close)
    document.addEventListener('keydown', escape)
    return () => {
      document.removeEventListener('mousedown', close)
      document.removeEventListener('keydown', escape)
    }
  }, [open])

  const shown = options.filter((option) => !counts || (counts.get(option.value) ?? 0) > 0 || value.includes(option.value))
  const text =
    value.length === 0
      ? allLabel
      : value.length === 1
        ? (options.find((option) => option.value === value[0])?.label ?? label)
        : `${label}: ${value.length}`

  function toggle(option: string, checked: boolean) {
    onChange(checked ? [...value, option] : value.filter((v) => v !== option))
  }

  return (
    <div className="multi-filter" ref={ref}>
      <button
        type="button"
        className={value.length > 0 ? 'multi-filter-button active' : 'multi-filter-button'}
        aria-expanded={open}
        aria-controls={id}
        aria-label={`${label} filtern: ${text}`}
        onClick={() => setOpen((v) => !v)}
      >
        <span>{text}</span>
        <Icon name="chevron-down" size={16} />
      </button>
      {open && (
        <div className="multi-filter-menu" id={id} role="group" aria-label={`${label} filtern`}>
          {shown.map((option) => (
            <label key={option.value} className={option.indent ? 'multi-filter-option indent' : 'multi-filter-option'}>
              <input
                type="checkbox"
                aria-label={option.label}
                checked={value.includes(option.value)}
                onChange={(e) => toggle(option.value, e.target.checked)}
              />
              <span>{option.label}</span>
              {counts && <span className="multi-filter-count">{counts.get(option.value) ?? 0}</span>}
            </label>
          ))}
          {shown.length === 0 && <p className="hint">Keine Werte.</p>}
          {value.length > 0 && (
            <button type="button" className="link-button multi-filter-clear" onClick={() => onChange([])}>
              Auswahl aufheben
            </button>
          )}
        </div>
      )}
    </div>
  )
}
