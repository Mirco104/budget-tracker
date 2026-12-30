import { keepPreviousData, type QueryClient, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'
import type { AccountRole, RhythmUnit, WealthLevel } from './types'

// Section 28: the wealth part (R55 to R57, R60, R61, R68)

export type AssetClass = 'ETF' | 'STOCK' | 'FUND' | 'BOND' | 'CRYPTO' | 'COMMODITY' | 'PRIVATE_EQUITY' | 'OTHER'
export type SriSource = 'KID' | 'OWN'
export type PriceMode = 'AUTO' | 'MANUAL'
export type TradeKind = 'HOLDING' | 'BUY' | 'SELL'
export type WealthItemKind = 'REAL' | 'DEBT'
export type WealthItemClass = 'PROPERTY' | 'VEHICLE' | 'OTHER' | 'LOAN'

/** Decision 127: the units of an asset in one depot. */
export interface DepotUnits {
  depotAccountId: number
  depotName: string
  units: number
}

/**
 * R60: an asset today, in one depot (on the depot pages) or over all its depots (depotAccountId null, the asset list);
 * without a price the cost counts as value (priceMissing).
 */
export interface Position {
  id: number
  name: string
  isin: string | null
  symbol: string | null
  assetClass: AssetClass
  /** Null without a risk class (decision 141). */
  sri: number | null
  kidSri: number | null
  sriSource: SriSource
  priceMode: PriceMode
  depotAccountId: number | null
  depotName: string | null
  units: number
  cost: number
  averagePrice: number | null
  price: number | null
  priceDate: string | null
  value: number
  priceMissing: boolean
  performance: number
  returnRate: number | null
  realized: number
  /** R59: the income bookings that belong to the asset. */
  income: number
  /** Decision 127: the depots the asset has trades in. */
  depots: DepotUnits[]
}

export interface PriceLine {
  id: number
  date: string
  price: number
}

export interface TradeLine {
  id: number
  date: string
  kind: TradeKind
  units: number
  price: number
  amount: number
  fee: number
  transactionId: number | null
  /** Decision 127: the depot of the trade. */
  depotAccountId: number
  depotName: string
  /** The account of the money side and whether the trade created that booking (R57). */
  accountId: number | null
  moneyCreated: boolean
}

/** Decision 128: a price of the chart; history names the source of a past price (e.g. Kraken), else null. */
export interface QuoteLine {
  date: string
  price: number
  history: string | null
}

export interface AssetDetail {
  position: Position
  prices: PriceLine[]
  quotes: QuoteLine[]
  trades: TradeLine[]
}

export interface CreateAssetInput {
  name: string
  isin: string | null
  symbol: string | null
  assetClass: AssetClass
  /** Null without a risk class (decision 141). */
  sri: number | null
  sriSource: SriSource
  priceMode: PriceMode
  /** Decision 127: only for a holding (openingUnits). */
  depotAccountId: number | null
  openingUnits: number | null
  openingPrice: number | null
  openingDate: string | null
  price: number | null
  /** Decision 126: the hit chosen in the search of a quote source, for automatic prices. */
  sourceKey: string | null
}

export interface UpdateAssetInput {
  name: string
  isin: string | null
  symbol: string | null
  assetClass: AssetClass
  /** Null without a risk class (decision 141). */
  sri: number | null
  sriSource: SriSource
  priceMode: PriceMode
  sourceKey: string | null
}

export interface WealthValueLine {
  id: number
  date: string
  amount: number
}

/** R68: a real asset or a debt with its last value on or before today. */
export interface WealthItem {
  id: number
  kind: WealthItemKind
  name: string
  itemClass: WealthItemClass
  linkedItemId: number | null
  linkedItemName: string | null
  value: number
  valueDate: string | null
  values: WealthValueLine[]
}

export interface WealthItemInput {
  kind: WealthItemKind
  name: string
  itemClass: WealthItemClass
  linkedItemId: number | null
  value: number
  valueDate: string | null
}

export interface DepotPosition {
  position: Position
  share: number | null
}

export interface Depot {
  accountId: number
  name: string
  cash: number
  value: number
  cost: number
  performance: number
  returnRate: number | null
  priceMissing: boolean
  income: number
  positions: DepotPosition[]
  /** R76, R83: the depot is one value, assets and cash together; then cash is 0 and there are no positions. */
  whole: boolean
}

export interface WealthAccount {
  id: number
  name: string
  role: AccountRole
  balance: number
}

/** R55: net worth = accounts + depots + real assets − debts. */
export interface Wealth {
  date: string
  netWorth: number
  accounts: number
  depots: number
  realAssets: number
  debts: number
  depotsCost: number
  depotsPerformance: number
  depotsReturnRate: number | null
  depotsIncome: number
  accountList: WealthAccount[]
  depotList: Depot[]
  realAssetList: WealthItem[]
  debtList: WealthItem[]
  /** R110: the accounts without a balance; they are in no sum and not in accountList. */
  accountsWithoutBalance?: { id: number; name: string; role: AccountRole }[]
}

function invalidateWealth(queryClient: QueryClient) {
  void queryClient.invalidateQueries({ queryKey: ['assets'] })
  void queryClient.invalidateQueries({ queryKey: ['wealth-items'] })
  // A depot with assets is in use and cannot be deleted on Konten
  void queryClient.invalidateQueries({ queryKey: ['bank-accounts'] })
  return queryClient.invalidateQueries({ queryKey: ['wealth'] })
}

export function useWealth() {
  return useQuery({ queryKey: ['wealth'], queryFn: () => request<Wealth>('/wealth') })
}

export function useAsset(id: number) {
  return useQuery({ queryKey: ['assets', id], queryFn: () => request<AssetDetail>(`/assets/${id}`) })
}

export function useCreateAsset() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: CreateAssetInput) =>
      request<AssetDetail>('/assets', { method: 'POST', body: JSON.stringify(input) }),
    onSuccess: () => invalidateWealth(queryClient),
  })
}

