import {
  ArrowDownLeft,
  ArrowLeftRight,
  ArrowUpRight,
  TrendingUp,
  Wallet,
  type LucideIcon,
} from "lucide-react";
import type { Transaction, TransactionKind } from "../api";
import { CategoryIcon } from "./CategoryIcon";

const KIND_ICONS: Partial<Record<TransactionKind, LucideIcon>> = {
  income: ArrowDownLeft,
  expense: ArrowUpRight,
  transfer: ArrowLeftRight,
  investment_buy: TrendingUp,
  investment_sell: TrendingUp,
  investment_dividend: TrendingUp,
};

function movementKindIcon(kind: TransactionKind): LucideIcon {
  return KIND_ICONS[kind] ?? Wallet;
}

/**
 * Icona che apre una riga di movimento: l'icona della categoria quando c'è,
 * altrimenti un'icona neutra coerente col tipo di movimento.
 */
export function TransactionIcon({
  transaction,
  size = 20,
}: {
  transaction: Transaction;
  size?: number;
}) {
  if (transaction.category) {
    return (
      <CategoryIcon
        name={transaction.category.icon}
        size={size}
        title={transaction.category.name}
      />
    );
  }
  const Icon = movementKindIcon(transaction.kind);
  return <Icon size={size} aria-hidden="true" />;
}

/** Icona del tipo di movimento, usata nelle righe compatte della Home. */
export function MovementKindIcon({
  kind,
  size = 16,
}: {
  kind: TransactionKind;
  size?: number;
}) {
  const Icon = movementKindIcon(kind);
  return <Icon size={size} aria-hidden="true" />;
}
