import { useState } from 'react'
import { errorText } from '../../api/client'
import { useQuoteSources, useWealth, type Depot } from '../../api/wealth'
import { AccountDialog } from '../../components/AccountDialog'
import { AddWealthDialog, NoDepot } from '../../components/wealth/AddWealthDialog'
import { AssetDialog } from '../../components/wealth/AssetDialog'
import { DepotStateDialog } from '../../components/wealth/DepotStateDialog'
import { formatPrice, formatUnits } from '../../components/wealth/labels'
import { assetClassLabel } from '../../components/wealth/labels'
import { SriBadge } from '../../components/wealth/SriBadge'
import { TradeDialog } from '../../components/wealth/TradeDialog'
import { Ring, Tile } from '../../components/wealth/WealthUi'
import { OnceDialog } from '../../components/wealth/OnceDialog'
import { limitSlices, priceNote, seriesColor, toneClass, withoutPrice, type RingSlice } from '../../components/wealth/wealthHelpers'
import { Loading } from '../../components/ui/Loading'
import { PageHeader } from '../../components/ui/PageHeader'
import { formatDate, formatEuro, formatEuroWhole, formatPercent, formatSigned, formatSignedPercent, formatSignedWhole } from '../../format'
import { ROUTES } from '../../router'
import { useWealthLevel } from '../../useWealthLevel'
import { STATE_ACTIONS } from '../../wealthLevels'

const LIMIT = 10
const YEAR = new Date().getFullYear()

/** Section 28: the page Depots with value, cost and performance of all depots and one card per depot (R55, R60), as the precision has it (R83). */
export function DepotsPage() {
  const wealth = useWealth()
  const level = useWealthLevel()
  const [adding, setAdding] = useState(false)
  const [creatingDepot, setCreatingDepot] = useState(false)
  const [trading, setTrading] = useState(false)
  const [once, setOnce] = useState(false)
  const [entering, setEntering] = useState(false)
  const [openAsset, setOpenAsset] = useState<{ id: number; pricing: boolean } | null>(null)
  const data = wealth.data
  const sources = useQuoteSources().data?.sources ?? []
  const depots = data ? [...data.depotList].sort((a, b) => b.value - a.value) : []

  return (
    <section>
      <PageHeader title="Depots">
        <div className="w-head-actions">
          {level !== 'TOTAL' && (
            <button type="button" onClick={() => setOnce(true)}>
              Einmalanlage planen
            </button>
          )}
          <button type="button" onClick={() => setCreatingDepot(true)}>
            + Depot anlegen
          </button>
          <button type="button" onClick={() => setAdding(true)}>
            + Bestehende Vermögenswerte
          </button>
          {level === 'TRADES' ? (
            <button type="button" className="primary" onClick={() => setTrading(true)}>
              + Kauf oder Verkauf
            </button>
          ) : (
            depots.length > 0 && (
              <button type="button" className="primary" onClick={() => setEntering(true)}>
                {STATE_ACTIONS[level]}
              </button>
            )
          )}
        </div>
      </PageHeader>
      {wealth.isPending && <Loading text="Lade Depots …" />}
      {wealth.error && !data && <p className="error">{errorText(wealth.error, 'Die Depots konnten nicht geladen werden.')}</p>}
      {data && depots.length === 0 && <NoDepot />}
      {data && depots.length > 0 && (
        <>
          <div className="w-tiles">
            <Tile
              label="Wert"
              value={formatEuroWhole(data.depots)}
              note={level === 'TOTAL' ? 'mit Guthaben' : priceNote(depots, data.date, sources)}
            />
            {level === 'TOTAL' ? (
              <Tile label="Eingezahlt" value={formatEuroWhole(data.depotsCost)} />
            ) : (
              <Tile label="Eingesetzt" value={formatEuroWhole(data.depotsCost)} note="Einstand, Ø-Kosten" />
            )}
            <Tile
              label={level === 'TOTAL' ? 'Wertentwicklung' : 'Wertentwicklung seit Kauf'}
              value={withoutPrice(depots) ? '–' : <span className={toneClass(data.depotsPerformance)}>{formatSignedWhole(data.depotsPerformance)}</span>}
              note={withoutPrice(depots) ? 'Kurs fehlt' : `Rendite ${formatSignedPercent(data.depotsReturnRate)}`}
            />
            <Tile label={`Erträge ${YEAR}`} value={formatEuroWhole(data.depotsIncome)} note="Dividenden und Zinsen" />
          </div>
          {depots.length > 1 && <AllDepots depots={depots} total={data.depots} />}
          {depots.map((d) => (
            <DepotCard key={d.accountId} depot={d} onOpen={(id, pricing = false) => setOpenAsset({ id, pricing })} />
          ))}
        </>
      )}
      {adding && <AddWealthDialog onClose={() => setAdding(false)} />}
      {creatingDepot && <AccountDialog account={null} initialRole="DEPOT" onClose={() => setCreatingDepot(false)} />}
      {trading && <TradeDialog onClose={() => setTrading(false)} />}
      {once && <OnceDialog onClose={() => setOnce(false)} onDone={() => setOnce(false)} />}
      {entering && <DepotStateDialog level={level} onClose={() => setEntering(false)} onDone={() => setEntering(false)} />}
      {openAsset !== null && <AssetDialog id={openAsset.id} pricing={openAsset.pricing} onClose={() => setOpenAsset(null)} />}
    </section>
  )
}

