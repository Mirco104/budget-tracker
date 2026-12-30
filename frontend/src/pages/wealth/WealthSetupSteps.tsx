import { useState, type ReactNode } from 'react'
import { useChangeWealthLevel } from '../../api/account'
import { useAccounts } from '../../api/accounts'
import { useBankAccounts } from '../../api/bankAccounts'
import { useSavingGoals } from '../../api/goals'
import { errorText } from '../../api/client'
import type { AccountLine, WealthLevel } from '../../api/types'
import { useSavingsFlow, useSavingsPlans, type DepotState, type SavingsPlan, type TaxData, type Wealth, type WealthItem } from '../../api/wealth'
import { AccountDialog } from '../../components/AccountDialog'
import { ErrorMessage } from '../../components/ui/ErrorMessage'
import { Loading } from '../../components/ui/Loading'
import { AddWealthDialog, NoDepot } from '../../components/wealth/AddWealthDialog'
import { HoldingsDialog } from '../../components/wealth/HoldingsDialog'
import { formatPrice, formatUnits, itemClassLabel } from '../../components/wealth/labels'
import { goalHint, nextLabel, rateLater } from '../../components/wealth/savingLabels'
import { SriBadge } from '../../components/wealth/SriBadge'
import { SavingsPlanDialog } from '../../components/wealth/SavingsPlanDialog'
import { useGoalRates } from '../../components/wealth/useGoalRates'
import type { SetupTax, SetupTotals } from '../../components/wealth/useSetupInput'
import { MissingBalances } from '../../components/MissingBalances'
import type { SetupBalances } from '../../components/useSetupBalances'
import { WealthItemDialog } from '../../components/wealth/WealthItemDialog'
import { WealthLevelChoice } from '../../components/wealth/WealthLevelChoice'
import { formatAmount, formatEuro, formatMonth } from '../../format'
import { STATE_ACTIONS, WEALTH_LEVELS, wealthLevelName } from '../../wealthLevels'

// The steps of the setup of the wealth part (R85). Each one shows and changes the real data with the parts of the pages.

/** One line of a step: name, a hint below it, an amount and what can be done. */
function Row({ name, hint, amount, children }: { name: ReactNode; hint?: ReactNode; amount?: ReactNode; children?: ReactNode }) {
  return (
    <li>
      <span className="main">
        <strong>{name}</strong>
        {hint && <span className="hint">{hint}</span>}
      </span>
      {amount !== undefined && <b className="num">{amount}</b>}
      {children}
    </li>
  )
}

function ChangeButton({ name, label = 'Ändern', onClick }: { name: string; label?: string; onClick: () => void }) {
  return (
    <button type="button" className="mini" aria-label={`${name} ${label.toLowerCase()}`} onClick={onClick}>
      {label}
    </button>
  )
}

/** In the setup the choice switches at once, the next steps ask for the state (R84). */
export function LevelStep({ level }: { level: WealthLevel }) {
  const change = useChangeWealthLevel()
  return (
    <>
      <WealthLevelChoice value={level} disabled={change.isPending} onChange={(to) => change.mutate(to)} />
      <ErrorMessage>{change.isError && errorText(change.error, 'Die Genauigkeit konnte nicht gespeichert werden.')}</ErrorMessage>
    </>
  )
}

