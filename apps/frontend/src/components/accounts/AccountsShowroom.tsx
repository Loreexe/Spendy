import { useEffect, useMemo, useRef } from "react";
import { Archive, Pencil, Plus, Trash2 } from "lucide-react";
import type { Account } from "../../api";
import { money } from "../../format";
import { AccountArt } from "./AccountArt";
import {
  accountMaterial,
  accountMaterials,
  accountTypeLabel,
  distributionLabel,
  distributionSlices,
  lastUsedContext,
  lastUsedLabel,
} from "./materials";

const WHEEL_STEP = 120;
const WHEEL_LINE_PX = 40;

function normalizeWheelDelta(event: WheelEvent, pageHeight: number): number {
  const raw =
    Math.abs(event.deltaX) > Math.abs(event.deltaY)
      ? event.deltaX
      : event.deltaY;
  if (raw === 0) return 0;
  const unit =
    event.deltaMode === 1
      ? WHEEL_LINE_PX
      : event.deltaMode === 2
        ? pageHeight || 800
        : 1;
  return raw * unit;
}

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
  const materials = useMemo(() => accountMaterials(accounts), [accounts]);
  const material =
    materials.get(selected.id) ?? accountMaterial(selected, accounts);
  const selectedIndex = useMemo(
    () =>
      Math.max(
        0,
        accounts.findIndex((account) => account.id === selected.id),
      ),
    [accounts, selected.id],
  );
  const slices = useMemo(
    () => distributionSlices(accounts, materials, total),
    [accounts, materials, total],
  );
  const distribution = useMemo(
    () => distributionLabel(accounts),
    [accounts],
  );
  const dayContext = lastUsedContext();
  const stageRef = useRef<HTMLDivElement | null>(null);
  const accountsRef = useRef(accounts);
  const selectedIndexRef = useRef(selectedIndex);
  const onSelectRef = useRef(onSelect);
  accountsRef.current = accounts;
  selectedIndexRef.current = selectedIndex;
  onSelectRef.current = onSelect;

  const fanCards = useMemo(
    () =>
      accounts.map((account, index) => {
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
              material={
                materials.get(account.id) ?? accountMaterial(account, accounts)
              }
              bare
            />
          </button>
        );
      }),
    [accounts, materials, onSelect, selectedIndex],
  );

  useEffect(() => {
    const stage = stageRef.current;
    if (!stage) return;
    let locked = false;
    let lockTimer: number | null = null;
    let resetTimer: number | null = null;
    let accumulated = 0;

    const onWheel = (event: WheelEvent) => {
      if (event.ctrlKey) return;
      const delta = normalizeWheelDelta(
        event,
        stage.clientHeight || window.innerHeight,
      );
      if (Math.abs(delta) < 8) return;
      const list = accountsRef.current;
      if (list.length <= 1) return;
      if (locked) {
        event.preventDefault();
        return;
      }
      const current = Math.min(
        list.length - 1,
        Math.max(0, selectedIndexRef.current),
      );
      const direction = delta > 0 ? 1 : -1;
      if (accumulated !== 0 && Math.sign(accumulated) !== direction) {
        accumulated = 0;
      }
      accumulated += delta;
      if (resetTimer !== null) window.clearTimeout(resetTimer);
      resetTimer = window.setTimeout(() => {
        resetTimer = null;
        accumulated = 0;
      }, 160);
      const steps = Math.trunc(Math.abs(accumulated) / WHEEL_STEP);
      if (steps < 1) return;
      const move = Math.min(3, steps);
      const next = Math.max(
        0,
        Math.min(list.length - 1, current + direction * move),
      );
      if (next === current) {
        accumulated = 0;
        return;
      }
      event.preventDefault();
      locked = true;
      accumulated -= direction * move * WHEEL_STEP;
      lockTimer = window.setTimeout(() => {
        lockTimer = null;
        locked = false;
      }, 130);
      onSelectRef.current(list[next].id);
    };

    stage.addEventListener("wheel", onWheel, { passive: false });
    return () => {
      stage.removeEventListener("wheel", onWheel);
      if (lockTimer !== null) window.clearTimeout(lockTimer);
      if (resetTimer !== null) window.clearTimeout(resetTimer);
    };
  }, []);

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
          {slices.map((slice) => (
            <span
              key={slice.account.id}
              className={`accounts-seg acc-mat-${slice.material}`}
              style={{ width: `${slice.width}%` }}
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
                  className={`accounts-dot acc-mat-${
                    materials.get(account.id) ??
                    accountMaterial(account, accounts)
                  }`}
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
        <div className="accounts-fan">{fanCards}</div>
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
              <dd>{lastUsedLabel(selected.last_used_at, dayContext)}</dd>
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
