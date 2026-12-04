import { useCallback, useEffect, useMemo, useState, type FormEvent } from "react";
import { Link, useParams } from "react-router-dom";
import {
  api,
  errorText,
  type GroupDetail,
  type GroupExpense,
  type GroupSettlement,
} from "../api";
import { useAuth } from "../auth";
import {
  GroupPageSkeleton,
  GroupTabs,
  MemberAvatar,
  avatarTone,
  shareBadgeClass,
} from "../components/groups/GroupUI";
import { InlineMessage } from "../components/InlineMessage";
import { useToast } from "../components/Toast";
import { formatDate, money, signedMoney, todayISO } from "../format";

export function GroupSettlementsPage() {
  const params = useParams();
  const groupId = Number(params.groupId);
  const { user } = useAuth();
  const { notify } = useToast();
  const [group, setGroup] = useState<GroupDetail | null>(null);
  const [expenses, setExpenses] = useState<GroupExpense[]>([]);
  const [settlements, setSettlements] = useState<GroupSettlement[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [fromMemberId, setFromMemberId] = useState("");
  const [toMemberId, setToMemberId] = useState("");
  const [amount, setAmount] = useState("");
  const [date, setDate] = useState(todayISO());
  const [note, setNote] = useState("");

  const load = useCallback(
    async (silent = false) => {
      if (!Number.isFinite(groupId)) {
        setError("Gruppo non valido.");
        setLoading(false);
        return;
      }
      if (!silent) setLoading(true);
      try {
        const [groupData, expensesData, settlementData] = await Promise.all([
          api.group(groupId),
          api.groupExpenses(groupId),
          api.groupSettlements(groupId),
        ]);
        setGroup(groupData);
        setExpenses(expensesData.expenses);
        setSettlements(settlementData.settlements);
        setError(null);
      } catch (err) {
        setError(errorText(err, "Caricamento non riuscito."));
      } finally {
        if (!silent) setLoading(false);
      }
    },
    [groupId],
  );

  useEffect(() => {
    void load();
  }, [load]);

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
  const canSettleForOthers =
    group?.role === "admin" || group?.role === "permanent_admin";
  const ownBalance = group?.balances.members.find(
    (entry) => entry.user_id === user?.id,
  );
  const openShares = useMemo(
    () =>
      expenses.flatMap((expense) =>
        expense.shares
          .filter(
            (share) =>
              Number(share.remaining) > 0 &&
              (share.status === "pending" ||
                share.status === "accepted" ||
                share.status === "resolved" ||
                share.status === "contested"),
          )
          .map((share) => ({ expense, share })),
      ),
    [expenses],
  );

  useEffect(() => {
    if (!group || activeMembers.length === 0) return;
    setFromMemberId((current) =>
      current || String(ownMember?.id ?? activeMembers[0].id),
    );
    setToMemberId((current) => {
      if (current) return current;
      const other = activeMembers.find((member) => member.id !== ownMember?.id);
      return String(other?.id ?? activeMembers[0].id);
    });
  }, [activeMembers, group, ownMember?.id]);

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

  async function respondShare(
    shareId: number,
    status: "accepted" | "rejected",
  ) {
    await run(
      `share-${shareId}`,
      () => api.respondGroupShare(groupId, shareId, status),
      status === "accepted" ? "Quota accettata." : "Quota rifiutata.",
    );
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    setActionError(null);
    setMessage(null);
    if (!fromMemberId || !toMemberId) {
      setActionError("Scegli i due membri del pareggiamento.");
      return;
    }
    if (fromMemberId === toMemberId) {
      setActionError("I membri devono essere diversi.");
      return;
    }
    setBusy("create");
    try {
      await api.createGroupSettlement(groupId, {
        from_member_id: Number(fromMemberId),
        to_member_id: Number(toMemberId),
        amount,
        date,
        note: note.trim(),
      });
      notify("Pareggiamento registrato.");
      setAmount("");
      setNote("");
      setDate(todayISO());
      await load(true);
    } catch (err) {
      setActionError(errorText(err, "Pareggiamento non riuscito."));
    } finally {
      setBusy(null);
    }
  }

  function prefill(entry: {
    debtor_member_id: number;
    payer_member_id: number;
    amount: string;
  }) {
    setFromMemberId(String(entry.debtor_member_id));
    setToMemberId(String(entry.payer_member_id));
    setAmount(entry.amount);
    document
      .getElementById("group-settlement-form")
      ?.scrollIntoView({ block: "start" });
  }

  if (loading) return <GroupPageSkeleton />;
  if (!group) {
    return (
      <div className="stack-page">
        <section className="page-heading">
          <div>
            <p className="eyebrow">Gruppi</p>
            <h1>Pareggiamenti</h1>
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

  const currentMonth = todayISO().slice(0, 7);
  const settledThisMonth = settlements
    .filter((settlement) => settlement.date.slice(0, 7) === currentMonth)
    .reduce((sum, settlement) => sum + Number(settlement.amount), 0);

  return (
    <div className="stack-page">
      <section className="page-heading">
        <div>
          <p className="eyebrow">Gruppi / {group.name}</p>
          <h1>Pareggiamenti</h1>
          <p className="muted">Saldi tra membri e storico dei pagamenti.</p>
        </div>
        <Link to={`/groups/${group.id}`} className="button secondary">
          Bacheca
        </Link>
      </section>

      <GroupTabs groupId={group.id} active="settlements" />

      {message && <InlineMessage>{message}</InlineMessage>}
      {actionError && <InlineMessage tone="error">{actionError}</InlineMessage>}

      <section className="card">
        <div className="stat-grid">
          <div className="stat">
            <span className="stat-label">Saldo netto</span>
            <strong
              className={
                Number(ownBalance?.net ?? 0) > 0
                  ? "positive"
                  : Number(ownBalance?.net ?? 0) < 0
                    ? "negative"
                    : ""
              }
            >
              {ownBalance ? signedMoney(ownBalance.net) : "—"}
            </strong>
          </div>
          <div className="stat">
            <span className="stat-label">Quote aperte</span>
            <strong>{openShares.length}</strong>
          </div>
          <div className="stat">
            <span className="stat-label">Pareggiato nel mese</span>
            <strong>{money(settledThisMonth)}</strong>
          </div>
          <div className="stat">
            <span className="stat-label">Cassa</span>
            <strong>{money(group.balances.total)}</strong>
          </div>
        </div>
      </section>

      <div className="two-columns">
        <div className="stack">
          <section className="card">
            <div className="card-heading">
              <h2>Saldi tra membri</h2>
              <span className="muted small">In ordine aperto</span>
            </div>
            {group.balances.pairwise.length === 0 ? (
              <p className="muted small">Nessun saldo aperto.</p>
            ) : (
              <ul className="entity-list">
                {group.balances.pairwise.map((entry) => {
                  const debtor = group.balances.members.find(
                    (member) => member.member_id === entry.debtor_member_id,
                  );
                  const payer = group.balances.members.find(
                    (member) => member.member_id === entry.payer_member_id,
                  );
                  return (
                    <li key={`${entry.debtor_member_id}-${entry.payer_member_id}`}>
                      <div className="group-row">
                        <MemberAvatar
                          name={debtor?.display_name ?? "Membro"}
                          tone={avatarTone(entry.debtor_member_id)}
                        />
                        <div className="group-meta">
                          <strong>
                            {debtor?.display_name ?? "Membro"} deve a{" "}
                            {payer?.display_name ?? "Membro"}
                          </strong>
                          <span className="muted small">
                            {money(entry.amount)}
                          </span>
                        </div>
                        {(canSettleForOthers ||
                          entry.debtor_member_id === ownMember?.id) && (
                          <button
                            type="button"
                            className="secondary"
                            onClick={() => prefill(entry)}
                          >
                            Pareggia
                          </button>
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
              <h2>Quote aperte</h2>
              <span className="badge pending">{openShares.length}</span>
            </div>
            {openShares.length === 0 ? (
              <p className="muted small">Nessuna quota aperta.</p>
            ) : (
              <ul className="entity-list">
                {openShares.slice(0, 12).map(({ expense, share }) => {
                  const mine =
                    share.debtor_member_id === ownMember?.id &&
                    share.status === "pending";
                  return (
                    <li key={share.id}>
                      <div className="group-row">
                        <MemberAvatar
                          name={share.debtor_name}
                          tone={avatarTone(share.debtor_name)}
                        />
                        <div className="group-meta">
                          <strong>
                            {expense.description || "Spesa"} ·{" "}
                            {money(share.remaining)}
                          </strong>
                          <span className="muted small">
                            {share.debtor_name} · {share.status_label}
                          </span>
                        </div>
                        <span className={shareBadgeClass(share.status)}>
                          {share.status_label}
                        </span>
                        {mine && (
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
              <h2>Storico</h2>
              <span className="muted small">
                {settlements.length}{" "}
                {settlements.length === 1 ? "pagamento" : "pagamenti"}
              </span>
            </div>
            {settlements.length === 0 ? (
              <p className="muted small">Nessun pareggiamento registrato.</p>
            ) : (
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th>Data</th>
                      <th>Movimento</th>
                      <th className="align-right">Importo</th>
                    </tr>
                  </thead>
                  <tbody>
                    {settlements.map((settlement) => (
                      <tr key={settlement.id}>
                        <td>{formatDate(settlement.date)}</td>
                        <td>
                          {settlement.from_name} → {settlement.to_name}
                          {settlement.note ? ` · ${settlement.note}` : ""}
                        </td>
                        <td className="align-right">
                          <span className="group-amount">
                            {money(settlement.amount)}
                          </span>
                          {Number(settlement.credit_amount) > 0 && (
                            <span className="muted small">
                              {" "}
                              (+{money(settlement.credit_amount)} credito)
                            </span>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </div>

        <div className="stack">
          <section className="card" id="group-settlement-form">
            <div className="card-heading">
              <h2>Nuovo pareggiamento</h2>
            </div>
            <form onSubmit={submit} className="stack">
              <label>
                Da
                <select
                  value={fromMemberId}
                  onChange={(event) => {
                    const value = event.target.value;
                    setFromMemberId(value);
                    if (value === toMemberId) {
                      const alternative = activeMembers.find(
                        (member) => String(member.id) !== value,
                      );
                      setToMemberId(
                        alternative ? String(alternative.id) : "",
                      );
                    }
                  }}
                  disabled={!canSettleForOthers}
                  required
                >
                  {activeMembers
                    .filter(
                      (member) =>
                        canSettleForOthers || member.id === ownMember?.id,
                    )
                    .map((member) => (
                      <option key={member.id} value={member.id}>
                        {member.display_name}
                        {member.id === ownMember?.id ? " (tu)" : ""}
                      </option>
                    ))}
                </select>
              </label>
              <label>
                A
                <select
                  value={toMemberId}
                  onChange={(event) => setToMemberId(event.target.value)}
                  required
                >
                  {activeMembers
                    .filter(
                      (member) => String(member.id) !== fromMemberId,
                    )
                    .map((member) => (
                      <option key={member.id} value={member.id}>
                        {member.display_name}
                        {member.id === ownMember?.id ? " (tu)" : ""}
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
                    value={amount}
                    onChange={(event) => setAmount(event.target.value)}
                    placeholder="0,00"
                    required
                  />
                </label>
                <label>
                  Data
                  <input
                    type="date"
                    value={date}
                    onChange={(event) => setDate(event.target.value)}
                    required
                  />
                </label>
              </div>
              <label>
                Nota (opzionale)
                <input
                  value={note}
                  onChange={(event) => setNote(event.target.value)}
                  placeholder="Cena al mare"
                  maxLength={255}
                />
              </label>
              <p className="group-hint">
                Il pagamento copre prima le quote più vecchie. L’eccedenza
                diventa un credito verso il gruppo.
                {!canSettleForOthers
                  ? " Puoi registrare solo un pagamento dal tuo conto; un admin può registrarne per altri membri."
                  : ""}
              </p>
              <div className="actions">
                <button type="submit" disabled={busy === "create"}>
                  {busy === "create" ? "Registrazione…" : "Registra"}
                </button>
              </div>
            </form>
          </section>

          <section className="card">
            <div className="card-heading">
              <h2>Saldi per membro</h2>
            </div>
            <ul className="entity-list">
              {group.balances.members.map((member) => (
                <li key={member.member_id}>
                  <div className="group-row">
                    <MemberAvatar
                      name={member.display_name}
                      tone={avatarTone(member.member_id)}
                    />
                    <div className="group-meta">
                      <strong>{member.display_name}</strong>
                      <span className="muted small">
                        {Number(member.owed_to_me) > 0
                          ? `gli devono ${money(member.owed_to_me)}`
                          : "nessun credito"}
                      </span>
                    </div>
                    <strong
                      className={
                        Number(member.net) > 0
                          ? "positive"
                          : Number(member.net) < 0
                            ? "negative"
                            : ""
                      }
                    >
                      {signedMoney(member.net)}
                    </strong>
                  </div>
                </li>
              ))}
            </ul>
          </section>

          <section className="card">
            <div className="card-heading">
              <h2>Come funziona</h2>
            </div>
            <p className="muted small">
              Il pagamento copre prima le quote accettate più vecchie. Se paghi
              più del dovuto, l’eccedenza diventa un credito per il gruppo.
            </p>
            <div className="notice">
              Dopo il primo pareggiamento la spesa si blocca: eventuali
              correzioni richiedono una rettifica separata.
            </div>
          </section>
        </div>
      </div>
    </div>
  );
}
