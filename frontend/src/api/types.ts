// Mirrors of the backend DTOs (Java records). Money and ratios arrive as JSON numbers.

export interface Category {
  id: number
  name: string
  /** Icon key from the fixed list (US28); the frontend draws unknown keys as "tag". */
  icon: string
  /** Archived categories are hidden in forms and planning (US10). */
  archived: boolean
  /** The category has entries and all of them are positive (R24). */
  incomeOnly: boolean
  /** R32: the parent category, null for a top-level category. */
  parentId: number | null
  /** R32: "Parent › Child", for a top-level category its name. */
  path: string
}

/** Without an icon the category gets "tag" (US28). */
export interface CategoryInput {
  name: string
  icon?: string
  /** R32: without an icon a subcategory takes the icon of its parent. */
  parentId?: number | null
}

/** Rename and archive (US10); categories have no own order (decision 38). Without an icon it stays (US28). */
export interface CategoryUpdate {
  name: string
  archived: boolean
  icon?: string
  /** R32: null makes it a top-level category, so send the current parent when it stays. */
  parentId: number | null
}

/**
 * A booking (P1: only real bookings, planned items are not listed). amount is signed: positive is income, negative is
 * expense. A transfer between own accounts (R27) has no category and counts nowhere.
 */
export interface Transaction {
  id: number
  amount: number
  description: string
  date: string
  categoryId: number | null
  categoryName: string | null
  /** The bank account the entry is booked on (R26). */
  accountId: number
  accountName: string
  transfer: boolean
  /** P1, R59: counts in income and expenses; no transfer and no income on a savings or depot account. */
  counted: boolean
  /** R2, R32: the category whose net the booking belongs to, the parent of a subcategory; null without one (R37). */
  calculationCategoryId: number | null
  /** Entered by the app from the plan (P6). */
  auto: boolean
  /** Created by a bank import, also after it was edited (decision 75). */
  imported?: boolean
  /** An expense that fulfils a term of a planned item (P5). */
  fix: boolean
  /** R90, R91: the reserve or the saving goal an expense is paid from, or a transfer is for. */
  reserveItemKey?: string | null
  savingGoalId?: number | null
  /** R90: what pays the expense and how much of it. */
  paidFrom?: { kind: PotKind; name: string; amount: number } | null
  /** R91: what a transfer is for. */
  purpose?: { kind: PotKind; name: string } | null
  /** P1: the kind Sparen. */
  saving?: boolean
  /** 27f3: the other side of a transfer pair. */
  transferPeerId?: number | null
  transferPeerAccountName?: string | null
  /** Ticket #238: the other side of a transfer (the pair of 27f3 or the counterpart of an import), opened from the dialog. */
  counterpart?: TransferCounterpart | null
  /** Ticket #238: the other side of an imported transfer as the bank names it, for a transfer without counterpart. */
  counterparty?: string | null
  counterpartyIban?: string | null
  /** R49: the saving amount of the whole transfer with sign (Entsparen negative), null when it does not count. */
  savingAmount?: number | null
  /** Section 28 (R59, R70): the asset the booking belongs to and, for the money side of a trade, its units. */
  assetId?: number | null
  assetName?: string | null
  units?: number | null
}

export interface TransferCounterpart {
  id: number
  date: string
  amount: number
  accountName: string
  accountId?: number
}

/** A term of a planned item: the id of the item version and the planned date (P5). */
export interface TermRef {
  itemId: number
  date: string
}

export interface TransactionInput {
  amount: number
  description: string
  date: string
  /** Missing exactly for a transfer (R27). */
  categoryId?: number
  /** Without it the default account (R26). */
  accountId?: number
  transfer?: boolean
  /** Only when created: the term of a planned item the booking fulfils (P5, P7). */
  replaces?: TermRef
  /** R90 "Bezahlt aus" of an expense, R91 "Für" of a transfer: a reserve or a saving goal. */
  reserveItemKey?: string | null
  savingGoalId?: number | null
  /** P1: the kind Sparen, a transfer to a savings or depot account without category. */
  saving?: boolean
  /** 27f3: for a transfer the target account; both bookings are made. */
  targetAccountId?: number
  /** 27f4: takes an expense that fulfils the term of a rare item out of its reserve (decision 60). */
  noReserve?: boolean
  /** E31: with saving, true is Entsparen; without it the accounts decide. */
  withdrawal?: boolean
}

