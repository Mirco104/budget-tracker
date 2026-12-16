import { type QueryClient, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from './client'
import type { AccountRole } from './types'

// Section 28: the wealth part (R55 to R57, R60, R61, R68)

export type AssetClass = 'ETF' | 'STOCK' | 'FUND' | 'BOND' | 'CRYPTO' | 'COMMODITY'
export type SriSource = 'KID' | 'OWN'
export type PriceMode = 'AUTO' | 'MANUAL'
export type TradeKind = 'OPENING' | 'BUY' | 'SELL'
export type WealthItemKind = 'REAL' | 'DEBT'
export type WealthItemClass = 'PROPERTY' | 'VEHICLE' | 'OTHER' | 'LOAN'

/** R60: an asset in its depot today; without a price the cost counts as value (priceMissing). */
export interface Position {
  id: number
  name: string
  isin: string | null
  symbol: string | null
  assetClass: AssetClass
  sri: number
  kidSri: number | null
  sriSource: SriSource
  priceMode: PriceMode
  depotAccountId: number
  depotName: string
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
}

export interface AssetDetail {
  position: Position
  prices: PriceLine[]
  trades: TradeLine[]
}

export interface CreateAssetInput {
  name: string
  isin: string | null
  symbol: string | null
  assetClass: AssetClass
  sri: number
  sriSource: SriSource
  priceMode: PriceMode
  depotAccountId: number
  openingUnits: number | null
  openingPrice: number | null
  openingDate: string | null
  price: number | null
}

export interface UpdateAssetInput {
  name: string
  assetClass: AssetClass
  sri: number
  sriSource: SriSource
  priceMode: PriceMode
  depotAccountId: number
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
  positions: DepotPosition[]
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
  accountList: WealthAccount[]
  depotList: Depot[]
  realAssetList: WealthItem[]
  debtList: WealthItem[]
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
    onSuccess: () => invalidateWealth(queryClient),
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
