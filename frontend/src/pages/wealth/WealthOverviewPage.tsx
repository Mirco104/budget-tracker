import { useState } from 'react'
import { useAccounts } from '../../api/accounts'
import { AccountDialog } from '../../components/AccountDialog'
import { MissingBalances } from '../../components/MissingBalances'
import { errorText } from '../../api/client'
import { useTax, useWealth, type Wealth, type WealthItem } from '../../api/wealth'
import { AddWealthDialog } from '../../components/wealth/AddWealthDialog'
import { AssetDialog } from '../../components/wealth/AssetDialog'
import { DepotStateDialog } from '../../components/wealth/DepotStateDialog'
import { TradeDialog } from '../../components/wealth/TradeDialog'
import { WealthChartCard } from '../../components/wealth/WealthChartCard'
import { WealthItemDialog } from '../../components/wealth/WealthItemDialog'
import { Tile, WealthIcon } from '../../components/wealth/WealthUi'
import { depotContent, toneClass, withoutPrice } from '../../components/wealth/wealthHelpers'
import { Dialog } from '../../components/ui/Dialog'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { formatDate, formatEuro, formatEuroWhole, formatSigned, formatSignedPercent, formatSignedWhole } from '../../format'
import { ROUTES } from '../../router'
import { useWealthLevel } from '../../useWealthLevel'
import { STATE_ACTIONS } from '../../wealthLevels'

const ROLE_LABELS = { EVERYDAY: 'Alltag', SAVINGS: 'Sparen', DEPOT: 'Depot' } as const

type TileKey = 'inv' | 'acc' | 'real' | 'debt' | 'gain' | 'inc' | 'allow'

const DEFAULT_TILES: TileKey[] = ['inv', 'acc', 'debt']
const STORE = 'budget.wealthTiles'
const YEAR = new Date().getFullYear()

interface TileDef {
  label: string
  value: (w: Wealth, left: number | null) => React.ReactNode
  note: (w: Wealth) => React.ReactNode
  shown?: (w: Wealth) => boolean
}

const SINCE = ' seit Kauf'

const TILES: Record<TileKey, TileDef> = {
  inv: {
    label: 'Depots',
    value: (w) => formatEuroWhole(w.depots),
    note: (w) => withoutPrice(w.depotList) ? 'Kurs fehlt' : (
      <>
        <span className={toneClass(w.depotsPerformance)}>{formatSignedWhole(w.depotsPerformance)}</span>
        {!w.depotList.every((d) => d.whole) && SINCE}
      </>
    ),
  },
  acc: { label: 'Konten', value: (w) => formatEuroWhole(w.accounts), note: (w) => (w.accountList.length === 1 ? '1 Konto' : `${w.accountList.length} Konten`) },
  real: { label: 'Sachwerte', value: (w) => formatEuroWhole(w.realAssets), note: () => 'geschätzt', shown: (w) => w.realAssetList.length > 0 },
  debt: {
    label: 'Schulden',
    value: (w) => <span className="neg">−{formatEuroWhole(w.debts)}</span>,
    note: (w) => `Restschuld${w.debtList[0]?.valueDate ? ` · Stand ${formatDate(w.debtList[0].valueDate)}` : ''}`,
    shown: (w) => w.debtList.length > 0,
  },
  gain: {
    label: `Wertentwicklung${SINCE}`,
    value: (w) => withoutPrice(w.depotList) ? '–' : <span className={toneClass(w.depotsPerformance)}>{formatSignedWhole(w.depotsPerformance)}</span>,
    note: (w) => withoutPrice(w.depotList) ? 'Kurs fehlt' : `Rendite ${formatSignedPercent(w.depotsReturnRate)}, Depots`,
  },
  inc: { label: `Erträge ${YEAR}`, value: (w) => formatEuroWhole(w.depotsIncome), note: () => 'Dividenden und Zinsen' },
  allow: { label: 'Freibetrag übrig', value: (_w, left) => formatEuroWhole(left), note: () => `${YEAR}` },
}

/** With Gesamtwert no purchase is known (R83). */
function labelOf(key: TileKey, total: boolean): string {
  return total ? TILES[key].label.replace(SINCE, '') : TILES[key].label
}

function loadTiles(): TileKey[] {
  try {
    const saved = JSON.parse(localStorage.getItem(STORE) ?? 'null') as TileKey[] | null
    return Array.isArray(saved) ? saved.filter((k) => k in TILES) : DEFAULT_TILES
  } catch {
    return DEFAULT_TILES
  }
}