/** Section 30: the two kinds of money set aside. */
export type PotKind = 'GOAL' | 'RESERVE'

/** A saving goal (R98). */
export interface SavingGoal {
  id: number
  name: string
  targetAmount: number | null
  targetDate: string | null
  /** Where the money lies; null for "nicht in der App". */
  accountId: number | null
  accountName: string | null
  /** "Heute reserviert" (R99), at most what the account has for it (R102). */
  reserved: number
}

export interface SavingGoalInput {
  name: string
  targetAmount: number | null
  targetDate: string | null
  accountId: number | null
  reserved: number
}

/** R102: what the values of the window "Sparziel" leave; free and most null without a limit. */
export interface SavingGoalPreview {
  /** What stays free on the account at the end of the month; negative when it is too much. */
  free: number | null
  most: number | null
  neededMonthly: number | null
  reached: boolean
}

/** R90, R91: what an expense can be paid from and a transfer can be for; also reserves and goals without money. */
export interface PotChoices {
  /** Open terms of planned expenses; reserve is the stand of their reserve, null without one. */
  terms: { itemId: number; itemKey: string; date: string; name: string; amount: number; reserve: number | null }[]
  reserves: { itemKey: string; name: string; available: number; monthly: number; accountId: number | null }[]
  goals: { id: number; name: string; available: number; accountId: number | null }[]
}

/** An open term in the forecast (R100); amount without sign, otherAccount the other side of a transfer. */
export interface ForecastTerm {
  itemId: number | null
  date: string
  dueDate: string
  name: string
  amount: number
  otherAccount: string | null
  tickable: boolean
  /** A booking of a later day; itemId and date name the term it fulfils. */
  booked: boolean
}

/** A saving goal in the forecast; amount at the end of the month (R101, R102). */
export interface ForecastGoal {
  id: number
  name: string
  amount: number
  targetAmount: number | null
  targetDate: string | null
  neededMonthly: number | null
  reached: boolean
}

/** What is left of a budget; itemIds are its planned items (R115). */
export interface ForecastBudget {
  name: string
  planned: number
  open: number
  itemIds: number[]
}

export interface ForecastReserve {
  itemKey: string
  name: string
  amount: number
  payment: number
  nextDue: string | null
}

/** R100 to R103: an account today and at the end of the month. */
export interface ForecastAccount {
  id: number
  name: string
  role: AccountRole
  /** Null without a balance from the bank (R110). */
  balance: number | null
  /** Null without a balance and for a depot. */
  forecast: {
    incoming: { amount: number; terms: ForecastTerm[] }
    outgoing: { amount: number; terms: ForecastTerm[] }
    budgets: { amount: number; list: ForecastBudget[] }
    monthEnd: number
    reserves: { amount: number; list: ForecastReserve[] }
    /** The sum of its saving goals. */
    goals: number
    /** Negative when money is missing. */
    free: number
    shortage: { from: string; lowest: number; limit: number } | null
  } | null
  goals: ForecastGoal[]
}

export interface AccountForecast {
  month: string
  /** accounts are the ones counted, missing the ones without a balance (R110). */
  total: {
    today: number
    monthEnd: number
    free: number
    accounts: number
    missing: number
    /** R115: what lies between today and the end of the month. */
    incoming: number
    outgoing: number
    budgets: number
    reserves: number
    goals: number
  }
  accounts: ForecastAccount[]
  /** Goals whose money is "nicht in der App". */
  outside: ForecastGoal[]
}

/**
 * P8: the reserve pot of a rare item in a month. balance is what is in it before the payment, fromPot what it pays,
 * shortfall what is missing and counts into the budget.
 */
export interface ReservePot {
  itemId: number
  name: string
  categoryId: number
  amount: number
  monthly: number
  balance: number
  due: boolean
  nextDue: string | null
  paid: number
  fromPot: number
  shortfall: number
  /** Spacing of the item in months (P8). */
  months: number
}

/** Rhythm of a planned item (section 19.3): unit and count; no unit means "ohne festen Termin". */
export type RhythmUnit = 'WEEK' | 'MONTH'

/** How a term becomes a booking (decision 51). */
export type EntryMode = 'AUTO' | 'TICK' | 'MANUAL'

/** Group of a planned item (P4). */
export type PlanGroup = 'INCOME' | 'FIXED' | 'BUDGET' | 'SAVING'

