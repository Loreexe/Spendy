import { useCallback, useEffect, useMemo, useState, type FormEvent } from "react";
import { Link, useParams } from "react-router-dom";
import {
  ApiError,
  api,
  errorText,
  type AccountColor,
  type AccountType,
  type GroupAccount,
  type GroupCashRequest,
  type GroupCashRequestKind,
  type GroupDetail,
  type GroupExpense,
  type Transaction,
} from "../api";
import { useAuth } from "../auth";
import { ConfirmModal } from "../components/ConfirmModal";
import {
  AccountAvatar,
  GroupPageSkeleton,
  GroupTabs,
  MemberAvatar,
  avatarTone,
  cashBadgeClass,
} from "../components/groups/GroupUI";
import { InlineMessage } from "../components/InlineMessage";
import { useToast } from "../components/Toast";
import {
  ACCOUNT_TYPE_OPTIONS,
  accountColorOptions,
  defaultAccountColor,
} from "../components/accounts/materials";
import { formatDate, money, todayISO } from "../format";

function isAdminRole(role: string | null): boolean {
  return role === "admin" || role === "permanent_admin";
}

type GroupAccountWithMovements = GroupAccount & {
  has_movements?: boolean;
};

function hasConfirmedNoMovements(account: GroupAccount): boolean {
  return (account as GroupAccountWithMovements).has_movements === false;
}

function cashRequestAmounts(request: GroupCashRequest) {
  const amountCents = Math.round(Number(request.amount) * 100);
  const paidCents = Math.max(
    0,
    Math.round(Number(request.paid_amount ?? "0") * 100),
  );
  return {
    paidCents,
    paid: paidCents / 100,
    remaining: Math.max(0, amountCents - paidCents) / 100,
  };
}

