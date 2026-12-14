import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type FormEvent,
} from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import {
  api,
  errorText,
  type Account,
  type GroupDetail,
  type GroupInvitation,
  type GroupMember,
} from "../api";
import { useAuth } from "../auth";
import { ConfirmModal } from "../components/ConfirmModal";
import {
  GroupPageSkeleton,
  GroupTabs,
  MemberAvatar,
  avatarTone,
} from "../components/groups/GroupUI";
import { InlineMessage } from "../components/InlineMessage";
import { useToast } from "../components/Toast";
import { formatDateTime } from "../format";

function isAdminRole(role: string | null): boolean {
  return role === "admin" || role === "permanent_admin";
}

type ConfirmState =
  | { kind: "remove"; member: GroupMember }
  | { kind: "transfer"; member: GroupMember }
  | { kind: "leave" }
  | { kind: "delete" }
  | null;

export function GroupMembersPage() {
  const params = useParams();
  const groupId = Number(params.groupId);
  const navigate = useNavigate();
  const { user } = useAuth();
  const { notify } = useToast();
  const [group, setGroup] = useState<GroupDetail | null>(null);
  const [invitations, setInvitations] = useState<GroupInvitation[]>([]);
  const [personalAccounts, setPersonalAccounts] = useState<Account[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [inviteInput, setInviteInput] = useState("");
  const [confirmState, setConfirmState] = useState<ConfirmState>(null);
  const [groupName, setGroupName] = useState("");
  const [defaultAccountId, setDefaultAccountId] = useState("");
  const [personalAccountId, setPersonalAccountId] = useState("");
  const dirtyRef = useRef({
    groupName: false,
    defaultAccount: false,
    personalAccount: false,
  });
  const loadedGroupIdRef = useRef<number | null>(null);

  const load = useCallback(
    async (silent = false) => {
      if (!Number.isFinite(groupId)) {
        setError("Gruppo non valido.");
        setLoading(false);
        return;
      }
      if (loadedGroupIdRef.current !== groupId) {
        loadedGroupIdRef.current = groupId;
        dirtyRef.current = {
          groupName: false,
          defaultAccount: false,
          personalAccount: false,
        };
      }
      if (!silent) setLoading(true);
      try {
        const [groupData, accountData] = await Promise.all([
          api.group(groupId),
          api.accounts(),
        ]);
        setGroup(groupData);
        const activePersonal = accountData.accounts.filter(
          (account) => !account.archived,
        );
        setPersonalAccounts(activePersonal);
        if (!dirtyRef.current.groupName) {
          setGroupName(groupData.name);
        }
        const activeGroupAccounts = groupData.accounts.filter(
          (account) => !account.archived,
        );
        if (!dirtyRef.current.defaultAccount) {
          setDefaultAccountId(
            activeGroupAccounts.some(
              (account) => account.id === groupData.default_account?.id,
            )
              ? String(groupData.default_account?.id)
              : "",
          );
        }
        const own = groupData.members.find(
          (member) => member.user === user?.id && member.is_active,
        );
        if (!dirtyRef.current.personalAccount) {
          setPersonalAccountId(
            activePersonal.some(
              (account) => account.id === own?.personal_account,
            )
              ? String(own?.personal_account)
              : "",
          );
        }
        if (isAdminRole(groupData.role)) {
          try {
            const invitationData = await api.groupInvitationsForGroup(groupId);
            setInvitations(invitationData.invitations);
          } catch {
            setInvitations([]);
          }
        } else {
          setInvitations([]);
        }
        setError(null);
      } catch (err) {
        setError(errorText(err, "Caricamento dei membri non riuscito."));
      } finally {
        if (!silent) setLoading(false);
      }
    },
    [groupId, user?.id],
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
  const admin = isAdminRole(group?.role ?? null);
  const permanentAdmin = group?.role === "permanent_admin";

  function openConfirm(state: Exclude<ConfirmState, null>) {
    setActionError(null);
    setConfirmState(state);
  }

  async function run(
    key: string,
    action: () => Promise<unknown>,
    success: string,
    onSuccess?: () => void,
  ): Promise<boolean> {
    setBusy(key);
    setActionError(null);
    setMessage(null);
    try {
      await action();
      onSuccess?.();
      setMessage(success);
      setConfirmState(null);
      await load(true);
      return true;
    } catch (err) {
      setActionError(errorText(err, "Operazione non riuscita."));
      return false;
    } finally {
      setBusy(null);
    }
  }

  async function invite(event: FormEvent) {
    event.preventDefault();
    const value = inviteInput.trim();
    if (!value) return;
    setBusy("invite");
    setActionError(null);
    setMessage(null);
    try {
      await api.inviteGroupMember(
        groupId,
        value.includes("@") ? { email: value } : { username: value },
      );
      notify("Invito inviato.");
      setInviteInput("");
      await load(true);
    } catch (err) {
      setActionError(errorText(err, "Invito non riuscito."));
    } finally {
      setBusy(null);
    }
  }

  async function saveGroup(event: FormEvent) {
    event.preventDefault();
    setBusy("group");
    setActionError(null);
    setMessage(null);
    try {
      await api.updateGroup(groupId, {
        name: groupName.trim(),
        default_account_id: defaultAccountId
          ? Number(defaultAccountId)
          : null,
      });
      dirtyRef.current.groupName = false;
      dirtyRef.current.defaultAccount = false;
      notify("Gruppo aggiornato.");
      await load(true);
    } catch (err) {
      setActionError(errorText(err, "Salvataggio non riuscito."));
    } finally {
      setBusy(null);
    }
  }

  async function savePersonalAccount(event: FormEvent) {
    event.preventDefault();
    if (!ownMember) return;
    await run(
      "personal-account",
      () =>
        api.updateGroupMember(groupId, ownMember.id, {
          personal_account_id: personalAccountId
            ? Number(personalAccountId)
            : null,
        }),
      "Conto personale aggiornato.",
      () => {
        dirtyRef.current.personalAccount = false;
      },
    );
  }

  function confirmAction() {
    if (!confirmState) return;
    if (confirmState.kind === "remove") {
      void run(
        `remove-${confirmState.member.id}`,
        () => api.removeGroupMember(groupId, confirmState.member.id),
        "Membro rimosso.",
      );
    } else if (confirmState.kind === "transfer") {
      void run(
        `transfer-${confirmState.member.id}`,
        () => api.transferGroupAdmin(groupId, confirmState.member.id),
        "Ruolo di admin permanente trasferito.",
      );
    } else if (confirmState.kind === "leave") {
      void (async () => {
        const ok = await run(
          "leave",
          () => api.leaveGroup(groupId),
          "Hai lasciato il gruppo.",
        );
        if (ok) navigate("/groups");
      })();
    } else if (confirmState.kind === "delete") {
      void (async () => {
        const ok = await run(
          "delete",
          () => api.deleteGroup(groupId),
          "Gruppo eliminato.",
        );
        if (ok) navigate("/groups");
      })();
    }
  }

  if (loading) return <GroupPageSkeleton />;
  if (!group) {
    return (
      <div className="stack-page">
        <section className="page-heading">
          <div>
            <p className="eyebrow">Gruppi</p>
            <h1>Membri</h1>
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

  const confirmTitle =
    confirmState?.kind === "remove"
      ? `Rimuovere ${confirmState.member.display_name}?`
      : confirmState?.kind === "transfer"
        ? `Rendere ${confirmState.member.display_name} admin permanente?`
        : confirmState?.kind === "leave"
          ? "Lasciare il gruppo?"
          : "Eliminare il gruppo?";
  const confirmSummary =
    confirmState?.kind === "remove"
      ? [
          "Il membro perde l’accesso al gruppo.",
          "La rimozione è possibile solo con quote e pareggiamenti chiusi.",
        ]
      : confirmState?.kind === "transfer"
        ? [
            "Tu diventerai Admin e la persona scelta diventerà Admin permanente.",
            "Solo l’admin permanente può eliminare il gruppo e cambiare i ruoli.",
          ]
        : confirmState?.kind === "leave"
          ? [
              "Perderai l’accesso al gruppo.",
              "Puoi rientrare solo con un nuovo invito.",
            ]
          : [
              "Il gruppo e i suoi conti vengono eliminati.",
              "È possibile solo senza saldi, quote, spese o richieste aperte.",
            ];

  return (
    <div className="stack-page">
      <section className="page-heading">
        <div>
          <p className="eyebrow">Gruppi / {group.name}</p>
          <h1>Membri</h1>
          <p className="muted">
            {activeMembers.length}{" "}
            {activeMembers.length === 1 ? "membro" : "membri"}
            {invitations.length > 0
              ? ` · ${invitations.length} ${
                  invitations.length === 1 ? "invito in attesa" : "inviti in attesa"
                }`
              : ""}
          </p>
        </div>
        <Link to={`/groups/${group.id}`} className="button secondary">
          Bacheca
        </Link>
      </section>

      <GroupTabs groupId={group.id} active="members" />

      {message && <InlineMessage>{message}</InlineMessage>}
      {actionError && <InlineMessage tone="error">{actionError}</InlineMessage>}

      <div className="two-columns">
        <div className="stack">
          <section className="card">
            <div className="card-heading">
              <h2>Membri attivi</h2>
              <span className="muted small">Ruoli e accesso</span>
            </div>
            <ul className="entity-list">
              {activeMembers.map((member) => {
                const isPermanent = member.role === "permanent_admin";
                const isSelf = member.id === ownMember?.id;
                const canChangeRole = permanentAdmin && !isPermanent;
                const canRemove =
                  !isPermanent &&
                  !isSelf &&
                  (permanentAdmin || (admin && member.role === "user"));
                const canTransfer =
                  permanentAdmin && !isPermanent && !isSelf;
                return (
                  <li key={member.id}>
                    <div className="group-row group-member-row">
                      <MemberAvatar
                        name={member.display_name}
                        tone={avatarTone(member.id)}
                      />
                      <div className="group-meta">
                        <strong>
                          {member.display_name}
                          {isSelf ? " · tu" : ""}
                        </strong>
                        <span className="muted small">
                          {member.role_label}
                        </span>
                      </div>
                      {isPermanent ? (
                        <span className="badge ok">Non rimovibile</span>
                      ) : (
                        <div className="group-share-actions">
                          {canChangeRole && (
                            <select
                              value={member.role}
                              onChange={(event) =>
                                void run(
                                  `role-${member.id}`,
                                  () =>
                                    api.updateGroupMember(
                                      group.id,
                                      member.id,
                                      {
                                        role: event.target.value as
                                          | "admin"
                                          | "user",
                                      },
                                    ),
                                  "Ruolo aggiornato.",
                                )
                              }
                              disabled={busy === `role-${member.id}`}
                            >
                              <option value="user">Utente</option>
                              <option value="admin">Admin</option>
                            </select>
                          )}
                          {canTransfer && (
                            <button
                              type="button"
                              className="secondary"
                              onClick={() =>
                                openConfirm({
                                  kind: "transfer",
                                  member,
                                })
                              }
                            >
                              Rendi permanente
                            </button>
                          )}
                          {canRemove && (
                            <button
                              type="button"
                              className="danger"
                              onClick={() =>
                                openConfirm({ kind: "remove", member })
                              }
                            >
                              Rimuovi
                            </button>
                          )}
                        </div>
                      )}
                    </div>
                  </li>
                );
              })}
            </ul>
            <div className="notice">
              La rimozione è possibile solo con quote e pareggiamenti chiusi.
              L’admin permanente si cambia con il trasferimento del ruolo.
            </div>
          </section>

          {admin && (
            <section className="card">
              <div className="card-heading">
                <h2>Invita una persona</h2>
              </div>
              <form onSubmit={invite} className="stack">
                <label>
                  Username o email
                  <input
                    value={inviteInput}
                    onChange={(event) => setInviteInput(event.target.value)}
                    placeholder="nome@example.com"
                    required
                  />
                </label>
                <button type="submit" disabled={busy === "invite"}>
                  {busy === "invite" ? "Invio…" : "Invia invito"}
                </button>
              </form>
              <div className="card-heading" style={{ marginTop: "1.2rem" }}>
                <h2>Inviti in attesa</h2>
                <span className="badge pending">{invitations.length}</span>
              </div>
              {invitations.length === 0 ? (
                <p className="muted small">Nessun invito in attesa.</p>
              ) : (
                <ul className="entity-list">
                  {invitations.map((invitation) => (
                    <li key={invitation.id}>
                      <div className="group-row">
                        <MemberAvatar
                          name={invitation.invited_user_name}
                          tone={avatarTone(invitation.invited_user_name)}
                        />
                        <div className="group-meta">
                          <strong>{invitation.invited_user_name}</strong>
                          <span className="muted small">
                            Scade {formatDateTime(invitation.expires_at, "—")}
                          </span>
                        </div>
                        <button
                          type="button"
                          className="secondary"
                          disabled={busy === `revoke-${invitation.id}`}
                          onClick={() =>
                            void run(
                              `revoke-${invitation.id}`,
                              () =>
                                api.revokeGroupInvitation(
                                  group.id,
                                  invitation.id,
                                ),
                              "Invito revocato.",
                            )
                          }
                        >
                          Revoca
                        </button>
                      </div>
                    </li>
                  ))}
                </ul>
              )}
            </section>
          )}

          <section className="card">
            <div className="card-heading">
              <h2>Il tuo conto personale</h2>
            </div>
            <form onSubmit={savePersonalAccount} className="stack">
              <label>
                Conto usato nel gruppo
                <select
                  value={personalAccountId}
                  onChange={(event) => {
                    dirtyRef.current.personalAccount = true;
                    setPersonalAccountId(event.target.value);
                  }}
                >
                  <option value="">Nessun conto predefinito</option>
                  {personalAccounts.map((account) => (
                    <option key={account.id} value={account.id}>
                      {account.name}
                    </option>
                  ))}
                </select>
              </label>
              <p className="group-hint">
                Il nome del conto personale resta privato; gli altri membri
                vedono solo i saldi e le quote.
              </p>
              <button type="submit" disabled={busy === "personal-account"}>
                {busy === "personal-account" ? "Salvataggio…" : "Salva"}
              </button>
            </form>
          </section>

          {!permanentAdmin && (
            <section className="card">
              <div className="card-heading">
                <h2>Esci dal gruppo</h2>
              </div>
              <p className="muted small">
                Puoi lasciare il gruppo solo con quote e pareggiamenti chiusi.
              </p>
              <button
                type="button"
                className="danger"
                onClick={() => openConfirm({ kind: "leave" })}
              >
                Esci dal gruppo
              </button>
            </section>
          )}
        </div>

        <div className="stack">
          {admin && (
            <section className="card">
              <div className="card-heading">
                <h2>Impostazioni gruppo</h2>
              </div>
              <form onSubmit={saveGroup} className="stack">
                <label>
                  Nome
                  <input
                    value={groupName}
                    onChange={(event) => {
                      dirtyRef.current.groupName = true;
                      setGroupName(event.target.value);
                    }}
                    maxLength={100}
                    required
                  />
                </label>
                <label>
                  Conto predefinito
                  <select
                    value={defaultAccountId}
                    onChange={(event) => {
                      dirtyRef.current.defaultAccount = true;
                      setDefaultAccountId(event.target.value);
                    }}
                  >
                    <option value="">Nessun conto predefinito</option>
                    {group.accounts
                      .filter((account) => !account.archived)
                      .map((account) => (
                        <option key={account.id} value={account.id}>
                          {account.name}
                        </option>
                      ))}
                  </select>
                </label>
                <button type="submit" disabled={busy === "group"}>
                  {busy === "group" ? "Salvataggio…" : "Salva gruppo"}
                </button>
              </form>
            </section>
          )}

          {permanentAdmin && (
            <section className="card">
              <div className="card-heading">
                <h2>Elimina gruppo</h2>
              </div>
              <p className="muted small">
                L’eliminazione è definitiva e richiede conti a zero, nessuna
                quota o richiesta aperta.
              </p>
              <button
                type="button"
                className="danger"
                onClick={() => openConfirm({ kind: "delete" })}
              >
                Elimina gruppo
              </button>
            </section>
          )}

          <section className="card">
            <div className="card-heading">
              <h2>Ruoli</h2>
            </div>
            <ul className="entity-list">
              <li>
                <div className="group-row">
                  <div className="group-meta">
                    <strong>Admin permanente</strong>
                    <span className="muted small">
                      Un solo membro; cambia con il trasferimento del ruolo.
                    </span>
                  </div>
                </div>
              </li>
              <li>
                <div className="group-row">
                  <div className="group-meta">
                    <strong>Admin</strong>
                    <span className="muted small">
                      Approva spese e richieste, gestisce conti e membri.
                    </span>
                  </div>
                </div>
              </li>
              <li>
                <div className="group-row">
                  <div className="group-meta">
                    <strong>Utente</strong>
                    <span className="muted small">
                      Registra spese e pareggiamenti, vede la bacheca.
                    </span>
                  </div>
                </div>
              </li>
            </ul>
          </section>
        </div>
      </div>

      {confirmState && (
        <ConfirmModal
          title={confirmTitle}
          summary={confirmSummary}
          confirmLabel={
            confirmState.kind === "leave"
              ? "Esci"
              : confirmState.kind === "transfer"
                ? "Trasferisci"
                : confirmState.kind === "delete"
                  ? "Elimina gruppo"
                  : "Rimuovi"
          }
          busy={
            busy?.startsWith("remove-") ||
            busy?.startsWith("transfer-") ||
            busy === "leave" ||
            busy === "delete"
          }
          error={actionError}
          onConfirm={confirmAction}
          onCancel={() => setConfirmState(null)}
        />
      )}
    </div>
  );
}