export function DepotsStep({ depots, totals, balances, asked }: {
  depots: DepotState[]
  totals: SetupTotals | null
  balances: SetupBalances
  /** R110: the accounts whose balance is asked for */
  asked: AccountLine[]
}) {
  const accounts = (useAccounts().data ?? []).flatMap((group) => group.accounts)
  // Null is a new depot
  const [editing, setEditing] = useState<AccountLine | null | undefined>()
  const others = asked.filter((a) => a.role !== 'DEPOT')
  const depotCard = (
    <section className="card">
      {depots.length === 0 ? (
        <p className="hint">Noch kein Depot.</p>
      ) : (
        <ul className="w-saving-list">
          {depots.map((depot) => {
            const account = accounts.find((a) => a.id === depot.accountId)
            return (
              <Row
                key={depot.accountId}
                name={depot.name}
                hint={
                  <>
                    {account?.bank}
                    {totals === null && !asked.some((a) => a.id === depot.accountId) && (
                      <>
                        {account?.bank && ' · '}Guthaben {formatEuro(depot.cash)}
                      </>
                    )}
                  </>
                }
              >
                {totals && (
                  <label className="field w-setup-total">
                    Gesamtwert mit Guthaben
                    <input inputMode="decimal" placeholder="0,00" aria-label={`Gesamtwert mit Guthaben ${depot.name}`} {...totals.field(depot)} />
                  </label>
                )}
                {account && asked.includes(account) && (
                  <label className="field w-setup-total">
                    Guthaben heute
                    <input {...balances.field(account)} aria-label={`Guthaben heute ${depot.name}`} placeholder={formatAmount(depot.cash)} />
                  </label>
                )}
                {account && <ChangeButton name={depot.name} onClick={() => setEditing(account)} />}
              </Row>
            )
          })}
        </ul>
      )}
      <button type="button" onClick={() => setEditing(null)}>
        + Depot anlegen
      </button>
      {editing !== undefined && (
        <AccountDialog key={editing?.id ?? 'new'} account={editing} initialRole="DEPOT" onClose={() => setEditing(undefined)} />
      )}
    </section>
  )
  return (
    <>
      {depotCard}
      {others.length > 0 && (
        <section className="card" aria-label="Kontostand fehlt">
          <h2>Kontostand fehlt</h2>
          <ul className="w-saving-list">
            {others.map((account) => (
              <Row key={account.id} name={account.name} hint={account.bank}>
                <label className="field w-setup-total">
                  Kontostand heute
                  <input {...balances.field(account)} />
                </label>
              </Row>
            ))}
          </ul>
        </section>
      )}
    </>
  )
}

export function AssetsStep({ depots, wealth }: { depots: DepotState[]; wealth: Wealth }) {
  const [entering, setEntering] = useState<DepotState | null>(null)
  // With a holding the dialog changes it
  const action = (depot: DepotState) => (depot.holdings.length > 0 ? 'Bestand ändern' : STATE_ACTIONS.HOLDINGS)
  if (depots.length === 0) {
    return <NoDepot />
  }
  return (
    <>
      {depots.map((depot) => {
        const value = wealth.depotList.find((d) => d.accountId === depot.accountId)
        const positionOf = (assetId: number) => value?.positions.find((p) => p.position.id === assetId)?.position
        return (
          <section key={depot.accountId} className="card" aria-label={depot.name}>
            <div className="w-row">
              <h2>{depot.name}</h2>
              {depot.holdings.length > 0 && value && <b className="num">{formatEuro(value.value)}</b>}
            </div>
            {depot.holdings.length > 0 && (
              <ul className="w-saving-list">
                {depot.holdings.map((h) => {
                  const position = positionOf(h.assetId)
                  return (
                    <Row
                      key={h.assetId}
                      name={
                        <>
                          {h.name} {position && <SriBadge sri={position.sri} />}
                        </>
                      }
                      hint={`${formatUnits(h.units)} Stück · Ø ${formatPrice(h.averagePrice)}`}
                      amount={position && formatEuro(position.value)}
                    />
                  )
                })}
              </ul>
            )}
            <button type="button" aria-label={`${action(depot)}: ${depot.name}`} onClick={() => setEntering(depot)}>
              {action(depot)}
            </button>
          </section>
        )
      })}
      {entering !== null && (
        <HoldingsDialog accountId={entering.accountId} title={action(entering)} onClose={() => setEntering(null)} onDone={() => setEntering(null)} />
      )}
    </>
  )
}

