import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { request } from './client'
import type { EvaluationBookings, EvaluationData, PlanYearData, SpendingData } from './types'

/** Rückblick and Kategorien from month to month ("YYYY-MM", both included; R43, R44, R46). */
export function fetchEvaluation(from: string, to: string): Promise<EvaluationData> {
  return request<EvaluationData>(`/evaluation?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`)
}

// While another period loads, the last result stays, so the page does not jump.
export function useEvaluation(from: string, to: string, enabled = true) {
  return useQuery({
    queryKey: ['evaluation', 'period', from, to],
    queryFn: () => fetchEvaluation(from, to),
    enabled,
    placeholderData: keepPreviousData,
  })
}

/** Ausgaben (R45); compare is a counted month of the period, null for the current month until today. */
export function fetchSpending(from: string, to: string, compare: string | null): Promise<SpendingData> {
  const query = `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`
  return request<SpendingData>(`/evaluation/spending?${query}${compare ? `&compare=${encodeURIComponent(compare)}` : ''}`)
}

export function useSpending(from: string, to: string, compare: string | null, enabled = true) {
  return useQuery({
    queryKey: ['evaluation', 'spending', from, to, compare],
    queryFn: () => fetchSpending(from, to, compare),
    enabled,
    placeholderData: keepPreviousData,
  })
}

/** The 8 newest bookings of a calculation category in the period (null: without a category) and their number (R46). */
export function fetchCategoryBookings(
  from: string,
  to: string,
  category: number | null,
  kind: 'expense' | 'income',
): Promise<EvaluationBookings> {
  const query = `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}&category=${category ?? 'none'}&kind=${kind}`
  return request<EvaluationBookings>(`/evaluation/bookings?${query}`)
}

export function useCategoryBookings(from: string, to: string, category: number | null, kind: 'expense' | 'income') {
  return useQuery({
    queryKey: ['evaluation', 'bookings', from, to, category, kind],
    queryFn: () => fetchCategoryBookings(from, to, category, kind),
  })
}

/** The plan of the current month per year and the next 12 months (R42). */
export function fetchPlanYear(): Promise<PlanYearData> {
  return request<PlanYearData>('/evaluation/plan')
}

export function usePlanYear() {
  return useQuery({ queryKey: ['evaluation', 'plan'], queryFn: fetchPlanYear })
}
