import { useState, type FormEvent } from 'react'
import { errorText } from '../../api/client'
import { useSaveTax, useTax, type TaxBank, type TaxData } from '../../api/wealth'
import { parseDecimal } from '../../components/wealth/labels'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { formatAmount, formatDate, formatEuro } from '../../format'
import { ROUTES } from '../../router'

function text(value: number | null): string {
  return value === null ? '' : formatAmount(value)
}

/** Section 28, R67: allowance and exemption orders per bank with the estimate or the value from the broker. */
export function TaxPage() {
  const [year, setYear] = useState(new Date().getFullYear())
  const tax = useTax(year)

  return (
    <section>
      <PageHeader title="Steuern">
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
      </PageHeader>
      {tax.isPending && <Loading text="Lade Freistellungsaufträge …" />}
      {tax.error && <p className="error">{errorText(tax.error, 'Die Freistellungsaufträge konnten nicht geladen werden.')}</p>}
      {tax.data && <TaxForm key={`${year}-${JSON.stringify(tax.data)}`} year={year} data={tax.data} />}
    </section>
  )
}

function TaxForm({ year, data }: { year: number; data: TaxData }) {
  const save = useSaveTax(year)
  const [allowance, setAllowance] = useState(text(data.allowance))
  const [rows, setRows] = useState(() =>
    data.banks.map((b) => ({ bank: b.bank, amount: text(b.order), broker: text(b.broker), date: b.brokerDate ?? '' })),
  )
  const [error, setError] = useState<string | null>(null)

  function change(index: number, field: 'amount' | 'broker' | 'date', value: string) {
    setRows(rows.map((r, i) => (i === index ? { ...r, [field]: value } : r)))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    const total = parseDecimal(allowance)
    if (total === null) {
      setError('Bitte den Pauschbetrag eintragen.')
      return
    }
    try {
      await save.mutateAsync({
        allowance: total,
        orders: rows.map((r) => ({
          bank: r.bank,
          amount: parseDecimal(r.amount),
          brokerUsed: parseDecimal(r.broker),
          brokerDate: r.date === '' ? null : r.date,
        })),
      })
      setError(null)
    } catch (e) {
      setError(errorText(e, 'Die Freistellungsaufträge konnten nicht gespeichert werden.'))
    }
  }

  return (
    <form className="card tax" onSubmit={submit}>
      <label className="forecast-field">
        <span>Pauschbetrag {year}</span>
        <span className="forecast-input">
          <input inputMode="decimal" aria-label="Pauschbetrag" value={allowance} onChange={(e) => setAllowance(e.target.value)} />
          <span className="cell-note">€</span>
        </span>
      </label>
      {data.banks.length === 0 ? (
        <p className="hint">
          Noch keine Bank an einem Konto. <a href={ROUTES.accounts}>Konten →</a>
        </p>
      ) : (
        <div className="table-scroll">
          <table className="tax-table">
            <thead>
              <tr>
                <th>Bank</th>
                <th>Auftrag</th>
                <th>Genutzt</th>
                <th>Wert aus dem Broker</th>
                <th>vom</th>
              </tr>
            </thead>
            <tbody>
              {data.banks.map((b: TaxBank, index) => (
                <tr key={b.bank}>
                  <td>{b.bank}</td>
                  <td>
                    <input inputMode="decimal" aria-label={`Auftrag ${b.bank}`} placeholder="0,00" value={rows[index].amount} onChange={(e) => change(index, 'amount', e.target.value)} />
                  </td>
                  <td className={b.aboveOrder ? 'number warning' : 'number'}>
                    {formatEuro(b.used)}
                    <span className="cell-note">{b.fromBroker && b.brokerDate ? ` Broker ${formatDate(b.brokerDate)}` : ' Schätzung'}</span>
                  </td>
                  <td>
                    <input inputMode="decimal" aria-label={`Wert aus dem Broker ${b.bank}`} placeholder="–" value={rows[index].broker} onChange={(e) => change(index, 'broker', e.target.value)} />
                  </td>
                  <td>
                    <input type="date" aria-label={`Datum ${b.bank}`} value={rows[index].date} onChange={(e) => change(index, 'date', e.target.value)} />
                  </td>
                </tr>
              ))}
            </tbody>
            <tfoot>
              <tr>
                <td>Summe</td>
                <td className={data.aboveAllowance ? 'number warning' : 'number'}>{formatEuro(data.orders)}</td>
                <td colSpan={3} />
              </tr>
            </tfoot>
          </table>
        </div>
      )}
      {data.aboveAllowance && <p className="warning">Die Aufträge sind höher als der Pauschbetrag.</p>}
      {data.banks.some((b) => b.aboveOrder) && <p className="warning">Genutzt ist höher als der Auftrag.</p>}
      {data.accountsWithoutBank && (
        <p className="hint">
          Ein Spar- oder Depotkonto hat noch keine Bank. <a href={ROUTES.accounts}>Konten →</a>
        </p>
      )}
      <p className="cell-note">Schätzung: Erträge und Verkaufsgewinne (Ø-Kosten), ohne Teilfreistellung und Vorabpauschale.</p>
      {error && <p className="error">{error}</p>}
      <div className="form-buttons">
        <button type="submit" className="primary" disabled={save.isPending}>
          Speichern
        </button>
      </div>
    </form>
  )
}