/**
 * One version of a planned item. amount is the real amount per payment with its sign (saving negative);
 * monthlyShare its monthly share without sign (P2). validFrom/validTo are months ("YYYY-MM"); validTo null = open.
 */
export interface PlannedItem {
  id: number
  itemKey: string
  name: string
  amount: number
  saving: boolean
  categoryId: number | null
  /** R32: the path of the category ("Parent › Child"). */
  categoryName: string | null
  /** R32: the category the item counts in, the parent for a subcategory. */
  planCategoryId: number | null
  accountId: number
  accountName: string
  rhythmUnit: RhythmUnit | null
  rhythmCount: number | null
  anchorDate: string | null
  entryMode: EntryMode
  workdaysOnly: boolean
  validFrom: string
  validTo: string | null
  group: PlanGroup
  monthlyShare: number
  savingGoalId?: number | null
  savingGoalName?: string | null
  /** P8: the savings account of the reserve pot; null for a calculated pot. */
  reserveAccountId?: number | null
  /** R52: how a rare expense item sets its share aside; null for other items. */
  reserveMode?: ReserveMode | null
  /** R69: the savings or depot account of a saving item ("Auf Konto"); null for "nicht in der App". */
  targetAccountId?: number | null
  targetAccountName?: string | null
}

/** Create or change a planned item; validFrom is the month from which the item or the change applies. */
export interface PlannedItemInput {
  name: string
  amount: number
  saving?: boolean
  categoryId?: number | null
  accountId?: number
  rhythmUnit: RhythmUnit | null
  rhythmCount: number | null
  anchorDate: string | null
  entryMode?: EntryMode
  workdaysOnly?: boolean
  validFrom: string
  savingGoalId?: number | null
  /** R69: the savings or depot account of a saving item ("Auf Konto"); null for "nicht in der App". */
  targetAccountId?: number | null
}

/** Status of a term (P5); TRANSFERRED: transferred for a savings plan, but not bought with yet (decision 132). */
export type TermStatus = 'EXPECTED' | 'FULFILLED' | 'MISSED' | 'SKIPPED' | 'TRANSFERRED'

/**
 * A term of a planned item: date is the planned date (with itemId the key for tick-off and skip), dueDate the date
 * after the working-day shift. transactionId is the booking that fulfils it; linked when ticked off or entered.
 * open: its money is not booked yet; bookedAmount: the amount of its booking; targetAccountId: where the transfer arrives (R69), else null; inDepot: the booked money is in a depot of the app; run: the run of a savings plan with a split, else null (decision 132).
 */
export interface Term {
  itemId: number
  itemKey: string
  name: string
  date: string
  dueDate: string
  amount: number
  categoryId: number | null
  categoryName: string | null
  accountId: number
  entryMode: EntryMode
  group: PlanGroup
  status: TermStatus
  transactionId: number | null
  linked: boolean
  open: boolean
  bookedAmount: number | null
  targetAccountId: number | null
  inDepot: boolean
  run: 'OPEN' | 'DONE' | 'SKIPPED' | null
  /** The goal of a Sparrate, null without one (R98). */
  savingGoalId?: number | null
}

/** Sum of the items of one category in one group. */
export interface PlanCategoryTotal {
  group: PlanGroup
  categoryId: number
  categoryName: string
  total: number
}

/**
 * The plan of a month (P2–P4, P9). Sums are monthly shares without sign; unplanned is negative when overplanned.
 * averageIncome and minimumIncome are only for orientation (R23).
 */
export interface Plan {
  month: string
  income: number
  fixed: number
  budgets: number
  saving: number
  unplanned: number
  /** Percent with one decimal, null without planned income (P9). */
  savingRate: number | null
  planTotal: number
  averageIncome: number | null
  minimumIncome: number | null
  averageMonths: number
  /** 27f4: the months of the average, null without one */
  averageFrom?: string | null
  averageTo?: string | null
  categories: PlanCategoryTotal[]
  items: PlannedItem[]
}

/**
 * difference is the deviation from the plan (target - actual); target is the plan of the category (P3).
 * recurring is the part of the expenses that fulfils a term ("fix", P5), oneOff the rest ("variabel").
 */
export interface Totals {
  target: number
  actual: number
  difference: number
  recurring: number
  oneOff: number
}

