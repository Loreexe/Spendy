import { useCallback, useEffect, useMemo, useState, type FormEvent } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import {
  api,
  errorText,
  type Account,
  type GroupDetail,
  type GroupExpensePayload,
  type GroupExpenseShareInput,
} from "../api";
import { useAuth } from "../auth";
import {
  AccountAvatar,
  GroupPageSkeleton,
  MemberAvatar,
  avatarTone,
} from "../components/groups/GroupUI";
import { InlineMessage } from "../components/InlineMessage";
import { useToast } from "../components/Toast";
import { money, todayISO } from "../format";

type SplitMode = "equal" | "percent" | "fixed";
type ShareValueMode = "percent" | "fixed";

type DecimalParts = { units: bigint; scale: number };

function parseDecimal(value: string): DecimalParts | null {
  const normalized = value.trim().replace(",", ".");
  if (!normalized) return null;
  const match = /^([+-]?)(\d*)(?:\.(\d*))?(?:[eE]([+-]?\d+))?$/.exec(
    normalized,
  );
  if (!match) return null;
  const [, sign, intPart = "", fracPart = "", exponent] = match;
  if (!intPart && !fracPart) return null;
  let units = BigInt(`${intPart || "0"}${fracPart}`);
  let scale = fracPart.length - (exponent ? Number(exponent) : 0);
  if (scale < 0) {
    units *= 10n ** BigInt(-scale);
    scale = 0;
  }
  return { units: sign === "-" ? -units : units, scale };
}

function roundHalfUp(numerator: bigint, denominator: bigint): bigint {
  if (numerator >= 0n) {
    return (numerator * 2n + denominator) / (denominator * 2n);
  }
  return -((-numerator * 2n + denominator) / (denominator * 2n));
}

function decimalToCents(value: string): number {
  const parts = parseDecimal(value);
  if (!parts) return 0;
  const cents =
    parts.scale <= 2
      ? parts.units * 10n ** BigInt(2 - parts.scale)
      : roundHalfUp(parts.units, 10n ** BigInt(parts.scale - 2));
  return Number(cents);
}

function shareCents(
  mode: SplitMode,
  amountCents: number,
  participants: number,
  rawValue: string,
): number {
  if (mode === "equal") {
    if (participants <= 0) return 0;
    return Number(
      roundHalfUp(BigInt(amountCents), BigInt(participants + 1)),
    );
  }
  if (mode === "percent") {
    const parts = parseDecimal(rawValue);
    if (!parts) return 0;
    const denominator = 100n * 10n ** BigInt(parts.scale);
    return Number(roundHalfUp(BigInt(amountCents) * parts.units, denominator));
  }
  return decimalToCents(rawValue);
}

function centsToDecimal(cents: number): string {
  const sign = cents < 0 ? "-" : "";
  const absolute = Math.abs(cents);
  return `${sign}${Math.floor(absolute / 100)}.${String(absolute % 100).padStart(
    2,
    "0",
  )}`;
}