export function useUpdateAsset() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, input }: { id: number; input: UpdateAssetInput }) =>
      request<AssetDetail>(`/assets/${id}`, { method: 'PUT', body: JSON.stringify(input) }),
    onSuccess: () => invalidateWealth(queryClient),
  })
}

/** R56: only an asset without holding can be removed (409). */
export function useDeleteAsset() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => request<unknown>(`/assets/${id}`, { method: 'DELETE' }),
    onSuccess: () => invalidateWealth(queryClient),
  })
}

/** R61: a price by hand; a second one on the same day replaces the first. */
export function useAddPrice() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, date, price }: { id: number; date: string; price: number }) =>
      request<AssetDetail>(`/assets/${id}/prices`, { method: 'POST', body: JSON.stringify({ date, price }) }),
    onSuccess: () => invalidateWealth(queryClient),
  })
}

export function useDeletePrice() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, priceId }: { id: number; priceId: number }) =>
      request<AssetDetail>(`/assets/${id}/prices/${priceId}`, { method: 'DELETE' }),
    onSuccess: () => invalidateWealth(queryClient),
  })
}

export function useDeleteTrade() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, tradeId }: { id: number; tradeId: number }) =>
      request<AssetDetail>(`/assets/${id}/trades/${tradeId}`, { method: 'DELETE' }),
    onSuccess: () => invalidateTrades(queryClient),
  })
}

export function useCreateWealthItem() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: WealthItemInput) =>
      request<WealthItem>('/wealth-items', { method: 'POST', body: JSON.stringify(input) }),
    onSuccess: () => invalidateWealth(queryClient),
  })
}

export function useUpdateWealthItem() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, input }: { id: number; input: Pick<WealthItemInput, 'name' | 'itemClass' | 'linkedItemId'> }) =>
      request<WealthItem>(`/wealth-items/${id}`, { method: 'PUT', body: JSON.stringify(input) }),
    onSuccess: () => invalidateWealth(queryClient),
  })
}

export function useDeleteWealthItem() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => request<unknown>(`/wealth-items/${id}`, { method: 'DELETE' }),
    onSuccess: () => invalidateWealth(queryClient),
  })
}

/** R68: every change of a value is a new value with its date. */
export function useAddWealthValue() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, date, amount }: { id: number; date: string; amount: number }) =>
      request<WealthItem>(`/wealth-items/${id}/values`, { method: 'POST', body: JSON.stringify({ date, amount }) }),
    onSuccess: () => invalidateWealth(queryClient),
  })
}

