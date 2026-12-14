export type UserStatus = "pending" | "active" | "rejected" | "disabled";

export interface User {
  id: number;
  email: string | null;
  username: string | null;
  first_name: string;
  last_name: string;
  display_name: string;
  has_avatar: boolean;
  avatar_updated_at: string | null;
  status: UserStatus;
  is_global_admin: boolean;
  totp_enabled: boolean;
  date_joined: string;
}


export interface DeviceToken {
  id: number;
  name: string;
  platform: string;
  prefix: string;
  created_at: string;
  last_used_at: string | null;
  revoked_at: string | null;
  is_current: boolean;
}

export type PairingStatus =
  | "pending"
  | "claimed"
  | "approved"
  | "consumed"
  | "rejected"
  | "expired";

export interface DevicePairing {
  id: string;
  status: PairingStatus;
  created_at: string;
  expires_at: string;
  new_device_name: string;
  new_device_platform: string;
  claimed_at: string | null;
  approved_at: string | null;
  consumed_at: string | null;
}

export interface PairingCreated {
  pairing: DevicePairing;
  code: string;
  server_url: string;
  qr_payload: string;
}

export interface McpOperation {
  id: string;
  label: string;
  kind: "read" | "write";
}

export interface McpArea {
  area: string;
  operations: McpOperation[];
}

export interface McpToken {
  id: number;
  name: string;
  prefix: string;
  permissions: Record<string, "read" | "write">;
  created_at: string;
  last_used_at: string | null;
  revoked_at: string | null;
}

export interface McpCreatedToken {
  token: string;
  token_data: McpToken;
}

export interface McpServiceStatus {
  enabled: boolean;
  active_tokens: number;
  control_file?: string;
}

export interface SessionInfo {
  session_cookie_age: number;
  idle_timeout: number;
  other_sessions: number;
}

export interface AuditEvent {
  id: number;
  action: string;
  actor: number | null;
  actor_label: string;
  target: string;
  ip: string | null;
  user_agent: string;
  metadata: Record<string, unknown>;
  created_at: string;
}

export interface TwoFactorStatus {
  enabled: boolean;
  confirmed_at: string | null;
  recovery_codes_remaining: number;
  issuer: string;
  digits: number;
  period: number;
}

export interface TwoFactorSetup {
  secret: string;
  otpauth_uri: string;
  issuer: string;
  digits: number;
  period: number;
}

export type LoginResult =
  | { two_factor_required: true; challenge: string; detail?: string }
  | { user: User; two_factor_required?: false };

export interface SetupStatus {
  setup_required: boolean;
  can_setup: boolean;
  client_is_private: boolean;
  registration_mode: "approval" | "open";
  admin_username: string;
}

export interface RegisterResult {
  pending: boolean;
  detail: string;
}

export interface Settings {
  registration_mode: "approval" | "open";
  setup_completed: boolean;
}

export interface FinanceProfile {
  id: number;
  display_name: string;
  theme: "dark" | "light" | "system";
  created_at: string;
}

export interface SystemRelease {
  version: string;
  tag: string;
  url: string;
  published_at: string | null;
  notes: string;
}

export interface BackupRestoreTest {
  last_run?: string | null;
  last_success?: string | null;
  status?: string;
  error?: string | null;
}

export interface BackupStatus {
  last_run?: string | null;
  last_success?: string | null;
  status?: string;
  offsite?: string;
  last_error?: string | null;
  restore_test?: BackupRestoreTest | null;
  error?: string | null;
}

export interface SystemInfo {
  current_version: string;
  database: "ok" | "unavailable";
  checked_at: string | null;
  latest: SystemRelease | null;
  update_available: boolean;
  error: string | null;
  backup: BackupStatus | null;
}

export type AccountType = "cash" | "checking" | "card" | "other";
export type AccountColor = "green" | "blue" | "plum" | "clay" | "forest";
export type TransactionKind =
  | "opening"
  | "income"
  | "expense"
  | "transfer"
  | "investment_buy"
  | "investment_sell"
  | "investment_dividend"
  | "group_topup"
  | "group_withdrawal"
  | "group_expense"
  | "group_reimbursement"
  | "group_transfer";
export type AutomationKind = "transfer" | "expense";
export type AutomationIntervalUnit = "day" | "week" | "month" | "year";
export type AutomationStatus = "active" | "paused" | "suspended";
export type AutomationExecutionStatus =
  | "pending"
  | "running"
  | "succeeded"
  | "failed"
  | "skipped"
  | "cancelled";

export interface Account {
  id: number;
  name: string;
  type: AccountType;
  type_label: string;
  color?: AccountColor | "";
  initial_balance: string;
  currency: string;
  archived: boolean;
  balance: string;
  /** Ultimo movimento non tecnico che ha coinvolto il conto. */
  last_used_at?: string | null;
  /** Solo nella dashboard: variazione del conto nel periodo scelto. */
  period_balance?: string;
  /** Solo nella dashboard: saldo attuale + salvadanai collegati. */
  total_with_savings?: string;
  created_at: string;
  updated_at: string;
}

export interface SavingsAccount {
  id: number;
  name: string;
  backing_account: number;
  backing_account_name: string;
  balance: string;
  /** Ultimo movimento non tecnico che ha coinvolto il salvadanaio. */
  last_used_at?: string | null;
  created_at: string;
  updated_at: string;
}

export interface Automation {
  id: number;
  kind: AutomationKind;
  kind_label: string;
  savings: number | null;
  savings_name: string | null;
  source_account: number | null;
  source_account_name: string | null;
  amount: string;
  description: string;
  interval_count: number;
  interval_unit: AutomationIntervalUnit;
  interval_unit_label: string;
  interval_label: string;
  anchor_day: number;
  advance_notice_days: number;
  next_run_on: string;
  status: AutomationStatus;
  status_label: string;
  pending_count: number;
  created_at: string;
  updated_at: string;
}

export interface AutomationExecution {
  id: number;
  automation: number | null;
  automation_ref: number;
  automation_name: string;
  kind: AutomationKind;
  description: string;
  scheduled_date: string;
  amount: string;
  source_account: number | null;
  source_account_name: string;
  savings: number | null;
  savings_name: string;
  status: AutomationExecutionStatus;
  status_label: string;
  attempts: number;
  next_retry_at: string | null;
  failure_code: string;
  failure_label: string;
  failure_message: string;
  corrected: boolean;
  transaction: number | null;
  created_at: string;
  updated_at: string;
}

export interface AutomationOutcome {
  rules: number;
  created: number;
  executed: number;
  pending_choice: number;
  retried: number;
  alerts: number;
}

export interface FinanceNotification {
  id: number;
  kind:
    | "automation_pending"
    | "automation_skipped"
    | "automation_suspended"
    | "automation_low_balance";
  kind_label: string;
  message: string;
  automation: number | null;
  execution: number | null;
  read_at: string | null;
  is_read: boolean;
  created_at: string;
}

export interface Line {
  id: number;
  target_type: "account" | "savings";
  account: number | null;
  account_name: string | null;
  savings: number | null;
  savings_name: string | null;
  amount: string;
  role: "principal" | "technical" | "transfer_out" | "transfer_in";
}