export function GroupExpensePage() {
  const params = useParams();
  const groupId = Number(params.groupId);
  const navigate = useNavigate();
  const { user } = useAuth();
  const { notify } = useToast();
  const [group, setGroup] = useState<GroupDetail | null>(null);
  const [personalAccounts, setPersonalAccounts] = useState<Account[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [amount, setAmount] = useState("");
  const [description, setDescription] = useState("");
  const [date, setDate] = useState(todayISO());
  const [source, setSource] = useState<"personal" | "group">("personal");
  const [personalAccountId, setPersonalAccountId] = useState("");
  const [groupAccountId, setGroupAccountId] = useState("");
  const [splitMode, setSplitMode] = useState<SplitMode>("equal");
  const [participants, setParticipants] = useState<Set<number>>(new Set());
  const [shareValues, setShareValues] = useState<
    Record<ShareValueMode, Record<number, string>>
  >({ percent: {}, fixed: {} });

  const load = useCallback(async () => {
    if (!Number.isFinite(groupId)) {
      setError("Gruppo non valido.");
      setLoading(false);
      return;
    }
    setLoading(true);
    try {
      const [groupData, accountsData] = await Promise.all([
        api.group(groupId),
        api.accounts(),
      ]);
      setGroup(groupData);
      const accounts = accountsData.accounts.filter(
        (account) => !account.archived,
      );
      setPersonalAccounts(accounts);
      const own = groupData.members.find(
        (member) => member.user === user?.id && member.is_active,
      );
      const defaultPersonal =
        accounts.find((account) => account.id === own?.personal_account) ??
        accounts[0];
      setPersonalAccountId(defaultPersonal ? String(defaultPersonal.id) : "");
      const groupAccounts = groupData.accounts.filter(
        (account) => !account.archived,
      );
      const defaultGroup =
        groupAccounts.find(
          (account) => account.id === groupData.default_account?.id,
        ) ?? groupAccounts[0];
      setGroupAccountId(defaultGroup ? String(defaultGroup.id) : "");
      setParticipants(
        new Set(
          groupData.members
            .filter((member) => member.is_active && member.user !== user?.id)
            .map((member) => member.id),
        ),
      );
    } catch (err) {
      setError(errorText(err, "Caricamento non riuscito."));
    } finally {
      setLoading(false);
    }
  }, [groupId, user?.id]);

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
  const others = useMemo(
    () => activeMembers.filter((member) => member.id !== ownMember?.id),
    [activeMembers, ownMember?.id],
  );
  const selectedMembers = useMemo(
    () => others.filter((member) => participants.has(member.id)),
    [others, participants],
  );
  const amountCents = decimalToCents(amount);
  const activeShareValues = useMemo<Record<number, string>>(
    () => (splitMode === "equal" ? {} : shareValues[splitMode]),
    [shareValues, splitMode],
  );
  const previewShares = useMemo(
    () =>
      selectedMembers.map((member) => ({
        member,
        cents: shareCents(
          splitMode,
          amountCents,
          selectedMembers.length,
          activeShareValues[member.id] ?? "",
        ),
      })),
    [activeShareValues, amountCents, selectedMembers, splitMode],
  );
  const assignedCents = previewShares.reduce(
    (sum, entry) => sum + entry.cents,
    0,
  );
  const payerCents = amountCents - assignedCents;
  const overAssigned = assignedCents > amountCents;

  function updateShareValue(memberId: number, value: string) {
    if (splitMode === "equal") return;
    const mode: ShareValueMode = splitMode;
    setShareValues((current) => ({
      ...current,
      [mode]: { ...current[mode], [memberId]: value },
    }));
  }

  function toggleParticipant(memberId: number) {
    setParticipants((current) => {
      const next = new Set(current);
      if (next.has(memberId)) {
        next.delete(memberId);
      } else {
        next.add(memberId);
      }
      return next;
    });
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    setError(null);
    if (amountCents <= 0) {
      setError("L’importo deve essere maggiore di zero.");
      return;
    }
    if (source === "group" && !groupAccountId) {
      setError("Scegli un conto di gruppo.");
      return;
    }
    if (source === "personal" && overAssigned) {
      setError("Le quote superano l’importo della spesa.");
      return;
    }
    if (splitMode !== "equal") {
      const missing = selectedMembers.find(
        (member) => !(activeShareValues[member.id] ?? "").trim(),
      );
      if (missing) {
        setError(`Indica la quota di ${missing.display_name}.`);
        return;
      }
    }
    const shares: GroupExpenseShareInput[] = [];
    if (source === "personal") {
      for (const entry of previewShares) {
        if (entry.cents <= 0) continue;
        if (splitMode === "equal") {
          shares.push({
            member_id: entry.member.id,
            mode: "fixed",
            value: centsToDecimal(entry.cents),
          });
        } else {
          shares.push({
            member_id: entry.member.id,
            mode: splitMode === "percent" ? "percent" : "fixed",
            value: activeShareValues[entry.member.id],
          });
        }
      }
    }
    const payload: GroupExpensePayload = {
      source,
      amount,
      date,
      description: description.trim(),
    };
    if (source === "personal") {
      if (personalAccountId) {
        payload.account_id = Number(personalAccountId);
      }
      payload.shares = shares;
    } else {
      payload.account_id = Number(groupAccountId);
    }
    setBusy(true);
    try {
      await api.createGroupExpense(groupId, payload);
      notify("Spesa registrata.");
      navigate(`/groups/${groupId}`);
    } catch (err) {
      setError(errorText(err, "Registrazione non riuscita."));
    } finally {
      setBusy(false);
    }
  }

  if (loading) return <GroupPageSkeleton />;
  if (!group) {
    return (
      <div className="stack-page">
        <section className="page-heading">
          <div>
            <p className="eyebrow">Gruppi</p>
            <h1>Nuova spesa</h1>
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

  const admin =
    group.role === "admin" || group.role === "permanent_admin";

  return (
    <div className="stack-page">
      <section className="page-heading">
        <div>
          <p className="eyebrow">Gruppi / {group.name}</p>
          <h1>Nuova spesa</h1>
          <p className="muted">
            La spesa personale genera le quote; la spesa da cassa comune scala
            il conto del gruppo.
          </p>
        </div>
        <Link
          to={`/groups/${group.id}`}
          className="button secondary"
        >
          Bacheca
        </Link>
      </section>

      {error && <InlineMessage tone="error">{error}</InlineMessage>}

      <form onSubmit={submit} className="two-columns">
        <section className="card">
          <div className="card-heading">
            <h2>Dettagli</h2>
            <span className="badge">{group.name}</span>
          </div>
          <div className="stack">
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
                autoFocus
              />
            </label>
            <label>
              Descrizione
              <input
                value={description}
                onChange={(event) => setDescription(event.target.value)}
                placeholder="Cena al mare"
                maxLength={255}
              />
            </label>
            <div className="form-grid">
              <label>
                Data
                <input
                  type="date"
                  value={date}
                  onChange={(event) => setDate(event.target.value)}
                  required
                />
              </label>
              <label>
                Pagato da
                <select
                  value={source}
                  onChange={(event) =>
                    setSource(event.target.value as "personal" | "group")
                  }
                >
                  <option value="personal">Tu · conto personale</option>
                  <option value="group">Cassa del gruppo</option>
                </select>
              </label>
            </div>

            {source === "personal" ? (
              personalAccounts.length > 0 ? (
                <label>
                  Conto personale
                  <select
                    value={personalAccountId}
                    onChange={(event) =>
                      setPersonalAccountId(event.target.value)
                    }
                  >
                    {personalAccounts.map((account) => (
                      <option key={account.id} value={account.id}>
                        {account.name} · {money(account.balance)}
                      </option>
                    ))}
                  </select>
                </label>
              ) : (
                <p className="notice warning">
                  Serve un conto personale attivo per pagare una spesa di
                  gruppo.
                </p>
              )
            ) : group.accounts.filter((account) => !account.archived).length >
              0 ? (
              <label>
                Conto di gruppo
                <select
                  value={groupAccountId}
                  onChange={(event) => setGroupAccountId(event.target.value)}
                >
                  {group.accounts
                    .filter((account) => !account.archived)
                    .map((account) => (
                      <option key={account.id} value={account.id}>
                        {account.name} · {money(account.balance)}
                      </option>
                    ))}
                </select>
              </label>
            ) : (
              <p className="notice warning">
                Il gruppo non ha conti attivi. Creane uno dalla sezione Cassa.
              </p>
            )}

            {source === "personal" && (
              <>
                <label>
                  Dividi tra
                  <select
                    value={splitMode}
                    onChange={(event) =>
                      setSplitMode(event.target.value as SplitMode)
                    }
                  >
                    <option value="equal">
                      Equalitaria ({selectedMembers.length + 1})
                    </option>
                    <option value="percent">Percentuale</option>
                    <option value="fixed">Importo</option>
                  </select>
                </label>
                {others.length === 0 ? (
                  <p className="muted small">
                    Non ci sono altri membri attivi: la spesa resta a tuo
                    carico.
                  </p>
                ) : (
                  <fieldset className="radio-group">
                    <legend>Partecipanti</legend>
                    {others.map((member) => (
                      <div className="group-row" key={member.id}>
                        <label
                          className="checkbox-row"
                          style={{ flex: 1, minWidth: 0 }}
                        >
                          <input
                            type="checkbox"
                            checked={participants.has(member.id)}
                            onChange={() => toggleParticipant(member.id)}
                          />
                          <MemberAvatar
                            name={member.display_name}
                            tone={avatarTone(member.id)}
                          />
                          <span>{member.display_name}</span>
                        </label>
                        {splitMode !== "equal" && (
                          <input
                            type="number"
                            step="0.01"
                            min="0"
                            max={splitMode === "percent" ? 100 : undefined}
                            value={activeShareValues[member.id] ?? ""}
                            onChange={(event) =>
                              updateShareValue(member.id, event.target.value)
                            }
                            placeholder={
                              splitMode === "percent" ? "%" : "€"
                            }
                            disabled={!participants.has(member.id)}
                            style={{ maxWidth: "8rem" }}
                          />
                        )}
                      </div>
                    ))}
                  </fieldset>
                )}
                <p className="group-hint">
                  La parte non assegnata resta a carico del pagatore. Le quote
                  diventano effettive quando il debitore le accetta.
                </p>
              </>
            )}

            {source === "group" && (
              <div className="notice">
                {admin
                  ? "La spesa scala subito il conto di gruppo."
                  : "La spesa resta in attesa di approvazione di un admin."}
              </div>
            )}
          </div>
        </section>

        <section className="card">
          <div className="card-heading">
            <h2>Anteprima quote</h2>
            <span className="muted small">
              {source === "personal"
                ? `${previewShares.length + 1} partecipanti`
                : "Cassa del gruppo"}
            </span>
          </div>
          {source === "group" ? (
            <div className="stack">
              <div className="group-row">
                <AccountAvatar
                  type={
                    group.accounts.find(
                      (account) => String(account.id) === groupAccountId,
                    )?.type ?? "other"
                  }
                  color={
                    group.accounts.find(
                      (account) => String(account.id) === groupAccountId,
                    )?.color
                  }
                />
                <div className="group-meta">
                  <strong>
                    {group.accounts.find(
                      (account) => String(account.id) === groupAccountId,
                    )?.name ?? "Cassa del gruppo"}
                  </strong>
                  <span className="muted small">Uscita dalla cassa</span>
                </div>
                <strong className="negative group-amount">
                  {money(amountCents / 100)}
                </strong>
              </div>
              <p className="group-hint">
                Nessuna quota tra membri: la spesa è pagata dalla cassa comune.
              </p>
            </div>
          ) : (
            <>
              <ul className="entity-list">
                <li>
                  <div className="group-row">
                    <MemberAvatar
                      name={ownMember?.display_name ?? "Tu"}
                      tone={avatarTone(ownMember?.id ?? 0)}
                    />
                    <div className="group-meta">
                      <strong>{ownMember?.display_name ?? "Tu"}</strong>
                      <span className="muted small">
                        Pagatore · parte a carico
                      </span>
                    </div>
                    <strong className="group-amount">
                      {money(Math.max(0, payerCents) / 100)}
                    </strong>
                  </div>
                </li>
                {previewShares.map((entry) => (
                  <li key={entry.member.id}>
                    <div className="group-row">
                      <MemberAvatar
                        name={entry.member.display_name}
                        tone={avatarTone(entry.member.id)}
                      />
                      <div className="group-meta">
                        <strong>{entry.member.display_name}</strong>
                        <span className="muted small">Quota in attesa</span>
                      </div>
                      <strong className="group-amount">
                        {money(entry.cents / 100)}
                      </strong>
                    </div>
                  </li>
                ))}
              </ul>
              {overAssigned && (
                <InlineMessage tone="error">
                  Le quote superano l’importo della spesa.
                </InlineMessage>
              )}
              <div className="notice" style={{ marginTop: "0.75rem" }}>
                La spesa sarà bloccata al primo pareggiamento. Le quote accettate
                tornano in attesa se modifichi la spesa prima di allora.
              </div>
            </>
          )}
          <div className="actions" style={{ marginTop: "1rem" }}>
            <button
              type="button"
              className="secondary"
              onClick={() => navigate(`/groups/${groupId}`)}
              disabled={busy}
            >
              Annulla
            </button>
            <button
              type="submit"
              disabled={
                busy ||
                amountCents <= 0 ||
                (source === "personal" && overAssigned) ||
                (source === "group" && !groupAccountId) ||
                (source === "personal" && personalAccounts.length === 0)
              }
            >
              {busy ? "Registrazione…" : "Registra spesa"}
            </button>
          </div>
        </section>
      </form>
    </div>
  );
}
