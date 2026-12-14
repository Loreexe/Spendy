import type { Account, AccountColor, AccountType } from "../../api";
import { money } from "../../format";

/**
 * Materiali decorativi approvati in DC-128: rappresentano gli oggetti
 * (portafoglio, carte, chip) e restano identici nei due temi.
 * Non introducono semantica di colore.
 */
export type AccountMaterial = "clay" | "forest" | "green" | "blue" | "plum";

export const ACCOUNT_TYPE_OPTIONS: { value: AccountType; label: string }[] = [
  { value: "cash", label: "Contanti" },
  { value: "checking", label: "Conto corrente" },
  { value: "card", label: "Carta" },
  { value: "other", label: "Altro" },
];

export const ACCOUNT_COLOR_OPTIONS: Record<
  AccountType,
  { value: AccountColor; label: string }[]
> = {
  cash: [
    { value: "clay", label: "Cognac" },
    { value: "forest", label: "Foresta" },
  ],
  checking: [
    { value: "green", label: "Verde" },
    { value: "blue", label: "Blu" },
    { value: "plum", label: "Prugna" },
  ],
  card: [
    { value: "green", label: "Verde" },
    { value: "blue", label: "Blu" },
    { value: "plum", label: "Prugna" },
  ],
  other: [
    { value: "green", label: "Verde" },
    { value: "blue", label: "Blu" },
    { value: "plum", label: "Prugna" },
  ],
};

const CARD_MATERIALS: AccountMaterial[] = ["green", "blue", "plum"];

function explicitMaterial(account: Account): AccountMaterial | null {
  if (account.type === "cash") {
    return account.color === "forest" ? "forest" : "clay";
  }
  if (
    account.color === "green" ||
    account.color === "blue" ||
    account.color === "plum"
  ) {
    return account.color;
  }
  return null;
}

export function defaultAccountColor(type: AccountType): AccountColor {
  return type === "cash" ? "clay" : "green";
}

export function accountColorOptions(type: AccountType) {
  return ACCOUNT_COLOR_OPTIONS[type];
}

/**
 * Mappa dei materiali calcolata una volta per elenco (O(n) invece di
 * ricalcolare `filter`/`findIndex` per ogni conto).
 */
export function accountMaterials(
  accounts: Account[],
): Map<number, AccountMaterial> {
  const materials = new Map<number, AccountMaterial>();
  let cardIndex = 0;
  for (const account of accounts) {
    const explicit = explicitMaterial(account);
    if (explicit) {
      materials.set(account.id, explicit);
    } else {
      materials.set(
        account.id,
        CARD_MATERIALS[cardIndex % CARD_MATERIALS.length],
      );
    }
    if (account.type !== "cash") cardIndex += 1;
  }
  return materials;
}

/** Il contante è un portafoglio; le carte usano il colore scelto o ruotano. */
export function accountMaterial(
  account: Account,
  activeAccounts: Account[],
): AccountMaterial {
  const explicit = explicitMaterial(account);
  if (explicit) return explicit;
  const cards = activeAccounts.filter((item) => item.type !== "cash");
  const index = cards.findIndex((item) => item.id === account.id);
  return CARD_MATERIALS[Math.max(0, index) % CARD_MATERIALS.length];
}

export function activeTotal(accounts: Account[]): number {
  return accounts.reduce((sum, account) => sum + Number(account.balance || 0), 0);
}

/**
 * Quota percentuale di un saldo sulla barra di distribuzione.
 * Regola esplicita: totale non positivo, saldo negativo o non valido → 0;
 * il risultato è comunque confinato in [0, 100].
 */
export function distributionShare(
  balance: string | number,
  total: number,
): number {
  const value = typeof balance === "string" ? Number(balance) : balance;
  if (!Number.isFinite(value) || !Number.isFinite(total)) return 0;
  if (value <= 0 || total <= 0) return 0;
  return Math.min(100, Math.max(0, (value / total) * 100));
}

export interface AccountDistributionSlice {
  account: Account;
  material: AccountMaterial;
  width: number;
}

