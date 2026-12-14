import {
  useCallback,
  useEffect,
  useRef,
  useState,
} from "react";
import { NavLink } from "react-router-dom";
import {
  Banknote,
  CreditCard,
  Wallet,
} from "lucide-react";
import {
  errorText,
  type AccountColor,
  type AccountType,
  type GroupCashRequest,
  type GroupCashRequestStatus,
  type GroupExpenseStatus,
  type GroupShareStatus,
} from "../../api";

/** Iniziali di un nome, al massimo due lettere. */
export function initials(name: string): string {
  const parts = name.trim().split(/[\s._@-]+/).filter(Boolean);
  const letters = parts.slice(0, 2).map((part) => part[0]?.toUpperCase() ?? "");
  return letters.join("") || "?";
}

/** Tono stabile per una persona: la stessa persona ha sempre lo stesso colore. */
export function avatarTone(key: string | number): "" | "blue" | "plum" | "clay" {
  const tones = ["", "blue", "plum", "clay"] as const;
  const seed =
    typeof key === "number"
      ? key
      : Array.from(key).reduce((sum, char) => sum + char.charCodeAt(0), 0);
  return tones[Math.abs(seed) % tones.length];
}

export function MemberAvatar({
  name,
  tone,
}: {
  name: string;
  tone?: "" | "blue" | "plum" | "clay";
}) {
  const resolved = tone ?? avatarTone(name);
  return (
    <span
      className={`member-avatar${resolved ? ` ${resolved}` : ""}`}
      aria-hidden="true"
    >
      {initials(name)}
    </span>
  );
}

export function AccountAvatar({
  type,
  color,
}: {
  type: AccountType;
  color?: AccountColor | "";
}) {
  const Icon = type === "cash" ? Banknote : type === "card" ? CreditCard : Wallet;
  const tone =
    type === "cash"
      ? color === "forest"
        ? ""
        : "clay"
      : color === "blue"
        ? "blue"
        : color === "plum"
          ? "plum"
          : "";
  return (
    <span
      className={`group-avatar${tone ? ` ${tone}` : ""}`}
      aria-hidden="true"
    >
      <Icon />
    </span>
  );
}

export function isAdminRole(role: string | null): boolean {
  return role === "admin" || role === "permanent_admin";
}

export function roleLabel(role: string | null): string {
  if (role === "permanent_admin") return "Admin permanente";
  if (role === "admin") return "Admin";
  return "Utente";
}

