import type { Account, AccountColor, AccountType } from "../../api";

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

export function defaultAccountColor(type: AccountType): AccountColor {
  return type === "cash" ? "clay" : "green";
}

export function accountColorOptions(type: AccountType) {
  return ACCOUNT_COLOR_OPTIONS[type];
}

/** Il contante è un portafoglio; le carte usano il colore scelto o ruotano. */
export function accountMaterial(
  account: Account,
  activeAccounts: Account[],
): AccountMaterial {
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
  const cards = activeAccounts.filter((item) => item.type !== "cash");
  const index = cards.findIndex((item) => item.id === account.id);
  return CARD_MATERIALS[Math.max(0, index) % CARD_MATERIALS.length];
}

export function activeTotal(accounts: Account[]): number {
  return accounts.reduce((sum, account) => sum + Number(account.balance || 0), 0);
}

const ROME = "Europe/Rome";
const dayFormatter = new Intl.DateTimeFormat("it-IT", {
  timeZone: ROME,
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
});

function dayKey(date: Date): string {
  const parts = dayFormatter.formatToParts(date);
  const year = parts.find((part) => part.type === "year")?.value ?? "";
  const month = parts.find((part) => part.type === "month")?.value ?? "";
  const day = parts.find((part) => part.type === "day")?.value ?? "";
  return `${year}-${month}-${day}`;
}

/**
 * Ultimo utilizzo relativo: Oggi, Ieri, data breve + ora; `Mai` se assente.
 * Il confronto dei giorni è nel fuso Europe/Rome, come i formati di prodotto.
 */
export function lastUsedLabel(value?: string | null): string {
  if (!value) return "Mai";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "Mai";

  const time = date.toLocaleTimeString("it-IT", {
    timeZone: ROME,
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  });
  const today = new Date();
  if (dayKey(date) === dayKey(today)) return `Oggi, ${time}`;
  const yesterday = new Date(today.getTime() - 86_400_000);
  if (dayKey(date) === dayKey(yesterday)) return `Ieri, ${time}`;
  const day = date
    .toLocaleDateString("it-IT", {
      timeZone: ROME,
      day: "2-digit",
      month: "short",
    })
    .replace(".", "");
  return `${day}, ${time}`;
}

export function accountTypeLabel(account: Account): string {
  return (
    account.type_label ||
    ACCOUNT_TYPE_OPTIONS.find((option) => option.value === account.type)?.label ||
    "Conto"
  );
}
