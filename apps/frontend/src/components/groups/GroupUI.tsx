import { NavLink } from "react-router-dom";
import {
  Banknote,
  CreditCard,
  Wallet,
} from "lucide-react";
import type {
  AccountColor,
  AccountType,
  GroupCashRequestStatus,
  GroupExpenseStatus,
  GroupShareStatus,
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

export function GroupTabs({
  groupId,
  active,
}: {
  groupId: number;
  active: "overview" | "settlements" | "cash" | "members";
}) {
  const base = `/groups/${groupId}`;
  const entries: { key: typeof active; to: string; label: string; end?: boolean }[] =
    [
      { key: "overview", to: base, label: "Bacheca", end: true },
      {
        key: "settlements",
        to: `${base}/settlements`,
        label: "Pareggiamenti",
      },
      { key: "cash", to: `${base}/cash`, label: "Cassa" },
      { key: "members", to: `${base}/members`, label: "Membri" },
    ];
  return (
    <nav className="group-tabs" aria-label="Sezioni del gruppo">
      {entries.map((entry) => (
        <NavLink
          key={entry.key}
          to={entry.to}
          end={entry.end}
          className={() =>
            `button secondary${active === entry.key ? " active" : ""}`
          }
        >
          {entry.label}
        </NavLink>
      ))}
    </nav>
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
