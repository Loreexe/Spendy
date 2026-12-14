import {
  useCallback,
  useEffect,
  useMemo,
  useState,
  type FormEvent,
} from "react";
import { Link, useNavigate } from "react-router-dom";
import { Users } from "lucide-react";
import {
  api,
  errorText,
  type Account,
  type GroupDetail,
  type GroupExpense,
  type GroupInvitation,
  type GroupNotification,
  type GroupSummary,
} from "../api";
import { useAuth } from "../auth";
import { ModalFrame } from "../components/accounts/ModalFrame";
import { EmptyState } from "../components/EmptyState";
import {
  AccountAvatar,
  GroupPageSkeleton,
  MemberAvatar,
  avatarTone,
} from "../components/groups/GroupUI";
import { InlineMessage } from "../components/InlineMessage";
import { useToast } from "../components/Toast";
import { formatDate, formatDateTime, money, signedMoney } from "../format";

type GroupBundle = {
  group: GroupSummary;
  detail: GroupDetail | null;
  detailError: string | null;
  expenses: GroupExpense[];
  expensesError: string | null;
};

function ownMemberId(
  detail: GroupDetail | null,
  userId: number | undefined,
): number | null {
  if (!detail || !userId) return null;
  return detail.members.find((member) => member.user === userId)?.id ?? null;
}

function pendingShares(bundle: GroupBundle, userId: number | undefined) {
  const memberId = ownMemberId(bundle.detail, userId);
  if (memberId === null) return [];
  return bundle.expenses.flatMap((expense) =>
    expense.shares
      .filter(
        (share) =>
          share.debtor_member_id === memberId && share.status === "pending",
      )
      .map((share) => ({ expense, share })),
  );
}

function lastActivity(bundle: GroupBundle): string | null {
  const dates = [
    ...bundle.expenses.map((expense) => expense.created_at),
    ...(bundle.detail?.accounts ?? []).map((account) => account.updated_at),
  ].filter(Boolean);
  if (dates.length === 0) return null;
  return dates.sort().at(-1) ?? null;
}