export interface Transaction {
  id: number;
  kind: TransactionKind;
  kind_label: string;
  date: string;
  /** Ora del movimento `HH:MM`; assente nei payload dei server 0.8.3. */
  time?: string;
  description: string;
  amount: string;
  automation: number | null;
  automation_name: string | null;
  category: TransactionCategory | null;
  tags: string[];
  lines: Line[];
  investment_operation?: {
    id: number;
    position: number;
    position_name: string;
    kind: string;
    kind_label: string;
  } | null;
  created_at: string;
  updated_at: string;
}

export interface TransactionCategory {
  id: number;
  name: string;
  /** Nome Lucide dell'icona; fallback `tag` se assente. */
  icon?: string;
  is_default: boolean;
}

export interface Category {
  id: number;
  name: string;
  /** Nome Lucide dell'icona; fallback `tag` se assente. */
  icon: string;
  is_preset: boolean;
  is_default: boolean;
}

export interface Tag {
  id: number;
  name: string;
}

export type GroupRole = "permanent_admin" | "admin" | "user";
export type GroupInvitationStatus =
  | "pending"
  | "accepted"
  | "declined"
  | "revoked"
  | "expired";
export type GroupExpenseSource = "personal" | "group";
export type GroupExpenseStatus = "pending" | "approved" | "rejected";
export type GroupShareStatus =
  | "pending"
  | "accepted"
  | "rejected"
  | "contested"
  | "resolved"
  | "cancelled";
export type GroupShareResolution = "accept" | "reduce" | "cancel";
export type GroupCashRequestKind = "withdrawal" | "reimbursement";
export type GroupCashRequestStatus =
  | "pending"
  | "paid"
  | "rejected"
  | "cancelled";

export interface GroupSummary {
  id: number;
  uuid: string;
  name: string;
  created_by: number | null;
  created_by_name: string;
  default_account: { id: number; name: string } | null;
  role: GroupRole | null;
  member_count: number;
  created_at: string;
  updated_at: string;
}

export interface GroupMember {
  id: number;
  user: number;
  username: string;
  display_name: string;
  role: GroupRole;
  role_label: string;
  personal_account: number | null;
  personal_account_name: string | null;
  joined_at: string;
  left_at: string | null;
  is_active: boolean;
}

export interface GroupInvitation {
  id: number;
  group: number;
  group_name: string;
  invited_user: number;
  invited_user_name: string;
  invited_by: number | null;
  invited_by_name: string;
  status: GroupInvitationStatus;
  created_at: string;
  expires_at: string;
  responded_at: string | null;
}

export interface GroupAccount {
  id: number;
  uuid: string;
  name: string;
  type: AccountType;
  type_label: string;
  color: AccountColor | "";
  archived: boolean;
  balance: string;
  has_movements?: boolean;
  created_at: string;
  updated_at: string;
}

export interface GroupBalanceMember {
  member_id: number;
  display_name: string;
  user_id: number;
  owed_to_me: string;
  i_owe: string;
  net: string;
  credit: string;
}

export interface GroupPairwiseBalance {
  debtor_member_id: number;
  payer_member_id: number;
  amount: string;
}

export interface GroupBalanceAccount {
  id: number;
  name: string;
  archived: boolean;
  balance: string;
}

export interface GroupBalances {
  members: GroupBalanceMember[];
  pairwise: GroupPairwiseBalance[];
  accounts: GroupBalanceAccount[];
  total: string;
}

export interface GroupDetail extends GroupSummary {
  members: GroupMember[];
  accounts: GroupAccount[];
  balances: GroupBalances;
}

export interface GroupShare {
  id: number;
  expense: number;
  debtor_member_id: number | null;
  debtor_name: string;
  amount: string;
  settled_amount: string;
  remaining: string;
  status: GroupShareStatus;
  status_label: string;
  response_note: string;
  resolution: GroupShareResolution | "";
  resolved_at: string | null;
  created_at: string;
  responded_at: string | null;
}

export interface GroupExpense {
  id: number;
  source: GroupExpenseSource;
  source_label: string;
  status: GroupExpenseStatus;
  status_label: string;
  amount: string;
  date: string;
  description: string;
  payer_member_id: number | null;
  payer_name: string;
  account_id: number | null;
  account_name: string;
  is_locked: boolean;
  locked_at: string | null;
  created_by: number | null;
  created_by_name: string;
  approved_at: string | null;
  shares: GroupShare[];
  created_at: string;
  updated_at: string;
}

export interface GroupSettlement {
  id: number;
  from_member_id: number | null;
  from_name: string;
  to_member_id: number | null;
  to_name: string;
  amount: string;
  credit_amount: string;
  date: string;
  note: string;
  created_at: string;
}

export interface GroupCashRequest {
  id: number;
  kind: GroupCashRequestKind;
  kind_label: string;
  status: GroupCashRequestStatus;
  status_label: string;
  account_id: number | null;
  member_id: number | null;
  expense_id: number | null;
  amount: string;
  paid_amount: string;
  date: string;
  description: string;
  created_by: number | null;
  approved_at: string | null;
  created_at: string;
}

export interface GroupNotification {
  id: number;
  group: number;
  group_name: string;
  kind: string;
  message: string;
  read_at: string | null;
  is_read: boolean;
  created_at: string;
}

export interface GroupExpenseShareInput {
  member_id: number;
  mode: "fixed" | "percent" | "equal";
  value?: string | null;
}

export interface GroupExpensePayload {
  source: GroupExpenseSource;
  amount: string;
  date: string;
  description?: string;
  account_id?: number | null;
  shares?: GroupExpenseShareInput[];
}

export interface GroupExpenseUpdatePayload {
  amount?: string;
  date?: string;
  description?: string;
  shares?: GroupExpenseShareInput[];
}

export interface GroupSettlementPayload {
  from_member_id: number;
  to_member_id: number;
  amount: string;
  date: string;
  note?: string;
  from_account_id?: number | null;
  to_account_id?: number | null;
}

export interface GroupCashRequestPayload {
  kind: GroupCashRequestKind;
  account_id: number;
  amount: string;
  date: string;
  description?: string;
  expense_id?: number | null;
}

export type TrashType =
  | "movement"
  | "account"
  | "savings"
  | "automation"
  | "position"
  | "operation"
  | "category"
  | "tag";

export interface TrashItem {
  type: TrashType;
  id: number;
  label: string;
  deleted_at: string | null;
  deleted_by: string | null;
}

export interface CategorySuggestion {
  category: TransactionCategory;
  source: "ml" | "history" | "account" | "default";
  /** Confidenza della rete, 0–1; assente sui server precedenti. */
  confidence?: number | null;
  /** True se il profilo ha abbastanza storico per la rete. */
  model_ready?: boolean;
  /** True quando il backend consiglia di applicare la categoria. */
  auto_select?: boolean;
}

export interface MovementDefaults {
  /** Conto dell'ultima spesa pagata da conto, già validato dal server. */
  expense_account: Account | null;
}

export interface Dashboard {
  total_balance: string;
  total_savings: string;
  total_patrimony: string;
  total_investments_cost: string;
  total_investments_value: string;
  total_investments_unrealized: string;
  positions_without_price: number;
  period_investments_realized: string;
  period_dividends: string;
  period_balance: string;
  income_total: string;
  expense_total: string;
  period: { start: string; end: string };
  accounts: Account[];
  savings: SavingsAccount[];
  recent_transactions: Transaction[];
}

export interface SeriesPoint {
  date: string;
  saldo: string;
  patrimonio: string;
}

export interface CategoryTotal {
  id: number;
  name: string;
  total: string;
  /** Nome Lucide dell'icona; fallback `tag` se assente. */
  icon?: string;
}