/**
 * Segmenti della barra di distribuzione condivisi tra mazzo e showroom.
 * Zero conti → nessun segmento; totale ≤ 0 → segmenti a larghezza zero;
 * saldi negativi esclusi dalla quota. Se i negativi riducono il totale sotto
 * la somma dei saldi positivi, la quota usa la somma positiva come denominatore
 * così le larghezze non superano il 100%.
 */
export function distributionSlices(
  accounts: Account[],
  materials: Map<number, AccountMaterial>,
  total: number,
): AccountDistributionSlice[] {
  if (accounts.length === 0) return [];
  const positiveTotal = accounts.reduce((sum, account) => {
    const value = Number(account.balance || 0);
    return sum + (Number.isFinite(value) && value > 0 ? value : 0);
  }, 0);
  const denominator =
    Number.isFinite(total) && total > 0 ? Math.max(total, positiveTotal) : 0;
  return accounts.map((account) => ({
    account,
    material: materials.get(account.id) ?? accountMaterial(account, accounts),
    width: distributionShare(account.balance, denominator),
  }));
}

/** Etichetta accessibile condivisa della barra di distribuzione. */
export function distributionLabel(accounts: Account[]): string {
  return accounts
    .map((account) => `${account.name} ${money(account.balance)}`)
    .join(". ");
}

const ROME = "Europe/Rome";
const dayFormatter = new Intl.DateTimeFormat("it-IT", {
  timeZone: ROME,
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
});
const timeFormatter = new Intl.DateTimeFormat("it-IT", {
  timeZone: ROME,
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});
const shortDateFormatter = new Intl.DateTimeFormat("it-IT", {
  timeZone: ROME,
  day: "2-digit",
  month: "short",
});

function dayParts(date: Date) {
  const parts = dayFormatter.formatToParts(date);
  const year = Number(parts.find((part) => part.type === "year")?.value);
  const month = Number(parts.find((part) => part.type === "month")?.value);
  const day = Number(parts.find((part) => part.type === "day")?.value);
  return { year, month, day };
}

function dayKey(date: Date): string {
  const { year, month, day } = dayParts(date);
  if (
    !Number.isFinite(year) ||
    !Number.isFinite(month) ||
    !Number.isFinite(day)
  ) {
    return "";
  }
  return `${year}-${String(month).padStart(2, "0")}-${String(day).padStart(2, "0")}`;
}

/** Giorno precedente nel calendario di Europe/Rome (indipendente da DST). */
function previousDayKey(date: Date): string {
  const { year, month, day } = dayParts(date);
  if (
    !Number.isFinite(year) ||
    !Number.isFinite(month) ||
    !Number.isFinite(day)
  ) {
    return "";
  }
  const previous = new Date(Date.UTC(year, month - 1, day - 1));
  const previousYear = previous.getUTCFullYear();
  const previousMonth = String(previous.getUTCMonth() + 1).padStart(2, "0");
  const previousDay = String(previous.getUTCDate()).padStart(2, "0");
  return `${previousYear}-${previousMonth}-${previousDay}`;
}

export interface LastUsedContext {
  todayKey: string;
  yesterdayKey: string;
}

/** Contesto «oggi/ieri» da calcolare una volta per render. */
export function lastUsedContext(now: Date = new Date()): LastUsedContext {
  return {
    todayKey: dayKey(now),
    yesterdayKey: previousDayKey(now),
  };
}

/**
 * Ultimo utilizzo relativo: Oggi, Ieri, data breve + ora; `Mai` se assente.
 * Il confronto dei giorni è nel fuso Europe/Rome, come i formati di prodotto.
 */
export function lastUsedLabel(
  value?: string | null,
  context?: LastUsedContext,
): string {
  if (!value) return "Mai";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "Mai";

  const time = timeFormatter.format(date);
  const { todayKey, yesterdayKey } = context ?? lastUsedContext();
  const key = dayKey(date);
  if (key === todayKey) return `Oggi, ${time}`;
  if (key === yesterdayKey) return `Ieri, ${time}`;
  const day = shortDateFormatter.format(date).replace(".", "");
  return `${day}, ${time}`;
}

export function accountTypeLabel(account: Account): string {
  return (
    account.type_label ||
    ACCOUNT_TYPE_OPTIONS.find((option) => option.value === account.type)?.label ||
    "Conto"
  );
}