export function ThingsStep({ wealth }: { wealth: Wealth }) {
  const [adding, setAdding] = useState<'real' | 'debt' | null>(null)
  const [editing, setEditing] = useState<WealthItem | null>(null)
  const list = (title: string, items: WealthItem[], add: string, kind: 'real' | 'debt') => (
    <section className="card">
      <h2>{title}</h2>
      {items.length > 0 && (
        <ul className="w-saving-list">
          {items.map((item) => (
            <Row
              key={item.id}
              name={item.name}
              hint={itemClassLabel(item.itemClass)}
              amount={kind === 'debt' ? <span className="neg">{formatEuro(-item.value)}</span> : formatEuro(item.value)}
            >
              <ChangeButton name={item.name} onClick={() => setEditing(item)} />
            </Row>
          ))}
        </ul>
      )}
      <button type="button" onClick={() => setAdding(kind)}>
        {add}
      </button>
    </section>
  )
  return (
    <>
      {list('Sachwerte', wealth.realAssetList, '+ Sachwert', 'real')}
      {list('Schulden', wealth.debtList, '+ Schuld', 'debt')}
      {adding !== null && <AddWealthDialog initial={adding} onClose={() => setAdding(null)} />}
      {editing !== null && <WealthItemDialog item={editing} onClose={() => setEditing(null)} />}
    </>
  )
}

function planHint(plan: SavingsPlan, level: WealthLevel): string {
  if (level === 'TOTAL') {
    return `in ${plan.depotName ?? plan.accountName}`
  }
  return plan.split.map((s) => `${s.assetName} ${formatEuro(s.amount)}`).join(' · ') || 'noch keiner Anlage zugeteilt'
}

export function PlansStep({ level }: { level: WealthLevel }) {
  const plans = useSavingsPlans()
  const goals = useSavingGoals()
  const rates = useGoalRates()
  const [open, setOpen] = useState<{ plan?: SavingsPlan } | null>(null)
  const error = plans.error ?? goals.error
  if (error) {
    return <p className="error">{errorText(error, 'Die Sparpläne konnten nicht geladen werden.')}</p>
  }
  if (!plans.data || !goals.data || !rates) {
    return <Loading text="Lade Sparpläne …" />
  }
  const aside = goals.data.filter((g) => g.rate !== null)
  return (
    <section className="card">
      {plans.data.length + aside.length === 0 ? (
        <p className="hint">Noch keine Sparrate im Plan.</p>
      ) : (
        <ul className="w-saving-list">
          {plans.data.map((plan) => {
            const next = plan.next === null ? null : nextLabel(plan, plan.next, level !== 'TOTAL')
            return (
              <Row
                key={plan.itemKey}
                name={
                  <>
                    {plan.name} <span className="w-badge blue">Sparplan</span>
                  </>
                }
                hint={
                  <>
                    {planHint(plan, level)}
                    {plan.next !== null && next !== null && ` · ab ${formatMonth(plan.next.from)} ${next}`}
                  </>
                }
                amount={formatEuro(plan.rate)}
              >
                <ChangeButton name={plan.name} onClick={() => setOpen({ plan })} />
              </Row>
            )
          })}
          {aside.map((goal) => (
            <Row key={goal.id} name={goal.name} hint={[goalHint(goal), rateLater(goal)].filter(Boolean).join(' · ')} amount={formatEuro(goal.rate?.amount ?? 0)} />
          ))}
        </ul>
      )}
      <button type="button" onClick={() => setOpen({})}>
        + Sparplan
      </button>
      {open !== null && (
        <SavingsPlanDialog plan={open.plan} rates={rates} onClose={() => setOpen(null)} onDone={() => setOpen(null)} />
      )}
    </section>
  )
}

/** R67: the allowance of one person or of two assessed together; another one set on Steuern stays. */
const ALLOWANCES = [
  { value: 1000, label: '1.000 € · einzeln' },
  { value: 2000, label: '2.000 € · gemeinsam veranlagt' },
]