export function cashRequestAmounts(request: GroupCashRequest) {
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

export function GroupTabs({ groupId }: { groupId: number }) {
  const base = `/groups/${groupId}`;
  const entries: { to: string; label: string; end?: boolean }[] = [
    { to: base, label: "Bacheca", end: true },
    { to: `${base}/settlements`, label: "Pareggiamenti" },
    { to: `${base}/cash`, label: "Cassa" },
    { to: `${base}/members`, label: "Membri" },
  ];
  return (
    <nav className="group-tabs" aria-label="Sezioni del gruppo">
      {entries.map((entry) => (
        <NavLink
          key={entry.to}
          to={entry.to}
          end={entry.end}
          className={({ isActive }) =>
            `button secondary${isActive ? " active" : ""}`
          }
        >
          {entry.label}
        </NavLink>
      ))}
    </nav>
  );
}

/**
 * Caricamento comune delle pagine gruppo, con errore iniziale e errore di
 * aggiornamento silenzioso separati (i dati già visibili restano mostrati).
 */
export function useGroupLoad<T>({
  groupId,
  read,
  apply,
  fallbackError,
  onInvalid,
}: {
  groupId: number;
  read: (groupId: number) => Promise<T>;
  apply: (data: T) => void;
  fallbackError: string;
  onInvalid?: () => void;
}) {
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [refreshError, setRefreshError] = useState<string | null>(null);
  const readRef = useRef(read);
  const applyRef = useRef(apply);
  const fallbackRef = useRef(fallbackError);
  const invalidRef = useRef(onInvalid);

  useEffect(() => {
    readRef.current = read;
    applyRef.current = apply;
    fallbackRef.current = fallbackError;
    invalidRef.current = onInvalid;
  });

  const load = useCallback(
    async (silent = false) => {
      if (!Number.isFinite(groupId)) {
        setError("Gruppo non valido.");
        setLoading(false);
        invalidRef.current?.();
        return;
      }
      if (!silent) setLoading(true);
      try {
        const data = await readRef.current(groupId);
        applyRef.current(data);
        setError(null);
        setRefreshError(null);
      } catch (err) {
        const message = errorText(err, fallbackRef.current);
        if (silent) {
          setRefreshError(message);
        } else {
          setError(message);
        }
      } finally {
        if (!silent) setLoading(false);
      }
    },
    [groupId],
  );

  useEffect(() => {
    void load();
  }, [load]);

  return { loading, error, refreshError, load, setError, setLoading };
}

export type GroupRunOptions = {
  fallbackError?: string;
  onSuccess?: () => void;
  reload?: () => Promise<unknown>;
  notify?: (message: string) => void;
  mapError?: (err: unknown, fallbackMessage: string) => string;
};

/** Azione di pagina gruppo con stato busy, errore e messaggio condivisi. */
export function useGroupRunner() {
  const [busy, setBusy] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const clearActionState = useCallback(() => {
    setActionError(null);
    setMessage(null);
  }, []);

  const run = useCallback(
    async (
      key: string,
      action: () => Promise<unknown>,
      success: string,
      options: GroupRunOptions = {},
    ): Promise<boolean> => {
      setBusy(key);
      setActionError(null);
      setMessage(null);
      try {
        await action();
        options.onSuccess?.();
        if (success) {
          if (options.notify) {
            options.notify(success);
          } else {
            setMessage(success);
          }
        }
        if (options.reload) await options.reload();
        return true;
      } catch (err) {
        const fallback = options.fallbackError ?? "Operazione non riuscita.";
        setActionError(
          options.mapError
            ? options.mapError(err, fallback)
            : errorText(err, fallback),
        );
        return false;
      } finally {
        setBusy(null);
      }
    },
    [],
  );

  return {
    busy,
    actionError,
    message,
    setActionError,
    setMessage,
    clearActionState,
    run,
  };
}

export function GroupRefreshError({
  message,
  onRetry,
}: {
  message: string | null;
  onRetry: () => void;
}) {
  if (!message) return null;
  return (
    <div className="error error-stack" role="alert">
      <span>{message}</span>
      <span className="muted small">
        I dati mostrati sono quelli dell’ultimo caricamento riuscito.
      </span>
      <button
        type="button"
        className="secondary small-button"
        onClick={onRetry}
      >
        Riprova
      </button>
    </div>
  );
}

export function shareBadgeClass(status: GroupShareStatus): string {
  if (status === "accepted" || status === "resolved") return "badge ok";
  if (status === "rejected" || status === "cancelled") return "badge rejected";
  return "badge pending";
}

export function expenseBadgeClass(status: GroupExpenseStatus): string {
  if (status === "approved") return "badge ok";
  if (status === "rejected") return "badge rejected";
  return "badge pending";
}

export function cashBadgeClass(status: GroupCashRequestStatus): string {
  if (status === "paid") return "badge ok";
  if (status === "rejected" || status === "cancelled") return "badge rejected";
  return "badge pending";
}

/** Skeleton condiviso delle pagine gruppo: testata, riepilogo e due elenchi. */
export function GroupPageSkeleton() {
  return (
    <div className="stack-page" aria-busy="true">
      <section className="page-heading">
        <div>
          <span className="skeleton sk-line" style={{ width: "9rem" }} />
          <span
            className="skeleton sk-line tall"
            style={{ width: "15rem", marginTop: "0.5rem" }}
          />
        </div>
      </section>
      <section className="card">
        <div className="sk-stat-grid">
          {[0, 1, 2].map((index) => (
            <div className="sk-row" key={index}>
              <span className="skeleton sk-line" style={{ width: "55%" }} />
              <span className="skeleton sk-line tall" style={{ width: "70%" }} />
            </div>
          ))}
        </div>
      </section>
      <div className="two-columns">
        <section className="card">
          <div className="sk-rows">
            {[0, 1, 2].map((index) => (
              <div className="sk-row" key={index}>
                <span className="skeleton sk-avatar" />
                <span className="skeleton sk-line" style={{ width: "55%" }} />
                <span className="skeleton sk-line" style={{ width: "18%" }} />
              </div>
            ))}
          </div>
        </section>
        <section className="card">
          <div className="sk-rows">
            {[0, 1].map((index) => (
              <div className="sk-row" key={index}>
                <span className="skeleton sk-line" style={{ width: "60%" }} />
                <span className="skeleton sk-line" style={{ width: "22%" }} />
              </div>
            ))}
          </div>
        </section>
      </div>
    </div>
  );
}
