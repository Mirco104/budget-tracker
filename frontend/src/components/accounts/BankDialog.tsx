import { useState, type FormEvent } from 'react'
import { useUpdateBank, type Bank } from '../../api/banks'
import { errorText } from '../../api/client'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'

const COLORS = ['Blau', 'Petrol', 'Grün', 'Braun', 'Violett', 'Beere']

/** R112: name, short name and color of a bank. */
export function BankDialog({ bank, onClose }: { bank: Bank; onClose: () => void }) {
  const update = useUpdateBank()
  const [name, setName] = useState(bank.name)
  const [shortName, setShortName] = useState(bank.shortName)
  const [color, setColor] = useState(bank.color)
  const [error, setError] = useState<string | null>(null)

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    setError(null)
    try {
      await update.mutateAsync({
        id: bank.id,
        name: name.trim(),
        // Untouched, it follows a new name unless the user chose it
        shortName: shortName === bank.shortName ? undefined : shortName.trim(),
        color,
      })
      onClose()
    } catch (e) {
      setError(errorText(e, 'Speichern fehlgeschlagen.'))
    }
  }

  return (
    <Dialog title="Bank bearbeiten" onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={(e) => void submit(e)}>
        <label className="field">
          Name
          <input value={name} maxLength={50} autoComplete="off" onChange={(e) => setName(e.target.value)} />
        </label>
        <label className="field">
          Kürzel
          <input value={shortName} maxLength={3} autoComplete="off" onChange={(e) => setShortName(e.target.value)} />
        </label>
        <div className="field">
          <span id="bank-color-label">Farbe</span>
          <div className="choice-row" role="group" aria-labelledby="bank-color-label">
            {COLORS.map((label, index) => (
              <button
                key={label}
                type="button"
                className={`bank-color-${index}`}
                aria-label={label}
                aria-pressed={index === color}
                onClick={() => setColor(index)}
              />
            ))}
          </div>
        </div>
        <div className="dialog-actions">
          <ErrorMessage>{error}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={update.isPending}>
              Speichern
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}
