import { useId, useState, type FormEvent } from 'react'
import { errorText } from '../../api/client'
import {
  useAddWealthValue,
  useDeleteWealthItem,
  useDeleteWealthValue,
  useUpdateWealthItem,
  useWealth,
  type WealthItem,
  type WealthItemClass,
} from '../../api/wealth'
import { formatDate, formatEuro, parseAmountInput, todayIso } from '../../format'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'
import { DEBT_CLASSES, REAL_CLASSES } from './labels'

/** R68: a real asset or a debt; every change of the value is a new value with its date. */
export function WealthItemDialog({ item, onClose }: { item: WealthItem; onClose: () => void }) {
  const wealth = useWealth().data
  const current = [...(wealth?.realAssetList ?? []), ...(wealth?.debtList ?? [])].find((i) => i.id === item.id) ?? item
  const realAssets = wealth?.realAssetList ?? []
  const update = useUpdateWealthItem()
  const remove = useDeleteWealthItem()
  const addValue = useAddWealthValue()
  const deleteValue = useDeleteWealthValue()
  const debt = item.kind === 'DEBT'
  const classes = debt ? DEBT_CLASSES : REAL_CLASSES
  const [name, setName] = useState(item.name)
  const [itemClass, setItemClass] = useState<WealthItemClass>(item.itemClass)
  const [linked, setLinked] = useState(item.linkedItemId === null ? '' : String(item.linkedItemId))
  const [date, setDate] = useState(todayIso())
  const [amount, setAmount] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const formId = useId()

  function run(action: () => Promise<unknown>, close: boolean) {
    setError(null)
    setBusy(true)
    action()
      .then(() => {
        setBusy(false)
        if (close) {
          onClose()
        }
      })
      .catch((e: unknown) => {
        setError(errorText(e, 'Speichern fehlgeschlagen.'))
        setBusy(false)
      })
  }

  function handleValue(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const value = parseAmountInput(amount)
    if (value === null || value < 0) {
      setError('Bitte einen Betrag wie 1.234,56 eingeben.')
      return
    }
    run(() => addValue.mutateAsync({ id: item.id, date, amount: value }).then(() => setAmount('')), false)
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    run(
      () =>
        update.mutateAsync({
          id: item.id,
          input: { name: name.trim(), itemClass, linkedItemId: linked === '' ? null : Number(linked) },
        }),
      true,
    )
  }

  return (
    <Dialog title={debt ? 'Schuld bearbeiten' : 'Sachwert bearbeiten'} onClose={onClose}>
      <p className="asset-meta">
        <span>{debt ? 'Restschuld' : 'Wert'}</span>
        <strong>{formatEuro(current.value)}</strong>
        {current.valueDate && <span>Stand {formatDate(current.valueDate)}</span>}
      </p>
      <form className="price-form" noValidate onSubmit={handleValue}>
        <input type="date" aria-label="Datum" value={date} max={todayIso()} onChange={(e) => setDate(e.target.value)} />
        <input
          inputMode="decimal"
          aria-label={debt ? 'Restschuld' : 'Wert'}
          placeholder={debt ? 'Restschuld' : 'Wert'}
          value={amount}
          onChange={(e) => setAmount(e.target.value)}
        />
        <button type="submit" disabled={busy}>
          {debt ? 'Restschuld eintragen' : 'Wert eintragen'}
        </button>
      </form>
      <ul className="plain-list">
        {[...current.values].reverse().map((v) => (
          <li key={v.id}>
            <span>{formatDate(v.date)}</span>
            <span className="number">{formatEuro(v.amount)}</span>
            {current.values.length > 1 && (
              <button
                type="button"
                className="link-button danger-link"
                aria-label={`Wert vom ${formatDate(v.date)} löschen`}
                onClick={() => run(() => deleteValue.mutateAsync({ id: item.id, valueId: v.id }), false)}
              >
                ×
              </button>
            )}
          </li>
        ))}
      </ul>
      <form id={formId} className="booking-form" noValidate onSubmit={handleSubmit}>
        <div className="field-row">
          <label className="field">
            Name
            <input value={name} maxLength={100} onChange={(e) => setName(e.target.value)} />
          </label>
          <label className="field">
            Art
            <select value={itemClass} onChange={(e) => setItemClass(e.target.value as WealthItemClass)}>
              {classes.map((c) => (
                <option key={c.value} value={c.value}>
                  {c.label}
                </option>
              ))}
            </select>
          </label>
        </div>
        {debt && realAssets.length > 0 && (
          <label className="field">
            Gehört zu (optional)
            <select value={linked} onChange={(e) => setLinked(e.target.value)}>
              <option value="">keinem Sachwert</option>
              {realAssets.map((r) => (
                <option key={r.id} value={r.id}>
                  {r.name}
                </option>
              ))}
            </select>
          </label>
        )}
      </form>
      {/* Outside the form, so its error stays in sight for the values above too */}
      <div className="dialog-actions">
        <ErrorMessage>{error}</ErrorMessage>
        <div>
          <button type="button" className="danger" disabled={busy} onClick={() => run(() => remove.mutateAsync(item.id), true)}>
            Löschen
          </button>
        </div>
        <div className="dialog-buttons">
          <button type="button" onClick={onClose}>
            Abbrechen
          </button>
          <button type="submit" form={formId} disabled={busy}>
            Speichern
          </button>
        </div>
      </div>
    </Dialog>
  )
}