/** actual is the expense of the category (positive). */
export interface CategoryLine {
  /** R37: null for the row "Ohne Kategorie" */
  id: number | null
  name: string
  target: number | null
  actual: number
  difference: number | null
}

/** actual is the net of the category (positive). */
export interface IncomeLine {
  /** R37: null for the row "Ohne Kategorie" */
  id: number | null
  name: string
  actual: number
}

export interface DashboardData {
  month: string
  /** The month compared with today (R7). */
  monthState: 'PAST' | 'CURRENT' | 'FUTURE'
  incomeTotal: number
  /**
   * Ø income and Ø expenses of the months before (R23) from averageIncomeFrom to averageIncomeTo;
   * null when no month counts.
   */
  averageIncome: number | null
  /** Minimum income Emin(M) of the same months (R23, decision 36). */
  minimumIncome: number | null
  averageExpenses: number | null
  averageIncomeMonths: number
  averageIncomeFrom: string | null
  averageIncomeTo: string | null
  /** R92: actual splits into what the budget pays and what saving goals and reserves pay; oneOffFromBudget is the first of oneOff. */
  expenses: Totals & { fromBudget: number; fromSetAside: number; oneOffFromBudget: number }
  /** Ø income minus the target total (R4); negative when over-planned, null without Ø income. */
  unplanned: number | null
  /** "Nicht verplant" or "Überplant"; null without Ø income. */
  unplannedLabel: string | null
  /** The same with the minimum income as base (R4, decision 36). */
  unplannedMinimum: number | null
  unplannedMinimumLabel: string | null
  surplus: number
  categories: CategoryLine[]
  income: IncomeLine[]
  /** P9: planned saving of the month (monthly shares) and the saving rate in percent. */
  saving: {
    planned: number
    rate: number | null
    /** R92: Gespart, with a line per saving goal, savings plan and "Ohne Ziel". */
    actual: number
    lines: { name: string; amount: number }[]
    /** R92: set aside for reserves, not part of actual. */
    reserves: number
  } | null
  /** P5: terms of the month without a booking yet and their sum with sign. */
  expected: { count: number; total: number } | null
  /** P8: the totals of the budget lines with the reserve pots; null when no pot or saving payment changes them. */
  budget?: Totals | null
  /** P8: the reserve pots of the rare items valid in the month. */
  reserves?: ReservePot[]
}

/** A bank account (R26); used means that entries are booked on it, so it can only be archived. */
/** R52: IN_APP (stays on the item's account), ACCOUNT (transferred to reserveAccountId) or NONE. */
export type ReserveMode = 'IN_APP' | 'ACCOUNT' | 'NONE'

export interface BankAccount {
  id: number
  name: string
  iban: string | null
  defaultAccount: boolean
  archived: boolean
  used: boolean
  /** Concept 3.4: only Alltag counts in income and expenses (P1). */
  role?: AccountRole
  /** R67, decision 130: the bank of the account, for the exemption order; bank is its name. */
  bankId?: number | null
  bank?: string | null
  /** R113: null goes by the kind of the account. */
  icon?: AccountIconName | null
}

export type AccountRole = 'EVERYDAY' | 'SAVINGS' | 'DEPOT'

/** R113: the icon chosen for an account. */
export type AccountIconName = 'CARD' | 'SAFE' | 'HOME' | 'CASH' | 'BANK' | 'CHART'

/** One account on the page Konten: app balance today (P11) and the last balance from the bank. */
/** P12: the lower limit of an account: none, 0 € or an own amount. */
export type LowerLimitMode = 'OFF' | 'ZERO' | 'CUSTOM'

export interface AccountLine {
  id: number
  name: string
  iban: string | null
  role: AccountRole
  defaultAccount: boolean
  archived: boolean
  balance: number
  statementDate: string | null
  statementAmount: number | null
  /** P12 (27h): the lower limit; lowerLimit is its amount (null without one), belowLimit whether the balance is below */
  lowerLimitMode: LowerLimitMode
  lowerLimit: number | null
  belowLimit: boolean
  /** R67, decision 130: the bank of the account, for the exemption order; bank is its name. */
  bankId?: number | null
  bank?: string | null
  /** R113: null goes by the kind of the account. */
  icon?: AccountIconName | null
  /** R110: nobody entered a balance; then balance is only the sum of the bookings and is not shown. Never for a depot. */
  balanceMissing?: boolean
}