export interface DashboardSeries {
  buckets: SeriesPoint[];
  by_category: CategoryTotal[];
}

export type InvestmentCategory =
  | "stock"
  | "etf"
  | "bond"
  | "fund"
  | "crypto"
  | "real_estate"
  | "other";
export type InvestmentOperationKind = "opening" | "buy" | "sell" | "dividend";

export interface InvestmentPosition {
  id: number;
  name: string;
  category: InvestmentCategory | "";
  category_label: string;
  identifier: string;
  current_price: string | null;
  price_updated_on: string | null;
  archived: boolean;
  quantity: string;
  average_cost: string;
  cost: string;
  current_value: string | null;
  unrealized_gain: string | null;
  realized_gain: string;
  dividends: string;
  has_price: boolean;
  created_at: string;
  updated_at: string;
}

export interface InvestmentSummary {
  total_cost: string;
  total_value: string;
  total_unrealized: string;
  positions_without_price: number;
  realized_gain: string;
  dividends: string;
}

export interface InvestmentPositionSummary {
  quantity: string;
  average_cost: string;
  cost: string;
  current_value: string | null;
  unrealized_gain: string | null;
  realized_gain: string;
  dividends: string;
  has_price: boolean;
}

export interface InvestmentOperation {
  id: number;
  position: number;
  kind: InvestmentOperationKind;
  kind_label: string;
  date: string;
  quantity: string | null;
  unit_price: string | null;
  gross_amount: string | null;
  commission: string;
  cash_amount: string;
  description: string;
  transaction: number | null;
  account: number | null;
  account_name: string | null;
  cost_removed: string;
  realized_gain: string;
  created_at: string;
  updated_at: string;
}

export interface InvestmentPortfolio {
  investment_account: Account | null;
  investment_savings: SavingsAccount | null;
  summary: InvestmentSummary;
  positions: InvestmentPosition[];
}

export interface InvestmentPositionDetail {
  position: InvestmentPosition;
  summary: InvestmentPositionSummary;
  operations: InvestmentOperation[];
}

export interface InvestmentOpeningPayload {
  date: string;
  quantity?: string;
  unit_price?: string;
  total_cost?: string;
  total_amount?: string;
  description?: string;
}

export interface InvestmentPositionPayload {
  name: string;
  category?: InvestmentCategory | "";
  identifier?: string;
  current_price?: string;
  opening?: InvestmentOpeningPayload;
}

export interface InvestmentPositionUpdatePayload {
  name?: string;
  category?: InvestmentCategory | "";
  identifier?: string;
  current_price?: string | null;
  archived?: boolean;
}

export interface InvestmentOperationPayload {
  kind: InvestmentOperationKind;
  date: string;
  quantity?: string;
  unit_price?: string;
  total_amount?: string;
  commission?: string;
  amount?: string;
  description?: string;
}

export interface TransactionPayload {
  kind: "income" | "expense" | "transfer";
  date: string;
  /** Ora `HH:MM`; se assente il server usa l'ora corrente (compatibilità). */
  time?: string;
  description?: string;
  amount: string;
  account?: number;
  savings?: number;
  from_account?: number;
  to_account?: number;
  from_savings?: number;
  to_savings?: number;
  confirm_coverage?: boolean;
  category_id?: number | null;
  tags?: string[];
  /** DC-035: versione letta (updated_at) per il controllo ottimistico. */
  expected_updated_at?: string;
}

export interface ImportIssue {
  code: string;
  field: string;
  message: string;
}

export interface ImportRow {
  index: number;
  row_number: number;
  date: string;
  /** Ora `HH:MM`; vuota o assente nei file/analisi senza colonna ora. */
  time?: string;
  description: string;
  category: string;
  account: string;
  amount: string;
  kind: "opening" | "income" | "expense" | null;
  errors: ImportIssue[];
  warnings: ImportIssue[];
  not_duplicate: boolean;
}

export interface ImportAccount {
  name: string;
  normalized: string;
  state: "existing" | "new" | "similar";
  similar_to: string | null;
  will_create: boolean;
  rows: number;
  balance_before?: string;
  start_date?: string;
  first_movement?: string | null;
}

export interface ImportFormat {
  delimiter: string;
  date_format: string;
  decimal_separator: string;
  ambiguous: boolean;
}

export interface ImportOverlap {
  account: string;
  movements: number;
  from: string;
  to: string;
}

export interface ImportAnalysis {
  header: string[];
  format: ImportFormat;
  rows: ImportRow[];
  accounts: ImportAccount[];
  overlaps: ImportOverlap[];
  file_errors: ImportIssue[];
  summary: {
    rows_total: number;
    rows_ok: number;
    rows_error: number;
    accounts_to_create: number;
    income_total: string;
    expense_total: string;
    openings_total: string;
    available_total: string;
    covered_by_openings: string;
    net_total: string;
    balances: { name: string; final_balance: string }[];
    can_confirm: boolean;
  };
}

export interface ImportRowInput {
  date: string;
  time?: string;
  description: string;
  category: string;
  account: string;
  amount: string;
  not_duplicate: boolean;
}

export interface ImportResult {
  created_accounts: string[];
  created_transactions: number;
  income_total: string;
  expense_total: string;
  openings_total: string;
  available_total: string;
  covered_by_openings: string;
  net_total: string;
  accounts: { name: string; balance: string }[];
}

export interface ArchiveBalance {
  name: string;
  balance: string;
}

export interface ArchiveAnalysis {
  can_restore: boolean;
  blocked_reason: string | null;
  manifest: {
    schema: number;
    generato_il: string;
    versione_app: string;
    profilo: string;
    valuta: string;
    conto_investimenti_id: number | null;
    conto_investimenti: string;
    conteggi: {
      conti: number;
      salvadanai: number;
      movimenti: number;
      righe: number;
      posizioni: number;
      operazioni_investimenti: number;
    };
  };
  summary: {
    accounts: number;
    savings: number;
    transactions: number;
    lines: number;
    positions: number;
    investment_operations: number;
    from: string | null;
    to: string | null;
    accounts_total: string;
    savings_total: string;
    investments_cost: string;
    investments_value: string;
    patrimony_total: string;
    balances: {
      accounts: ArchiveBalance[];
      savings: ArchiveBalance[];
    };
  };
  warnings: string[];
}

export interface ArchiveRestoreResult {
  accounts: number;
  savings: number;
  transactions: number;
  lines: number;
  positions: number;
  investment_operations: number;
  accounts_total: string;
  savings_total: string;
  investments_cost: string;
  investments_value: string;
  patrimony_total: string;
  balances: {
    accounts: ArchiveBalance[];
    savings: ArchiveBalance[];
  };
}

export class ApiError extends Error {
  status: number;
  code?: string;
  data: unknown;

  constructor(status: number, message: string, data: unknown, code?: string) {
    super(message);
    this.status = status;
    this.data = data;
    this.code = code;
  }
}

/**
 * Messaggio leggibile di un errore qualsiasi: quello dell'API quando c'è,
 * altrimenti quello di un `Error`, altrimenti `fallback`.
 */
export function errorText(
  err: unknown,
  fallback = "Operazione non riuscita.",
): string {
  if (err instanceof ApiError) return err.message;
  if (err instanceof Error) return err.message;
  return fallback;
}