export function TaxStep({ data, input }: { data: TaxData; input: SetupTax }) {
  const accounts = (useAccounts().data ?? []).flatMap((group) => group.accounts)
  const known = useBankAccounts().data ?? []
  const [editing, setEditing] = useState<AccountLine | null>(null)
  // Decision 130: an order belongs to a bank, so a depot without one asks for it
  const without = accounts.filter((a) => a.role === 'DEPOT' && !a.archived && known.some((k) => k.id === a.id && k.bankId == null))
  const over = input.ordered === null ? 0 : input.ordered - input.allowance
  return (
    <section className="card w-setup-tax">
      <label className="field">
        Pauschbetrag
        <select {...input.allowanceField}>
          {ALLOWANCES.map((a) => (
            <option key={a.value} value={a.value}>
              {a.label}
            </option>
          ))}
          {!ALLOWANCES.some((a) => a.value === data.allowance) && <option value={data.allowance}>{formatEuro(data.allowance)}</option>}
        </select>
      </label>
      {data.banks.length + without.length > 0 && (
        <ul className="w-saving-list">
          {data.banks.map((bank) => (
            <Row key={bank.bankId} name={bank.bank}>
              <input inputMode="decimal" placeholder="0,00" aria-label={`Auftrag ${bank.bank}`} {...input.field(bank)} />
            </Row>
          ))}
          {without.map((account) => (
            <Row key={account.id} name={account.name}>
              <ChangeButton name={account.name} label="Bank wählen" onClick={() => setEditing(account)} />
            </Row>
          ))}
        </ul>
      )}
      {input.ordered !== null && (
        <div className={over > 0 ? 'w-effect out' : 'w-effect neutral'} role="status">
          <b>{over > 0 ? `${formatEuro(over)} zu viel verteilt` : `${formatEuro(input.ordered)} von ${formatEuro(input.allowance)} verteilt`}</b>
        </div>
      )}
      {editing !== null && <AccountDialog account={editing} askBank onClose={() => setEditing(null)} />}
    </section>
  )
}

type DoneTarget = 'genauigkeit' | 'depots' | 'anlagen' | 'sachwerte' | 'sparplaene' | 'freistellungsauftrag'

export function DoneStep({ level, depots, wealth, tax, onChange }: {
  level: WealthLevel
  depots: DepotState[]
  wealth: Wealth
  tax: TaxData
  onChange: (step: DoneTarget) => void
}) {
  const flow = useSavingsFlow().data
  const total = level === 'TOTAL'
  // The depots of the step Depots, without archived ones
  const shown = wealth.depotList.filter((d) => depots.some((s) => s.accountId === d.accountId))
  // The cash of the depots has its own line
  const accounts = wealth.accountList.filter((a) => a.role !== 'DEPOT').reduce((sum, a) => sum + a.balance, 0)
  const line = (name: string, hint: string, amount: string, step: DoneTarget) => (
    <Row name={name} hint={hint} amount={amount}>
      <ChangeButton name={name} onClick={() => onChange(step)} />
    </Row>
  )
  return (
    <>
      <section className="card w-setup-sum">
        <span className="hint">Nettovermögen heute</span>
        <strong className="num">{formatEuro(wealth.netWorth)}</strong>
        <span className="hint">mit {formatEuro(accounts)} auf deinen Konten</span>
        <MissingBalances />
      </section>
      <section className="card">
        <ul className="w-saving-list">
          {line('Genauigkeit', WEALTH_LEVELS.find((l) => l.level === level)?.text ?? '', wealthLevelName(level), 'genauigkeit')}
          {total
            ? line('Depots', String(shown.length), formatEuro(wealth.depots), 'depots')
            : line('Depots', `${shown.length} · Guthaben`, formatEuro(shown.reduce((sum, d) => sum + d.cash, 0)), 'depots')}
          {!total && line('Anlagen', String(shown.reduce((sum, d) => sum + d.positions.length, 0)), formatEuro(wealth.depots), 'anlagen')}
          {line('Sachwerte', String(wealth.realAssetList.length), formatEuro(wealth.realAssets), 'sachwerte')}
          {line('Schulden', String(wealth.debtList.length), formatEuro(wealth.debts === 0 ? 0 : -wealth.debts), 'sachwerte')}
          {flow && line('Sparpläne', `${flow.planList.length} · im Monat`, formatEuro(flow.plans), 'sparplaene')}
          {line('Freistellungsauftrag', `von ${formatEuro(tax.allowance)}`, formatEuro(tax.orders), 'freistellungsauftrag')}
        </ul>
      </section>
    </>
  )
}