/** Section 28: the overview of the area Vermögen with net worth (R55), the card Aufteilung | Verlauf and the lists. */
export function WealthOverviewPage() {
  const wealth = useWealth()
  const level = useWealthLevel()
  const tax = useTax(YEAR)
  const [adding, setAdding] = useState(false)
  const [trading, setTrading] = useState(false)
  const [entering, setEntering] = useState(false)
  const [editingTiles, setEditingTiles] = useState(false)
  const [tiles, setTiles] = useState<TileKey[]>(loadTiles)
  const [openItem, setOpenItem] = useState<WealthItem | null>(null)
  const [openAsset, setOpenAsset] = useState<number | null>(null)
  const data = wealth.data
  const left = tax.data ? Math.max(0, tax.data.allowance - tax.data.banks.reduce((s, b) => s + b.used, 0)) : null

  function edit(key: string) {
    const id = Number(key.slice(2))
    if (key.startsWith('A:')) {
      setOpenAsset(id)
    } else if (key.startsWith('R:') && data) {
      setOpenItem(data.realAssetList.find((r) => r.id === id) ?? null)
    }
  }

  return (
    <section>
      <PageHeader title="Vermögen">
        <div className="w-head-actions">
          <button type="button" className="w-tile-edit" onClick={() => setEditingTiles(true)}>
            <WealthIcon name="tiles" size={16} />
            Kacheln anpassen
          </button>
          <button type="button" onClick={() => setAdding(true)}>
            + Bestehende Vermögenswerte
          </button>
          {/* #314: the same main button as on Depots */}
          {level === 'TRADES' ? (
            <button type="button" className="primary" onClick={() => setTrading(true)}>
              + Kauf oder Verkauf
            </button>
          ) : (
            data &&
            data.depotList.length > 0 && (
              <button type="button" className="primary" onClick={() => setEntering(true)}>
                {STATE_ACTIONS[level]}
              </button>
            )
          )}
        </div>
      </PageHeader>
      {wealth.isPending && <Loading text="Lade Vermögen …" />}
      {wealth.error && !data && <p className="error">{errorText(wealth.error, 'Das Vermögen konnte nicht geladen werden.')}</p>}
      {data && (
        <>
          <div className="w-tiles net1">
            <Tile
              big
              label="Nettovermögen · Stand heute"
              value={formatEuro(data.netWorth)}
              note={
                <>
                  Konten + Depots + Sachwerte − Schulden <MissingBalances />
                </>
              }
            />
            {tiles
              .filter((k) => TILES[k].shown?.(data) ?? true)
              .map((k) => (
                <Tile key={k} label={labelOf(k, level === 'TOTAL')} value={TILES[k].value(data, left)} note={TILES[k].note(data)} />
              ))}
          </div>

          <div className="w-stack">
            <WealthChartCard onEdit={edit} />
            <Lists data={data} onItem={setOpenItem} />
          </div>
        </>
      )}
      {adding && <AddWealthDialog onClose={() => setAdding(false)} />}
      {entering && <DepotStateDialog level={level} onClose={() => setEntering(false)} onDone={() => setEntering(false)} />}
      {trading && <TradeDialog onClose={() => setTrading(false)} />}
      {openItem && <WealthItemDialog item={openItem} onClose={() => setOpenItem(null)} />}
      {openAsset !== null && <AssetDialog id={openAsset} onClose={() => setOpenAsset(null)} />}
      {editingTiles && data && (
        <TilesDialog
          data={data}
          selected={tiles}
          onClose={() => setEditingTiles(false)}
          onSave={(next) => {
            setTiles(next)
            localStorage.setItem(STORE, JSON.stringify(next))
            setEditingTiles(false)
          }}
        />
      )}
    </section>
  )
}