export function GroupsPage() {
  const { user } = useAuth();
  const { notify } = useToast();
  const navigate = useNavigate();
  const [bundles, setBundles] = useState<GroupBundle[]>([]);
  const [invitations, setInvitations] = useState<GroupInvitation[]>([]);
  const [notifications, setNotifications] = useState<GroupNotification[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [inviteTarget, setInviteTarget] = useState<GroupInvitation | null>(
    null,
  );
  const [inviteAccounts, setInviteAccounts] = useState<Account[] | null>(null);
  const [inviteAccountId, setInviteAccountId] = useState("");
  const [inviteLoading, setInviteLoading] = useState(false);
  const [inviteBusy, setInviteBusy] = useState(false);
  const [inviteError, setInviteError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const groupsPromise = api.groups().then((groupsData) =>
        Promise.all(
          groupsData.groups.map(async (group): Promise<GroupBundle> => {
            const [detailResult, expensesResult] = await Promise.allSettled([
              api.group(group.id),
              api.groupExpenses(group.id),
            ]);
            return {
              group,
              detail:
                detailResult.status === "fulfilled" ? detailResult.value : null,
              detailError:
                detailResult.status === "rejected"
                  ? errorText(
                      detailResult.reason,
                      "Dettaglio del gruppo non caricato.",
                    )
                  : null,
              expenses:
                expensesResult.status === "fulfilled"
                  ? expensesResult.value.expenses
                  : [],
              expensesError:
                expensesResult.status === "rejected"
                  ? errorText(
                      expensesResult.reason,
                      "Spese del gruppo non caricate.",
                    )
                  : null,
            };
          }),
        ),
      );
      // Inviti e notifiche procedono in parallelo con i dettagli dei gruppi.
      const [enriched, invitationData, notificationData] = await Promise.all([
        groupsPromise,
        api.groupInvitations(),
        api.groupNotifications(),
      ]);
      setBundles(enriched);
      setInvitations(invitationData.invitations);
      setNotifications(notificationData.notifications);
    } catch (err) {
      setError(errorText(err, "Caricamento dei gruppi non riuscito."));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const derived = useMemo(() => {
    let cash = 0;
    let owedToMe = 0;
    let iOwe = 0;
    let pending = 0;
    let hasIncomplete = false;
    const cards = bundles.map((bundle) => {
      const shares = pendingShares(bundle, user?.id);
      const own = bundle.detail?.balances.members.find(
        (entry) => entry.user_id === user?.id,
      );
      const net = own ? Number(own.net) : null;
      const accounts = bundle.detail?.accounts ?? [];
      if (bundle.detail) {
        cash += Number(bundle.detail.balances.total ?? 0);
        owedToMe += Math.max(0, Number(own?.net ?? 0));
        iOwe += Math.max(0, -Number(own?.net ?? 0));
      }
      pending += shares.length;
      if (bundle.detailError || bundle.expensesError) hasIncomplete = true;
      return {
        bundle,
        shares,
        net,
        accounts,
        pendingCount: shares.length,
        lastActivity: lastActivity(bundle),
      };
    });
    const sortedCards = cards
      .slice()
      .sort((a, b) =>
        (b.lastActivity ?? "").localeCompare(a.lastActivity ?? ""),
      );
    const pendingList = cards.flatMap(({ bundle, shares }) =>
      shares.map((entry) => ({ bundle, ...entry })),
    );
    const accountList = cards.flatMap(({ bundle, accounts }) =>
      accounts.map((account) => ({ bundle, account })),
    );
    return {
      sortedCards,
      pendingList,
      accountList,
      totals: { cash, owedToMe, iOwe, pending },
      hasIncomplete,
    };
  }, [bundles, user?.id]);

  const unread = useMemo(
    () => notifications.filter((item) => !item.is_read),
    [notifications],
  );
  const totals = derived.totals;

  async function loadInviteAccounts() {
    setInviteLoading(true);
    setInviteError(null);
    try {
      const data = await api.accounts();
      // L'API restituisce solo i conti personali non eliminati: escludiamo
      // anche gli archiviati, che il backend non accetta come predefiniti.
      const active = data.accounts.filter((account) => !account.archived);
      setInviteAccounts(active);
      setInviteAccountId(active[0] ? String(active[0].id) : "");
    } catch (err) {
      setInviteAccounts(null);
      setInviteError(
        errorText(err, "Caricamento dei conti personali non riuscito."),
      );
    } finally {
      setInviteLoading(false);
    }
  }

  function openAcceptInvitation(invitation: GroupInvitation) {
    setError(null);
    setInviteTarget(invitation);
    setInviteAccounts(null);
    setInviteAccountId("");
    setInviteError(null);
    void loadInviteAccounts();
  }

  function closeAcceptInvitation() {
    if (inviteBusy) return;
    setInviteTarget(null);
    setInviteAccounts(null);
    setInviteAccountId("");
    setInviteError(null);
  }

  async function confirmAcceptInvitation(event: FormEvent) {
    event.preventDefault();
    if (!inviteTarget) return;
    if (!inviteAccountId) {
      setInviteError("Scegli un conto personale predefinito.");
      return;
    }
    setInviteBusy(true);
    setInviteError(null);
    try {
      await api.acceptGroupInvitation(
        inviteTarget.id,
        Number(inviteAccountId),
      );
      const group = inviteTarget.group;
      const groupName = inviteTarget.group_name;
      setInviteTarget(null);
      setInviteAccounts(null);
      setInviteAccountId("");
      notify(`Sei entrato nel gruppo «${groupName}».`);
      navigate(`/groups/${group}`);
    } catch (err) {
      setInviteError(errorText(err, "Invito non accettato."));
    } finally {
      setInviteBusy(false);
    }
  }

  async function declineInvitation(invitation: GroupInvitation) {
    setBusy(`invite-${invitation.id}`);
    setError(null);
    try {
      await api.declineGroupInvitation(invitation.id);
      setInvitations((current) =>
        current.filter((item) => item.id !== invitation.id),
      );
      notify(`Invito a «${invitation.group_name}» rifiutato.`);
    } catch (err) {
      setError(errorText(err, "Invito non rifiutato."));
    } finally {
      setBusy(null);
    }
  }

  async function markAllRead() {
    setBusy("notifications");
    setError(null);
    try {
      await api.markGroupNotificationsRead();
      setNotifications((current) =>
        current.map((item) => ({
          ...item,
          is_read: true,
          read_at: item.read_at ?? new Date().toISOString(),
        })),
      );
    } catch (err) {
      setError(errorText(err, "Notifiche non aggiornate."));
    } finally {
      setBusy(null);
    }
  }

  if (loading) return <GroupPageSkeleton />;

  return (
    <div className="stack-page">
      <section className="page-heading">
        <div>
          <p className="eyebrow">Condivisione</p>
          <h1>Gruppi</h1>
          <p className="muted">
            {bundles.length === 0
              ? "Nessun gruppo attivo"
              : `${bundles.length} ${
                  bundles.length === 1 ? "gruppo attivo" : "gruppi attivi"
                }`}
            {totals.pending > 0
              ? ` · ${totals.pending} ${
                  totals.pending === 1 ? "azione in attesa" : "azioni in attesa"
                }`
              : ""}
          </p>
        </div>
        <div className="actions">
          <Link to="/groups/new" className="button">
            Nuovo gruppo
          </Link>
        </div>
      </section>

      {error && (
        <div className="error error-stack" role="alert">
          <span>{error}</span>
          <button
            type="button"
            className="secondary small-button"
            onClick={() => void load()}
            disabled={loading}
          >
            Riprova
          </button>
        </div>
      )}

      {derived.hasIncomplete && (
        <div className="notice warning error-stack" role="alert">
          <span>
            Alcuni dati dei gruppi non sono stati caricati: totali e quote
            potrebbero essere incompleti.
          </span>
          <button
            type="button"
            className="secondary small-button"
            onClick={() => void load()}
            disabled={loading}
          >
            Riprova
          </button>
        </div>
      )}

      {invitations.length > 0 && (
        <section className="card">
          <div className="card-heading">
            <h2>Inviti ricevuti</h2>
            <span className="badge pending">{invitations.length}</span>
          </div>
          <ul className="entity-list">
            {invitations.map((invitation) => (
              <li key={invitation.id}>
                <div className="group-row">
                  <MemberAvatar
                    name={invitation.invited_by_name || "Gruppo"}
                    tone={avatarTone(invitation.group_name)}
                  />
                  <div className="group-meta">
                    <strong>{invitation.group_name}</strong>
                    <span className="muted small">
                      Invito di {invitation.invited_by_name || "un membro"} ·
                      scade {formatDateTime(invitation.expires_at, "—")}
                    </span>
                  </div>
                  <div className="group-share-actions">
                    <button
                      type="button"
                      className="secondary"
                      disabled={busy === `invite-${invitation.id}`}
                      onClick={() => void declineInvitation(invitation)}
                    >
                      Rifiuta
                    </button>
                    <button
                      type="button"
                      disabled={busy === `invite-${invitation.id}`}
                      onClick={() => openAcceptInvitation(invitation)}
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

      {bundles.length === 0 && invitations.length === 0 ? (
        error ? null : (
          <section className="card">
            <EmptyState
              illustration="groups"
              title="Nessun gruppo ancora"
              description="Crea un gruppo per dividere spese, tenere una cassa comune e pareggiare i conti con altre persone."
              actionLabel="Crea il primo gruppo"
              onAction={() => navigate("/groups/new")}
            />
          </section>
        )
      ) : (
        <>
          <section className="card">
            <div className="stat-grid">
              <div className="stat">
                <span className="stat-label">Cassa comune</span>
                <strong>{money(totals.cash)}</strong>
                <span className="muted small">Tutti i conti di gruppo</span>
              </div>
              <div className="stat">
                <span className="stat-label">Ti devono</span>
                <strong className="positive">{money(totals.owedToMe)}</strong>
                <span className="muted small">Saldi a tuo favore</span>
              </div>
              <div className="stat">
                <span className="stat-label">Devi</span>
                <strong className="negative">{money(totals.iOwe)}</strong>
                <span className="muted small">Saldi da coprire</span>
              </div>
              <div className="stat">
                <span className="stat-label">Da accettare</span>
                <strong>{totals.pending}</strong>
                <span className="muted small">Quote in attesa</span>
              </div>
            </div>
          </section>

          <div className="two-columns">
            <section className="card">
              <div className="card-heading">
                <h2>Gruppi</h2>
                <span className="muted small">Ordine: attività recente</span>
              </div>
              <ul className="feed">
                {derived.sortedCards.map(
                  ({ bundle, net, pendingCount, accounts }) => {
                    const detailReady = bundle.detail !== null;
                    const loadErrors = [
                      bundle.detailError,
                      bundle.expensesError,
                    ].filter(Boolean);
                    const badge = !detailReady
                      ? { className: "badge rejected", label: "Dati non disponibili" }
                      : net === null
                        ? { className: "badge", label: "Saldo non disponibile" }
                        : net > 0
                          ? { className: "badge ok", label: "A tuo favore" }
                          : net < 0
                            ? { className: "badge pending", label: "Da coprire" }
                            : pendingCount > 0
                              ? {
                                  className: "badge pending",
                                  label: `${pendingCount} ${
                                    pendingCount === 1 ? "quota" : "quote"
                                  }`,
                                }
                              : { className: "badge ok", label: "In pari" };
                    return (
                      <li className="feed-card" key={bundle.group.id}>
                        <div className="feed-head">
                          <span className="group-avatar" aria-hidden="true">
                            <Users />
                          </span>
                          <div className="group-meta">
                            <strong>{bundle.group.name}</strong>
                            <span className="muted small">
                              {bundle.group.member_count}{" "}
                              {bundle.group.member_count === 1
                                ? "membro"
                                : "membri"}{" "}
                              ·{" "}
                              {detailReady
                                ? `cassa ${money(
                                    bundle.detail?.balances.total ?? 0,
                                  )}`
                                : "cassa non disponibile"}
                            </span>
                          </div>
                          <strong
                            className={
                              net === null
                                ? "muted"
                                : net > 0
                                  ? "positive"
                                  : net < 0
                                    ? "negative"
                                    : "muted"
                            }
                          >
                            {detailReady && net !== null
                              ? signedMoney(net)
                              : "—"}
                          </strong>
                        </div>
                        <div className="feed-body">
                          {loadErrors.length > 0 ? (
                            <span className="error-text">
                              Dati non caricati: {loadErrors.join(" · ")}
                            </span>
                          ) : (
                            <>
                              {pendingCount > 0
                                ? `${pendingCount} ${
                                    pendingCount === 1
                                      ? "quota da accettare"
                                      : "quote da accettare"
                                  }`
                                : "Nessuna quota in attesa"}
                              {accounts.length > 0
                                ? ` · ${accounts.length} ${
                                    accounts.length === 1 ? "conto" : "conti"
                                  }`
                                : ""}
                            </>
                          )}
                        </div>
                        <div className="feed-foot">
                          <span className={badge.className}>
                            {badge.label}
                          </span>
                          <Link
                            to={`/groups/${bundle.group.id}`}
                            className="button secondary"
                          >
                            Apri
                          </Link>
                        </div>
                      </li>
                    );
                  },
                )}
              </ul>
            </section>

            <div className="stack">
              <section className="card">
                <div className="card-heading">
                  <h2>Da fare</h2>
                  {totals.pending > 0 && (
                    <span className="badge pending">{totals.pending}</span>
                  )}
                </div>
                {derived.pendingList.length === 0 ? (
                  <p className="muted small">Nessuna quota da accettare.</p>
                ) : (
                  <ul className="entity-list">
                    {derived.pendingList.map(({ bundle, expense, share }) => (
                      <li key={`${expense.id}-${share.id}`}>
                        <div className="group-row">
                          <MemberAvatar name={share.debtor_name} />
                          <div className="group-meta">
                            <strong>
                              La tua quota · {money(share.amount)}
                            </strong>
                            <span className="muted small">
                              {expense.description || "Spesa"} ·{" "}
                              {bundle.group.name} · {formatDate(expense.date)}
                            </span>
                          </div>
                          <Link
                            to={`/groups/${bundle.group.id}`}
                            className="button secondary"
                          >
                            Apri
                          </Link>
                        </div>
                      </li>
                    ))}
                  </ul>
                )}
              </section>

              <section className="card">
                <div className="card-heading">
                  <h2>Notifiche</h2>
                  {unread.length > 0 && (
                    <button
                      type="button"
                      className="secondary"
                      disabled={busy === "notifications"}
                      onClick={() => void markAllRead()}
                    >
                      Segna lette
                    </button>
                  )}
                </div>
                {notifications.length === 0 ? (
                  <p className="muted small">Nessuna notifica.</p>
                ) : (
                  <ul className="feed">
                    {notifications.slice(0, 6).map((notification) => (
                      <li className="feed-card" key={notification.id}>
                        <div className="feed-head">
                          <span
                            className={`badge${
                              notification.is_read ? "" : " pending"
                            }`}
                          >
                            {notification.group_name}
                          </span>
                          <span className="muted small">
                            {formatDateTime(notification.created_at, "—")}
                          </span>
                        </div>
                        <div className="feed-body">{notification.message}</div>
                      </li>
                    ))}
                  </ul>
                )}
              </section>

              {derived.accountList.length > 0 && (
                <section className="card">
                  <div className="card-heading">
                    <h2>Cassa</h2>
                    <span className="muted small">Conti di gruppo</span>
                  </div>
                  <ul className="entity-list">
                    {derived.accountList.map(({ bundle, account }) => (
                      <li key={`${bundle.group.id}-${account.id}`}>
                        <div className="group-row">
                          <AccountAvatar
                            type={account.type}
                            color={account.color}
                          />
                          <div className="group-meta">
                            <strong>{account.name}</strong>
                            <span className="muted small">
                              {bundle.group.name}
                            </span>
                          </div>
                          <strong className="group-amount">
                            {money(account.balance)}
                          </strong>
                        </div>
                      </li>
                    ))}
                  </ul>
                </section>
              )}
            </div>
          </div>
        </>
      )}

      {inviteTarget && (
        <ModalFrame
          label="Scegli il conto personale"
          onClose={closeAcceptInvitation}
          dismissible={!inviteBusy}
        >
          <form className="accounts-form" onSubmit={confirmAcceptInvitation}>
            <h2 className="accounts-modal-title">
              Entra in «{inviteTarget.group_name}»
            </h2>
            {inviteError && (
              <InlineMessage tone="error">{inviteError}</InlineMessage>
            )}
            {inviteLoading || (inviteAccounts === null && !inviteError) ? (
              <p className="muted small" role="status">
                Caricamento dei conti personali…
              </p>
            ) : inviteAccounts === null ? (
              <div className="actions">
                <button
                  type="button"
                  className="secondary"
                  onClick={() => void loadInviteAccounts()}
                  disabled={inviteLoading}
                >
                  Riprova
                </button>
                <button
                  type="button"
                  className="secondary"
                  onClick={closeAcceptInvitation}
                >
                  Annulla
                </button>
              </div>
            ) : inviteAccounts.length === 0 ? (
              <>
                <p className="notice warning">
                  Per entrare nel gruppo serve un conto personale attivo.
                  Creane uno e riprova.
                </p>
                <div className="actions accounts-form-actions">
                  <Link
                    to="/accounts"
                    className="button"
                    onClick={closeAcceptInvitation}
                  >
                    Crea un conto
                  </Link>
                  <button
                    type="button"
                    className="secondary"
                    onClick={closeAcceptInvitation}
                  >
                    Chiudi
                  </button>
                </div>
              </>
            ) : (
              <>
                <p className="muted small">
                  Scegli il conto personale predefinito per questo gruppo.
                </p>
                <label>
                  Conto personale predefinito
                  <select
                    value={inviteAccountId}
                    onChange={(event) =>
                      setInviteAccountId(event.target.value)
                    }
                    disabled={inviteBusy}
                    required
                  >
                    {inviteAccounts.map((account) => (
                      <option key={account.id} value={account.id}>
                        {account.name} · {money(account.balance)}
                      </option>
                    ))}
                  </select>
                </label>
                <div className="actions accounts-form-actions">
                  <button
                    type="submit"
                    disabled={inviteBusy || !inviteAccountId}
                  >
                    {inviteBusy ? "Accettazione…" : "Accetta invito"}
                  </button>
                  <button
                    type="button"
                    className="secondary"
                    onClick={closeAcceptInvitation}
                    disabled={inviteBusy}
                  >
                    Annulla
                  </button>
                </div>
              </>
            )}
          </form>
        </ModalFrame>
      )}
    </div>
  );
}