export function GroupCashPage() {
  const params = useParams();
  const groupId = Number(params.groupId);
  const { user } = useAuth();
  const { notify } = useToast();
  const [group, setGroup] = useState<GroupDetail | null>(null);
  const [requests, setRequests] = useState<GroupCashRequest[]>([]);
  const [movements, setMovements] = useState<Transaction[]>([]);
  const [expenses, setExpenses] = useState<GroupExpense[]>([]);
  const [personalAccounts, setPersonalAccounts] = useState<
    { id: number; name: string; balance: string }[]
  >([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<GroupAccount | null>(null);

  const [accountName, setAccountName] = useState("");
  const [accountType, setAccountType] = useState<AccountType>("cash");
  const [accountColor, setAccountColor] = useState<AccountColor | "">(
    defaultAccountColor("cash"),
  );

  const [editId, setEditId] = useState("");
  const [editName, setEditName] = useState("");
  const [editType, setEditType] = useState<AccountType>("cash");
  const [editColor, setEditColor] = useState<AccountColor | "">(
    defaultAccountColor("cash"),
  );

  const [topupAccountId, setTopupAccountId] = useState("");
  const [topupPersonalId, setTopupPersonalId] = useState("");
  const [topupAmount, setTopupAmount] = useState("");
  const [topupDate, setTopupDate] = useState(todayISO());
  const [topupDescription, setTopupDescription] = useState("");

  const [transferFrom, setTransferFrom] = useState("");
  const [transferTo, setTransferTo] = useState("");
  const [transferAmount, setTransferAmount] = useState("");
  const [transferDate, setTransferDate] = useState(todayISO());
  const [transferDescription, setTransferDescription] = useState("");

  const [requestKind, setRequestKind] =
    useState<GroupCashRequestKind>("withdrawal");
  const [requestAccountId, setRequestAccountId] = useState("");
  const [requestAmount, setRequestAmount] = useState("");
  const [requestDate, setRequestDate] = useState(todayISO());
  const [requestDescription, setRequestDescription] = useState("");
  const [requestExpenseId, setRequestExpenseId] = useState("");

  const load = useCallback(
    async (silent = false) => {
      if (!Number.isFinite(groupId)) {
        setError("Gruppo non valido.");
        setLoading(false);
        return;
      }
      if (!silent) setLoading(true);
      try {
        const [groupData, requestData, movementData, expenseData, accountData] =
          await Promise.all([
            api.group(groupId),
            api.groupCashRequests(groupId),
            api.groupMovements(groupId),
            api.groupExpenses(groupId),
            api.accounts(),
          ]);
        setGroup(groupData);
        setRequests(requestData.requests);
        setMovements(movementData.movements);
        setExpenses(expenseData.expenses);
        setPersonalAccounts(
          accountData.accounts.filter((account) => !account.archived),
        );
        const active = groupData.accounts.filter((account) => !account.archived);
        const activeIds = new Set(active.map((account) => String(account.id)));
        const firstActive = String(active[0]?.id ?? "");
        const secondActive = String(active[1]?.id ?? active[0]?.id ?? "");
        // Se il conto selezionato è stato archiviato o eliminato, riparti da
        // un conto ancora attivo invece di inviare un ID non più valido.
        setTopupAccountId((current) =>
          activeIds.has(current) ? current : firstActive,
        );
        setRequestAccountId((current) =>
          activeIds.has(current) ? current : firstActive,
        );
        setTransferFrom((current) =>
          activeIds.has(current) ? current : firstActive,
        );
        setTransferTo((current) =>
          activeIds.has(current) ? current : secondActive,
        );
        setEditId((current) =>
          groupData.accounts.some(
            (account) => String(account.id) === current,
          )
            ? current
            : "",
        );
        const own = groupData.members.find(
          (member) => member.user === user?.id && member.is_active,
        );
        const activePersonal = accountData.accounts.filter(
          (account) => !account.archived,
        );
        const activePersonalIds = new Set(
          activePersonal.map((account) => String(account.id)),
        );
        const defaultPersonal = String(
          activePersonal.find(
            (account) => account.id === own?.personal_account,
          )?.id ??
            activePersonal[0]?.id ??
            "",
        );
        setTopupPersonalId((current) =>
          activePersonalIds.has(current) ? current : defaultPersonal,
        );
        setError(null);
      } catch (err) {
        setError(errorText(err, "Caricamento della cassa non riuscito."));
      } finally {
        if (!silent) setLoading(false);
      }
    },
    [groupId, user?.id],
  );

  useEffect(() => {
    void load();
    // Il caricamento iniziale non deve dipendere dall'array appena creato.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const ownMember = useMemo(
    () =>
      group?.members.find(
        (member) => member.user === user?.id && member.is_active,
      ) ?? null,
    [group?.members, user?.id],
  );
  const admin = isAdminRole(group?.role ?? null);
  const activeAccounts = useMemo(
    () => (group?.accounts ?? []).filter((account) => !account.archived),
    [group?.accounts],
  );
  const archivedAccounts = useMemo(
    () => (group?.accounts ?? []).filter((account) => account.archived),
    [group?.accounts],
  );
  const pendingRequests = requests.filter(
    (request) => request.status === "pending",
  );
  const refundableExpenses = useMemo(
    () =>
      expenses.filter(
        (expense) =>
          expense.source === "personal" &&
          expense.payer_member_id === ownMember?.id,
      ),
    [expenses, ownMember?.id],
  );

  function selectEdit(accountId: string) {
    setEditId(accountId);
    const account = group?.accounts.find(
      (entry) => String(entry.id) === accountId,
    );
    if (!account) return;
    setEditName(account.name);
    setEditType(account.type);
    setEditColor(account.color || defaultAccountColor(account.type));
  }

  async function run(key: string, action: () => Promise<unknown>, success: string) {
    setBusy(key);
    setActionError(null);
    setMessage(null);
    try {
      await action();
      setMessage(success);
      await load(true);
    } catch (err) {
      setActionError(errorText(err, "Operazione non riuscita."));
    } finally {
      setBusy(null);
    }
  }

  async function createAccount(event: FormEvent) {
    event.preventDefault();
    setBusy("create-account");
    setActionError(null);
    setMessage(null);
    try {
      await api.createGroupAccount(groupId, {
        name: accountName.trim(),
        type: accountType,
        color: accountColor,
      });
      notify("Conto di gruppo creato.");
      setAccountName("");
      setAccountType("cash");
      setAccountColor(defaultAccountColor("cash"));
      await load(true);
    } catch (err) {
      setActionError(errorText(err, "Creazione del conto non riuscita."));
    } finally {
      setBusy(null);
    }
  }

  async function saveAccount(event: FormEvent) {
    event.preventDefault();
    if (!editId) return;
    setBusy("edit-account");
    setActionError(null);
    setMessage(null);
    try {
      await api.updateGroupAccount(groupId, Number(editId), {
        name: editName.trim(),
        type: editType,
        color: editColor,
      });
      notify("Conto aggiornato.");
      await load(true);
    } catch (err) {
      setActionError(errorText(err, "Salvataggio non riuscito."));
    } finally {
      setBusy(null);
    }
  }

  async function removeAccount() {
    if (!deleteTarget) return;
    setBusy("delete-account");
    setActionError(null);
    try {
      await api.deleteGroupAccount(groupId, deleteTarget.id);
      setDeleteTarget(null);
      notify("Conto eliminato.");
      await load(true);
    } catch (err) {
      const message = errorText(err, "Eliminazione non riuscita.");
      const hasMovements =
        err instanceof ApiError &&
        err.status === 400 &&
        (err.code === "has_movements" ||
          message.toLowerCase().includes("moviment"));
      if (hasMovements) {
        setActionError(
          "Il conto ha movimenti e non può essere eliminato: puoi solo archiviarlo.",
        );
      } else {
        setActionError(message);
      }
    } finally {
      setBusy(null);
    }
  }

  async function topup(event: FormEvent) {
    event.preventDefault();
    setBusy("topup");
    setActionError(null);
    setMessage(null);
    try {
      await api.topupGroupAccount(groupId, Number(topupAccountId), {
        amount: topupAmount,
        date: topupDate,
        description: topupDescription.trim(),
        personal_account_id: topupPersonalId
          ? Number(topupPersonalId)
          : null,
      });
      notify("Ricarica registrata.");
      setTopupAmount("");
      setTopupDescription("");
      setTopupDate(todayISO());
      await load(true);
    } catch (err) {
      setActionError(errorText(err, "Ricarica non riuscita."));
    } finally {
      setBusy(null);
    }
  }

  async function transfer(event: FormEvent) {
    event.preventDefault();
    setBusy("transfer");
    setActionError(null);
    setMessage(null);
    if (transferFrom === transferTo) {
      setActionError("Origine e destinazione devono essere diverse.");
      setBusy(null);
      return;
    }
    try {
      await api.transferGroupAccounts(groupId, {
        from_account_id: Number(transferFrom),
        to_account_id: Number(transferTo),
        amount: transferAmount,
        date: transferDate,
        description: transferDescription.trim(),
      });
      notify("Trasferimento registrato.");
      setTransferAmount("");
      setTransferDescription("");
      setTransferDate(todayISO());
      await load(true);
    } catch (err) {
      setActionError(errorText(err, "Trasferimento non riuscito."));
    } finally {
      setBusy(null);
    }
  }

  async function createRequest(event: FormEvent) {
    event.preventDefault();
    setBusy("request");
    setActionError(null);
    setMessage(null);
    if (requestKind === "reimbursement" && !requestExpenseId) {
      setActionError("Scegli la spesa da rimborsare.");
      setBusy(null);
      return;
    }
    try {
      await api.createGroupCashRequest(groupId, {
        kind: requestKind,
        account_id: Number(requestAccountId),
        amount: requestAmount,
        date: requestDate,
        description: requestDescription.trim(),
        expense_id:
          requestKind === "reimbursement" && requestExpenseId
            ? Number(requestExpenseId)
            : null,
      });
      notify("Richiesta inviata.");
      setRequestAmount("");
      setRequestDescription("");
      setRequestDate(todayISO());
      setRequestExpenseId("");
      await load(true);
    } catch (err) {
      setActionError(errorText(err, "Richiesta non riuscita."));
    } finally {
      setBusy(null);
    }
  }

  if (loading) return <GroupPageSkeleton />;
  if (!group) {
    return (
      <div className="stack-page">
        <section className="page-heading">
          <div>
            <p className="eyebrow">Gruppi</p>
            <h1>Cassa e conti</h1>
          </div>
          <Link to="/groups" className="button secondary">
            Torna ai gruppi
          </Link>
        </section>
        <InlineMessage tone="error">
          {error ?? "Gruppo non trovato."}
        </InlineMessage>
      </div>
    );
  }

  const lastTopup = movements.find(
    (movement) => movement.kind === "group_topup",
  );

  return (
    <div className="stack-page">
      <section className="page-heading">
        <div>
          <p className="eyebrow">Gruppi / {group.name}</p>
          <h1>Cassa e conti</h1>
          <p className="muted">
            {activeAccounts.length}{" "}
            {activeAccounts.length === 1 ? "conto attivo" : "conti attivi"} ·{" "}
            {pendingRequests.length}{" "}
            {pendingRequests.length === 1
              ? "richiesta in attesa"
              : "richieste in attesa"}
          </p>
        </div>
        <Link to={`/groups/${group.id}`} className="button secondary">
          Bacheca
        </Link>
      </section>

      <GroupTabs groupId={group.id} active="cash" />

      {message && <InlineMessage>{message}</InlineMessage>}
      {actionError && <InlineMessage tone="error">{actionError}</InlineMessage>}

      <section className="card">
        <div className="stat-grid">
          <div className="stat">
            <span className="stat-label">Totale cassa</span>
            <strong>{money(group.balances.total)}</strong>
          </div>
          <div className="stat">
            <span className="stat-label">Da approvare</span>
            <strong className={pendingRequests.length > 0 ? "negative" : ""}>
              {pendingRequests.length}
            </strong>
          </div>
          <div className="stat">
            <span className="stat-label">Conti archiviati</span>
            <strong>{archivedAccounts.length}</strong>
          </div>
          <div className="stat">
            <span className="stat-label">Ultima ricarica</span>
            <strong>{lastTopup ? money(lastTopup.amount) : "—"}</strong>
          </div>
        </div>
      </section>

      <div className="two-columns">
        <div className="stack">
          <section className="card">
            <div className="card-heading">
              <h2>Conti del gruppo</h2>
              <span className="muted small">
                {group.accounts.length}{" "}
                {group.accounts.length === 1 ? "conto" : "conti"}
              </span>
            </div>
            {group.accounts.length === 0 ? (
              <p className="muted small">Nessun conto di gruppo.</p>
            ) : (
              <ul className="entity-list">
                {group.accounts.map((account) => (
                  <li key={account.id} className={account.archived ? "archived" : ""}>
                    <div className="group-row">
                      <AccountAvatar type={account.type} color={account.color} />
                      <div className="group-meta">
                        <strong>{account.name}</strong>
                        <span className="muted small">
                          {account.type_label}
                          {account.archived ? " · archiviato" : ""}
                          {group.default_account?.id === account.id
                            ? " · predefinito"
                            : ""}
                        </span>
                      </div>
                      <div className="group-side">
                        <strong className="group-amount">
                          {money(account.balance)}
                        </strong>
                        <div className="group-share-actions">
                          {admin && !account.archived && (
                            <button
                              type="button"
                              className="secondary"
                              disabled={busy === `archive-${account.id}`}
                              onClick={() =>
                                void run(
                                  `archive-${account.id}`,
                                  () =>
                                    api.updateGroupAccount(
                                      group.id,
                                      account.id,
                                      { archived: true },
                                    ),
                                  "Conto archiviato.",
                                )
                              }
                            >
                              Archivia
                            </button>
                          )}
                          {admin && account.archived && (
                            <button
                              type="button"
                              className="secondary"
                              disabled={busy === `archive-${account.id}`}
                              onClick={() =>
                                void run(
                                  `archive-${account.id}`,
                                  () =>
                                    api.updateGroupAccount(
                                      group.id,
                                      account.id,
                                      { archived: false },
                                    ),
                                  "Conto riattivato.",
                                )
                              }
                            >
                              Riattiva
                            </button>
                          )}
                          {admin &&
                            Number(account.balance) === 0 &&
                            hasConfirmedNoMovements(account) && (
                              <button
                                type="button"
                                className="danger"
                                onClick={() => {
                                  setActionError(null);
                                  setDeleteTarget(account);
                                }}
                              >
                                Elimina
                              </button>
                            )}
                        </div>
                      </div>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section className="card">
            <div className="card-heading">
              <h2>Richieste di cassa</h2>
              <span className="badge pending">{pendingRequests.length}</span>
            </div>
            {requests.length === 0 ? (
              <p className="muted small">Nessuna richiesta di cassa.</p>
            ) : (
              <ul className="entity-list">
                {requests.map((request) => {
                  const member = group.members.find(
                    (entry) => entry.id === request.member_id,
                  );
                  const { paidCents, paid, remaining } =
                    cashRequestAmounts(request);
                  return (
                    <li key={request.id}>
                      <div className="group-row">
                        <MemberAvatar
                          name={member?.display_name ?? "Cassa"}
                          tone={avatarTone(request.member_id ?? request.id)}
                        />
                        <div className="group-meta">
                          <strong>
                            {member?.display_name ?? "Cassa"} ·{" "}
                            {request.kind_label.toLowerCase()} {money(request.amount)}
                          </strong>
                          <span className="muted small">
                            {request.description || "Richiesta di cassa"} ·{" "}
                            {formatDate(request.date)}
                          </span>
                          {paidCents > 0 && (
                            <span className="muted small">
                              Pagato: {money(paid)}
                              {remaining > 0 && request.status === "pending"
                                ? ` · Residuo: ${money(remaining)}`
                                : ""}
                            </span>
                          )}
                        </div>
                        <span className={cashBadgeClass(request.status)}>
                          {request.status_label}
                        </span>
                        {request.status === "pending" && (
                          <div className="group-share-actions">
                            {admin && (
                              <>
                                <button
                                  type="button"
                                  className="secondary"
                                  disabled={busy === `reject-${request.id}`}
                                  onClick={() =>
                                    void run(
                                      `reject-${request.id}`,
                                      () =>
                                        api.rejectGroupCashRequest(
                                          group.id,
                                          request.id,
                                        ),
                                      "Richiesta rifiutata.",
                                    )
                                  }
                                >
                                  Rifiuta
                                </button>
                                <button
                                  type="button"
                                  disabled={busy === `approve-${request.id}`}
                                  onClick={() =>
                                    void run(
                                      `approve-${request.id}`,
                                      () =>
                                        api.approveGroupCashRequest(
                                          group.id,
                                          request.id,
                                        ),
                                      "Richiesta approvata.",
                                    )
                                  }
                                >
                                  Approva
                                </button>
                              </>
                            )}
                            {request.member_id === ownMember?.id && !admin && (
                              <button
                                type="button"
                                className="secondary"
                                disabled={busy === `cancel-${request.id}`}
                                onClick={() =>
                                  void run(
                                    `cancel-${request.id}`,
                                    () =>
                                      api.cancelGroupCashRequest(
                                        group.id,
                                        request.id,
                                      ),
                                    "Richiesta annullata.",
                                  )
                                }
                              >
                                Annulla
                              </button>
                            )}
                          </div>
                        )}
                      </div>
                    </li>
                  );
                })}
              </ul>
            )}
          </section>

          <section className="card">
            <div className="card-heading">
              <h2>Movimenti della cassa</h2>
              <span className="muted small">Ultimi 20</span>
            </div>
            {movements.length === 0 ? (
              <p className="muted small">Nessun movimento di gruppo.</p>
            ) : (
              <ul className="entity-list">
                {movements.slice(0, 20).map((movement) => (
                  <li key={movement.id}>
                    <div className="group-row">
                      <div className="group-meta">
                        <strong>{movement.description || movement.kind_label}</strong>
                        <span className="muted small">
                          {formatDate(movement.date)} · {movement.kind_label}
                        </span>
                      </div>
                      <strong className="group-amount">
                        {money(movement.amount)}
                      </strong>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </div>

        <div className="stack">
          {admin && (
            <section className="card">
              <div className="card-heading">
                <h2>Nuovo conto</h2>
              </div>
              <form onSubmit={createAccount} className="stack">
                <label>
                  Nome
                  <input
                    value={accountName}
                    onChange={(event) => setAccountName(event.target.value)}
                    placeholder="Cassa comune"
                    maxLength={100}
                    required
                  />
                </label>
                <div className="form-grid">
                  <label>
                    Tipo
                    <select
                      value={accountType}
                      onChange={(event) => {
                        const next = event.target.value as AccountType;
                        setAccountType(next);
                        setAccountColor(defaultAccountColor(next));
                      }}
                    >
                      {ACCOUNT_TYPE_OPTIONS.map((option) => (
                        <option key={option.value} value={option.value}>
                          {option.label}
                        </option>
                      ))}
                    </select>
                  </label>
                  <label>
                    Colore
                    <select
                      value={accountColor}
                      onChange={(event) =>
                        setAccountColor(event.target.value as AccountColor)
                      }
                    >
                      {accountColorOptions(accountType).map((option) => (
                        <option key={option.value} value={option.value}>
                          {option.label}
                        </option>
                      ))}
                    </select>
                  </label>
                </div>
                <button
                  type="submit"
                  disabled={busy === "create-account" || !accountName.trim()}
                >
                  {busy === "create-account" ? "Creazione…" : "Crea conto"}
                </button>
              </form>
            </section>
          )}

          {admin && group.accounts.length > 0 && (
            <section className="card">
              <div className="card-heading">
                <h2>Modifica conto</h2>
              </div>
              <form onSubmit={saveAccount} className="stack">
                <label>
                  Conto
                  <select
                    value={editId}
                    onChange={(event) => selectEdit(event.target.value)}
                  >
                    <option value="">Scegli un conto</option>
                    {group.accounts.map((account) => (
                      <option key={account.id} value={account.id}>
                        {account.name}
                      </option>
                    ))}
                  </select>
                </label>
                {editId && (
                  <>
                    <label>
                      Nome
                      <input
                        value={editName}
                        onChange={(event) => setEditName(event.target.value)}
                        required
                      />
                    </label>
                    <div className="form-grid">
                      <label>
                        Tipo
                        <select
                          value={editType}
                          onChange={(event) => {
                            const next = event.target.value as AccountType;
                            setEditType(next);
                            setEditColor(defaultAccountColor(next));
                          }}
                        >
                          {ACCOUNT_TYPE_OPTIONS.map((option) => (
                            <option key={option.value} value={option.value}>
                              {option.label}
                            </option>
                          ))}
                        </select>
                      </label>
                      <label>
                        Colore
                        <select
                          value={editColor}
                          onChange={(event) =>
                            setEditColor(event.target.value as AccountColor)
                          }
                        >
                          {accountColorOptions(editType).map((option) => (
                            <option key={option.value} value={option.value}>
                              {option.label}
                            </option>
                          ))}
                        </select>
                      </label>
                    </div>
                    <button
                      type="submit"
                      disabled={busy === "edit-account" || !editName.trim()}
                    >
                      {busy === "edit-account"
                        ? "Salvataggio…"
                        : "Salva conto"}
                    </button>
                  </>
                )}
              </form>
            </section>
          )}

          <section className="card">
            <div className="card-heading">
              <h2>Ricarica</h2>
            </div>
            {activeAccounts.length === 0 ? (
              <p className="muted small">Crea prima un conto di gruppo.</p>
            ) : personalAccounts.length === 0 ? (
              <p className="notice warning">
                Serve un conto personale attivo per ricaricare la cassa.
              </p>
            ) : (
              <form onSubmit={topup} className="stack">
                <label>
                  Conto di gruppo
                  <select
                    value={topupAccountId}
                    onChange={(event) => setTopupAccountId(event.target.value)}
                    required
                  >
                    {activeAccounts.map((account) => (
                      <option key={account.id} value={account.id}>
                        {account.name} · {money(account.balance)}
                      </option>
                    ))}
                  </select>
                </label>
                <label>
                  Dal conto personale
                  <select
                    value={topupPersonalId}
                    onChange={(event) => setTopupPersonalId(event.target.value)}
                  >
                    {personalAccounts.map((account) => (
                      <option key={account.id} value={account.id}>
                        {account.name} · {money(account.balance)}
                      </option>
                    ))}
                  </select>
                </label>
                <div className="form-grid">
                  <label>
                    Importo
                    <input
                      type="number"
                      step="0.01"
                      min="0.01"
                      value={topupAmount}
                      onChange={(event) => setTopupAmount(event.target.value)}
                      required
                    />
                  </label>
                  <label>
                    Data
                    <input
                      type="date"
                      value={topupDate}
                      onChange={(event) => setTopupDate(event.target.value)}
                      required
                    />
                  </label>
                </div>
                <label>
                  Descrizione (opzionale)
                  <input
                    value={topupDescription}
                    onChange={(event) =>
                      setTopupDescription(event.target.value)
                    }
                    maxLength={255}
                  />
                </label>
                <button type="submit" disabled={busy === "topup"}>
                  {busy === "topup" ? "Ricarica…" : "Ricarica"}
                </button>
              </form>
            )}
          </section>

          {admin && activeAccounts.length >= 2 && (
            <section className="card">
              <div className="card-heading">
                <h2>Trasferimento interno</h2>
              </div>
              <form onSubmit={transfer} className="stack">
                <div className="form-grid">
                  <label>
                    Da
                    <select
                      value={transferFrom}
                      onChange={(event) => setTransferFrom(event.target.value)}
                      required
                    >
                      {activeAccounts.map((account) => (
                        <option key={account.id} value={account.id}>
                          {account.name}
                        </option>
                      ))}
                    </select>
                  </label>
                  <label>
                    A
                    <select
                      value={transferTo}
                      onChange={(event) => setTransferTo(event.target.value)}
                      required
                    >
                      {activeAccounts.map((account) => (
                        <option key={account.id} value={account.id}>
                          {account.name}
                        </option>
                      ))}
                    </select>
                  </label>
                </div>
                <div className="form-grid">
                  <label>
                    Importo
                    <input
                      type="number"
                      step="0.01"
                      min="0.01"
                      value={transferAmount}
                      onChange={(event) => setTransferAmount(event.target.value)}
                      required
                    />
                  </label>
                  <label>
                    Data
                    <input
                      type="date"
                      value={transferDate}
                      onChange={(event) => setTransferDate(event.target.value)}
                      required
                    />
                  </label>
                </div>
                <label>
                  Descrizione (opzionale)
                  <input
                    value={transferDescription}
                    onChange={(event) =>
                      setTransferDescription(event.target.value)
                    }
                    maxLength={255}
                  />
                </label>
                <button type="submit" disabled={busy === "transfer"}>
                  {busy === "transfer" ? "Trasferimento…" : "Trasferisci"}
                </button>
              </form>
            </section>
          )}

          <section className="card">
            <div className="card-heading">
              <h2>Prelievo o rimborso</h2>
            </div>
            {activeAccounts.length === 0 ? (
              <p className="muted small">Crea prima un conto di gruppo.</p>
            ) : (
              <form onSubmit={createRequest} className="stack">
                <div className="form-grid">
                  <label>
                    Tipo
                    <select
                      value={requestKind}
                      onChange={(event) =>
                        setRequestKind(
                          event.target.value as GroupCashRequestKind,
                        )
                      }
                    >
                      <option value="withdrawal">Prelievo libero</option>
                      <option value="reimbursement">Rimborso</option>
                    </select>
                  </label>
                  <label>
                    Conto di gruppo
                    <select
                      value={requestAccountId}
                      onChange={(event) =>
                        setRequestAccountId(event.target.value)
                      }
                      required
                    >
                      {activeAccounts.map((account) => (
                        <option key={account.id} value={account.id}>
                          {account.name} · {money(account.balance)}
                        </option>
                      ))}
                    </select>
                  </label>
                </div>
                {requestKind === "reimbursement" && (
                  <label>
                    Spesa da rimborsare
                    <select
                      value={requestExpenseId}
                      onChange={(event) =>
                        setRequestExpenseId(event.target.value)
                      }
                      required
                    >
                      <option value="">Scegli una spesa</option>
                      {refundableExpenses.map((expense) => (
                        <option key={expense.id} value={expense.id}>
                          {formatDate(expense.date)} ·{" "}
                          {expense.description || "Spesa"} ·{" "}
                          {money(expense.amount)}
                        </option>
                      ))}
                    </select>
                  </label>
                )}
                <div className="form-grid">
                  <label>
                    Importo
                    <input
                      type="number"
                      step="0.01"
                      min="0.01"
                      value={requestAmount}
                      onChange={(event) =>
                        setRequestAmount(event.target.value)
                      }
                      required
                    />
                  </label>
                  <label>
                    Data
                    <input
                      type="date"
                      value={requestDate}
                      onChange={(event) => setRequestDate(event.target.value)}
                      required
                    />
                  </label>
                </div>
                <label>
                  Descrizione (opzionale)
                  <input
                    value={requestDescription}
                    onChange={(event) =>
                      setRequestDescription(event.target.value)
                    }
                    maxLength={255}
                  />
                </label>
                <p className="group-hint">
                  {admin
                    ? "Come admin la richiesta viene approvata subito."
                    : "La richiesta resta in attesa dell’approvazione di un admin."}
                </p>
                <button type="submit" disabled={busy === "request"}>
                  {busy === "request" ? "Invio…" : "Invia richiesta"}
                </button>
              </form>
            )}
          </section>
        </div>
      </div>

      {deleteTarget && (
        <ConfirmModal
          title="Eliminare il conto di gruppo?"
          summary={[
            `«${deleteTarget.name}» · saldo ${money(deleteTarget.balance)}.`,
            "Si può eliminare solo un conto senza movimenti.",
            "L’operazione non si può annullare.",
          ]}
          busy={busy === "delete-account"}
          error={actionError}
          onConfirm={() => void removeAccount()}
          onCancel={() => setDeleteTarget(null)}
        />
      )}
    </div>
  );
}