export function useDeleteWealthValue() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, valueId }: { id: number; valueId: number }) =>
      request<WealthItem>(`/wealth-items/${id}/values/${valueId}`, { method: 'DELETE' }),
    onSuccess: () => invalidateWealth(queryClient),
  })
}

/** Section 28.5: the free quote sources that are on; without one, prices by hand only. */
export interface QuoteSources {
  sources: string[]
  crypto: boolean
  securities: boolean
  /** Decision 128: sources of past prices, e.g. Kraken. */
  history: string[]
}

export function useQuoteSources() {
  return useQuery({ queryKey: ['quote-sources'], queryFn: () => request<QuoteSources>('/quote-sources'), staleTime: Infinity })
}

/** Decision 126: one hit of the search in a quote source, with today's price (null without one). */
export interface QuoteHit {
  key: string
  name: string | null
  symbol: string | null
  price: number | null
}

/** Decision 126: today's price of a hit, the confirmation before an automatic asset is saved. */
export interface QuoteFound {
  source: string
  price: number
  date: string
}

/** R108: an asset of OpenFIGI to choose; code is the typed ISIN, WKN or symbol, for a name the symbol. */
export interface AssetFound {
  name: string
  assetClass: AssetClass | null
  code: string
}

/** R108: null when nothing was asked (204); an answer stays, a failure can be asked again. */
export function useAssetSearch(by: 'code' | 'name', text: string, enabled: boolean) {
  return useQuery({
    queryKey: ['asset-search', by, text],
    queryFn: async () => (await request<AssetFound[] | undefined>(`/identifiers/search?${by}=${encodeURIComponent(text)}`)) ?? null,
    enabled,
    staleTime: Infinity,
    retry: false,
    refetchOnWindowFocus: false,
  })
}

/** Searches only from two characters; the caller waits for a pause in typing. */
export function useQuoteSearch(assetClass: AssetClass, query: string, enabled: boolean) {
  const q = query.trim()
  return useQuery({
    queryKey: ['quote-search', assetClass, q],
    queryFn: () => request<QuoteHit[]>(`/quotes/search?assetClass=${assetClass}&q=${encodeURIComponent(q)}`),
    enabled: enabled && q.length >= 2,
    staleTime: 5 * 60_000,
    retry: false,
  })
}

export function useQuoteLookup(key: string | null) {
  return useQuery({
    queryKey: ['quote-lookup', key],
    queryFn: () => request<QuoteFound>(`/quotes/lookup?key=${encodeURIComponent(key ?? '')}`),
    enabled: key !== null,
    staleTime: 5 * 60_000,
    retry: false,
  })
}

export function useAssets() {
  return useQuery({ queryKey: ['assets'], queryFn: () => request<Position[]>('/assets') })
}

export type TradeEffect = 'SAVING' | 'NEUTRAL' | 'WITHDRAWAL'

export interface TradeMatch {
  id: number
  date: string
  amount: number
  description: string
  accountId: number
  accountName: string
}

/** R57, R58, R70: the money of a planned trade (− for a buy), its effect on Sparen and matching saved bookings. */
export interface TradePreview {
  cash: number
  effect: TradeEffect
  saving: number
  matches: TradeMatch[]
}

export interface TradeInput {
  assetId: number
  /** HOLDING sets units and cost, without money (R72). */
  kind: TradeKind
  /** Decision 127: the depot of the trade. */
  depotAccountId: number
  date: string
  units: number
  price: number
  fee: number
  /** The account of the money side; null with transactionId or for "nicht in der App". */
  accountId: number | null
  /** R70: a saved booking that becomes the money side. */
  transactionId: number | null
}

export function useTradePreview(input: Omit<TradeInput, 'transactionId'> | null) {
  const params = input
    ? new URLSearchParams({
        assetId: String(input.assetId),
        kind: input.kind,
        date: input.date,
        units: String(input.units),
        price: String(input.price),
        fee: String(input.fee),
        depotAccountId: String(input.depotAccountId),
        ...(input.accountId !== null ? { accountId: String(input.accountId) } : {}),
      }).toString()
    : ''
  return useQuery({
    queryKey: ['trade-preview', params],
    queryFn: () => request<TradePreview>(`/security-trades/matches?${params}`),
    enabled: input !== null,
  })
}