function Lists({ data, onItem }: { data: Wealth; onItem: (item: WealthItem) => void }) {
  const depots = [...data.depotList].sort((a, b) => b.value - a.value)
  // R110: the account whose missing balance is entered
  const [asked, setAsked] = useState<number | null>(null)
  const askedAccount = (useAccounts().data ?? []).flatMap((group) => group.accounts).find((a) => a.id === asked)
  return (
    <section>
      <div className="w-group-h">
        <span>Konten</span>
        <span className="num">{formatEuro(data.accounts)}</span>
      </div>
      <ul className="w-list">
        {data.accountList.map((a) => (
          <li key={a.id}>
            <a className="w-item" href={ROUTES.accounts}>
              <span className="w-ico">
                <WealthIcon name="bank" />
              </span>
              <span className="main">
                <span className="t">{a.name}</span>
                <span className="m">{ROLE_LABELS[a.role]}</span>
              </span>
              <span className="r num">
                <strong>{formatEuro(a.balance)}</strong>
              </span>
            </a>
          </li>
        ))}
        {(data.accountsWithoutBalance ?? []).map((a) => (
          <li key={a.id}>
            <button type="button" className="w-item" onClick={() => setAsked(a.id)}>
              <span className="w-ico">
                <WealthIcon name="bank" />
              </span>
              <span className="main">
                <span className="t">{a.name}</span>
                <span className="m">{ROLE_LABELS[a.role]}</span>
              </span>
              <span className="r">
                <span className="missing-balance">Kontostand fehlt</span>
              </span>
            </button>
          </li>
        ))}
      </ul>
      {askedAccount && <AccountDialog account={askedAccount} askBalance onClose={() => setAsked(null)} />}

      {depots.length > 0 && (
        <>
          <div className="w-group-h">
            <span>Depots</span>
            <span className="num">{formatEuro(data.depots)}</span>
          </div>
          <ul className="w-list">
            {depots.map((d) => (
              <li key={d.accountId}>
                <a className="w-item" href={`${ROUTES.depots}`}>
                  <span className="w-ico">
                    <WealthIcon name="etf" />
                  </span>
                  <span className="main">
                    <span className="t">{d.name}</span>
                    <span className="m">
                      {depotContent(d)}
                    </span>
                  </span>
                  <span className="r num">
                    <strong>{formatEuro(d.value)}</strong>
                    {withoutPrice([d]) ? (
                      <span className="hint">Kurs fehlt</span>
                    ) : (
                      <span className={toneClass(d.performance)} style={{ fontSize: '.87rem' }}>
                        {formatSigned(d.performance)}
                      </span>
                    )}
                  </span>
                </a>
              </li>
            ))}
          </ul>
        </>
      )}

      {data.realAssetList.length > 0 && (
        <>
          <div className="w-group-h">
            <span>Sachwerte</span>
            <span className="num">{formatEuro(data.realAssets)}</span>
          </div>
          <ul className="w-list">
            {data.realAssetList.map((r) => (
              <li key={r.id}>
                <button type="button" className="w-item" onClick={() => onItem(r)}>
                  <span className="w-ico">
                    <WealthIcon name={r.itemClass === 'VEHICLE' ? 'car' : 'house'} />
                  </span>
                  <span className="main">
                    <span className="t">{r.name}</span>
                    <span className="m">geschätzt{r.valueDate ? ` · Stand ${formatDate(r.valueDate)}` : ''}</span>
                  </span>
                  <span className="r num">
                    <strong>{formatEuro(r.value)}</strong>
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </>
      )}

      {data.debtList.length > 0 && (
        <>
          <div className="w-group-h">
            <span>Schulden</span>
            <span className="num">−{formatEuro(data.debts)}</span>
          </div>
          <ul className="w-list">
            {data.debtList.map((d) => (
              <li key={d.id}>
                <button type="button" className="w-item" onClick={() => onItem(d)}>
                  <span className="w-ico">
                    <WealthIcon name="debt" />
                  </span>
                  <span className="main">
                    <span className="t">{d.name}</span>
                    <span className="m">
                      Restschuld{d.valueDate ? ` · Stand ${formatDate(d.valueDate)}` : ''}
                      {d.linkedItemName ? ` · gehört zu ${d.linkedItemName}` : ''}
                    </span>
                  </span>
                  <span className="r num">
                    <strong className="neg">−{formatEuro(d.value)}</strong>
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  )
}

const MAX_TILES = 6

/** As in the mockup: up to six tiles in a chosen order; Nettovermögen always comes first. */
function TilesDialog({
  data,
  selected,
  onClose,
  onSave,
}: {
  data: Wealth
  selected: TileKey[]
  onClose: () => void
  onSave: (tiles: TileKey[]) => void
}) {
  const total = useWealthLevel() === 'TOTAL'
  const [sel, setSel] = useState<TileKey[]>(selected)
  const keys = [...sel, ...(Object.keys(TILES) as TileKey[]).filter((k) => !sel.includes(k))]

  function move(key: TileKey, delta: number) {
    const i = sel.indexOf(key)
    const next = [...sel]
    ;[next[i], next[i + delta]] = [next[i + delta], next[i]]
    setSel(next)
  }

  return (
    <Dialog title="Kacheln anpassen" onClose={onClose}>
      <div className="booking-form">
        <div>
          {keys.map((k) => {
            const on = sel.includes(k)
            const i = sel.indexOf(k)
            const note = TILES[k].note(data)
            return (
              <div key={k} className={on ? 'w-tl-row' : 'w-tl-row off'}>
                <input
                  type="checkbox"
                  checked={on}
                  disabled={!on && sel.length >= MAX_TILES}
                  aria-label={`${labelOf(k, total)} zeigen`}
                  onChange={(e) => setSel(e.target.checked ? [...sel, k] : sel.filter((x) => x !== k))}
                />
                <span className="w-tl-name">
                  <strong>{labelOf(k, total)}</strong>
                  <br />
                  <span className="hint">{typeof note === 'string' ? note : k === 'inv' && !total ? SINCE.trim() : ''}</span>
                </span>
                {on ? (
                  <>
                    <button type="button" className="w-x" disabled={i === 0} aria-label={`${labelOf(k, total)} nach vorn`} onClick={() => move(k, -1)}>
                      ↑
                    </button>
                    <button
                      type="button"
                      className="w-x"
                      disabled={i === sel.length - 1}
                      aria-label={`${labelOf(k, total)} nach hinten`}
                      onClick={() => move(k, 1)}
                    >
                      ↓
                    </button>
                  </>
                ) : (
                  <>
                    <span />
                    <span />
                  </>
                )}
              </div>
            )
          })}
        </div>
        <div className="dialog-actions">
          <button type="button" onClick={() => setSel(DEFAULT_TILES)}>
            Zurücksetzen
          </button>
          <div className="dialog-buttons">
            <button type="button" className="primary" onClick={() => onSave(sel)}>
              Speichern
            </button>
          </div>
        </div>
      </div>
    </Dialog>
  )
}
