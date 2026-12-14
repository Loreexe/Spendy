import { useMemo, useState } from "react";
import { Link, useParams } from "react-router-dom";
import {
  ArrowRight,
  Plus,
} from "lucide-react";
import {
  api,
  type GroupCashRequest,
  type GroupDetail,
  type GroupExpense,
  type GroupSettlement,
} from "../api";
import { useAuth } from "../auth";
import { ConfirmModal } from "../components/ConfirmModal";
import {
  AccountAvatar,
  GroupPageSkeleton,
  GroupRefreshError,
  GroupTabs,
  MemberAvatar,
  avatarTone,
  cashBadgeClass,
  cashRequestAmounts,
  expenseBadgeClass,
  isAdminRole,
  roleLabel,
  useGroupLoad,
  useGroupRunner,
} from "../components/groups/GroupUI";
import { InlineMessage } from "../components/InlineMessage";
import { useToast } from "../components/Toast";
import { formatDate, formatDateTime, money, signedMoney } from "../format";

type FeedEntry =
  | { kind: "expense"; at: string; expense: GroupExpense }
  | { kind: "settlement"; at: string; settlement: GroupSettlement }
  | { kind: "cash"; at: string; request: GroupCashRequest };

export function GroupDetailPage() {
  const params = useParams();
  const groupId = Number(params.groupId);
  const { user } = useAuth();
  const { notify } = useToast();
  const [group, setGroup] = useState<GroupDetail | null>(null);
  const [expenses, setExpenses] = useState<GroupExpense[]>([]);
  const [settlements, setSettlements] = useState<GroupSettlement[]>([]);
  const [cashRequests, setCashRequests] = useState<GroupCashRequest[]>([]);
  const [deleteTarget, setDeleteTarget] = useState<GroupExpense | null>(null);
  const [reduceAmounts, setReduceAmounts] = useState<Record<number, string>>({});
  const { loading, error, refreshError, load } = useGroupLoad({
    groupId,
    read: async (id) => {
      const [groupData, expensesData, settlementsData, cashData] =
        await Promise.all([
          api.group(id),
          api.groupExpenses(id),
          api.groupSettlements(id),
          api.groupCashRequests(id),
        ]);
      return {
        groupData,
        expenses: expensesData.expenses,
        settlements: settlementsData.settlements,
        cashRequests: cashData.requests,
      };
    },
    apply: (data) => {
      setGroup(data.groupData);
      setExpenses(data.expenses);
      setSettlements(data.settlements);
      setCashRequests(data.cashRequests);
    },
    fallbackError: "Caricamento del gruppo non riuscito.",
  });
  const {
    busy,
    actionError,
    message,
    setActionError,
    run,
  } = useGroupRunner();

  const ownMember = useMemo(
    () =>
      group?.members.find(
        (member) => member.user === user?.id && member.is_active,
      ) ?? null,
    [group?.members, user?.id],
  );
  const activeMembers = useMemo(
    () => (group?.members ?? []).filter((member) => member.is_active),
    [group?.members],
  );
  const admin = isAdminRole(group?.role ?? null);
  const ownBalance = group?.balances.members.find(
    (entry) => entry.user_id === user?.id,
  );

  const pendingOwnShares = useMemo(() => {
    if (!ownMember) return [];
    return expenses.flatMap((expense) =>
      expense.shares
        .filter(
          (share) =>
            share.debtor_member_id === ownMember.id &&
            share.status === "pending",
        )
        .map((share) => ({ expense, share })),
    );
  }, [expenses, ownMember]);

  const pendingGroupExpenses = useMemo(
    () =>
      expenses.filter(
        (expense) => expense.status === "pending" && expense.source === "group",
      ),
    [expenses],
  );
  const pendingCashRequests = useMemo(
    () => cashRequests.filter((request) => request.status === "pending"),
    [cashRequests],
  );
  const contestedShares = useMemo(
    () =>
      expenses.flatMap((expense) =>
        expense.shares
          .filter((share) => share.status === "contested")
          .map((share) => ({ expense, share })),
      ),
    [expenses],
  );

  const feed = useMemo<FeedEntry[]>(() => {
    const entries: FeedEntry[] = [
      ...expenses.map((expense) => ({
        kind: "expense" as const,
        at: expense.created_at,
        expense,
      })),
      ...settlements.map((settlement) => ({
        kind: "settlement" as const,
        at: settlement.created_at,
        settlement,
      })),
      ...cashRequests.map((request) => ({
        kind: "cash" as const,
        at: request.created_at,
        request,
      })),
    ];
    return entries.sort((a, b) => b.at.localeCompare(a.at)).slice(0, 14);
  }, [cashRequests, expenses, settlements]);

  const ownPairwise = useMemo(() => {
    if (!group || !ownMember) return [];
    return group.balances.pairwise
      .filter(
        (entry) =>
          entry.debtor_member_id === ownMember.id ||
          entry.payer_member_id === ownMember.id,
      )
      .map((entry) => {
        const iAmDebtor = entry.debtor_member_id === ownMember.id;
        const otherId = iAmDebtor
          ? entry.payer_member_id
          : entry.debtor_member_id;
        const other = group.balances.members.find(
          (member) => member.member_id === otherId,
        );
        return { ...entry, iAmDebtor, other };
      });
  }, [group, ownMember]);

  function runReload(
    key: string,
    action: () => Promise<unknown>,
    success: string,
  ) {
    return run(key, action, success, { reload: () => load(true) });
  }

  async function respondShare(
    shareId: number,
    status: "accepted" | "rejected",
  ) {
    await runReload(
      `share-${shareId}`,
      () => api.respondGroupShare(groupId, shareId, status),
      status === "accepted" ? "Quota accettata." : "Quota rifiutata.",
    );
  }

  async function resolveShare(
    shareId: number,
    resolution: "accept" | "reduce" | "cancel",
  ) {
    const amount = reduceAmounts[shareId]?.trim();
    await runReload(
      `resolve-${shareId}`,
      () => api.resolveGroupShare(groupId, shareId, resolution, amount || null),
      resolution === "cancel"
        ? "Quota annullata."
        : resolution === "reduce"
          ? "Quota ridotta."
          : "Quota accettata.",
    );
  }

  async function removeExpense() {
    if (!deleteTarget) return;
    await run(
      "delete-expense",
      () => api.deleteGroupExpense(groupId, deleteTarget.id),
      "Spesa eliminata.",
      {
        notify,
        fallbackError: "Eliminazione non riuscita.",
        onSuccess: () => setDeleteTarget(null),
        reload: () => load(true),
      },
    );
  }

  if (loading) return <GroupPageSkeleton />;
  if (error || !group) {
    return (
      <div className="stack-page">
        <section className="page-heading">
          <div>
            <p className="eyebrow">Gruppi</p>
            <h1>Gruppo</h1>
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

  return (
    <div className="stack-page">
      <section className="page-heading">
        <div>
          <p className="eyebrow">Gruppi / {group.name}</p>
          <h1>{group.name}</h1>
          <p className="muted">
            {group.member_count}{" "}
            {group.member_count === 1 ? "membro" : "membri"} · cassa{" "}
            {money(group.balances.total)}
          </p>
        </div>
        <div className="actions">
          <Link
            to={`/groups/${group.id}/expenses/new`}
            className="button"
          >
            <Plus size={18} aria-hidden="true" />
            Nuova spesa
          </Link>
        </div>
      </section>

      <GroupTabs groupId={group.id} />

      <GroupRefreshError
        message={refreshError}
        onRetry={() => void load(true)}
      />

      {message && <InlineMessage>{message}</InlineMessage>}
      {actionError && <InlineMessage tone="error">{actionError}</InlineMessage>}

      <section className="card group-cover">
        <div className="card-heading">
          <div>
            <h2>{group.name}</h2>
            <p className="muted small" style={{ margin: 0 }}>
              {roleLabel(group.role)} ·{" "}
              {group.default_account
                ? `conto predefinito ${group.default_account.name}`
                : "nessun conto predefinito"}
            </p>
          </div>
          {pendingOwnShares.length > 0 ? (
            <span className="badge pending">
              {pendingOwnShares.length}{" "}
              {pendingOwnShares.length === 1 ? "quota da accettare" : "quote da accettare"}
            </span>
          ) : (
            <span className="badge ok">Nessuna quota in attesa</span>
          )}
        </div>
        <div className="member-avatars">
          {activeMembers.slice(0, 8).map((member) => (
            <MemberAvatar
              key={member.id}
              name={member.display_name}
              tone={avatarTone(member.id)}
            />
          ))}
          <span className="muted small" style={{ marginLeft: "0.5rem" }}>
            {activeMembers.map((member) => member.display_name).join(", ")}
          </span>
        </div>
      </section>

      <div className="two-columns">
        <section className="card">
          <div className="card-heading">
            <h2>Bacheca</h2>
            <span className="muted small">Ultimi eventi</span>
          </div>
          {feed.length === 0 ? (
            <p className="muted small">
              Nessun evento ancora. Registra la prima spesa o ricarica la cassa.
            </p>
          ) : (
            <ul className="feed">
              {feed.map((entry) => {
                if (entry.kind === "expense") {
                  const expense = entry.expense;
                  const ownShare = expense.shares.find(
                    (share) => share.debtor_member_id === ownMember?.id,
                  );
                  const accepted = expense.shares.filter(
                    (share) =>
                      share.status === "accepted" || share.status === "resolved",
                  ).length;
                  const canDelete =
                    !expense.is_locked &&
                    (admin || expense.payer_member_id === ownMember?.id);
                  const canEdit =
                    !expense.is_locked &&
                    expense.status !== "rejected" &&
                    (admin || expense.payer_member_id === ownMember?.id);
                  return (
                    <li className="feed-card" key={`expense-${expense.id}`}>
                      <div className="feed-head">
                        <MemberAvatar
                          name={expense.payer_name || "Spesa"}
                          tone={avatarTone(expense.payer_name || expense.id)}
                        />
                        <div className="group-meta">
                          <strong>
                            {expense.description || "Spesa di gruppo"}
                          </strong>
                          <span className="muted small">
                            {formatDate(expense.date)} · pagata da{" "}
                            {expense.payer_name || "—"} · {expense.source_label}
                          </span>
                        </div>
                        <span className={expenseBadgeClass(expense.status)}>
                          {expense.status_label}
                        </span>
                      </div>
                      <div className="feed-body">
                        <div className="big">{money(expense.amount)}</div>
                        {expense.shares.length > 0 && (
                          <div className="muted small">
                            Quote: {accepted}/{expense.shares.length} accettate
                            {expense.is_locked ? " · bloccata" : ""}
                          </div>
                        )}
                        {ownShare && ownShare.status === "pending" && (
                          <div className="group-share-actions" style={{ marginTop: "0.5rem" }}>
                            <span className="muted small">
                              La tua quota: {money(ownShare.amount)}
                            </span>
                            <button
                              type="button"
                              className="secondary"
                              disabled={busy === `share-${ownShare.id}`}
                              onClick={() =>
                                void respondShare(ownShare.id, "rejected")
                              }
                            >
                              Rifiuta
                            </button>
                            <button
                              type="button"
                              disabled={busy === `share-${ownShare.id}`}
                              onClick={() =>
                                void respondShare(ownShare.id, "accepted")
                              }
                            >
                              Accetta
                            </button>
                          </div>
                        )}
                        {ownShare && ownShare.status !== "pending" && (
                          <div className="muted small" style={{ marginTop: "0.35rem" }}>
                            La tua quota: {money(ownShare.amount)} ·{" "}
                            {ownShare.status_label}
                          </div>
                        )}
                      </div>
                      <div className="feed-foot">
                        <span className="muted small">
                          {formatDateTime(expense.created_at, "—")}
                        </span>
                        <div className="actions">
                          {expense.status === "pending" && admin && (
                            <button
                              type="button"
                              disabled={busy === `approve-${expense.id}`}
                              onClick={() =>
                                void runReload(
                                  `approve-${expense.id}`,
                                  () =>
                                    api.approveGroupExpense(
                                      group.id,
                                      expense.id,
                                    ),
                                  "Spesa approvata.",
                                )
                              }
                            >
                              Approva
                            </button>
                          )}
                          {canEdit && (
                            <Link
                              to={`/groups/${group.id}/expenses/${expense.id}/edit`}
                              className="button secondary"
                            >
                              Modifica
                            </Link>
                          )}
                          {canDelete && (
                            <button
                              type="button"
                              className="danger"
                              onClick={() => {
                                setActionError(null);
                                setDeleteTarget(expense);
                              }}
                            >
                              Elimina
                            </button>
                          )}
                        </div>
                      </div>
                    </li>
                  );
                }

                if (entry.kind === "settlement") {
                  const settlement = entry.settlement;
                  return (
                    <li className="feed-card" key={`settlement-${settlement.id}`}>
                      <div className="feed-head">
                        <MemberAvatar
                          name={settlement.from_name}
                          tone={avatarTone(settlement.from_name)}
                        />
                        <div className="group-meta">
                          <strong>
                            {settlement.from_name} → {settlement.to_name}
                          </strong>
                          <span className="muted small">
                            Pareggiamento · {formatDate(settlement.date)}
                          </span>
                        </div>
                        <strong className="group-amount">
                          {money(settlement.amount)}
                        </strong>
                      </div>
                      {Number(settlement.credit_amount) > 0 && (
                        <div className="feed-body muted small">
                          Credito residuo: {money(settlement.credit_amount)}
                        </div>
                      )}
                    </li>
                  );
                }

                const request = entry.request;
                const isOwnRequest = request.member_id === ownMember?.id;
                const { paidCents, paid, remaining } =
                  cashRequestAmounts(request);
                return (
                  <li className="feed-card" key={`cash-${request.id}`}>
                    <div className="feed-head">
                      <MemberAvatar
                        name={
                          group.members.find(
                            (member) => member.id === request.member_id,
                          )?.display_name ?? "Cassa"
                        }
                        tone={avatarTone(request.member_id ?? request.id)}
                      />
                      <div className="group-meta">
                        <strong>{request.kind_label}</strong>
                        <span className="muted small">
                          {formatDate(request.date)} ·{" "}
                          {request.description || "Richiesta di cassa"}
                        </span>
                      </div>
                      <span className={cashBadgeClass(request.status)}>
                        {request.status_label}
                      </span>
                    </div>
                    <div className="feed-body">
                      <div className="big">{money(request.amount)}</div>
                      {paidCents > 0 && (
                        <div className="muted small">
                          Pagato: {money(paid)}
                          {remaining > 0 && request.status === "pending"
                            ? ` · Residuo: ${money(remaining)}`
                            : ""}
                        </div>
                      )}
                    </div>
                    <div className="feed-foot">
                      <span className="muted small">
                        {formatDateTime(request.created_at, "—")}
                      </span>
                      <div className="actions">
                        {request.status === "pending" && admin && (
                          <>
                            <button
                              type="button"
                              className="secondary"
                              disabled={busy === `reject-${request.id}`}
                              onClick={() =>
                                void runReload(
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
                                void runReload(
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
                        {request.status === "pending" &&
                          isOwnRequest &&
                          !admin && (
                            <button
                              type="button"
                              className="secondary"
                              disabled={busy === `cancel-${request.id}`}
                              onClick={() =>
                                void runReload(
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
                    </div>
                  </li>
                );
              })}
            </ul>
          )}
        </section>

        <div className="stack">
          <section className="card">
            <div className="card-heading">
              <h2>Saldi</h2>
              {ownBalance && Number(ownBalance.net) !== 0 ? (
                <span
                  className={
                    Number(ownBalance.net) > 0 ? "badge ok" : "badge pending"
                  }
                >
                  {Number(ownBalance.net) > 0 ? "a tuo favore" : "da coprire"}
                </span>
              ) : (
                <span className="badge ok">in pari</span>
              )}
            </div>
            <p className="muted small">Saldo netto</p>
            <p
              className={`group-amount ${
                Number(ownBalance?.net ?? 0) > 0
                  ? "positive"
                  : Number(ownBalance?.net ?? 0) < 0
                    ? "negative"
                    : ""
              }`}
              style={{ fontSize: "1.6rem", fontWeight: 700, margin: "0 0 0.75rem" }}
            >
              {ownBalance ? signedMoney(ownBalance.net) : "—"}
            </p>
            <p className="group-hint" style={{ marginBottom: "0.75rem" }}>
              I saldi includono solo le quote accettate o risolte; quelle ancora
              in attesa non sono conteggiate.
            </p>
            {ownPairwise.length === 0 ? (
              <p className="muted small">Nessun saldo aperto con altri membri.</p>
            ) : (
              <ul className="entity-list">
                {ownPairwise.slice(0, 8).map((entry) => (
                  <li key={`${entry.debtor_member_id}-${entry.payer_member_id}`}>
                    <div className="group-row">
                      <MemberAvatar
                        name={entry.other?.display_name ?? "Membro"}
                        tone={avatarTone(entry.other?.member_id ?? 0)}
                      />
                      <div className="group-meta">
                        <strong>{entry.other?.display_name ?? "Membro"}</strong>
                        <span className="muted small">
                          {entry.iAmDebtor ? "devi a questa persona" : "ti deve"}
                        </span>
                      </div>
                      <strong
                        className={entry.iAmDebtor ? "negative" : "positive"}
                      >
                        {money(entry.amount)}
                      </strong>
                    </div>
                  </li>
                ))}
              </ul>
            )}
            <div className="actions" style={{ marginTop: "0.75rem" }}>
              <Link
                to={`/groups/${group.id}/settlements`}
                className="button secondary"
              >
                Pareggiamenti
              </Link>
            </div>
          </section>

          {pendingOwnShares.length > 0 && (
            <section className="card">
              <div className="card-heading">
                <h2>Quote da accettare</h2>
                <span className="badge pending">
                  {pendingOwnShares.length}
                </span>
              </div>
              <ul className="entity-list">
                {pendingOwnShares.map(({ expense, share }) => (
                  <li key={`own-share-${share.id}`}>
                    <div className="group-row">
                      <MemberAvatar
                        name={expense.description || "Spesa"}
                        tone={avatarTone(expense.id)}
                      />
                      <div className="group-meta">
                        <strong>
                          {expense.description || "Spesa"} ·{" "}
                          {money(share.amount)}
                        </strong>
                        <span className="muted small">
                          Pagata da {expense.payer_name || "un membro"} ·{" "}
                          {formatDate(expense.date)}
                        </span>
                      </div>
                      <div className="group-share-actions">
                        <button
                          type="button"
                          className="secondary"
                          disabled={busy === `share-${share.id}`}
                          onClick={() =>
                            void respondShare(share.id, "rejected")
                          }
                        >
                          Rifiuta
                        </button>
                        <button
                          type="button"
                          disabled={busy === `share-${share.id}`}
                          onClick={() =>
                            void respondShare(share.id, "accepted")
                          }
                        >
                          Accetta
                        </button>
                      </div>
                    </div>
                  </li>
                ))}
              </ul>
            </section>
          )}

          <section className="card">
            <div className="card-heading">
              <h2>Cassa</h2>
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
                  <li key={account.id}>
                    <div className="group-row">
                      <AccountAvatar type={account.type} color={account.color} />
                      <div className="group-meta">
                        <strong>{account.name}</strong>
                        <span className="muted small">
                          {account.type_label}
                          {account.archived ? " · archiviato" : ""}
                        </span>
                      </div>
                      <strong className="group-amount">
                        {money(account.balance)}
                      </strong>
                    </div>
                  </li>
                ))}
              </ul>
            )}
            <div className="actions" style={{ marginTop: "0.75rem" }}>
              <Link
                to={`/groups/${group.id}/cash`}
                className="button secondary"
              >
                Gestisci cassa
              </Link>
            </div>
          </section>

          {admin &&
            (pendingGroupExpenses.length > 0 ||
              pendingCashRequests.length > 0 ||
              contestedShares.length > 0) && (
              <section className="card">
                <div className="card-heading">
                  <h2>Da approvare</h2>
                  <span className="badge pending">
                    {pendingGroupExpenses.length +
                      pendingCashRequests.length +
                      contestedShares.length}
                  </span>
                </div>
                <ul className="entity-list">
                  {pendingGroupExpenses.map((expense) => (
                    <li key={`pending-expense-${expense.id}`}>
                      <div className="group-row">
                        <MemberAvatar
                          name={expense.payer_name || "Spesa"}
                          tone={avatarTone(expense.payer_name || expense.id)}
                        />
                        <div className="group-meta">
                          <strong>
                            {expense.description || "Spesa di gruppo"} ·{" "}
                            {money(expense.amount)}
                          </strong>
                          <span className="muted small">Spesa da approvare</span>
                        </div>
                        <div className="group-share-actions">
                          {!expense.is_locked &&
                            expense.status !== "rejected" && (
                              <Link
                                to={`/groups/${group.id}/expenses/${expense.id}/edit`}
                                className="button secondary"
                              >
                                Modifica
                              </Link>
                            )}
                          <button
                            type="button"
                            disabled={busy === `approve-${expense.id}`}
                            onClick={() =>
                              void runReload(
                                `approve-${expense.id}`,
                                () =>
                                  api.approveGroupExpense(group.id, expense.id),
                                "Spesa approvata.",
                              )
                            }
                          >
                            Approva
                          </button>
                        </div>
                      </div>
                    </li>
                  ))}
                  {pendingCashRequests.map((request) => {
                    const { paidCents, paid, remaining } =
                      cashRequestAmounts(request);
                    return (
                      <li key={`pending-cash-${request.id}`}>
                        <div className="group-row">
                          <MemberAvatar
                            name={
                              group.members.find(
                                (member) => member.id === request.member_id,
                              )?.display_name ?? "Cassa"
                            }
                            tone={avatarTone(request.member_id ?? request.id)}
                          />
                          <div className="group-meta">
                            <strong>
                              {request.kind_label} · {money(request.amount)}
                            </strong>
                            <span className="muted small">
                              {request.description || "Richiesta di cassa"}
                              {paidCents > 0
                                ? ` · Pagato ${money(paid)}`
                                : ""}
                              {paidCents > 0 && remaining > 0
                                ? ` · Residuo ${money(remaining)}`
                                : ""}
                            </span>
                          </div>
                          <div className="group-share-actions">
                            <button
                              type="button"
                              className="secondary"
                              disabled={busy === `reject-${request.id}`}
                              onClick={() =>
                                void runReload(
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
                                void runReload(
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
                          </div>
                        </div>
                      </li>
                    );
                  })}
                  {contestedShares.map(({ expense, share }) => (
                    <li key={`contested-${share.id}`}>
                      <div className="group-row">
                        <MemberAvatar
                          name={share.debtor_name}
                          tone={avatarTone(share.debtor_name)}
                        />
                        <div className="group-meta">
                          <strong>
                            Quota contestata · {money(share.amount)}
                          </strong>
                          <span className="muted small">
                            {expense.description || "Spesa"} ·{" "}
                            {share.response_note || "nessuna nota"}
                          </span>
                          <div className="group-inline-form" style={{ marginTop: "0.4rem" }}>
                            <input
                              type="number"
                              step="0.01"
                              min="0.01"
                              placeholder="Importo ridotto"
                              aria-label={`Importo ridotto per la quota di ${share.debtor_name}`}
                              value={reduceAmounts[share.id] ?? ""}
                              onChange={(event) =>
                                setReduceAmounts((current) => ({
                                  ...current,
                                  [share.id]: event.target.value,
                                }))
                              }
                            />
                            <button
                              type="button"
                              className="secondary"
                              disabled={
                                busy === `resolve-${share.id}` ||
                                !reduceAmounts[share.id]?.trim()
                              }
                              onClick={() =>
                                void resolveShare(share.id, "reduce")
                              }
                            >
                              Riduci
                            </button>
                          </div>
                        </div>
                        <div className="group-share-actions">
                          <button
                            type="button"
                            className="secondary"
                            disabled={busy === `resolve-${share.id}`}
                            onClick={() => void resolveShare(share.id, "cancel")}
                          >
                            Annulla
                          </button>
                          <button
                            type="button"
                            disabled={busy === `resolve-${share.id}`}
                            onClick={() => void resolveShare(share.id, "accept")}
                          >
                            Accetta
                          </button>
                        </div>
                      </div>
                    </li>
                  ))}
                </ul>
              </section>
            )}

          <section className="card">
            <div className="card-heading">
              <h2>Membri</h2>
              <span className="badge">{activeMembers.length}</span>
            </div>
            <ul className="entity-list">
              {activeMembers.slice(0, 6).map((member) => (
                <li key={member.id}>
                  <div className="group-row">
                    <MemberAvatar
                      name={member.display_name}
                      tone={avatarTone(member.id)}
                    />
                    <div className="group-meta">
                      <strong>{member.display_name}</strong>
                      <span className="muted small">{member.role_label}</span>
                    </div>
                  </div>
                </li>
              ))}
            </ul>
            <div className="actions" style={{ marginTop: "0.75rem" }}>
              <Link
                to={`/groups/${group.id}/members`}
                className="button secondary"
              >
                Gestisci membri
                <ArrowRight size={16} aria-hidden="true" />
              </Link>
            </div>
          </section>
        </div>
      </div>

      {deleteTarget && (
        <ConfirmModal
          title="Eliminare la spesa?"
          summary={[
            `«${deleteTarget.description || "Spesa di gruppo"}» · ${money(
              deleteTarget.amount,
            )}.`,
            "Le quote collegate vengono rimosse.",
            "L’operazione non si può annullare.",
          ]}
          busy={busy === "delete-expense"}
          error={actionError}
          onConfirm={() => void removeExpense()}
          onCancel={() => setDeleteTarget(null)}
        />
      )}
    </div>
  );
}