function invalidateTrades(queryClient: QueryClient) {
  // The money side is a booking: transactions, dashboard and accounts change with it
  void queryClient.invalidateQueries({ queryKey: ['transactions'] })
  void queryClient.invalidateQueries({ queryKey: ['dashboard'] })
  void queryClient.invalidateQueries({ queryKey: ['accounts'] })
  void queryClient.invalidateQueries({ queryKey: ['trade-preview'] })
  // R79: without its last purchase a run is open again
  void queryClient.invalidateQueries({ queryKey: ['savings-plans'] })
  void queryClient.invalidateQueries({ queryKey: ['pots'] })
  void queryClient.invalidateQueries({ queryKey: ['terms'] })
  return invalidateWealth(queryClient)
}

/** amountMismatch: a saved booking taken as the money side differs by more than 1,00 € (decision 127). */
export interface TradeSaved {
  id: number
  amountMismatch: boolean
}

export function useCreateTrade() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: TradeInput) =>
      request<TradeSaved>('/security-trades', { method: 'POST', body: JSON.stringify(input) }),
    onSuccess: () => invalidateTrades(queryClient),
  })
}

/** Decision 127: every value of a trade can be changed; it keeps its id. */
export function useUpdateTrade() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, input }: { id: number; input: TradeInput }) =>
      request<TradeSaved>(`/security-trades/${id}`, { method: 'PUT', body: JSON.stringify(input) }),
    onSuccess: () => invalidateTrades(queryClient),
  })
}

/** R59: "gehört zu Anlage" of an income booking; null removes it. */
export function useAssignIncome() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ transactionId, assetId }: { transactionId: number; assetId: number | null }) =>
      request<unknown>(`/transactions/${transactionId}/asset`, { method: 'PUT', body: JSON.stringify({ assetId }) }),
    onSuccess: () => invalidateTrades(queryClient),
  })
}

// R62 to R64: allocation of the selection, the saved selection and the history

export type AllocationBy = 'CLASS' | 'ASSET' | 'RISK' | 'PLACE'
export type HistoryPeriod = 'M1' | 'M6' | 'YTD' | 'Y1' | 'Y3' | 'MAX'

export interface AllocationLine {
  key: string
  label: string
  value: number
  share: number | null
  selected: boolean
  /** Only for an account by class and risk: the part of the group it is listed in. */
  role: AccountRole | null
}

export interface AllocationGroup {
  key: string
  label: string
  value: number
  share: number | null
  selected: boolean
  items: AllocationLine[]
}

export interface AllocationData {
  by: AllocationBy
  total: number
  groups: AllocationGroup[]
  /** Decision 133: the selected accounts below zero, which are no slice. */
  notIncluded: { key: string; label: string; value: number }[]
  /** R86: assets without units, which only count in the history; date is the day of the sale. */
  sold: { key: string; label: string; date: string | null }[]
  excluded: string[]
  hasDebts: boolean
}

export interface HistoryPoint {
  date: string
  value: number
  paidIn: number
}

export interface HistoryData {
  period: HistoryPeriod
  subtractDebts: boolean
  points: HistoryPoint[]
  performance: number
  returnRate: number | null
  perYear: number | null
}

export function useAllocation(by: AllocationBy) {
  return useQuery({ queryKey: ['wealth', 'allocation', by], queryFn: () => request<AllocationData>(`/wealth/allocation?by=${by}`) })
}

export function useWealthHistory(period: HistoryPeriod, subtractDebts: boolean) {
  return useQuery({
    queryKey: ['wealth', 'history', period, subtractDebts],
    queryFn: () => request<HistoryData>(`/wealth/history?period=${period}&subtractDebts=${subtractDebts}`),
  })
}

/** R64: the selection holds for history and allocation and is saved per user. */
export function useSelectAllocation() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (excluded: string[]) =>
      request<AllocationData>('/settings/allocation', { method: 'PUT', body: JSON.stringify({ excluded }) }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['wealth'] }),
  })
}

// R72 to R78: the state of the depots on a day

export interface DepotStateHolding {
  assetId: number
  name: string
  assetClass: AssetClass
  priceMode: PriceMode
  units: number
  /** Exact to 12 decimals, so saving it unchanged keeps the cost. */
  averagePrice: number
  price: number | null
}

