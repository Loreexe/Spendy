import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { Archive } from "lucide-react";
import { api, type Account } from "../api";
import { ConfirmModal } from "../components/ConfirmModal";
import { EmptyState } from "../components/EmptyState";
import { InlineMessage } from "../components/InlineMessage";
import { useToast } from "../components/Toast";
import { AccountFormModal, type AccountFormValues } from "../components/accounts/AccountFormModal";
import { AccountActionsSheet, AccountListSheet } from "../components/accounts/AccountsSheets";
import { AccountsDeck, type AccountsDeckHandle } from "../components/accounts/AccountsDeck";
import { AccountsMazzoSkeleton } from "../components/accounts/AccountsMazzoSkeleton";
import { AccountsShowroom } from "../components/accounts/AccountsShowroom";
import { ArchivedAccountsModal } from "../components/accounts/ArchivedAccountsModal";
import { activeTotal } from "../components/accounts/materials";
import { money } from "../format";

type FormState = { mode: "create" } | { mode: "edit"; account: Account };
type DeleteOrigin = "page" | "archived" | "actions";

function useMediaQuery(query: string): boolean {
  const [matches, setMatches] = useState(
    () => window.matchMedia(query).matches,
  );

  useEffect(() => {
    const media = window.matchMedia(query);
    const update = () => setMatches(media.matches);
    update();
    media.addEventListener("change", update);
    return () => media.removeEventListener("change", update);
  }, [query]);

  return matches;
}

function messageOf(error: unknown, fallback: string): string {
  return error instanceof Error ? error.message : fallback;
}