export interface AccountGroup {
  role: AccountRole
  total: number
  accounts: AccountLine[]
}

/** P11: the app balance on the day of the bank balance and the difference (not booked). */
/** Ticket #135: one balance from the bank with the app balance on its day and the difference (P11). */
export interface BalanceLine {
  id: number
  date: string
  amount: number
  appBalance: number
  difference: number
}

export interface ReconcileResult {
  appBalance: number
  bankBalance: number
  difference: number
  /** Review 23.11.2026: the account had no earlier balance, so this one is its start */
  start: boolean
}

export interface BankAccountInput {
  name: string
  iban?: string | null
  /** 27f3: Alltag without it */
  role?: AccountRole
  /** Decision 130: optional, one of the user's banks */
  bankId?: number | null
  /** The name of a bank to create with the account; an existing one in another spelling is chosen */
  newBank?: string
  /** R113: null goes by the kind of the account. */
  icon?: AccountIconName | null
}

/** defaultAccount true makes this the default account; the previous one becomes a normal account. */
export interface BankAccountUpdate {
  name: string
  iban: string | null
  archived: boolean
  defaultAccount: boolean
  role?: AccountRole
  /** Decision 130: one of the user's banks; null or missing means none. */
  bankId?: number | null
  /** As in BankAccountInput */
  newBank?: string
  /** R113: null goes by the kind of the account. */
  icon?: AccountIconName | null
}

export interface FieldError {
  field: string
  message: string
}

export interface ProblemDetail {
  title?: string
  status?: number
  detail?: string
  errors?: FieldError[]
  /** US45: "confirm-required" when a session from the device token must confirm first */
  code?: string
  /** Decision 127: on a 409 the id of what is already there, e.g. the asset with the same ISIN */
  existingId?: number
}

/** US45: a device that stays signed in; instants are ISO strings. current is this device. */
export interface Device {
  id: number
  label: string
  createdAt: string
  lastUsedAt: string
  expiresAt: string
  current: boolean
}

/** A rare expense in the reserve pot. amount is the cost (positive); nextDate is its next term. */
export interface ReserveLine {
  itemId: number
  description: string
  categoryName: string
  amount: number
  rhythmUnit: RhythmUnit
  rhythmCount: number
  nextDate: string
  /** R89: false for one the user pays at once; then nothing is set aside for it. */
  reserve: boolean
  /** To put aside each month. */
  monthly: number
  /** What its reserve really has (R89). */
  saved: number
  /** Monthly rates still to put aside until it is due; 0 in the month it is due (decision 37). */
  ratesLeft: number
}

/** A booked expense (kind SINGLE, id) or a term of a planned item (kind PLANNED, itemId). amount is positive. */
export interface ForecastEntry {
  kind: 'SINGLE' | 'PLANNED'
  id: number | null
  itemId: number | null
  description: string
  date: string
  amount: number
  /** An occurrence of a rare expense, paid from the reserve pot (decision 37). */
  fromReserves: boolean
}

export interface ForecastMonth {
  month: string
  total: number
  /** The part of total paid from the reserve pot (decision 37). */
  fromReserves: number
  entries: ForecastEntry[]
}

/** Income or expenses of a category in a past month, positive, with its icon (US28). */
export interface CategoryAmount {
  /** R37: null for the bookings without a category ("Ohne Kategorie") */
  id: number | null
  name: string
  icon: string | null
  amount: number
}

/** A past month: income, expenses and surplus (income - expenses, may be negative), with the amounts per category. */
export interface HistoryMonth {
  month: string
  income: number
  expenses: number
  surplus: number
  incomeCategories: CategoryAmount[]
  expenseCategories: CategoryAmount[]
}

/** Look back from month to month (R14). from and to are the requested period. */
export interface HistoryData {
  from: string
  to: string
  /** Months counted, from the first entry on; history lists exactly these. */
  months: number
  /** null when no month counts. */
  averageIncome: number | null
  averageExpenses: number | null
  averageSurplus: number | null
  total: { income: number; expenses: number; surplus: number } | null
  history: HistoryMonth[]
  /** R34: each category over the counted months, the largest sum first. */
  incomeByCategory: CategoryTotal[]
  expensesByCategory: CategoryTotal[]
}