function AllDepots({ depots, total }: { depots: Depot[]; total: number }) {
  const [active, setActive] = useState<number | null>(null)
  const slices: RingSlice[] = depots.map((d, i) => ({ label: d.name, value: d.value, color: seriesColor(i) }))
  // R76: a depot with a total value has no positions and its cash is inside
  const wholes = depots.filter((d) => d.whole).length
  const cash = wholes === 0 ? ' · ohne Guthaben der Verrechnungskonten' : wholes === depots.length ? ' · mit Guthaben' : ''
  const jump = (d: Depot) => document.getElementById(`depot-${d.accountId}`)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  return (
    <section className="card w-dep">
      <div className="w-row">
        <h2>Alle Depots</h2>
        <span className="hint">{depots.length} Depots{cash}</span>
      </div>
      <div className="w-dep-g">
        <div className="w-dep-c">
          <Ring slices={slices} total={total} label="Alle Depots" sub={`${depots.length} Depots`} shareOf="aller Depots" active={active} size={240} />
        </div>
        <div className="w-scroll">
          <table className="w-table w-desktop">
            <thead>
              <tr>
                <th>Depot</th>
                {wholes < depots.length && <th className="r">Positionen</th>}
                <th className="r">Wert</th>
                <th className="r">Wertentwicklung</th>
              </tr>
            </thead>
            <tbody>
              {depots.map((d, i) => (
                <tr
                  key={d.accountId}
                  className={active === i ? 'click on' : 'click'}
                  tabIndex={0}
                  onMouseEnter={() => setActive(i)}
                  onMouseLeave={() => setActive(null)}
                  onClick={() => jump(d)}
                  onKeyDown={(e) => e.key === 'Enter' && jump(d)}
                >
                  <td>
                    <span className="w-pdot" style={{ background: slices[i].color }} />
                    <strong>{d.name}</strong>
                  </td>
                  {wholes < depots.length && <td className="r num">{d.whole ? '–' : d.positions.length}</td>}
                  <td className="r num">
                    <strong>{formatEuro(d.value)}</strong>
                    <br />
                    <span className="hint">{formatPercent(total > 0 ? (d.value / total) * 100 : 0)}</span>
                  </td>
                  {withoutPrice([d]) ? (
                    <td className="r num">–</td>
                  ) : (
                    <td className={`r num ${toneClass(d.performance)}`}>
                      <strong>{formatSigned(d.performance)}</strong>
                      <br />
                      <span style={{ fontSize: '.87rem' }}>{formatSignedPercent(d.returnRate)}</span>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
          <ul className="w-list w-mobile">
            {depots.map((d, i) => (
              <li key={d.accountId}>
                <button type="button" className="w-item" onClick={() => jump(d)}>
                  <span className="w-pdot" style={{ background: slices[i].color, margin: 0 }} />
                  <span className="main">
                    <span className="t">{d.name}</span>
                    <span className="m">
                      {d.whole ? '' : `${d.positions.length} ${d.positions.length === 1 ? 'Position' : 'Positionen'} · `}
                      {formatPercent(total > 0 ? (d.value / total) * 100 : 0)}
                    </span>
                  </span>
                  <span className="r num">
                    <strong>{formatEuro(d.value)}</strong>
                    {withoutPrice([d]) ? (
                      <span>–</span>
                    ) : (
                      <span className={toneClass(d.performance)} style={{ fontSize: '.87rem' }}>
                        {formatSigned(d.performance)} · {formatSignedPercent(d.returnRate)}
                      </span>
                    )}
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </div>
      </div>
    </section>
  )
}

/** #300: opens the price entry of the asset; the row around it opens the asset. */
function PriceMissing({ onClick }: { onClick: () => void }) {
  return (
    <button
      type="button"
      className="link-button inline"
      onKeyDown={(e) => e.stopPropagation()}
      onClick={(e) => {
        e.stopPropagation()
        onClick()
      }}
    >
      Kurs fehlt
    </button>
  )
}

function DepotCard({ depot, onOpen }: { depot: Depot; onOpen: (id: number, pricing?: boolean) => void }) {
  const [all, setAll] = useState(false)
  const [active, setActive] = useState<number | null>(null)
  const positions = [...depot.positions].sort((a, b) => b.position.value - a.position.value)
  const shown = positions.length > LIMIT && !all ? positions.slice(0, LIMIT) : positions
  const slices = limitSlices(
    positions.map((p, i) => ({ label: p.position.name, value: p.position.value, color: seriesColor(i) })),
    'Positionen',
    all ? positions.length : LIMIT,
  )
  const share = (value: number) => formatPercent(depot.value > 0 ? (value / depot.value) * 100 : 0)
  const more = positions.length > LIMIT && (
    <button type="button" className="mini" onClick={() => setAll(!all)}>
      {all ? 'Weniger zeigen' : `Alle ${positions.length} Positionen zeigen`}
    </button>
  )

  return (
    <section className="card w-dep" id={`depot-${depot.accountId}`}>
      <div className="w-row">
        <h2>{depot.name}</h2>
        <span className="num" style={{ textAlign: 'right' }}>
          <strong style={{ fontSize: '1.2rem' }}>{formatEuro(depot.value)}</strong>
          <br />
          {withoutPrice([depot]) ? (
            <span className="hint">Wertentwicklung –</span>
          ) : (
            <>
              <span className="hint">Wertentwicklung</span> <span className={toneClass(depot.performance)}>{formatSigned(depot.performance)}</span> ·{' '}
              <span className="hint">Rendite</span> <span className={toneClass(depot.returnRate)}>{formatSignedPercent(depot.returnRate)}</span>
            </>
          )}
        </span>
      </div>
      {depot.whole ? null : positions.length === 0 ? (
        <p className="hint">Noch keine Anlage.</p>
      ) : (
        <div className={all ? 'w-dep-g stacked' : 'w-dep-g'}>
          <div className="w-dep-c">
            <Ring
              slices={slices}
              total={depot.value}
              label="Depotwert"
              sub={`${positions.length} ${positions.length === 1 ? 'Position' : 'Positionen'}`}
              shareOf="des Depots"
              active={active}
              onActive={setActive}
              size={240}
            />
          </div>
          <div className="w-scroll">
            <table className="w-table w-desktop">
              <thead>
                <tr>
                  <th>Anlage</th>
                  <th>Risiko</th>
                  <th className="r">Kurs</th>
                  <th className="r">Wert</th>
                  <th className="r">Wertentwicklung</th>
                </tr>
              </thead>
              <tbody>
                {shown.map(({ position: p }, i) => (
                  <tr
                    key={p.id}
                    className={active === i ? 'click on' : 'click'}
                    tabIndex={0}
                    onMouseEnter={() => setActive(i)}
                    onMouseLeave={() => setActive(null)}
                    onClick={() => onOpen(p.id)}
                    onKeyDown={(e) => e.key === 'Enter' && onOpen(p.id)}
                  >
                    <td>
                      <span className="w-pdot" style={{ background: seriesColor(i) }} />
                      <strong>{p.name}</strong>
                      <br />
                      <span className="hint" style={{ marginLeft: 18 }}>
                        {assetClassLabel(p.assetClass)}
                      </span>
                    </td>
                    <td className="num">
                      <SriBadge sri={p.sri} own={p.sriSource === 'OWN'} />
                    </td>
                    <td className="r num">
                      {formatPrice(p.price)}
                      <br />
                      <span className="hint">
                        {formatUnits(p.units)} Stück ·{' '}
                        {p.priceMissing ? (
                          <PriceMissing onClick={() => onOpen(p.id, true)} />
                        ) : (
                          <span className={p.priceMode === 'MANUAL' ? 'neg' : undefined}>
                            {p.priceMode === 'MANUAL' && 'von Hand '}
                            {p.priceDate && formatDate(p.priceDate).slice(0, 6)}
                          </span>
                        )}
                      </span>
                    </td>
                    <td className="r num">
                      <strong>{formatEuro(p.value)}</strong>
                      <br />
                      <span className="hint">
                        {/* R60: without a price the cost counts */}
                        {p.priceMissing && 'Einstand · '}
                        {share(p.value)}
                      </span>
                    </td>
                    {p.priceMissing ? (
                      <td className="r num">–</td>
                    ) : (
                      <td className={`r num ${toneClass(p.performance)}`}>
                        <strong>{formatSigned(p.performance)}</strong>
                        <br />
                        <span style={{ fontSize: '.87rem' }}>{formatSignedPercent(p.returnRate)}</span>
                      </td>
                    )}
                  </tr>
                ))}
                {more && (
                  <tr>
                    <td colSpan={5} style={{ textAlign: 'center' }}>
                      {more}
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
            <ul className="w-list w-mobile">
              {shown.map(({ position: p }, i) => (
                <li key={p.id} className={p.priceMissing ? 'w-price-missing' : undefined}>
                  <button type="button" className="w-item" onClick={() => onOpen(p.id)}>
                    <span className="w-pdot" style={{ background: seriesColor(i), margin: 0 }} />
                    <span className="main">
                      <span className="t">{p.name}</span>
                      <span className="m">
                        {p.sri !== null && `SRI ${p.sri} · `}
                        {formatUnits(p.units)} Stück · {share(p.value)}
                      </span>
                    </span>
                    <span className="r num">
                      <strong>{formatEuro(p.value)}</strong>
                      {p.priceMissing ? (
                        <span className="hint">Einstand</span>
                      ) : (
                        <span className={toneClass(p.performance)} style={{ fontSize: '.87rem' }}>
                          {formatSigned(p.performance)} · {formatSignedPercent(p.returnRate)}
                        </span>
                      )}
                    </span>
                  </button>
                  {p.priceMissing && (
                    <div className="num">
                      Wertentwicklung – · <PriceMissing onClick={() => onOpen(p.id, true)} />
                    </div>
                  )}
                </li>
              ))}
            </ul>
            {more && <div className="w-mobile" style={{ marginTop: 8 }}>{more}</div>}
          </div>
        </div>
      )}
      <div className="w-dep-foot">
        {/* R76: the total value includes the cash */}
        {!depot.whole && (
          <span className="hint">
            Guthaben {depot.name}: <strong style={{ color: 'var(--ink)' }}>{formatEuro(depot.cash)}</strong> · zählt zu Konten, nicht zum Depotwert
          </span>
        )}
        <a className="w-btn" href={ROUTES.accounts}>
          Konto bearbeiten
        </a>
      </div>
    </section>
  )
}
