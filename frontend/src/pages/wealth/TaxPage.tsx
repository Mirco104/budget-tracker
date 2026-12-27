import { useState, type FormEvent } from 'react'
import { errorText } from '../../api/client'
import { useRenameBank } from '../../api/banks'
import { useSaveTax, useTax, type TaxBank, type TaxData, type TaxInput } from '../../api/wealth'
import { parseDecimal } from '../../components/wealth/labels'
import { seriesColor } from '../../components/wealth/wealthHelpers'
import { Dialog } from '../../components/ui/Dialog'
import { ErrorMessage } from '../../components/ui/ErrorMessage'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { formatAmount, formatDate, formatEuro, todayIso } from '../../format'
import { ROUTES } from '../../router'

function text(value: number | null): string {
  return value === null ? '' : formatAmount(value)
}

/** The whole input of a year with one bank or the allowance changed; the backend stores all orders of a year at once. */
function inputOf(data: TaxData, change: { allowance?: number; bankId?: number; order?: Partial<TaxInput['orders'][number]> }): TaxInput {
  return {
    allowance: change.allowance ?? data.allowance,
    orders: data.banks.map((b) => {
      const order = { bankId: b.bankId, amount: b.order, brokerUsed: b.broker, brokerDate: b.brokerDate }
      return b.bankId === change.bankId ? { ...order, ...change.order } : order
    }),
  }
}

/** Section 28, R67: allowance and exemption orders per bank with the estimate or the value from the broker. */
export function TaxPage() {
  const [year, setYear] = useState(new Date().getFullYear())
  const tax = useTax(year)
  const [allowance, setAllowance] = useState(false)
  const [bank, setBank] = useState<TaxBank | null>(null)
  const data = tax.data

  return (
    <section className="w-cards">
      <PageHeader title={`Steuern ${year}`}>
        <div className="w-head-actions">
          {data && (
            <span className="hint">
              Sparerpauschbetrag {formatEuro(data.allowance)} ·{' '}
              <button type="button" className="link-button" onClick={() => setAllowance(true)}>
                ändern
              </button>
            </span>
          )}
          <div className="segmented" role="group" aria-label="Jahr">
            <button type="button" aria-label="Voriges Jahr" onClick={() => setYear(year - 1)}>
              ‹
            </button>
            <button type="button" aria-pressed="true">
              {year}
            </button>
            <button type="button" aria-label="Nächstes Jahr" onClick={() => setYear(year + 1)}>
              ›
            </button>
          </div>
        </div>
      </PageHeader>
      {tax.isPending && <Loading text="Lade Freistellungsaufträge …" />}
      {tax.error && <p className="error">{errorText(tax.error, 'Die Freistellungsaufträge konnten nicht geladen werden.')}</p>}
      {data && <Orders data={data} onBank={setBank} />}
      {data && allowance && <AllowanceDialog year={year} data={data} onClose={() => setAllowance(false)} />}
      {data && bank && <BankDialog year={year} data={data} bank={bank} onClose={() => setBank(null)} />}
    </section>
  )
}

function Orders({ data, onBank }: { data: TaxData; onBank: (bank: TaxBank) => void }) {
  const free = data.allowance - data.orders
  const parts = data.banks.filter((b) => (b.order ?? 0) > 0)
  return (
    <>
      <section className="card">
        <div className="w-row">
          <h2>Freistellungsaufträge</h2>
          <span className={data.aboveAllowance ? 'neg' : 'hint'}>
            Verteilt {formatEuro(data.orders)} von {formatEuro(data.allowance)}
            {free > 0 ? ` · noch ${formatEuro(free)} frei` : free < 0 ? ` · ${formatEuro(-free)} zu viel` : ''}
          </span>
        </div>
        <div className="w-stackbar" role="img" aria-label="Verteilung des Sparerpauschbetrags">
          {parts.map((b, i) => (
            <span key={b.bankId} style={{ flex: b.order ?? 0, background: seriesColor(i), color: '#fff' }} title={`${b.bank} · ${formatEuro(b.order ?? 0)}`}>
              {b.bank}
            </span>
          ))}
          {free > 0 && (
            <span style={{ flex: free, background: 'var(--surface-3)', color: 'var(--muted)' }}>frei</span>
          )}
        </div>
        {data.banks.length === 0 ? (
          <p className="hint">
            Kein Spar- oder Depotkonto gehört zu einer Bank. <a href={ROUTES.accounts}>Konten →</a>
          </p>
        ) : (
          <ul className="w-list" style={{ marginTop: 12 }}>
            {data.banks.map((b) => {
              const order = b.order ?? 0
              const share = order > 0 ? Math.min(100, (b.used / order) * 100) : b.used > 0 ? 100 : 0
              return (
                <li key={b.bankId}>
                  <div className="w-item w-tax">
                    <span className="main">
                      <span className="t">
                        {b.bank} <span className="hint">· Auftrag {formatEuro(order)}</span>
                      </span>
                      <span className={b.aboveOrder ? 'w-prog warn' : 'w-prog'}>
                        <b style={{ width: `${share}%` }} />
                      </span>
                      <span className="m">
                        {b.fromBroker && b.brokerDate ? (
                          <>
                            genutzt {formatEuro(b.used)} laut Broker, {formatDate(b.brokerDate)}
                          </>
                        ) : (
                          <>
                            genutzt ca. {formatEuro(b.used)} <span className="w-badge">geschätzt</span>
                          </>
                        )}
                      </span>
                    </span>
                    <span className="r num">
                      <span className="hint">Rest</span>
                      <strong className={order - b.used < 0 ? 'neg' : undefined}>{formatEuro(order - b.used)}</strong>
                    </span>
                    <button type="button" className="mini" onClick={() => onBank(b)}>
                      {b.fromBroker ? 'Wert ändern' : 'Wert aus Broker'}
                    </button>
                  </div>
                </li>
              )
            })}
          </ul>
        )}
        {data.aboveAllowance && <p className="warning">Die Aufträge sind höher als der Sparerpauschbetrag.</p>}
        {data.banks.some((b) => b.aboveOrder) && <p className="warning">Genutzt ist höher als der Auftrag.</p>}
        <p className="hint">Schätzung: Erträge und Verkaufsgewinne (Ø-Kosten), ohne Teilfreistellung und Vorabpauschale.</p>
      </section>
      <section className="card w-row">
        <span>
          <strong>Bank fehlt?</strong>
          <br />
          <span className="hint">
            Ein Spar- oder Depotkonto muss zu einer Bank gehören, damit es angezeigt wird.
          </span>
        </span>
        <a className="w-btn" href={ROUTES.accounts}>
          Zu den Konten
        </a>
      </section>
    </>
  )
}