/** A category over the counted months of the look back (R34): sum, average over all months, months with an amount. */
export interface CategoryTotal {
  /** R37: null for the bookings without a category ("Ohne Kategorie") */
  id: number | null
  name: string
  icon: string | null
  total: number
  average: number
  monthsWithAmount: number
}

/** Outlook from the current month on (R14, decision 29). */
export interface ReserveData {
  month: string
  monthlyReserve: number
  reserveBalance: number
  /** R42: the sum of the amounts of the reserve items. */
  reserveTotal: number
  reserves: ReserveLine[]
  /** The month and the following 11 months. */
  forecast: ForecastMonth[]
}

/** SYSTEM_ADMIN is the admin created on the first start; nobody can demote it (US25). */
export type Role = 'USER' | 'ADMIN' | 'SYSTEM_ADMIN'

/** The signed-in user (US14). */
export interface Me {
  id: number
  email: string
  displayName: string
  role: Role
  /** R35: 1 Nur Plan, 2 Kontostand, 3 Buchungen, 4 Buchungen mit Kategorien */
  istStage: IstStage
  /** US40: the setup wizard was finished or put off */
  setupDone: boolean
  /** R71: how precisely the user follows the wealth */
  wealthLevel: WealthLevel
  /** R85: the setup of the wealth part was finished or put off */
  wealthSetupDone: boolean
}

/** R71: one value per depot, units and average price per asset, or every buy and sale. */
export type WealthLevel = 'TOTAL' | 'HOLDINGS' | 'TRADES'

export type IstStage = 1 | 2 | 3 | 4

/** R38: a budget suggestion of the setup wizard; categoryId for an own category, else bankCategory. */
export interface BudgetSuggestion {
  name: string
  categoryId: number | null
  bankCategory: string | null
  average: number
  proposal: number
  months: number
}

/** One account in the user overview (US25); instants as ISO strings, lastLoginAt null without a sign-in. */
export interface UserSummary {
  id: number
  email: string
  displayName: string
  role: Role
  createdAt: string
  lastLoginAt: string | null
}

/** US16 */
export interface ChangeEmailInput {
  email: string
  password: string
}

export interface LoginInput {
  email: string
  password: string
  /** US45: stay signed in on this device */
  remember?: boolean
}

/** US15: the link the admin passes on; expiresAt is an ISO instant. */
export interface Invitation {
  link: string
  expiresAt: string
}

/** US36: a link that sets a new password, usable once until expiresAt. */
export interface PasswordResetLink {
  link: string
  expiresAt: string
}

export interface AcceptInvitationInput {
  email: string
  displayName: string
  password: string
}

/** US16 */
export interface ChangePasswordInput {
  currentPassword: string
  newPassword: string
}

/** US44: a passkey of the signed-in user; createdAt and lastUsedAt are ISO instants. */
export interface Passkey {
  id: number
  label: string
  createdAt: string
  lastUsedAt: string | null
}

// --- Auswertung per stage (R41 to R46, spec section 26) ---

/** Ø per month (R43); savingRate in percent with one decimal, null without income. */
export interface EvaluationAverages {
  income: number
  expenses: number
  fixed: number
  variable: number
  saving: number
  /** R92: set aside for reserves minus what reserves and saving goals paid, with sign. */
  setAside: number
  rest: number
  savingRate: number | null
}

/** The months before the period; changes in whole percent, null when not defined, 0 means "gleich". */
export interface EvaluationComparison {
  months: number
  averages: EvaluationAverages
  changes: { income: number | null; expenses: number | null; rest: number | null }
}

export interface EvaluationMonth {
  month: string
  income: number
  expenses: number
  fixed: number
  variable: number
  saving: number
  setAside: number
  rest: number
  /** E22: sum of the accounts with a balance from the bank at the end of the month (null without one). */
  balance: number | null
  /** E22: sum of their gaps between the end of this month and of the next (null without a gap). */
  balanceGap: number | null
}

/** Plan und Ist of one area (R43). */
export interface PlanArea {
  plan: number
  actual: number
  monthsInPlan: number
  /** Months that count for monthsInPlan; income and saving only those with a plan (0: nothing planned). */
  ratedMonths: number
  missed: boolean
  difference: number
}

/** E22: an account at the end of a counted month; entered marks a balance from the bank dated in the month. */
export interface EvaluationAccountMonth {
  month: string
  balance: number | null
  entered: boolean
  gap: number | null
}