function getCookie(name: string): string | null {
  const match = document.cookie.match(new RegExp(`(^|;\\s*)${name}=([^;]*)`));
  return match ? decodeURIComponent(match[2]) : null;
}

let csrfRequest: Promise<string> | null = null;

function fetchCsrfToken(): Promise<string> {
  if (!csrfRequest) {
    csrfRequest = fetch("/api/auth/csrf/", {
      credentials: "include",
      cache: "no-store",
    })
      .then(() => getCookie("csrftoken") ?? "")
      .finally(() => {
        csrfRequest = null;
      });
  }
  return csrfRequest;
}

/**
 * Token CSRF corrente; più richieste non-GET concorrenti condividono la stessa
 * richiesta al server quando il cookie manca. Con `force` il cookie viene
 * riletto dopo una nuova risposta del server (retry dopo un errore CSRF).
 */
async function ensureCsrf(force = false): Promise<string> {
  if (!force) {
    const token = getCookie("csrftoken");
    if (token) return token;
  }
  return fetchCsrfToken();
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function getApiCode(data: unknown): string | undefined {
  if (!isRecord(data)) return undefined;
  return typeof data.code === "string" ? data.code : undefined;
}

function cleanErrorMessage(value: string): string | null {
  const text = value.replace(/\s+/g, " ").trim();
  if (!text || text.startsWith("<")) return null;
  return text.length > 500 ? `${text.slice(0, 497)}…` : text;
}

function firstError(data: unknown): string | null {
  if (!data || typeof data !== "object") return null;
  for (const value of Object.values(data as Record<string, unknown>)) {
    if (typeof value === "string") {
      const message = cleanErrorMessage(value);
      if (message) return message;
    } else if (Array.isArray(value)) {
      if (typeof value[0] === "string") {
        const message = cleanErrorMessage(value[0]);
        if (message) return message;
      }
    } else if (value && typeof value === "object") {
      const nested = firstError(value);
      if (nested) return nested;
    }
  }
  return null;
}

function fallbackMessage(status: number): string {
  if (status === 401) return "Sessione scaduta. Accedi di nuovo.";
  if (status === 403) return "Operazione non consentita.";
  if (status === 404) return "Risorsa non trovata.";
  if (status === 429) return "Troppe richieste. Riprova tra poco.";
  if (status >= 500) return "Errore del server. Riprova più tardi.";
  return "Operazione non riuscita.";
}

function isHtmlResponse(text: string, contentType: string): boolean {
  return contentType.toLowerCase().includes("text/html") || /^\s*</.test(text);
}

function parseResponseBody(text: string, contentType: string): unknown {
  if (!text) return null;
  const trimmed = text.trim();
  if (!trimmed) return null;
  if (
    contentType.toLowerCase().includes("json") ||
    trimmed.startsWith("{") ||
    trimmed.startsWith("[")
  ) {
    try {
      return JSON.parse(text);
    } catch {
      return null;
    }
  }
  // HTML (CSRF, proxy o errori del server) non deve mai diventare il
  // messaggio mostrato all'utente.
  if (isHtmlResponse(trimmed, contentType)) return null;
  return { detail: trimmed };
}

interface ParsedBody {
  text: string;
  contentType: string;
  data: unknown;
}

async function readBody(response: Response): Promise<ParsedBody> {
  const text = await response.text();
  const contentType = response.headers.get("content-type") ?? "";
  return {
    text,
    contentType,
    data: parseResponseBody(text, contentType),
  };
}

function buildHeaders(options: RequestInit): Headers {
  const headers = new Headers(options.headers);
  headers.set("Accept", "application/json");
  if (
    options.body &&
    !(options.body instanceof FormData) &&
    !headers.has("Content-Type")
  ) {
    headers.set("Content-Type", "application/json");
  }
  return headers;
}

function isCsrfFailure(response: Response, body: ParsedBody): boolean {
  if (response.status !== 403) return false;
  const code = getApiCode(body.data);
  if (code === "csrf_failed" || code === "csrf_invalid") return true;
  if (/csrf/i.test(body.text) || /csrf/i.test(body.contentType)) return true;
  // Django restituisce una pagina HTML 403 quando il token CSRF non è valido.
  if (
    body.contentType.toLowerCase().includes("text/html") ||
    /^\s*</.test(body.text)
  ) {
    return true;
  }
  return false;
}

interface ApiFetchResult {
  response: Response;
  body: ParsedBody | null;
}

async function apiFetch(
  path: string,
  options: RequestInit = {},
  parseSuccessBody = true,
): Promise<ApiFetchResult> {
  const method = (options.method ?? "GET").toUpperCase();
  const unsafe = method !== "GET" && method !== "HEAD";
  let csrfToken = unsafe ? await ensureCsrf() : "";
  let retriedCsrf = false;

  for (;;) {
    const headers = buildHeaders(options);
    if (unsafe && csrfToken) headers.set("X-CSRFToken", csrfToken);

    const response = await fetch(path, {
      ...options,
      method,
      headers,
      credentials: "include",
    });

    if (response.ok) {
      if (!parseSuccessBody) return { response, body: null };
      return { response, body: await readBody(response) };
    }

    const body = await readBody(response);
    if (unsafe && !retriedCsrf && isCsrfFailure(response, body)) {
      retriedCsrf = true;
      try {
        csrfToken = await ensureCsrf(true);
      } catch {
        csrfToken = getCookie("csrftoken") ?? "";
      }
      continue;
    }
    return { response, body };
  }
}

let redirectingToLogin = false;

function isLoginPath(): boolean {
  return (
    typeof window !== "undefined" &&
    window.location.pathname.replace(/\/+$/, "") === "/login"
  );
}

function redirectToLogin(): void {
  if (typeof window === "undefined" || redirectingToLogin || isLoginPath()) {
    return;
  }
  redirectingToLogin = true;
  window.location.assign("/login");
}

/**
 * Controlla la sessione con `/me` per distinguere un 403 da utente anonimo
 * (DRF SessionAuthentication) da un vero 403 di autorizzazione di un utente
 * autenticato.
 */
async function isSessionAnonymous(): Promise<boolean> {
  try {
    const response = await fetch("/api/auth/me/", {
      method: "GET",
      headers: { Accept: "application/json" },
      credentials: "include",
      cache: "no-store",
    });
    if (response.status === 401 || response.status === 403) return true;
    if (!response.ok) return false;
    const data: unknown = await response.json();
    return isRecord(data) && "user" in data && data.user === null;
  } catch {
    return false;
  }
}

async function handleAuthFailure(
  status: number,
  body: ParsedBody | null,
): Promise<void> {
  if (typeof window === "undefined" || isLoginPath()) return;
  const code = getApiCode(body?.data ?? null);
  let failed = false;
  if (status === 401) {
    failed = true;
  } else if (status === 403) {
    if (
      code === "session_expired" ||
      code === "authentication_failed" ||
      code === "not_authenticated" ||
      code === "authentication_required"
    ) {
      failed = true;
    } else if (code === "permission_denied" || code === undefined) {
      failed = await isSessionAnonymous();
    }
  }
  if (failed) redirectToLogin();
}

function buildApiError(
  status: number,
  body: ParsedBody | null,
  fallback?: string,
): ApiError {
  const data = body?.data ?? null;
  return new ApiError(
    status,
    firstError(data) ?? fallback ?? fallbackMessage(status),
    data,
    getApiCode(data),
  );
}

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const { response, body } = await apiFetch(path, options);
  if (!response.ok) {
    await handleAuthFailure(response.status, body);
    throw buildApiError(response.status, body);
  }
  return (body?.data ?? null) as T;
}

