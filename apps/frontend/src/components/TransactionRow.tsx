import type { Transaction } from "../api";
import {
  amountClass,
  formatDate,
  lineLabel,
  money,
  normalizeTime,
  signedMoney,
} from "../format";
import { MovementKindIcon, TransactionIcon } from "./TransactionIcon";

const MINUS = "\u2212";

/**
 * Importo della riga compatta: segno e colore per direzione, la stessa
 * convenzione del client Android (spese con «−» e `--down`, entrate con «+»
 * e `--up`, trasferimenti neutri). L'aggregato `amount` dell'API è positivo
 * per ogni tipo: il segno va ricavato da `kind`.
 */
function compactAmount(transaction: Transaction): {
  text: string;
  className: string;
} {
  const magnitude = Math.abs(Number(transaction.amount));
  if (transaction.kind === "expense") {
    return { text: `${MINUS}${money(magnitude)}`, className: "money negative" };
  }
  if (transaction.kind === "income") {
    return { text: `+${money(magnitude)}`, className: "money positive" };
  }
  return { text: money(magnitude), className: "money" };
}

/**
 * Riga di movimento condivisa da Home e Movimenti: la variante `compact`
 * della Home usa importi con segno, icona del tipo e ruoli tra parentesi,
 * quella completa del registro mostra le azioni di modifica ed eliminazione.
 */
export function TransactionRow({
  transaction,
  compact = false,
  showTags = false,
  showActions = false,
  onEdit,
  onDelete,
}: {
  transaction: Transaction;
  compact?: boolean;
  showTags?: boolean;
  showActions?: boolean;
  onEdit?: (transaction: Transaction) => void;
  onDelete?: (transaction: Transaction) => void;
}) {
  const time = normalizeTime(transaction.time);
  const amount = compact
    ? compactAmount(transaction)
    : {
        text: money(transaction.amount),
        className: `money ${amountClass(transaction.amount)}`,
      };
  return (
    <li className={`movement-row${compact ? " movement-row-compact" : ""}`}>
      <span className="movement-leading">
        <TransactionIcon transaction={transaction} size={compact ? 24 : 20} />
      </span>
      <div className="movement-main">
        <div className="movement-title">
          <strong>{transaction.description || transaction.kind_label}</strong>
          <span className={amount.className}>{amount.text}</span>
          {compact && (
            <span className="movement-kind" title={transaction.kind_label}>
              <MovementKindIcon kind={transaction.kind} />
            </span>
          )}
        </div>
        <span className="muted small">
          {formatDate(transaction.date)}
          {time ? ` · ${time}` : ""} · {transaction.kind_label}
          {transaction.category ? (
            <>
              {" · "}
              <span className="movement-category">
                {transaction.category.name}
              </span>
            </>
          ) : null}
        </span>
        {showTags && transaction.tags.length > 0 && (
          <span className="small">
            {transaction.tags.map((tag) => (
              <span key={tag} className="badge" style={{ marginRight: "0.25rem" }}>
                {tag}
              </span>
            ))}
          </span>
        )}
        {!compact && (
          <ul className="lines">
            {transaction.lines.map((line) => (
              <li key={line.id}>
                <span>{lineLabel(line)}</span>
                <span className={amountClass(line.amount)}>
                  {signedMoney(line.amount)}
                </span>
              </li>
            ))}
          </ul>
        )}
      </div>
      {showActions && transaction.kind !== "opening" && (
        <div className="actions">
          <button
            type="button"
            className="secondary"
            onClick={() => onEdit?.(transaction)}
          >
            Modifica
          </button>
          <button
            type="button"
            className="danger"
            onClick={() => onDelete?.(transaction)}
          >
            Elimina
          </button>
        </div>
      )}
    </li>
  );
}
