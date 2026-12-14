import { useEffect, useRef } from "react";
import { Trash2 } from "lucide-react";
import type { Account } from "../../api";
import { money } from "../../format";
import { InlineMessage } from "../InlineMessage";
import {
  accountTypeLabel,
  lastUsedContext,
  lastUsedLabel,
} from "./materials";
import { ModalFrame } from "./ModalFrame";

/** Conti archiviati: restano fuori dal mazzo e dal totale attivo. */
export function ArchivedAccountsModal({
  accounts,
  busy,
  error,
  onClose,
  onReactivate,
  onDelete,
}: {
  accounts: Account[];
  busy: boolean;
  error: string | null;
  onClose: () => void;
  onReactivate: (account: Account) => void;
  onDelete: (account: Account) => void;
}) {
  const headingRef = useRef<HTMLHeadingElement | null>(null);
  const previousCount = useRef(accounts.length);
  const dayContext = lastUsedContext();

  // Riattivando un conto la riga sparisce: il focus resta nella modale.
  useEffect(() => {
    if (accounts.length < previousCount.current) {
      headingRef.current?.focus();
    }
    previousCount.current = accounts.length;
  }, [accounts.length]);

  return (
    <ModalFrame
      label="Conti archiviati"
      onClose={onClose}
      dismissible={!busy}
      className="accounts-archived-modal"
    >
      <div className="accounts-modal-heading">
        <h2 ref={headingRef} tabIndex={-1} className="accounts-modal-title">
          Conti archiviati
        </h2>
        <span className="accounts-modal-count">{accounts.length}</span>
      </div>
      {error && <InlineMessage tone="error">{error}</InlineMessage>}
      {accounts.length === 0 ? (
        <p className="accounts-empty-inline">Nessun conto archiviato.</p>
      ) : (
        <ul className="accounts-archived-list">
          {accounts.map((account) => (
            <li className="accounts-archived-row" key={account.id}>
              <div className="accounts-archived-info">
                <strong>{account.name}</strong>
                <span className="accounts-archived-meta">
                  {accountTypeLabel(account)} · {money(account.balance)} ·{" "}
                  {lastUsedLabel(account.last_used_at, dayContext)}
                </span>
              </div>
              <div className="accounts-archived-actions">
                <button
                  type="button"
                  className="secondary small-button accounts-small-pill"
                  onClick={() => onReactivate(account)}
                  disabled={busy}
                  aria-label={`Riattiva ${account.name}`}
                >
                  Riattiva
                </button>
                <button
                  type="button"
                  className="danger small-button accounts-small-pill"
                  onClick={() => onDelete(account)}
                  disabled={busy}
                  aria-label={`Elimina ${account.name}`}
                >
                  <Trash2 size={14} aria-hidden="true" />
                  Elimina
                </button>
              </div>
            </li>
          ))}
        </ul>
      )}
    </ModalFrame>
  );
}