async function download(path: string, filename: string) {
  const { response, body } = await apiFetch(path, { method: "GET" }, false);
  if (!response.ok) {
    await handleAuthFailure(response.status, body);
    throw buildApiError(response.status, body, "Download non riuscito.");
  }
  let url: string | null = null;
  let link: HTMLAnchorElement | null = null;
  try {
    const blob = await response.blob();
    url = URL.createObjectURL(blob);
    link = document.createElement("a");
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
  } finally {
    link?.remove();
    if (url) URL.revokeObjectURL(url);
  }
}

export const api = {
  setupStatus: () => request<SetupStatus>("/api/auth/setup-status/"),

  setup: (password: string, passwordConfirm: string) =>
    request<{ user: User; setup_completed: boolean }>("/api/auth/setup/", {
      method: "POST",
      body: JSON.stringify({ password, password_confirm: passwordConfirm }),
    }),

  login: (identifier: string, password: string) =>
    request<LoginResult>("/api/auth/login/", {
      method: "POST",
      body: JSON.stringify({ identifier, password }),
    }),

  mcpCatalog: () => request<{ areas: McpArea[] }>("/api/auth/mcp/catalog/"),

  mcpTokens: () =>
    request<{ tokens: McpToken[] }>("/api/auth/mcp/tokens/"),

  createMcpToken: (name: string, password: string) =>
    request<McpCreatedToken>("/api/auth/mcp/tokens/", {
      method: "POST",
      body: JSON.stringify({ name, password }),
    }),

  updateMcpPermissions: (
    id: number,
    password: string,
    permissions: Record<string, "read" | "write">,
  ) =>
    request<McpToken>(`/api/auth/mcp/tokens/${id}/`, {
      method: "PATCH",
      body: JSON.stringify({ password, permissions }),
    }),

  revokeMcpToken: (id: number, password: string) =>
    request<McpToken>(`/api/auth/mcp/tokens/${id}/revoke/`, {
      method: "POST",
      body: JSON.stringify({ password }),
    }),

  adminMcpStatus: () => request<McpServiceStatus>("/api/admin/mcp/"),

  adminMcpToggle: (enabled: boolean) =>
    request<McpServiceStatus>("/api/admin/mcp/toggle/", {
      method: "POST",
      body: JSON.stringify({ enabled }),
    }),

  sessions: () => request<SessionInfo>("/api/auth/sessions/"),

  revokeOtherSessions: () =>
    request<{ revoked_sessions: number }>(
      "/api/auth/sessions/revoke-others/",
      { method: "POST" },
    ),

  adminAudit: (limit = 100) =>
    request<{ events: AuditEvent[] }>(`/api/admin/audit/?limit=${limit}`),

  verifyTwoFactor: (challenge: string, code: string) =>
    request<{ user: User }>("/api/auth/2fa/verify/", {
      method: "POST",
      body: JSON.stringify({ challenge, code }),
    }),

  twoFactorStatus: () =>
    request<TwoFactorStatus>("/api/auth/2fa/status/"),

  startTwoFactorSetup: () =>
    request<TwoFactorSetup>("/api/auth/2fa/setup/", { method: "POST" }),

  confirmTwoFactor: (code: string) =>
    request<{ enabled: boolean; recovery_codes: string[] }>(
      "/api/auth/2fa/confirm/",
      { method: "POST", body: JSON.stringify({ code }) },
    ),

  disableTwoFactor: (password: string, code: string) =>
    request<{ enabled: boolean; detail: string }>("/api/auth/2fa/disable/", {
      method: "POST",
      body: JSON.stringify({ password, code }),
    }),

  regenerateRecoveryCodes: (password: string, code: string) =>
    request<{ recovery_codes: string[] }>(
      "/api/auth/2fa/recovery-codes/",
      { method: "POST", body: JSON.stringify({ password, code }) },
    ),

  logout: () =>
    request<{ detail: string }>("/api/auth/logout/", { method: "POST" }),

  me: () => request<{ user: User | null }>("/api/auth/me/"),

  devices: () => request<{ devices: DeviceToken[] }>("/api/auth/devices/"),

  renameDevice: (id: number, name: string) =>
    request<DeviceToken>(`/api/auth/devices/${id}/`, {
      method: "PATCH",
      body: JSON.stringify({ name }),
    }),

  revokeDevice: (id: number) =>
    request<{ detail?: string }>(`/api/auth/devices/${id}/`, {
      method: "DELETE",
    }),

  pairings: () =>
    request<{ pairings: DevicePairing[] }>("/api/auth/pairings/"),

  createPairing: () =>
    request<PairingCreated>("/api/auth/pairings/", { method: "POST" }),

  approvePairing: (id: string) =>
    request<DevicePairing>(`/api/auth/pairings/${id}/approve/`, {
      method: "POST",
    }),

  rejectPairing: (id: string) =>
    request<DevicePairing>(`/api/auth/pairings/${id}/reject/`, {
      method: "POST",
    }),


  profile: () => request<FinanceProfile>("/api/finance/profile/"),

  updateTheme: (theme: "dark" | "light" | "system") =>
    request<FinanceProfile>("/api/finance/profile/", {
      method: "PATCH",
      body: JSON.stringify({ theme }),
    }),

  updateProfile: (data: {
    email?: string;
    username?: string;
    first_name?: string;
    last_name?: string;
  }) =>
    request<{ user: User }>("/api/auth/me/", {
      method: "PATCH",
      body: JSON.stringify(data),
    }),

  changePassword: (data: {
    current_password: string;
    new_password: string;
    new_password_confirm: string;
  }) =>
    request<{ detail: string }>("/api/auth/password/", {
      method: "POST",
      body: JSON.stringify(data),
    }),

  uploadAvatar: (file: File) => {
    const body = new FormData();
    body.append("avatar", file);
    return request<{ user: User }>("/api/auth/avatar/", {
      method: "POST",
      body,
    });
  },

  deleteAvatar: () =>
    request<{ user: User }>("/api/auth/avatar/", { method: "DELETE" }),

  register: (email: string, password: string, passwordConfirm: string) =>
    request<RegisterResult>("/api/auth/register/", {
      method: "POST",
      body: JSON.stringify({
        email,
        password,
        password_confirm: passwordConfirm,
      }),
    }),

  adminUsers: (status?: UserStatus) =>
    request<{ users: User[] }>(
      `/api/admin/users/${status ? `?status=${status}` : ""}`,
    ),

  adminDecision: (userId: number, decision: "approve" | "reject") =>
    request<{ user: User }>(`/api/admin/users/${userId}/${decision}/`, {
      method: "POST",
    }),

  adminSettings: () => request<Settings>("/api/admin/settings/"),

  updateSettings: (registrationMode: "approval" | "open") =>
    request<Settings>("/api/admin/settings/", {
      method: "PATCH",
      body: JSON.stringify({ registration_mode: registrationMode }),
    }),

  adminSystem: (check = false) =>
    request<SystemInfo>(`/api/admin/system/${check ? "?check=1" : ""}`),

  dashboard: (start?: string, end?: string) => {
    const params = new URLSearchParams();
    if (start) params.set("start", start);
    if (end) params.set("end", end);
    const query = params.toString();
    return request<Dashboard>(`/api/finance/dashboard/${query ? `?${query}` : ""}`);
  },

  dashboardSeries: (start?: string, end?: string) => {
    const params = new URLSearchParams();
    if (start) params.set("start", start);
    if (end) params.set("end", end);
    const query = params.toString();
    return request<DashboardSeries>(
      `/api/finance/dashboard/series/${query ? `?${query}` : ""}`,
    );
  },

  accounts: () =>
    request<{ accounts: Account[] }>("/api/finance/accounts/"),

  movementDefaults: () =>
    request<MovementDefaults>("/api/finance/movement-defaults/"),

  createAccount: (data: {
    name: string;
    type: AccountType;
    color: AccountColor;
    initial_balance: string;
  }) =>
    request<Account>("/api/finance/accounts/", {
      method: "POST",
      body: JSON.stringify(data),
    }),

  updateAccount: (
    id: number,
    data: Partial<{
      name: string;
      type: AccountType;
      color: AccountColor;
      archived: boolean;
      expected_updated_at: string;
    }>,
  ) =>
    request<Account>(`/api/finance/accounts/${id}/`, {
      method: "PATCH",
      body: JSON.stringify(data),
    }),

  deleteAccount: (id: number) =>
    request<void>(`/api/finance/accounts/${id}/`, { method: "DELETE" }),

  groups: () =>
    request<{ groups: GroupSummary[] }>("/api/finance/groups/"),

  createGroup: (name: string) =>
    request<GroupSummary>("/api/finance/groups/", {
      method: "POST",
      body: JSON.stringify({ name }),
    }),

  group: (id: number) =>
    request<GroupDetail>(`/api/finance/groups/${id}/`),

  updateGroup: (
    id: number,
    data: { name?: string; default_account_id?: number | null },
  ) =>
    request<GroupSummary>(`/api/finance/groups/${id}/`, {
      method: "PATCH",
      body: JSON.stringify(data),
    }),

  deleteGroup: (id: number) =>
    request<void>(`/api/finance/groups/${id}/`, { method: "DELETE" }),

  groupInvitations: () =>
    request<{ invitations: GroupInvitation[] }>(
      "/api/finance/groups/invitations/",
    ),

  acceptGroupInvitation: (id: number, personalAccountId: number) =>
    request<GroupMember>(`/api/finance/groups/invitations/${id}/accept/`, {
      method: "POST",
      body: JSON.stringify({ personal_account_id: personalAccountId }),
    }),

  declineGroupInvitation: (id: number) =>
    request<GroupInvitation>(
      `/api/finance/groups/invitations/${id}/decline/`,
      { method: "POST" },
    ),

  groupMembers: (id: number) =>
    request<{ members: GroupMember[] }>(
      `/api/finance/groups/${id}/members/`,
    ),

  inviteGroupMember: (
    id: number,
    data: { user_id?: number; username?: string; email?: string },
  ) =>
    request<GroupInvitation>(`/api/finance/groups/${id}/members/`, {
      method: "POST",
      body: JSON.stringify(data),
    }),

  updateGroupMember: (
    id: number,
    memberId: number,
    data: { role?: "admin" | "user"; personal_account_id?: number | null },
  ) =>
    request<GroupMember>(
      `/api/finance/groups/${id}/members/${memberId}/`,
      { method: "PATCH", body: JSON.stringify(data) },
    ),

  removeGroupMember: (id: number, memberId: number) =>
    request<void>(`/api/finance/groups/${id}/members/${memberId}/`, {
      method: "DELETE",
    }),

  leaveGroup: (id: number) =>
    request<void>(`/api/finance/groups/${id}/leave/`, { method: "POST" }),

  transferGroupAdmin: (id: number, memberId: number) =>
    request<{ detail: string }>(
      `/api/finance/groups/${id}/transfer-admin/`,
      { method: "POST", body: JSON.stringify({ member_id: memberId }) },
    ),

  groupInvitationsForGroup: (id: number) =>
    request<{ invitations: GroupInvitation[] }>(
      `/api/finance/groups/${id}/invitations/`,
    ),

  revokeGroupInvitation: (id: number, invitationId: number) =>
    request<void>(
      `/api/finance/groups/${id}/invitations/${invitationId}/revoke/`,
      { method: "POST" },
    ),

  groupAccounts: (id: number) =>
    request<{ accounts: GroupAccount[] }>(
      `/api/finance/groups/${id}/accounts/`,
    ),

  createGroupAccount: (
    id: number,
    data: { name: string; type?: AccountType; color?: AccountColor | "" },
  ) =>
    request<GroupAccount>(`/api/finance/groups/${id}/accounts/`, {
      method: "POST",
      body: JSON.stringify(data),
    }),

  updateGroupAccount: (
    id: number,
    accountId: number,
    data: Partial<{
      name: string;
      type: AccountType;
      color: AccountColor | "";
      archived: boolean;
    }>,
  ) =>
    request<GroupAccount>(
      `/api/finance/groups/${id}/accounts/${accountId}/`,
      { method: "PATCH", body: JSON.stringify(data) },
    ),

  deleteGroupAccount: (id: number, accountId: number) =>
    request<void>(`/api/finance/groups/${id}/accounts/${accountId}/`, {
      method: "DELETE",
    }),

  topupGroupAccount: (
    id: number,
    accountId: number,
    data: {
      amount: string;
      date: string;
      description?: string;
      personal_account_id?: number | null;
    },
  ) =>
    request<{ account: GroupAccount; transaction: number }>(
      `/api/finance/groups/${id}/accounts/${accountId}/topup/`,
      { method: "POST", body: JSON.stringify(data) },
    ),

  transferGroupAccounts: (
    id: number,
    data: {
      from_account_id: number;
      to_account_id: number;
      amount: string;
      date: string;
      description?: string;
    },
  ) =>
    request<{ transaction: number }>(
      `/api/finance/groups/${id}/transfers/`,
      { method: "POST", body: JSON.stringify(data) },
    ),

  groupExpenses: (id: number) =>
    request<{ expenses: GroupExpense[] }>(
      `/api/finance/groups/${id}/expenses/`,
    ),

  groupExpense: (id: number, expenseId: number) =>
    request<GroupExpense>(
      `/api/finance/groups/${id}/expenses/${expenseId}/`,
    ),

  createGroupExpense: (id: number, data: GroupExpensePayload) =>
    request<GroupExpense>(`/api/finance/groups/${id}/expenses/`, {
      method: "POST",
      body: JSON.stringify(data),
    }),

  updateGroupExpense: (
    id: number,
    expenseId: number,
    data: GroupExpenseUpdatePayload,
  ) =>
    request<GroupExpense>(
      `/api/finance/groups/${id}/expenses/${expenseId}/`,
      { method: "PATCH", body: JSON.stringify(data) },
    ),

  deleteGroupExpense: (id: number, expenseId: number) =>
    request<void>(`/api/finance/groups/${id}/expenses/${expenseId}/`, {
      method: "DELETE",
    }),

  approveGroupExpense: (id: number, expenseId: number) =>
    request<GroupExpense>(
      `/api/finance/groups/${id}/expenses/${expenseId}/approve/`,
      { method: "POST" },
    ),

  respondGroupShare: (
    id: number,
    shareId: number,
    status: "accepted" | "rejected" | "contested",
    note = "",
  ) =>
    request<GroupShare>(`/api/finance/groups/${id}/shares/${shareId}/`, {
      method: "PATCH",
      body: JSON.stringify({ status, note }),
    }),

  resolveGroupShare: (
    id: number,
    shareId: number,
    resolution: GroupShareResolution,
    amount?: string | null,
    note = "",
  ) =>
    request<GroupShare>(
      `/api/finance/groups/${id}/shares/${shareId}/resolve/`,
      { method: "POST", body: JSON.stringify({ resolution, amount, note }) },
    ),

  groupBalances: (id: number) =>
    request<GroupBalances>(`/api/finance/groups/${id}/balances/`),

  groupSettlements: (id: number) =>
    request<{ settlements: GroupSettlement[] }>(
      `/api/finance/groups/${id}/settlements/`,
    ),

  createGroupSettlement: (id: number, data: GroupSettlementPayload) =>
    request<GroupSettlement>(`/api/finance/groups/${id}/settlements/`, {
      method: "POST",
      body: JSON.stringify(data),
    }),

  groupCashRequests: (id: number) =>
    request<{ requests: GroupCashRequest[] }>(
      `/api/finance/groups/${id}/cash-requests/`,
    ),

  createGroupCashRequest: (id: number, data: GroupCashRequestPayload) =>
    request<GroupCashRequest>(`/api/finance/groups/${id}/cash-requests/`, {
      method: "POST",
      body: JSON.stringify(data),
    }),

  approveGroupCashRequest: (id: number, requestId: number) =>
    request<GroupCashRequest>(
      `/api/finance/groups/${id}/cash-requests/${requestId}/approve/`,
      { method: "POST" },
    ),

  rejectGroupCashRequest: (id: number, requestId: number, note = "") =>
    request<GroupCashRequest>(
      `/api/finance/groups/${id}/cash-requests/${requestId}/reject/`,
      { method: "POST", body: JSON.stringify({ note }) },
    ),

  cancelGroupCashRequest: (id: number, requestId: number) =>
    request<GroupCashRequest>(
      `/api/finance/groups/${id}/cash-requests/${requestId}/cancel/`,
      { method: "POST" },
    ),

  groupMovements: (id: number) =>
    request<{ movements: Transaction[] }>(
      `/api/finance/groups/${id}/movements/`,
    ),

  groupNotifications: (params: { group?: number } = {}) => {
    const query = new URLSearchParams();
    if (params.group) query.set("group", String(params.group));
    const suffix = query.toString();
    return request<{ notifications: GroupNotification[] }>(
      `/api/finance/groups/notifications/${suffix ? `?${suffix}` : ""}`,
    );
  },

  markGroupNotificationsRead: (ids?: number[]) =>
    request<{ read: boolean }>("/api/finance/groups/notifications/", {
      method: "POST",
      body: JSON.stringify(ids ? { ids } : {}),
    }),

  savings: () =>
    request<{ savings: SavingsAccount[] }>("/api/finance/savings/"),

  createSavings: (data: { name: string; backing_account: number }) =>
    request<SavingsAccount>("/api/finance/savings/", {
      method: "POST",
      body: JSON.stringify(data),
    }),

  /**
   * Riservato a una UI futura dei salvadanai: nessuna schermata lo usa
   * ancora. Non rimuoverlo.
   */
  updateSavings: (id: number, data: Partial<{ name: string }>) =>
    request<SavingsAccount>(`/api/finance/savings/${id}/`, {
      method: "PATCH",
      body: JSON.stringify(data),
    }),

  deleteSavings: (id: number) =>
    request<void>(`/api/finance/savings/${id}/`, { method: "DELETE" }),

  investments: () =>
    request<InvestmentPortfolio>("/api/finance/investments/"),

  createInvestmentPosition: (data: InvestmentPositionPayload) =>
    request<InvestmentPosition>("/api/finance/investments/", {
      method: "POST",
      body: JSON.stringify(data),
    }),

  investmentPosition: (id: number) =>
    request<InvestmentPositionDetail>(`/api/finance/investments/${id}/`),

  updateInvestmentPosition: (
    id: number,
    data: InvestmentPositionUpdatePayload,
  ) =>
    request<InvestmentPosition>(`/api/finance/investments/${id}/`, {
      method: "PATCH",
      body: JSON.stringify(data),
    }),

  deleteInvestmentPosition: (id: number) =>
    request<void>(`/api/finance/investments/${id}/`, { method: "DELETE" }),

  setInvestmentSource: (source: {
    account?: number | null;
    savings?: number | null;
  }) =>
    request<{
      investment_account: Account | null;
      investment_savings: SavingsAccount | null;
    }>("/api/finance/investments/account/", {
      method: "PUT",
      body: JSON.stringify(source),
    }),

  createInvestmentOperation: (
    positionId: number,
    data: InvestmentOperationPayload,
  ) =>
    request<InvestmentOperation>(
      `/api/finance/investments/${positionId}/operations/`,
      { method: "POST", body: JSON.stringify(data) },
    ),

  updateInvestmentOperation: (
    id: number,
    data: Omit<InvestmentOperationPayload, "kind">,
  ) =>
    request<InvestmentOperation>(`/api/finance/investments/operations/${id}/`, {
      method: "PATCH",
      body: JSON.stringify(data),
    }),

  deleteInvestmentOperation: (id: number) =>
    request<void>(`/api/finance/investments/operations/${id}/`, {
      method: "DELETE",
    }),

  exportInvestments: () =>
    download(
      "/api/finance/investments/export/",
      `spendy-investimenti-${new Date().toISOString().slice(0, 10)}.zip`,
    ),

  automations: () =>
    request<{ automations: Automation[] }>("/api/finance/automations/"),

  createAutomation: (data: {
    kind: AutomationKind;
    savings?: number | null;
    source_account: number;
    amount: string;
    description?: string;
    interval_count: number;
    interval_unit: AutomationIntervalUnit;
    advance_notice_days: number;
    next_run_on: string;
  }) =>
    request<Automation>("/api/finance/automations/", {
      method: "POST",
      body: JSON.stringify(data),
    }),

  updateAutomation: (
    id: number,
    data: Partial<{
      savings: number | null;
      source_account: number;
      amount: string;
      description: string;
      interval_count: number;
      interval_unit: AutomationIntervalUnit;
      advance_notice_days: number;
      next_run_on: string;
      status: "active" | "paused";
    }>,
  ) =>
    request<Automation>(`/api/finance/automations/${id}/`, {
      method: "PATCH",
      body: JSON.stringify(data),
    }),

  deleteAutomation: (id: number) =>
    request<void>(`/api/finance/automations/${id}/`, { method: "DELETE" }),

  runAutomation: (id: number) =>
    request<{ outcome: AutomationOutcome; automation: Automation }>(
      `/api/finance/automations/${id}/run/`,
      { method: "POST" },
    ),

  runAutomations: () =>
    request<{ outcome: AutomationOutcome }>("/api/finance/automations/run/", {
      method: "POST",
    }),

  resolveAutomation: (id: number, recover: number[]) =>
    request<{ outcome: { recovered: number; skipped: number } }>(
      `/api/finance/automations/${id}/resolve/`,
      {
        method: "POST",
        body: JSON.stringify({ recover }),
      },
    ),

  automationExecutions: (params: {
    automation?: number;
    status?: AutomationExecutionStatus;
    limit?: number;
  } = {}) => {
    const query = new URLSearchParams();
    if (params.automation) query.set("automation", String(params.automation));
    if (params.status) query.set("status", params.status);
    if (params.limit) query.set("limit", String(params.limit));
    const suffix = query.toString();
    return request<{ executions: AutomationExecution[]; count: number }>(
      `/api/finance/automation-executions/${suffix ? `?${suffix}` : ""}`,
    );
  },

  /**
   * Riservata a una UI futura delle notifiche, non ancora usata da alcuna
   * schermata. Non rimuoverla.
   */
  notifications: (params: { unread?: boolean; limit?: number } = {}) => {
    const query = new URLSearchParams();
    if (params.unread) query.set("unread", "1");
    if (params.limit) query.set("limit", String(params.limit));
    const suffix = query.toString();
    return request<{
      notifications: FinanceNotification[];
      unread_count: number;
    }>(`/api/finance/notifications/${suffix ? `?${suffix}` : ""}`);
  },

  /**
   * Riservata a una UI futura delle notifiche, non ancora usata da alcuna
   * schermata. Non rimuoverla.
   */
  markNotificationsRead: (ids?: number[]) =>
    request<{ unread_count: number }>("/api/finance/notifications/read/", {
      method: "POST",
      body: JSON.stringify(ids ? { ids } : {}),
    }),

  transactions: (params: {
    account?: number;
    savings?: number;
    start?: string;
    end?: string;
    limit?: number;
    offset?: number;
    category?: number;
    tag?: string;
  } = {}) => {
    const query = new URLSearchParams();
    if (params.account) query.set("account", String(params.account));
    if (params.savings) query.set("savings", String(params.savings));
    if (params.start) query.set("start", params.start);
    if (params.end) query.set("end", params.end);
    if (params.limit) query.set("limit", String(params.limit));
    if (params.offset) query.set("offset", String(params.offset));
    if (params.category) query.set("category", String(params.category));
    if (params.tag) query.set("tag", params.tag);
    const suffix = query.toString();
    return request<{ transactions: Transaction[]; count: number }>(
      `/api/finance/transactions/${suffix ? `?${suffix}` : ""}`,
    );
  },

  createTransaction: (data: TransactionPayload) =>
    request<Transaction>("/api/finance/transactions/", {
      method: "POST",
      body: JSON.stringify(data),
    }),

  updateTransaction: (id: number, data: TransactionPayload) =>
    request<Transaction>(`/api/finance/transactions/${id}/`, {
      method: "PATCH",
      body: JSON.stringify(data),
    }),

  deleteTransaction: (id: number) =>
    request<void>(`/api/finance/transactions/${id}/`, { method: "DELETE" }),

  categories: () => request<Category[]>("/api/finance/categories/"),

  createCategory: (name: string, icon?: string) =>
    request<Category>("/api/finance/categories/", {
      method: "POST",
      body: JSON.stringify({ name, ...(icon ? { icon } : {}) }),
    }),

  updateCategory: (id: number, data: { name?: string; icon?: string }) =>
    request<Category>(`/api/finance/categories/${id}/`, {
      method: "PATCH",
      body: JSON.stringify(data),
    }),

  deleteCategory: (id: number) =>
    request<void>(`/api/finance/categories/${id}/`, { method: "DELETE" }),

  tags: () => request<Tag[]>("/api/finance/tags/"),

  deleteTag: (id: number) =>
    request<void>(`/api/finance/tags/${id}/`, { method: "DELETE" }),

  updateTag: (id: number, name: string) =>
    request<Tag>(`/api/finance/tags/${id}/`, {
      method: "PATCH",
      body: JSON.stringify({ name }),
    }),

  trash: (type?: TrashType) =>
    request<{ items: TrashItem[]; count: number }>(
      `/api/finance/trash/${type ? `?type=${type}` : ""}`,
    ),

  restoreTrash: (type: TrashType, id: number) =>
    request<TrashItem>("/api/finance/trash/restore/", {
      method: "POST",
      body: JSON.stringify({ type, id }),
    }),

  purgeTrash: (type: TrashType, id: number) =>
    request<void>("/api/finance/trash/purge/", {
      method: "POST",
      body: JSON.stringify({ type, id }),
    }),

  emptyTrash: () =>
    request<{ purged: number }>("/api/finance/trash/empty/", {
      method: "POST",
    }),

  suggestCategory: (params: {
    description?: string;
    account?: number;
    amount?: string;
    kind?: "income" | "expense" | "transfer";
  }) => {
    const query = new URLSearchParams();
    if (params.description) query.set("description", params.description);
    if (params.account) query.set("account", String(params.account));
    if (params.amount) query.set("amount", params.amount);
    if (params.kind) query.set("kind", params.kind);
    const suffix = query.toString();
    return request<CategorySuggestion>(
      `/api/finance/suggest-category/${suffix ? `?${suffix}` : ""}`,
    );
  },

  downloadImportTemplate: () =>
    download(
      "/api/finance/import/template/",
      "spendy-modello-movimenti.csv",
    ),

  exportTransactions: (params: {
    account?: number;
    savings?: number;
    start?: string;
    end?: string;
    category?: number;
    tag?: string;
  } = {}) => {
    const query = new URLSearchParams();
    if (params.account) query.set("account", String(params.account));
    if (params.savings) query.set("savings", String(params.savings));
    if (params.start) query.set("start", params.start);
    if (params.end) query.set("end", params.end);
    if (params.category) query.set("category", String(params.category));
    if (params.tag) query.set("tag", params.tag);
    const suffix = query.toString();
    const today = new Date().toISOString().slice(0, 10);
    return download(
      `/api/finance/export/${suffix ? `?${suffix}` : ""}`,
      `spendy-movimenti-${today}.csv`,
    );
  },

  exportArchive: () => {
    const today = new Date().toISOString().slice(0, 10);
    return download(
      "/api/finance/export/archive/",
      `spendy-archivio-${today}.zip`,
    );
  },

  analyzeArchive: (file: File) => {
    const body = new FormData();
    body.append("file", file);
    return request<ArchiveAnalysis>("/api/finance/import/archive/analyze/", {
      method: "POST",
      body,
    });
  },

  restoreArchive: (file: File) => {
    const body = new FormData();
    body.append("file", file);
    return request<ArchiveRestoreResult>("/api/finance/import/archive/confirm/", {
      method: "POST",
      body,
    });
  },

  analyzeImportFile: (file: File, format?: Partial<ImportFormat>) => {
    const body = new FormData();
    body.append("file", file);
    if (format?.delimiter) body.append("delimiter", format.delimiter);
    if (format?.date_format) body.append("date_format", format.date_format);
    if (format?.decimal_separator) {
      body.append("decimal_separator", format.decimal_separator);
    }
    return request<ImportAnalysis>("/api/finance/import/analyze/", {
      method: "POST",
      body,
    });
  },

  analyzeImportRows: (rows: ImportRowInput[], format?: ImportFormat | null) =>
    request<ImportAnalysis>("/api/finance/import/analyze/", {
      method: "POST",
      body: JSON.stringify({
        rows,
        date_format: format?.date_format,
        decimal_separator: format?.decimal_separator,
      }),
    }),

  confirmImport: (rows: ImportRowInput[], format?: ImportFormat | null) =>
    request<ImportResult>("/api/finance/import/confirm/", {
      method: "POST",
      body: JSON.stringify({
        rows,
        date_format: format?.date_format,
        decimal_separator: format?.decimal_separator,
      }),
    }),
};
