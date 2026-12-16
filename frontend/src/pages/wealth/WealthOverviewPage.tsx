import { useState } from 'react'
import { useWealth, type WealthItem } from '../../api/wealth'
import { AddWealthDialog } from '../../components/wealth/AddWealthDialog'
import { itemClassLabel } from '../../components/wealth/labels'
import { WealthChartCard } from '../../components/wealth/WealthChartCard'
import { WealthItemDialog } from '../../components/wealth/WealthItemDialog'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { formatDate, formatEuro, formatSigned } from '../../format'
import { ROUTES } from '../../router'

const ROLE_LABELS = { EVERYDAY: 'Alltag', SAVINGS: 'Sparen', DEPOT: 'Depot' } as const

/** Section 28: the overview of the area Vermögen with net worth (R55) and the lists of its parts. */
export function WealthOverviewPage() {
  const wealth = useWealth()
  const [adding, setAdding] = useState(false)
  const [openItem, setOpenItem] = useState<WealthItem | null>(null)
  const data = wealth.data

  return (
    <section>
      <PageHeader title="Vermögen">
        <button type="button" onClick={() => setAdding(true)}>
          + Hinzufügen
        </button>
      </PageHeader>
      {wealth.isPending && <Loading text="Lade Vermögen …" />}
      {data && (
        <>
          <dl className="summary wealth-tiles">
            <div className="net-worth-tile">
              <dt>Nettovermögen</dt>
              <dd>{formatEuro(data.netWorth)}</dd>
            </div>
            <div>
              <dt>Depots</dt>
              <dd>{formatEuro(data.depots)}</dd>
            </div>
            <div>
              <dt>Konten</dt>
              <dd>{formatEuro(data.accounts)}</dd>
            </div>
            <div>
              <dt>Sachwerte</dt>
              <dd>{formatEuro(data.realAssets)}</dd>
            </div>
            <div>
              <dt>Schulden</dt>
              <dd>{formatEuro(data.debts)}</dd>
            </div>
          </dl>

          <WealthChartCard />

          <div className="wealth-lists">
            <div className="card">
              <div className="depot-head">
                <h2>Konten</h2>
                <a href={ROUTES.accounts}>Konten →</a>
              </div>
              <ul className="plain-list">
                {data.accountList.map((a) => (
                  <li key={a.id}>
                    <span>{a.name}</span>
                    <span className="cell-note">{ROLE_LABELS[a.role]}</span>
                    <span className="number">{formatEuro(a.balance)}</span>
                  </li>
                ))}
              </ul>
            </div>
            <div className="card">
              <div className="depot-head">
                <h2>Depots</h2>
                <a href={ROUTES.depots}>Depots →</a>
              </div>
              {data.depotList.length === 0 ? (
                <p className="hint">Noch kein Depot.</p>
              ) : (
                <ul className="plain-list">
                  {data.depotList.map((d) => (
                    <li key={d.accountId}>
                      <span>{d.name}</span>
                      <span className={`cell-note ${d.performance < 0 ? 'loss' : 'gain'}`}>{formatSigned(d.performance)}</span>
                      <span className="number">{formatEuro(d.value)}</span>
                    </li>
                  ))}
                </ul>
              )}
            </div>
            <ItemList title="Sachwerte" items={data.realAssetList} onOpen={setOpenItem} />
            <ItemList title="Schulden" items={data.debtList} onOpen={setOpenItem} />
          </div>
        </>
      )}
      {adding && <AddWealthDialog onClose={() => setAdding(false)} />}
      {openItem && <WealthItemDialog item={openItem} onClose={() => setOpenItem(null)} />}
    </section>
  )
}

function ItemList({ title, items, onOpen }: { title: string; items: WealthItem[]; onOpen: (item: WealthItem) => void }) {
  return (
    <div className="card">
      <h2>{title}</h2>
      {items.length === 0 ? (
        <p className="hint">Noch keine.</p>
      ) : (
        <ul className="plain-list">
          {items.map((item) => (
            <li key={item.id}>
              <button type="button" className="link-button row-link" onClick={() => onOpen(item)}>
                {item.name}
              </button>
              <span className="cell-note">
                {item.linkedItemName ?? itemClassLabel(item.itemClass)}
                {item.valueDate ? ` · ${formatDate(item.valueDate)}` : ''}
              </span>
              <span className="number">{formatEuro(item.value)}</span>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