/**
 * E22 (R43): start, end and change are null without a balance from the bank (the account does not count); checks is
 * the number of pairs of balances in the period, gaps and gapTotal (without sign) the check. holdings:
 * a depot with a balance on the day of a Bestand, whose purchases are not booked (decision 153).
 */
export interface EvaluationAccount {
  id: number
  name: string
  start: number | null
  end: number | null
  change: number | null
  statements: number
  checks: number
  gaps: number
  gapTotal: number | null
  holdings: boolean
  months: EvaluationAccountMonth[]
}

export interface EvaluationFlow {
  name: string
  average: number
  /** R117: the sum over the counted months. */
  total: number
}

export interface EvaluationCategoryMonth {
  month: string
  amount: number
  variable: number | null
  budget: number | null
}

/** A calculation category (R34, R46); id null for the bookings without a category. */
export interface EvaluationCategory {
  id: number | null
  name: string
  icon: string | null
  total: number
  average: number
  monthsWithAmount: number
  averageFixed: number | null
  averageVariable: number | null
  change: number | null
  budgetMonths: number | null
  monthsWithBudget: number | null
  averageBudget: number | null
  months: EvaluationCategoryMonth[]
}

export type InsightType =
  | 'SAVING_RATE'
  | 'FIXED_SHARE'
  | 'MOST_EXPENSIVE_MONTH'
  | 'FIXED_INCREASE'
  | 'VARIABLE_VS_BUDGETS'
  | 'LARGEST_EXPENSE'
  | 'TOP_COUNTERPARTY'
  | 'SMALL_AMOUNTS'
  | 'BIGGEST_CHANGE'
  | 'BUDGET_MISSED_MOST'

/** A card of "Gut zu wissen" (R44); which fields are set depends on the type. */
export interface Insight {
  type: InsightType
  label: string | null
  amount: number | null
  amount2: number | null
  share: number | null
  count: number | null
  count2: number | null
  month: string | null
  month2: string | null
  date: string | null
  names: string[]
}

export interface EvaluationData {
  from: string
  to: string
  /** The counted months (from the first booking on, R14). */
  months: number
  requestedMonths: number
  averages: EvaluationAverages | null
  /** R117: the same figures as sums over the counted months. */
  totals: EvaluationAverages | null
  previous: EvaluationComparison | null
  history: EvaluationMonth[]
  plan: { income: PlanArea; fixed: PlanArea; variable: PlanArea; saving: PlanArea } | null
  accounts: EvaluationAccount[]
  flows: { income: EvaluationFlow[]; fixed: EvaluationFlow[]; variable: EvaluationFlow[] }
  income: EvaluationCategory[]
  expenses: EvaluationCategory[]
  insights: Insight[]
}

export interface SpendingExpense {
  id: number
  date: string
  amount: number
  counterparty: string
  categoryName: string | null
}

export interface SpendingCounterparty {
  name: string
  count: number
  total: number
  averagePerMonth: number | null
  categoryName: string | null
}

/** Ausgaben (R45); weekdays 1 = Monday to 7 = Sunday. */
export interface SpendingData {
  months: number
  count: number
  perMonth: number
  total: number
  average: number | null
  median: number | null
  weekdays: { day: number; total: number; share: number | null }[]
  topWeekday: number | null
  shareUntil15: number | null
  counterparties: SpendingCounterparty[]
  largest: SpendingExpense[]
  smallCount: number
  smallTotal: number
  course: {
    month: string
    running: boolean
    budgets: number | null
    days: { day: number; average: number | null; compare: number | null }[]
  }
}

export interface EvaluationBooking {
  id: number
  date: string
  description: string | null
  counterparty: string | null
  amount: number
  fix: boolean
}

export interface EvaluationBookings {
  count: number
  bookings: EvaluationBooking[]
}

/** The Plan of the Auswertung (R42). */
export interface PlanYearData {
  month: string
  income: number
  fixedShare: number | null
  budgetShare: number | null
  budgetCount: number
  monthly: number
  yearly: number
  categories: {
    id: number
    name: string
    icon: string | null
    monthly: number
    yearly: number
    share: number | null
    items: {
      id: number
      name: string
      amount: number
      rhythmUnit: RhythmUnit | null
      rhythmCount: number | null
      monthly: number
      yearly: number
    }[]
  }[]
  forecast: { month: string; plannedIncome: number; plannedOut: number }[]
}
