import { useState, type FormEvent } from "react";
import { useNavigate } from "react-router-dom";
import { api, errorText } from "../api";
import { MemberAvatar, avatarTone } from "../components/groups/GroupUI";
import { InlineMessage } from "../components/InlineMessage";
import { useToast } from "../components/Toast";

export function GroupCreatePage() {
  const navigate = useNavigate();
  const { notify } = useToast();
  const [name, setName] = useState("");
  const [inviteInput, setInviteInput] = useState("");
  const [invites, setInvites] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  function addInvite() {
    const value = inviteInput.trim();
    if (!value) return;
    if (
      invites.some((item) => item.toLowerCase() === value.toLowerCase())
    ) {
      setInviteInput("");
      return;
    }
    setInvites((current) => [...current, value]);
    setInviteInput("");
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!name.trim()) {
      setError("Indica un nome per il gruppo.");
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const group = await api.createGroup(name.trim());
      const failures: string[] = [];
      for (const invite of invites) {
        try {
          await api.inviteGroupMember(
            group.id,
            invite.includes("@") ? { email: invite } : { username: invite },
          );
        } catch (err) {
          failures.push(`${invite}: ${errorText(err, "invito non riuscito")}`);
        }
      }
      if (failures.length > 0) {
        notify(
          `Gruppo creato. Inviti non riusciti: ${failures.join("; ")}`,
        );
      } else {
        notify(
          invites.length > 0
            ? "Gruppo creato e inviti inviati."
            : "Gruppo creato.",
        );
      }
      navigate(`/groups/${group.id}`);
    } catch (err) {
      setError(errorText(err, "Creazione del gruppo non riuscita."));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="stack-page">
      <section className="page-heading">
        <div>
          <p className="eyebrow">Gruppi</p>
          <h1>Crea un nuovo gruppo</h1>
          <p className="muted">
            Dai un nome, invita le persone; il conto predefinito si crea dalla
            sezione Cassa.
          </p>
        </div>
      </section>

      {error && <InlineMessage tone="error">{error}</InlineMessage>}

      <form onSubmit={submit} className="stack-page">
        <div className="two-columns">
          <section className="card">
            <div className="card-heading">
              <h2>1 · Il gruppo</h2>
              <span className="badge">Bozza</span>
            </div>
            <div className="stack">
              <label>
                Nome del gruppo
                <input
                  value={name}
                  onChange={(event) => setName(event.target.value)}
                  placeholder="Casa Vacanze"
                  maxLength={100}
                  required
                  autoFocus
                />
              </label>
              <p className="group-hint">
                Il nome è visibile a tutti i membri. Potrai cambiarlo in seguito
                dalla sezione Membri.
              </p>
            </div>
          </section>

          <section className="card">
            <div className="card-heading">
              <h2>2 · Invita i membri</h2>
              <span className="badge pending">Facoltativo</span>
            </div>
            <div className="stack">
              <label>
                Username o email
                <input
                  value={inviteInput}
                  onChange={(event) => setInviteInput(event.target.value)}
                  placeholder="giulia@example.com"
                  onKeyDown={(event) => {
                    if (event.key === "Enter") {
                      event.preventDefault();
                      addInvite();
                    }
                  }}
                />
              </label>
              <div className="actions">
                <button
                  type="button"
                  className="secondary"
                  onClick={addInvite}
                  disabled={!inviteInput.trim()}
                >
                  Aggiungi invito
                </button>
              </div>
              {invites.length > 0 && (
                <ul className="entity-list">
                  {invites.map((invite) => (
                    <li key={invite}>
                      <div className="group-row">
                        <MemberAvatar
                          name={invite}
                          tone={avatarTone(invite)}
                        />
                        <div className="group-meta">
                          <strong>{invite}</strong>
                          <span className="muted small">Invito in attesa</span>
                        </div>
                        <button
                          type="button"
                          className="danger"
                          onClick={() =>
                            setInvites((current) =>
                              current.filter((item) => item !== invite),
                            )
                          }
                        >
                          Rimuovi
                        </button>
                      </div>
                    </li>
                  ))}
                </ul>
              )}
              <div className="notice">
                Gli inviti si accettano dalla sezione Gruppi. L’admin permanente
                sarai tu.
              </div>
            </div>
          </section>
        </div>

        <div className="actions">
          <button
            type="button"
            className="secondary"
            onClick={() => navigate("/groups")}
            disabled={busy}
          >
            Annulla
          </button>
          <button type="submit" disabled={busy || !name.trim()}>
            {busy ? "Creazione…" : "Crea gruppo"}
          </button>
        </div>
      </form>
    </div>
  );
}
