import { useState } from 'react'
import { useQuoteSources, useWealth, type Depot } from '../../api/wealth'
import { AddWealthDialog } from '../../components/wealth/AddWealthDialog'
import { AssetDialog } from '../../components/wealth/AssetDialog'
import { Donut } from '../../components/wealth/Donut'
import { formatPrice, formatUnits } from '../../components/wealth/labels'
import { SriBadge } from '../../components/wealth/SriBadge'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { formatDate, formatEuro, formatPercent, formatSigned } from '../../format'
import { ROUTES } from '../../router'

const LIMIT = 10

function Performance({ amount, rate }: { amount: number; rate: number | null }) {
  return (
    <>
      <span className={amount < 0 ? 'loss' : 'gain'}>{formatSigned(amount)}</span>
      <span className="cell-note">{formatPercent(rate)}</span>
    </>
  )
}

/** Section 28: the page Depots with value, cost and performance of all depots and one card per depot (R55, R60). */
export function DepotsPage() {
  const wealth = useWealth()
  const [adding, setAdding] = useState(false)
  const [openAsset, setOpenAsset] = useState<number | null>(null)
  const data = wealth.data
  const sources = useQuoteSources().data?.sources ?? []

  return (
    <section>
      <PageHeader title="Depots">
        <button type="button" onClick={() => setAdding(true)}>
          + Anlage
        </button>
      </PageHeader>
      {wealth.isPending && <Loading text="Lade Depots …" />}
      {data && data.depotList.length === 0 && (
        <div className="card empty">
          <p>Noch kein Depot.</p>
          <a href={ROUTES.accounts}>+ Depot anlegen →</a>
        </div>
      )}
      {data && data.depotList.length > 0 && (
        <>
          <dl className="summary wealth-tiles">
            <div>
              <dt>Wert</dt>
              <dd>{formatEuro(data.depots)}</dd>
            </div>
            <div>
              <dt>Eingesetzt</dt>
              <dd>{formatEuro(data.depotsCost)}</dd>
            </div>
            <div>
              <dt>Wertentwicklung</dt>
              <dd className={data.depotsPerformance < 0 ? 'loss' : 'gain'}>{formatSigned(data.depotsPerformance)}</dd>
              <dd className="tile-note">{formatPercent(data.depotsReturnRate)}</dd>
            </div>
            <div>
              <dt>Erträge</dt>
              <dd>{formatEuro(data.depotsIncome)}</dd>
            </div>
          </dl>
          {data.depotList.length > 1 && (
            <div className="card depot-card">
              <h2>Alle Depots</h2>
              <div className="depot-body">
                <Donut label="Aufteilung auf die Depots" slices={data.depotList.map((d) => ({ name: d.name, value: d.value }))} />
                <table>
                  <thead>
                    <tr>
                      <th>Depot</th>
                      <th className="number">Wert</th>
                      <th className="number">Wertentwicklung</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.depotList.map((d) => (
                      <tr key={d.accountId}>
                        <td>{d.name}</td>
                        <td className="number">{formatEuro(d.value)}</td>
                        <td className="number">
                          <Performance amount={d.performance} rate={d.returnRate} />
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          )}
          {data.depotList.map((depot) => (
            <DepotCard key={depot.accountId} depot={depot} onOpen={setOpenAsset} />
          ))}
        </>
      )}
      {sources.length > 0 && <p className="hint">Kurse: {sources.join(', ')}</p>}
      {adding && <AddWealthDialog onClose={() => setAdding(false)} />}
      {openAsset !== null && <AssetDialog id={openAsset} onClose={() => setOpenAsset(null)} />}
    </section>
  )
}

function DepotCard({ depot, onOpen }: { depot: Depot; onOpen: (id: number) => void }) {
  const [all, setAll] = useState(false)
  const rows = all ? depot.positions : depot.positions.slice(0, LIMIT)
  return (
    <div className="card depot-card">
      <div className="depot-head">
        <h2>{depot.name}</h2>
        <strong>{formatEuro(depot.value)}</strong>
      </div>
      {depot.positions.length === 0 ? (
        <p className="hint">Noch keine Anlage.</p>
      ) : (
        <div className="depot-body">
          <Donut
            label={`Aufteilung von ${depot.name}`}
            slices={depot.positions.map((p) => ({ name: p.position.name, value: p.position.value }))}
          />
          <div className="table-scroll">
            <table className="depot-table">
              <thead>
                <tr>
                  <th>Anlage</th>
                  <th>Risiko</th>
                  <th className="number">Kurs</th>
                  <th className="number">Wert</th>
                  <th className="number">Wertentwicklung</th>
                </tr>
              </thead>
              <tbody>
                {rows.map(({ position: p, share }) => (
                  <tr key={p.id} className="clickable" onClick={() => onOpen(p.id)}>
                    <td>
                      <button type="button" className="link-button row-link" onClick={() => onOpen(p.id)}>
                        {p.name}
                      </button>
                      <span className="cell-note">{p.isin ?? p.symbol}</span>
                    </td>
                    <td>
                      <SriBadge sri={p.sri} own={p.sriSource === 'OWN'} />
                    </td>
                    <td className="number">
                      {formatPrice(p.price)}
                      <span className="cell-note">
                        {formatUnits(p.units)} Stück{p.priceDate ? ` · ${formatDate(p.priceDate)}` : ' · ohne Kurs'}
                      </span>
                    </td>
                    <td className="number">
                      {formatEuro(p.value)}
                      <span className="cell-note">{formatPercent(share)}</span>
                    </td>
                    <td className="number">
                      <Performance amount={p.performance} rate={p.returnRate} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
      {depot.positions.length > LIMIT && !all && (
        <button type="button" className="link-button" onClick={() => setAll(true)}>
          Alle {depot.positions.length} Positionen zeigen
        </button>
      )}
      <div className="depot-foot">
        <span>
          Guthaben <strong>{formatEuro(depot.cash)}</strong>
        </span>
        <a href={ROUTES.accounts}>Konto bearbeiten</a>
      </div>
    </div>
  )
}
