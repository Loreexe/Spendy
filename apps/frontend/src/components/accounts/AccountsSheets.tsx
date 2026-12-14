import { useMemo } from "react";
import { Archive, MoreHorizontal, Pencil, Trash2 } from "lucide-react";
import type { Account } from "../../api";
import { money } from "../../format";
import {
  accountMaterial,
  accountMaterials,
  accountTypeLabel,
  lastUsedContext,
  lastUsedLabel,
} from "./materials";
import { ModalFrame } from "./ModalFrame";

/** Foglio «Tutti i conti»: la via accessibile per cambiare carta sul telefono. */
export function AccountListSheet({
  accounts,
  archivedCount,
  selectedId,
  onChoose,
  onActions,
  onOpenArchived,
  onClose,
}: {
  accounts: Account[];
  archivedCount: number;
  selectedId: number | null;
  onChoose: (account: Account, index: number) => void;
  onActions: (account: Account) => void;
  onOpenArchived: () => void;
  onClose: () => void;
}) {
  const materials = useMemo(() => accountMaterials(accounts), [accounts]);
  const dayContext = lastUsedContext();

  return (
    <ModalFrame
      label="Tutti i conti"
      variant="sheet"
      onClose={onClose}
      className="accounts-list-sheet"
    >
      <div className="accounts-sheet-heading">
        <h2>Tutti i conti</h2>
        <span>{accounts.length}</span>
      </div>
      {accounts.length === 0 ? (
        <p className="accounts-empty-inline">Nessun conto attivo.</p>
      ) : (
        <ul className="accounts-sheet-list">
          {accounts.map((account, index) => (
            <li
              key={account.id}
              className={`accounts-sheet-row ${
                account.id === selectedId ? "is-active" : ""
              }`}
            >
              <button
                type="button"
                className="accounts-sheet-main"
                onClick={() => onChoose(account, index)}
                aria-current={account.id === selectedId ? "true" : undefined}
              >
                <i
                  className={`accounts-dot acc-mat-${
                    materials.get(account.id) ??
                    accountMaterial(account, accounts)
                  }`}
                  aria-hidden="true"
                />
                <span className="accounts-sheet-text">
                  <strong>{account.name}</strong>
                  <small>
                    {accountTypeLabel(account)} ·{" "}
                    {lastUsedLabel(account.last_used_at, dayContext)}
                  </small>
                </span>
                <span className="accounts-sheet-balance tnum">
                  {money(account.balance)}
                </span>
              </button>
              <button
                type="button"
                className="accounts-sheet-more"
                aria-label={`Azioni per ${account.name}`}
                onClick={() => onActions(account)}
              >
                <MoreHorizontal size={16} aria-hidden="true" />
              </button>
            </li>
          ))}
        </ul>
      )}
      <button
        type="button"
        className="secondary accounts-sheet-archived"
        onClick={onOpenArchived}
      >
        <Archive size={15} aria-hidden="true" />
        Archiviati ({archivedCount})
      </button>
      <button
        type="button"
        className="secondary accounts-sheet-cancel"
        onClick={onClose}
      >
        Chiudi
      </button>
    </ModalFrame>
  );
}

/** Foglio azioni del conto attivo sul telefono. */
export function AccountActionsSheet({
  account,
  busy,
  onEdit,
  onArchive,
  onDelete,
  onClose,
}: {
  account: Account;
  busy: boolean;
  onEdit: () => void;
  onArchive: () => void;
  onDelete: () => void;
  onClose: () => void;
}) {
  return (
    <ModalFrame
      label={`Azioni per ${account.name}`}
      variant="sheet"
      onClose={onClose}
      dismissible={!busy}
      className="accounts-actions-sheet"
    >
      <div className="accounts-sheet-account">
        <div>
          <span className="accounts-sheet-type">
            {accountTypeLabel(account)}
          </span>
          <strong>{account.name}</strong>
        </div>
        <span className="accounts-sheet-balance tnum">
          {money(account.balance)}
        </span>
      </div>
      <div className="accounts-sheet-actions">
        <button
          type="button"
          className="accounts-sheet-action"
          onClick={onEdit}
          disabled={busy}
        >
          <Pencil size={18} aria-hidden="true" />
          Modifica
        </button>
        <button
          type="button"
          className="accounts-sheet-action"
          onClick={onArchive}
          disabled={busy}
        >
          <Archive size={18} aria-hidden="true" />
          Archivia
        </button>
        <button
          type="button"
          className="accounts-sheet-action accounts-sheet-action--danger"
          onClick={onDelete}
          disabled={busy}
        >
          <Trash2 size={18} aria-hidden="true" />
          Elimina
        </button>
      </div>
      <button
        type="button"
        className="secondary accounts-sheet-cancel"
        onClick={onClose}
        disabled={busy}
      >
        Annulla
      </button>
    </ModalFrame>
  );
}