/** The state of a depot that is not archived at the end of a day, to fill in the dialog. */
export interface DepotState {
  accountId: number
  name: string
  /** The value of the whole depot (R76); null before its first entry. */
  total: number | null
  totalDate: string | null
  cash: number
  stateDate: string | null
  holdings: DepotStateHolding[]
}

/** R78: due while a depot has no state this month; lastDate for "zuletzt am …". */
export interface DepotStates {
  depots: DepotState[]
  due: boolean
  lastDate: string | null
}

export interface HoldingsInput {
  date: string
  depots: {
    accountId: number
    /** Null leaves the balance as it is. */
    cash: number | null
    /** 0 units: no longer in the depot; averagePrice may be null then. */
    holdings: { assetId: number; units: number; averagePrice: number | null; price: number | null }[]
  }[]
  /** R84: switches the precision in the same step. */
  level?: Exclude<WealthLevel, 'TOTAL'>
}

export interface TotalsInput {
  date: string
  depots: { accountId: number; total: number }[]
}

export interface ReconcileInput {
  depots: {
    accountId: number
    /** Null leaves the balance as it is. */
    cash: number | null
    holdings: { assetId: number; units: number }[]
  }[]
}

/**
 * R74, R75: the state at the end of a day, null for today. While another day loads, the one before is shown as a
 * placeholder, so what the user has typed stays in its field.
 */
export function useDepotStates(date: string | null = null) {
  return useQuery({
    queryKey: ['wealth', 'depot-states', date],
    queryFn: () => request<DepotStates>(date === null ? '/depots/state' : `/depots/state?date=${date}`),
    placeholderData: keepPreviousData,
  })
}

function useSaveDepotStates<T>(part: 'holdings' | 'totals' | 'reconcile') {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: T) => request<DepotStates>(`/depots/state/${part}`, { method: 'PUT', body: JSON.stringify(input) }),
    onSuccess: async () => {
      // The holdings can switch the precision, which decides what the pages show and the status of the terms (R79)
      await queryClient.invalidateQueries({ queryKey: ['me'] })
      void queryClient.invalidateQueries({ predicate: (query) => query.queryKey[0] !== 'me' })
    },
  })
}

/** R74: units, average price, price and cash of every depot, all or nothing; again on the same day it replaces. */
export function useSaveHoldings() {
  return useSaveDepotStates<HoldingsInput>('holdings')
}

/** R75: one value per depot, assets and cash together. */
export function useSaveTotals() {
  return useSaveDepotStates<TotalsInput>('totals')
}

/** R77: only what deviates is saved: units as a holding of today with the last average price, cash as a balance. */
export function useReconcileHoldings() {
  return useSaveDepotStates<ReconcileInput>('reconcile')
}

// R65: savings plans with their split and runs, and the one-time investment

export type RunState = 'OPEN' | 'DONE' | 'SKIPPED'

export interface PlanShare {
  assetId: number
  assetName: string
  /** Null without a risk class (decision 141). */
  sri: number | null
  amount: number
  aboutUnits: number | null
}

/** The run of one term (R79). */
export interface PlanRun {
  date: string
  state: RunState
  shares: PlanShare[]
  /** What the depot cash lacks for an open run (R69); null when it is enough. */
  shortfall: number | null
  /** The amount of the booking that moved the money; null without one. */
  transferred: number | null
  /** The money is in a depot of the app. */
  inDepot: boolean
  /** The depot of the Sparrate at the term. */
  depotName: string | null
}

/** A Sparrate of the plan, invested or not (R80). */
export interface SavingRate {
  itemKey: string
  name: string
  accountId: number
  accountName: string
  rate: number
  /** Monthly share of the rate (P2). */
  monthly: number
  rhythmUnit: RhythmUnit | null
  rhythmCount: number | null
  anchorDate: string | null
  /** R80: the later month from which a change of amount, rhythm, day, account or depot counts; null at once. */
  changesFrom: string | null
  /** R80: how the savings plan goes on from the next month, null when nothing changes. */
  next: NextState | null
}

