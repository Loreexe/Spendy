import { useEffect, useRef } from "react";
import { Archive, Pencil, Plus, Trash2 } from "lucide-react";
import type { Account } from "../../api";
import { money } from "../../format";
import { AccountArt } from "./AccountArt";
import {
  accountMaterial,
  accountTypeLabel,
  lastUsedLabel,
} from "./materials";

/** Showroom desktop: rail, ventaglio e dettaglio operativo. */
export function AccountsShowroom({
  accounts,
  archivedCount,
  selected,
  total,
  busy,
  onSelect,
  onNew,
  onOpenArchived,
  onEdit,
  onArchive,
  onDelete,
}: {
  accounts: Account[];
  archivedCount: number;
  selected: Account;
  total: number;
  busy: boolean;
  onSelect: (id: number) => void;
  onNew: () => void;
  onOpenArchived: () => void;
  onEdit: () => void;
  onArchive: () => void;
  onDelete: () => void;
}) {
  const material = accountMaterial(selected, accounts);
  const selectedIndex = Math.max(
    0,
    accounts.findIndex((account) => account.id === selected.id),
  );
  const distribution = accounts
    .map((account) => `${account.name} ${money(account.balance)}`)
    .join(". ");
  const share = (account: Account) =>
    total > 0 ? (Number(account.balance || 0) / total) * 100 : 0;
  const stageRef = useRef<HTMLDivElement | null>(null);
  const wheelLockRef = useRef(false);

  useEffect(() => {
    const stage = stageRef.current;
    if (!stage) return;
    const onWheel = (event: WheelEvent) => {
      if (Math.abs(event.deltaX) < 8 && Math.abs(event.deltaY) < 8) return;
      const delta =
        Math.abs(event.deltaX) > Math.abs(event.deltaY)
          ? event.deltaX
          : event.deltaY;
      const step = Math.max(
        1,
        Math.min(3, Math.round(Math.abs(delta) / 120)),
      );
      const next = Math.max(
        0,
        Math.min(accounts.length - 1, selectedIndex + (delta > 0 ? step : -step)),
      );
      if (next === selectedIndex) return;
      event.preventDefault();
      if (wheelLockRef.current) return;
      wheelLockRef.current = true;
      window.setTimeout(() => {
        wheelLockRef.current = false;
      }, 130);
      onSelect(accounts[next].id);
    };
    stage.addEventListener("wheel", onWheel, { passive: false });
    return () => stage.removeEventListener("wheel", onWheel);
  }, [accounts, onSelect, selectedIndex]);

  return (
    <section
      className={`accounts-showroom acc-mat-${material}`}
      aria-label="Conti"
    >
      <aside className="accounts-rail">
        <p className="accounts-eyebrow">Patrimonio</p>
        <h1 className="accounts-title">Conti</h1>
        <p className="accounts-total tnum">{money(total)}</p>
        <p className="accounts-total-label">Totale disponibile</p>

        <div
          className="accounts-distribution"
          role="img"
          aria-label={`Distribuzione dei saldi attivi: ${distribution}`}
        >
          {accounts.map((account) => (
            <span
              key={account.id}
              className={`accounts-seg acc-mat-${accountMaterial(account, accounts)}`}
              style={{ width: `${share(account)}%` }}
            />
          ))}
        </div>

        <ul className="accounts-rail-list" aria-label="Conti attivi">
          {accounts.map((account) => (
            <li key={account.id}>
              <button
                type="button"
                className={`accounts-rail-row ${
                  account.id === selected.id ? "is-active" : ""
                }`}
                aria-current={account.id === selected.id ? "true" : undefined}
                onClick={() => onSelect(account.id)}
              >
                <i
                  className={`accounts-dot acc-mat-${accountMaterial(account, accounts)}`}
                  aria-hidden="true"
                />
                <span className="accounts-rail-name">{account.name}</span>
                <span className="accounts-rail-balance tnum">
                  {money(account.balance)}
                </span>
              </button>
            </li>
          ))}
        </ul>

        <div className="accounts-rail-actions">
          <button
            type="button"
            className="accounts-pill accounts-pill--primary"
            onClick={onNew}
            disabled={busy}
          >
            <Plus size={15} aria-hidden="true" />
            Nuovo conto
          </button>
          <button
            type="button"
            className="accounts-pill accounts-pill--ghost"
            onClick={onOpenArchived}
            disabled={busy}
          >
            <Archive size={15} aria-hidden="true" />
            Archiviati ({archivedCount})
          </button>
        </div>
      </aside>

      <div className="accounts-stage" ref={stageRef}>
        <div className="accounts-halo" aria-hidden="true" />
        <div className="accounts-aura" aria-hidden="true" />
        <div className="accounts-fan">
          {accounts.map((account, index) => {
            const relative = index - selectedIndex;
            const isSelected = relative === 0;
            const distance = Math.abs(relative);
            const side = Math.sign(relative);
            const tx = isSelected
              ? "-50%"
              : relative > 0
                ? `calc(-50% + var(--acc-card-w) * var(--acc-fan-step) * ${distance})`
                : `calc(-50% - var(--acc-card-w) * var(--acc-fan-step) * ${distance})`;
            const ty = isSelected
              ? "calc(-50% - 10px)"
              : `calc(-50% + ${distance * 22}px)`;
            const rotate = isSelected
              ? -2.5
              : side * (7 + Math.max(0, distance - 1) * 1.5);
            const scale = isSelected
              ? 1.02
              : Math.max(0.8, 1 - distance * 0.045);
            const brightness = isSelected
              ? 1
              : Math.max(0.72, 1 - distance * 0.06);
            return (
              <button
                key={account.id}
                type="button"
                className="accounts-showcard"
                aria-pressed={isSelected}
                aria-label={`Seleziona ${account.name}`}
                onClick={() => onSelect(account.id)}
                style={{
                  transform: `translate(${tx}, ${ty}) rotate(${rotate}deg) scale(${scale})`,
                  zIndex: isSelected ? 20 : Math.max(1, 10 - distance),
                  filter: `brightness(${brightness})`,
                }}
              >
                <AccountArt
                  account={account}
                  material={accountMaterial(account, accounts)}
                  bare
                />
              </button>
            );
          })}
        </div>
        <div className="accounts-floor" aria-hidden="true" />
      </div>

      <aside className="accounts-detail">
        <p className="visually-hidden" aria-live="polite">
          {`Conto selezionato: ${selected.name}, saldo ${money(selected.balance)}.`}
        </p>
        <div className="accounts-detail-body" key={selected.id}>
          <span className="accounts-detail-type">
            {accountTypeLabel(selected)}
          </span>
          <h2 className="accounts-detail-name">{selected.name}</h2>
          <p className="accounts-detail-amount tnum">
            {money(selected.balance)}
          </p>
          <dl className="accounts-facts">
            <div>
              <dt>Ultimo utilizzo</dt>
              <dd>{lastUsedLabel(selected.last_used_at)}</dd>
            </div>
            <div>
              <dt>Stato</dt>
              <dd>Attivo</dd>
            </div>
          </dl>
          <div className="accounts-detail-actions">
            <button
              type="button"
              className="accounts-pill accounts-pill--primary accounts-detail-action"
              onClick={onEdit}
              disabled={busy}
            >
              <Pencil size={15} aria-hidden="true" />
              Modifica
            </button>
            <button
              type="button"
              className="accounts-pill accounts-detail-action"
              onClick={onArchive}
              disabled={busy}
            >
              <Archive size={15} aria-hidden="true" />
              Archivia
            </button>
            <button
              type="button"
              className="accounts-pill accounts-pill--danger accounts-detail-action"
              onClick={onDelete}
              disabled={busy}
            >
              <Trash2 size={15} aria-hidden="true" />
              Elimina
            </button>
          </div>
          <div className="accounts-detail-foot">
            <span>{accounts.length} conti attivi</span>
            <span>{archivedCount} archiviati</span>
          </div>
        </div>
      </aside>
    </section>
  );
}