function AllowanceDialog({ year, data, onClose }: { year: number; data: TaxData; onClose: () => void }) {
  const save = useSaveTax(year)
  const [value, setValue] = useState(text(data.allowance))
  const [error, setError] = useState<string | null>(null)

  function submit(event: FormEvent) {
    event.preventDefault()
    const allowance = parseDecimal(value)
    if (allowance === null) {
      setError('Bitte den Betrag eintragen, z. B. 1.000 oder 2.000 bei Zusammenveranlagung.')
      return
    }
    save
      .mutateAsync(inputOf(data, { allowance }))
      .then(onClose)
      .catch((e: unknown) => setError(errorText(e, 'Speichern fehlgeschlagen.')))
  }

  return (
    <Dialog title={`Sparerpauschbetrag ${year}`} onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={submit}>
        <label className="field">
          Betrag
          <input inputMode="decimal" value={value} onChange={(e) => setValue(e.target.value)} autoFocus />
        </label>
        <div className="dialog-actions">
          <ErrorMessage>{error}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={save.isPending}>
              Speichern
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}

function BankDialog({ year, data, bank, onClose }: { year: number; data: TaxData; bank: TaxBank; onClose: () => void }) {
  const save = useSaveTax(year)
  const rename = useRenameBank()
  const [name, setName] = useState(bank.bank)
  const [used, setUsed] = useState(text(bank.broker))
  const [date, setDate] = useState(bank.brokerDate ?? todayIso())
  const [order, setOrder] = useState(text(bank.order))
  const [error, setError] = useState<string | null>(null)

  function submit(event: FormEvent) {
    event.preventDefault()
    const brokerUsed = used.trim() === '' ? null : parseDecimal(used)
    const amount = order.trim() === '' ? null : parseDecimal(order)
    if ((used.trim() !== '' && brokerUsed === null) || (order.trim() !== '' && amount === null)) {
      setError('Bitte Beträge wie 120,50 eintragen.')
      return
    }
    if (name.trim() === '') {
      setError('Der Name ist Pflicht.')
      return
    }
    // Decision 130: renaming the bank renames it on every account
    const renamed = name.trim() === bank.bank ? Promise.resolve() : rename.mutateAsync({ id: bank.bankId, name: name.trim() })
    renamed
      .then(() =>
        save.mutateAsync(inputOf(data, { bankId: bank.bankId, order: { amount, brokerUsed, brokerDate: brokerUsed === null ? null : date } })),
      )
      .then(onClose)
      .catch((e: unknown) => setError(errorText(e, 'Speichern fehlgeschlagen.')))
  }

  return (
    <Dialog title={bank.bank} onClose={onClose}>
      <form className="booking-form" noValidate onSubmit={submit}>
        <label className="field">
          Name
          <input value={name} maxLength={50} autoComplete="off" onChange={(e) => setName(e.target.value)} />
        </label>
        <span className="hint">Geschätzt {formatEuro(bank.estimate)}</span>
        <div className="field-row">
          <label className="field">
            Genutzt laut Broker
            <input inputMode="decimal" placeholder="leer = Schätzung" value={used} onChange={(e) => setUsed(e.target.value)} autoFocus />
          </label>
          <label className="field">
            Stand
            <input type="date" value={date} max={todayIso()} onChange={(e) => setDate(e.target.value)} />
          </label>
        </div>
        <label className="field">
          Auftrag
          <input inputMode="decimal" placeholder="0,00" value={order} onChange={(e) => setOrder(e.target.value)} />
        </label>
        <div className="dialog-actions">
          <ErrorMessage>{error}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="submit" className="primary" disabled={save.isPending}>
              Speichern
            </button>
          </div>
        </div>
      </form>
    </Dialog>
  )
}