/** R80: a savings plan as it is from a later month on. */
export interface NextState {
  from: string
  name: string
  accountId: number
  accountName: string
  rate: number
  rhythmUnit: RhythmUnit | null
  rhythmCount: number | null
  anchorDate: string | null
  depotAccountId: number | null
  depotName: string | null
  split: PlanShare[]
  open: number
}

export interface SavingsPlan extends SavingRate {
  split: PlanShare[]
  open: number
  runs: PlanRun[]
  /** R69: the depot of the saving item; null without one. */
  depotAccountId: number | null
  depotName: string | null
  nextDate: string | null
  /** R80: the month from which a savings plan runs that has not started yet. */
  startsFrom: string | null
  /** R80: the last month of a savings plan that is only set aside after it. */
  until: string | null
}

export interface SavingsPlanInput {
  name: string
  amount: number
  rhythmUnit: RhythmUnit | null
  rhythmCount: number | null
  anchorDate: string | null
  accountId: number | null
  depotAccountId: number | null
  /** Null leaves the split as it is (R83). */
  shares: { assetId: number; amount: number }[] | null
}

// R81: what is saved in the month; rate = plans + accounts; the reserves stand beside it (R106)

export interface FlowPart {
  assetId: number
  name: string
  monthly: number
}

export interface FlowPlan {
  itemKey: string
  name: string
  monthly: number
  parts: FlowPart[]
  open: number
}

/** R89: a reserve with its monthly rate and its stand today. */
export interface FlowReserve {
  itemKey: string
  name: string
  amount: number
  monthly: number
  saved: number
  nextDue: string | null
  rhythmUnit: RhythmUnit | null
  rhythmCount: number | null
}

/** A Sparrate that stays on an account, with its goal if one is chosen (R106). */
export interface FlowRate {
  itemKey: string
  itemId: number
  name: string
  monthly: number
  goalName: string | null
  fromAccount: string
  /** Null for "nicht in der App". */
  toAccount: string | null
}

export interface SavingsFlow {
  rate: number
  plans: number
  /** What stays on accounts. */
  accounts: number
  reserves: number
  planList: FlowPlan[]
  accountList: FlowRate[]
  reserveList: FlowReserve[]
}

export interface DistributionPart {
  assetId: number
  euro: number | null
  percent: number | null
}

export interface DistributionResult {
  amounts: PlanShare[]
  open: number
}

export function useSavingsPlans() {
  return useQuery({ queryKey: ['savings-plans'], queryFn: () => request<SavingsPlan[]>('/savings-plans') })
}

export function useSavingsFlow() {
  return useQuery({ queryKey: ['savings-plans', 'flow'], queryFn: () => request<SavingsFlow>('/savings-plans/flow') })
}

/** Decision 132: the split and the runs decide the status of the terms; a savings plan is an item of the plan. */
function savingsPlansChanged(queryClient: QueryClient, plans: SavingsPlan[]) {
  queryClient.setQueryData(['savings-plans'], plans)
  void queryClient.invalidateQueries({ queryKey: ['savings-plans', 'flow'] })
  for (const key of ['plan', 'terms', 'dashboard', 'evaluation', 'reserves', 'transactions', 'wealth', 'assets', 'past-terms', 'saving-goals', 'pots']) {
    void queryClient.invalidateQueries({ queryKey: [key] })
  }
}

/** R80: creates a savings plan (itemKey of the Sparrate to invest, null for a new one) or changes one. */
export function useSaveSavingsPlan() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ change, itemKey, input }: { change: boolean; itemKey: string | null; input: SavingsPlanInput }) =>
      change
        ? request<SavingsPlan[]>(`/savings-plans/${itemKey}`, { method: 'PUT', body: JSON.stringify(input) })
        : request<SavingsPlan[]>('/savings-plans', { method: 'POST', body: JSON.stringify({ ...input, itemKey }) }),
    onSuccess: (plans) => savingsPlansChanged(queryClient, plans),
  })
}

/** R80: "Nicht mehr investieren"; the money of the Sparrate goes to the savings account (null: "nicht in der App"). */
export function useRemoveSavingsPlan() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ itemKey, targetAccountId }: { itemKey: string; targetAccountId: number | null }) =>
      request<SavingsPlan[]>(`/savings-plans/${itemKey}${targetAccountId === null ? '' : `?targetAccountId=${targetAccountId}`}`, {
        method: 'DELETE',
      }),
    onSuccess: (plans) => savingsPlansChanged(queryClient, plans),
  })
}