export function AccountsPage() {
  const { notify } = useToast();
  const isMobile = useMediaQuery("(max-width: 760px)");
  const deckRef = useRef<AccountsDeckHandle | null>(null);

  const [accounts, setAccounts] = useState<Account[]>([]);
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const [form, setForm] = useState<FormState | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [archivedOpen, setArchivedOpen] = useState(false);
  const [archivedError, setArchivedError] = useState<string | null>(null);
  const [listOpen, setListOpen] = useState(false);
  const [actionsAccount, setActionsAccount] = useState<Account | null>(null);
  const [confirmDelete, setConfirmDelete] = useState<{
    account: Account;
    origin: DeleteOrigin;
  } | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const load = useCallback(
    async (options?: { silent?: boolean; preferredId?: number }) => {
      if (!options?.silent) setLoading(true);
      try {
        const data = await api.accounts();
        setAccounts(data.accounts);
        const active = data.accounts.filter((account) => !account.archived);
        setSelectedId((previous) => {
          if (
            options?.preferredId &&
            active.some((account) => account.id === options.preferredId)
          ) {
            return options.preferredId;
          }
          if (previous && active.some((account) => account.id === previous)) {
            return previous;
          }
          return active[0]?.id ?? null;
        });
        setError(null);
        return data.accounts;
      } catch (err) {
        const message = messageOf(err, "Caricamento non riuscito.");
        if (options?.silent) {
          setActionError(message);
        } else {
          setError(message);
        }
        return null;
      } finally {
        if (!options?.silent) setLoading(false);
      }
    },
    [],
  );

  useEffect(() => {
    void load();
  }, [load]);

  const activeAccounts = useMemo(
    () => accounts.filter((account) => !account.archived),
    [accounts],
  );
  const archivedAccounts = useMemo(
    () => accounts.filter((account) => account.archived),
    [accounts],
  );
  const total = useMemo(() => activeTotal(activeAccounts), [activeAccounts]);
  const selected = useMemo(
    () =>
      activeAccounts.find((account) => account.id === selectedId) ??
      activeAccounts[0] ??
      null,
    [activeAccounts, selectedId],
  );
  const editingAccount = form?.mode === "edit" ? form.account : null;

  const handleSelect = useCallback((id: number) => {
    setSelectedId(id);
  }, []);

  function openCreate() {
    setActionError(null);
    setFormError(null);
    setForm({ mode: "create" });
  }

  function openEdit(account: Account) {
    setActionError(null);
    setFormError(null);
    setActionsAccount(null);
    setListOpen(false);
    setForm({ mode: "edit", account });
  }

  function openArchived() {
    setActionError(null);
    setArchivedError(null);
    setListOpen(false);
    setActionsAccount(null);
    setArchivedOpen(true);
  }

  function openList() {
    setActionsAccount(null);
    setListOpen(true);
  }

  async function handleFormSubmit(values: AccountFormValues) {
    if (!form) return;
    setBusy(true);
    setFormError(null);
    setActionError(null);
    try {
      if (form.mode === "create") {
        const created = await api.createAccount({
          name: values.name,
          type: values.type,
          color: values.color,
          initial_balance: values.initial_balance,
        });
        await load({ silent: true, preferredId: created.id });
        notify("Conto creato.");
      } else {
        const updated = await api.updateAccount(form.account.id, {
          name: values.name,
          type: values.type,
          color: values.color,
          expected_updated_at: form.account.updated_at,
        });
        await load({ silent: true, preferredId: updated.id });
        notify("Conto aggiornato.");
      }
      setForm(null);
    } catch (err) {
      setFormError(messageOf(err, "Salvataggio non riuscito."));
    } finally {
      setBusy(false);
    }
  }

  async function archiveAccount(account: Account, fromForm = false) {
    setBusy(true);
    setActionError(null);
    setFormError(null);
    try {
      await api.updateAccount(account.id, {
        archived: true,
        expected_updated_at: account.updated_at,
      });
      await load({ silent: true });
      notify("Conto archiviato.");
      if (fromForm) setForm(null);
    } catch (err) {
      const message = messageOf(err, "Archiviazione non riuscita.");
      if (fromForm) {
        setFormError(message);
      } else {
        setActionError(message);
      }
    } finally {
      setBusy(false);
    }
  }

  async function reactivateAccount(account: Account) {
    setBusy(true);
    setArchivedError(null);
    setActionError(null);
    try {
      await api.updateAccount(account.id, {
        archived: false,
        expected_updated_at: account.updated_at,
      });
      await load({ silent: true, preferredId: selected?.id });
      notify("Conto riattivato.");
    } catch (err) {
      setArchivedError(messageOf(err, "Riattivazione non riuscita."));
    } finally {
      setBusy(false);
    }
  }

  function requestDelete(account: Account, origin: DeleteOrigin) {
    setDeleteError(null);
    setConfirmDelete({ account, origin });
    if (origin === "actions") setActionsAccount(null);
    if (origin === "archived") setArchivedOpen(false);
  }

  function cancelDelete() {
    const origin = confirmDelete?.origin;
    setConfirmDelete(null);
    setDeleteError(null);
    if (origin === "archived") setArchivedOpen(true);
  }

  async function deleteAccount() {
    if (!confirmDelete) return;
    const account = confirmDelete.account;
    const origin = confirmDelete.origin;
    setBusy(true);
    setDeleteError(null);
    try {
      await api.deleteAccount(account.id);
      setConfirmDelete(null);
      notify(`Conto «${account.name}» eliminato.`, {
        label: "Annulla",
        onClick: () => {
          api
            .restoreTrash("account", account.id)
            .then(async () => {
              await load({ silent: true, preferredId: account.id });
              notify("Conto ripristinato.");
            })
            .catch((err) =>
              setActionError(messageOf(err, "Ripristino non riuscito.")),
            );
        },
      });
      const list = await load({ silent: true });
      if (origin === "archived" && list?.some((item) => item.archived)) {
        setArchivedOpen(true);
      }
    } catch (err) {
      setDeleteError(messageOf(err, "Eliminazione non riuscita."));
    } finally {
      setBusy(false);
    }
  }

  function handleChoose(account: Account, index: number) {
    setListOpen(false);
    setSelectedId(account.id);
    deckRef.current?.goTo(index);
  }

  const modals = (
    <>
      {form && (
        <AccountFormModal
          key={`${form.mode}-${editingAccount?.id ?? "new"}`}
          mode={form.mode}
          account={editingAccount ?? undefined}
          busy={busy}
          error={formError}
          onClose={() => {
            if (!busy) setForm(null);
          }}
          onSubmit={(values) => void handleFormSubmit(values)}
          onArchive={
            editingAccount
              ? () => void archiveAccount(editingAccount, true)
              : undefined
          }
        />
      )}

      {listOpen && (
        <AccountListSheet
          accounts={activeAccounts}
          archivedCount={archivedAccounts.length}
          selectedId={selected?.id ?? null}
          onChoose={handleChoose}
          onActions={(account) => {
            setListOpen(false);
            setActionsAccount(account);
          }}
          onOpenArchived={openArchived}
          onClose={() => setListOpen(false)}
        />
      )}

      {actionsAccount && (
        <AccountActionsSheet
          account={actionsAccount}
          busy={busy}
          onEdit={() => openEdit(actionsAccount)}
          onArchive={() => {
            setActionsAccount(null);
            void archiveAccount(actionsAccount);
          }}
          onDelete={() => requestDelete(actionsAccount, "actions")}
          onClose={() => setActionsAccount(null)}
        />
      )}

      {archivedOpen && (
        <ArchivedAccountsModal
          accounts={archivedAccounts}
          busy={busy}
          error={archivedError}
          onClose={() => {
            if (!busy) setArchivedOpen(false);
          }}
          onReactivate={(account) => void reactivateAccount(account)}
          onDelete={(account) => requestDelete(account, "archived")}
        />
      )}

      {confirmDelete && (
        <ConfirmModal
          title={`Eliminare il conto «${confirmDelete.account.name}»?`}
          summary={[
            `Saldo attuale: ${money(confirmDelete.account.balance)}.`,
            "Possibile solo senza movimenti (altrimenti archivia).",
            "Il conto finisce nel cestino per 30 giorni e non incide più sui saldi.",
          ]}
          error={deleteError}
          busy={busy}
          onConfirm={() => void deleteAccount()}
          onCancel={cancelDelete}
        />
      )}
    </>
  );

  if (loading) return <AccountsMazzoSkeleton />;

  if (error) {
    return (
      <div className="stack-page">
        <section className="page-heading">
          <div>
            <p className="eyebrow">Patrimonio</p>
            <h1>Conti</h1>
          </div>
        </section>
        <section className="card accounts-state-card">
          <InlineMessage tone="error">{error}</InlineMessage>
          <button type="button" onClick={() => void load()}>
            Riprova
          </button>
        </section>
      </div>
    );
  }

  if (!selected) {
    return (
      <>
        <div className="stack-page">
          <section className="page-heading">
            <div>
              <p className="eyebrow">Patrimonio</p>
              <h1>Conti</h1>
            </div>
          </section>
          {actionError && (
            <div className="accounts-page-alert">
              <InlineMessage tone="error">{actionError}</InlineMessage>
            </div>
          )}
          <section className="card accounts-empty-card">
            <EmptyState
              illustration="accounts"
              title="Nessun conto attivo"
              description="Crea il primo conto per iniziare a tenere traccia di saldi e movimenti."
              actionLabel="Crea conto"
              onAction={openCreate}
            />
            <div className="accounts-empty-actions">
              <button type="button" className="secondary" onClick={openArchived}>
                <Archive size={16} aria-hidden="true" />
                Archiviati ({archivedAccounts.length})
              </button>
            </div>
          </section>
        </div>
        {modals}
      </>
    );
  }

  if (isMobile) {
    return (
      <div className="accounts-page accounts-page--mobile">
        {actionError && (
          <div className="accounts-page-alert">
            <InlineMessage tone="error">{actionError}</InlineMessage>
          </div>
        )}
        <AccountsDeck
          ref={deckRef}
          accounts={activeAccounts}
          selectedId={selected.id}
          total={total}
          busy={busy}
          onSelect={handleSelect}
          onNew={openCreate}
          onOpenList={openList}
          onEdit={openEdit}
          onActions={setActionsAccount}
        />
        {modals}
      </div>
    );
  }

  return (
    <div className="accounts-page accounts-page--desktop">
      {actionError && (
        <div className="accounts-page-alert">
          <InlineMessage tone="error">{actionError}</InlineMessage>
        </div>
      )}
      <AccountsShowroom
        accounts={activeAccounts}
        archivedCount={archivedAccounts.length}
        selected={selected}
        total={total}
        busy={busy}
        onSelect={handleSelect}
        onNew={openCreate}
        onOpenArchived={openArchived}
        onEdit={() => openEdit(selected)}
        onArchive={() => void archiveAccount(selected)}
        onDelete={() => requestDelete(selected, "page")}
      />
      {modals}
    </div>
  );
}
