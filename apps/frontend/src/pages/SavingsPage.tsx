import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type FormEvent,
} from "react";
import {
  api,
  type Account,
  type SavingsAccount,
} from "../api";
import { ConfirmModal } from "../components/ConfirmModal";
import { EmptyState } from "../components/EmptyState";
import { SavingsSkeleton } from "../components/PageSkeletons";
import { useToast } from "../components/Toast";
import { amountClass, money, todayISO } from "../format";

function SavingsCard({
  savings,
  accounts,
  onChanged,
  report,
}: {
  savings: SavingsAccount;
  accounts: Account[];
  onChanged: () => Promise<boolean>;
  report: (message: string | null, error: string | null) => void;
}) {
  const [direction, setDirection] = useState<"in" | "out">("in");
  const [accountId, setAccountId] = useState(
    String(savings.backing_account ?? accounts[0]?.id ?? ""),
  );
  const [amount, setAmount] = useState("");
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const { notify } = useToast();

  useEffect(() => {
    if (!accountId && accounts[0]) setAccountId(String(accounts[0].id));
  }, [accountId, accounts]);

  async function operate(event: FormEvent) {
    event.preventDefault();
    if (!accountId) {
      report(null, "Serve un conto per il versamento o prelievo.");
      return;
    }
    setBusy(true);
    report(null, null);
    try {
      await api.createTransaction(
        direction === "in"
          ? {
              kind: "transfer",
              date: todayISO(),
              description: `Versamento su ${savings.name}`,
              amount,
              from_account: Number(accountId),
              to_savings: savings.id,
            }
          : {
              kind: "transfer",
              date: todayISO(),
              description: `Prelievo da ${savings.name}`,
              amount,
              from_savings: savings.id,
              to_account: Number(accountId),
            },
      );
      setAmount("");
      const refreshed = await onChanged();
      if (refreshed) {
        report(
          direction === "in" ? "Versamento registrato." : "Prelievo registrato.",
          null,
        );
      }
    } catch (err) {
      report(null, err instanceof Error ? err.message : "Operazione non riuscita.");
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    setBusy(true);
    report(null, null);
    try {
      await api.deleteSavings(savings.id);
      setConfirming(false);
      notify(`Salvadanaio «${savings.name}» eliminato.`, {
        label: "Annulla",
        onClick: () => {
          api
            .restoreTrash("savings", savings.id)
            .then(() => onChanged())
            .catch((err) =>
              report(
                null,
                err instanceof Error ? err.message : "Ripristino non riuscito.",
              ),
            );
        },
      });
      const refreshed = await onChanged();
      if (refreshed) {
        report("Salvadanaio eliminato; il saldo residuo è stato trasferito.", null);
      }
    } catch (err) {
      report(null, err instanceof Error ? err.message : "Eliminazione non riuscita.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <li className="account-row">
      <div className="account-line">
        <strong>{savings.name}</strong>
        <span className={`money tnum ${amountClass(savings.balance)}`}>
          {money(savings.balance)}
        </span>
      </div>
      <div className="account-line">
        <span className="muted small">
          appoggio {savings.backing_account_name}
        </span>
        <span className="actions">
          <button
            type="button"
            className="danger"
            onClick={() => setConfirming(true)}
            disabled={busy}
          >
            Elimina
          </button>
        </span>
      </div>
      <form onSubmit={operate} className="inline-form savings-operate">
        <select
          value={direction}
          onChange={(event) => setDirection(event.target.value as "in" | "out")}
        >
          <option value="in">Versamento</option>
          <option value="out">Prelievo</option>
        </select>
        <select
          value={accountId}
          onChange={(event) => setAccountId(event.target.value)}
          required
        >
          {accounts.map((account) => (
            <option key={account.id} value={account.id}>
              {account.name}
            </option>
          ))}
        </select>
        <input
          type="number"
          step="0.01"
          min="0.01"
          placeholder="Importo"
          value={amount}
          onChange={(event) => setAmount(event.target.value)}
          required
        />
        <button type="submit" disabled={busy}>
          Registra
        </button>
      </form>
      {confirming && (
        <ConfirmModal
          title={`Eliminare il salvadanaio «${savings.name}»?`}
          summary={[
            `Saldo attuale: ${money(savings.balance)} (trasferito al conto di appoggio).`,
            "Le automazioni collegate vengono rimosse.",
            "Il salvadanaio finisce nel cestino per 30 giorni.",
          ]}
          busy={busy}
          onConfirm={() => void remove()}
          onCancel={() => setConfirming(false)}
        />
      )}
    </li>
  );
}

export function SavingsPage() {
  const [savings, setSavings] = useState<SavingsAccount[]>([]);
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [name, setName] = useState("");
  const [backingAccount, setBackingAccount] = useState("");
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const nameInputRef = useRef<HTMLInputElement | null>(null);

  const load = useCallback(
    async ({ silent = false }: { silent?: boolean } = {}): Promise<boolean> => {
      if (silent) setRefreshing(true);
      else setLoading(true);
      try {
        const [savingsData, accountsData] = await Promise.all([
          api.savings(),
          api.accounts(),
        ]);
        setSavings(savingsData.savings);
        const active = accountsData.accounts.filter((account) => !account.archived);
        setAccounts(active);
        setBackingAccount((current) =>
          active.some((account) => String(account.id) === current)
            ? current
            : String(active[0]?.id ?? ""),
        );
        setError(null);
        return true;
      } catch (err) {
        setError(err instanceof Error ? err.message : "Caricamento non riuscito.");
        return false;
      } finally {
        if (silent) setRefreshing(false);
        else setLoading(false);
      }
    },
    [],
  );

  useEffect(() => {
    void load();
  }, [load]);

  async function handleCreate(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      await api.createSavings({
        name,
        backing_account: Number(backingAccount),
      });
      setName("");
      const refreshed = await load({ silent: true });
      if (refreshed) setMessage("Salvadanaio creato.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Creazione non riuscita.");
    } finally {
      setBusy(false);
    }
  }

  if (loading) return <SavingsSkeleton />;

  return (
    <div className="stack-page">
      <section className="page-heading">
        <div>
          <p className="eyebrow">Accantonamenti</p>
          <h1>Salvadanai</h1>
        </div>
      </section>

      <span className="visually-hidden" role="status">
        {refreshing ? "Aggiornamento dei salvadanai in corso…" : ""}
      </span>
      {message && <p className="notice success">{message}</p>}
      {error && (
        <div className="error error-stack" role="alert">
          <span>{error}</span>
          <button
            type="button"
            className="secondary small-button"
            onClick={() => void load({ silent: true })}
            disabled={refreshing}
          >
            Riprova
          </button>
        </div>
      )}

      <div className="two-columns matched">
        <section className="card">
          <h2>Nuovo salvadanaio</h2>
          {accounts.length === 0 ? (
            <p className="muted">
              Crea prima un conto: serve come conto di appoggio.
            </p>
          ) : (
            <form onSubmit={handleCreate} className="stack">
              <label>
                Nome
                <input
                  ref={nameInputRef}
                  value={name}
                  onChange={(event) => setName(event.target.value)}
                  placeholder="Salute, Vacanze…"
                  required
                />
              </label>
              <label>
                Conto di appoggio
                <select
                  value={backingAccount}
                  onChange={(event) => setBackingAccount(event.target.value)}
                  required
                >
                  {accounts.map((account) => (
                    <option key={account.id} value={account.id}>
                      {account.name}
                    </option>
                  ))}
                </select>
              </label>
              <button type="submit" disabled={busy}>
                {busy ? "Creazione…" : "Crea salvadanaio"}
              </button>
            </form>
          )}
        </section>

        <section
          className="card scroll-list"
          aria-busy={refreshing || undefined}
        >
          <h2>I tuoi salvadanai ({savings.length})</h2>
          {savings.length === 0 ? (
            <EmptyState
              illustration="savings"
              title="Nessun salvadanaio creato"
              description={
                accounts.length === 0
                  ? "Crea prima un conto: serve come appoggio per versamenti e prelievi."
                  : "Metti da parte un obiettivo e versa quando vuoi dal conto di appoggio."
              }
              actionLabel={accounts.length > 0 ? "Crea salvadanaio" : undefined}
              onAction={
                accounts.length > 0
                  ? () => nameInputRef.current?.focus()
                  : undefined
              }
            />
          ) : (
            <ul className="entity-list">
              {savings.map((item) => (
                <SavingsCard
                  key={item.id}
                  savings={item}
                  accounts={accounts}
                  onChanged={() => load({ silent: true })}
                  report={(nextMessage, nextError) => {
                    setMessage(nextMessage);
                    setError(nextError);
                  }}
                />
              ))}
            </ul>
          )}
        </section>
      </div>
    </div>
  );
}