export function useSaveRun() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ itemKey, ...body }: { itemKey: string; date: string; state: 'DONE' | 'SKIPPED'; buys: { assetId: number; units: number }[] }) =>
      request<SavingsPlan[]>(`/savings-plans/${itemKey}/runs`, { method: 'POST', body: JSON.stringify(body) }),
    onSuccess: (plans) => savingsPlansChanged(queryClient, plans),
  })
}

/** F5: opens a skipped run again, by the date of its term; it does not matter where it was skipped. */
export function useUndoSkip() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: { itemKey: string; date: string }) =>
      request<SavingsPlan[]>(`/savings-plans/${input.itemKey}/runs/${input.date}`, { method: 'DELETE' }),
    onSuccess: (plans) => savingsPlansChanged(queryClient, plans),
  })
}

/** R82: the purchases of a one-time investment, all or none. */
export function useBuyDistribution() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: { depotAccountId: number; buys: { assetId: number; amount: number; units: number }[] }) =>
      request<void>('/distribution/buys', { method: 'POST', body: JSON.stringify(input) }),
    onSuccess: () => invalidateTrades(queryClient),
  })
}

export function useDistribution() {
  return useMutation({
    mutationFn: (input: { amount: number; parts: DistributionPart[] }) =>
      request<DistributionResult>('/distribution', { method: 'POST', body: JSON.stringify(input) }),
  })
}

// R66: forecast and goals; the assumptions are a view only

export interface ProjectionItem {
  key: string
  name: string
  real: boolean
  value: number
  suggestion: number
  history: number | null
  capped: boolean
  fallback: boolean
  rate: number
  selected: boolean
  /** What the savings plans put into the asset per month (only to show, R66); null for none. */
  planMonthly: number | null
}

export interface ProjectionYear {
  year: number
  wealth: number
  plan: number
  total: number
  /** Start plus every rate, in the same money as total. */
  paid: number
}

export interface ProjectionInput {
  startWithWealth?: boolean
  items?: { key: string; selected?: boolean; rate?: number | null }[]
  wealthRate?: number | null
  planRate?: number | null
  monthly?: number | null
  years?: number
  todaysMoney?: boolean
  wish?: number | null
  incomePerMonth?: number | null
}

export interface ProjectionData {
  startWithWealth: boolean
  items: ProjectionItem[]
  start: number
  wealthRateSuggestion: number | null
  wealthRate: number | null
  planRateSuggestion: number | null
  planRate: number
  monthlySuggestion: number
  monthly: number
  todaysMoney: boolean
  years: ProjectionYear[]
  wish: number | null
  wishYear: number | null
  incomePerMonth: number | null
  needed: number | null
  neededYear: number | null
}

export function useProjection(input: ProjectionInput) {
  return useQuery({
    queryKey: ['wealth', 'projection', input],
    queryFn: () => request<ProjectionData>('/projection', { method: 'POST', body: JSON.stringify(input) }),
    placeholderData: (previous) => previous,
  })
}

// R67: allowance and exemption orders per year

export interface TaxBank {
  /** Decision 130: the bank entry; bank is its name. */
  bankId: number
  bank: string
  order: number | null
  income: number
  gains: number
  estimate: number
  broker: number | null
  brokerDate: string | null
  used: number
  fromBroker: boolean
  aboveOrder: boolean
}

export interface TaxData {
  year: number
  allowance: number
  banks: TaxBank[]
  orders: number
  aboveAllowance: boolean
  accountsWithoutBank: boolean
}

export interface TaxInput {
  allowance: number
  orders: { bankId: number; amount: number | null; brokerUsed: number | null; brokerDate: string | null }[]
}

export function useTax(year: number) {
  return useQuery({ queryKey: ['tax', year], queryFn: () => request<TaxData>(`/tax/${year}`) })
}

export function useSaveTax(year: number) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (input: TaxInput) => request<TaxData>(`/tax/${year}`, { method: 'PUT', body: JSON.stringify(input) }),
    onSuccess: (data) => queryClient.setQueryData(['tax', year], data),
  })
}
