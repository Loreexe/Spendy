import {
  forwardRef,
  useCallback,
  useEffect,
  useImperativeHandle,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type Ref,
} from "react";
import { Layers, MoreHorizontal, Pencil, Plus } from "lucide-react";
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

const STEP = 300;

export interface AccountsDeckHandle {
  goTo: (index: number) => void;
}

interface CardVisual {
  transform: string;
  zIndex: number;
  filter: string;
}

interface Keyframe {
  f: number;
  x: number;
  y: number;
  s: number;
  rz: number;
  rx: number;
  z: number;
}

const KEYS: Keyframe[] = [
  { f: 0, x: 0, y: 0, s: 1, rz: -0.8, rx: 0, z: 0 },
  { f: 0.22, x: 6, y: -24, s: 1.025, rz: -4, rx: -5, z: 28 },
  { f: 0.45, x: 72, y: -34, s: 0.9, rz: 7, rx: -7, z: 56 },
  { f: 0.65, x: 78, y: 72, s: 0.82, rz: 10, rx: -2, z: 46 },
  { f: 0.8, x: 28, y: 126, s: 0.78, rz: 4, rx: 0, z: 0 },
  { f: 1, x: 0, y: 78, s: 0.895, rz: 0.85, rx: 12, z: -66 },
];

const clamp01 = (value: number) => Math.min(1, Math.max(0, value));
const smooth = (value: number) => value * value * (3 - 2 * value);
const lerp = (from: number, to: number, t: number) => from + (to - from) * t;

function pathAt(fraction: number) {
  const clamped = clamp01(fraction);
  let from = KEYS[0];
  let to = KEYS[KEYS.length - 1];
  for (let index = 0; index < KEYS.length - 1; index += 1) {
    if (clamped >= KEYS[index].f && clamped <= KEYS[index + 1].f) {
      from = KEYS[index];
      to = KEYS[index + 1];
      break;
    }
  }
  const span = to.f - from.f || 1;
  const t = smooth(clamp01((clamped - from.f) / span));
  return {
    x: lerp(from.x, to.x, t),
    y: lerp(from.y, to.y, t),
    s: lerp(from.s, to.s, t),
    rz: lerp(from.rz, to.rz, t),
    rx: lerp(from.rx, to.rx, t),
    z: lerp(from.z, to.z, t),
  };
}

function cardVisual(
  cardIndex: number,
  current: number,
  fraction: number,
  count: number,
): CardVisual {
  const motion = smooth(clamp01(fraction / 0.85));
  const under = fraction >= 0.78;
  const step = (cardIndex - current + count) % count;

  if (step === 0) {
    const point = pathAt(fraction);
    return {
      transform: `translate3d(${point.x}px, ${point.y}px, ${point.z}px) rotateX(${point.rx}deg) rotateZ(${point.rz}deg) scale(${point.s})`,
      zIndex: under ? 0 : 100,
      filter: `brightness(${under ? 0.78 : 1})`,
    };
  }

  const rank = step - motion;
  return {
    transform: `translate3d(${Math.sin(rank * 1.25) * 7}px, ${rank * 26}px, ${-rank * 22}px) rotateX(${rank * 4}deg) rotateZ(${rank * 0.55 - 0.8}deg) scale(${1 - rank * 0.035})`,
    zIndex: 90 - Math.round(rank * 10),
    filter: `brightness(${1 - rank * 0.04})`,
  };
}

/**
 * Con reduced motion il mazzo non percorre la coreografia: la carta attiva
 * resta ferma davanti e le altre sono uno stack statico, senza rotazioni.
 */
function reducedCardVisual(
  cardIndex: number,
  active: number,
  count: number,
): CardVisual {
  if (cardIndex === active) {
    return {
      transform: "translate3d(0, 0, 0) scale(1)",
      zIndex: 100,
      filter: "none",
    };
  }
  const rank = (cardIndex - active + count) % count;
  return {
    transform: `translate3d(0, ${rank * 12}px, 0) scale(${1 - rank * 0.03})`,
    zIndex: 90 - rank,
    filter: "none",
  };
}

function useReducedMotion(): boolean {
  const [reduced, setReduced] = useState(
    () => window.matchMedia("(prefers-reduced-motion: reduce)").matches,
  );

  useEffect(() => {
    const media = window.matchMedia("(prefers-reduced-motion: reduce)");
    const update = () => setReduced(media.matches);
    update();
    media.addEventListener("change", update);
    return () => media.removeEventListener("change", update);
  }, []);

  return reduced;
}

/**
 * Il mazzo verticale del telefono/web mobile: scroll con snap e presa/messa
 * sotto. Con più conti il mazzo è circolare come su Android: una tappa
 * sentinella prima del primo conto e una dopo l'ultimo vengono recentrate in
 * modo silenzioso sulla carta reale corrispondente, senza duplicare le carte.
 */
export const AccountsDeck = forwardRef(function AccountsDeck(
  {
    accounts,
    selectedId,
    total,
    busy,
    onSelect,
    onNew,
    onOpenList,
    onEdit,
    onActions,
  }: {
    accounts: Account[];
    selectedId: number | null;
    total: number;
    busy: boolean;
    onSelect: (id: number) => void;
    onNew: () => void;
    onOpenList: () => void;
    onEdit: (account: Account) => void;
    onActions: (account: Account) => void;
  },
  ref: Ref<AccountsDeckHandle>,
) {
  const reducedMotion = useReducedMotion();
  const scrollRef = useRef<HTMLDivElement | null>(null);
  const cardRefs = useRef<Array<HTMLDivElement | null>>([]);
  const selectedIdRef = useRef<number | null>(selectedId);
  const initialIndex = Math.max(
    0,
    accounts.findIndex((account) => account.id === selectedId),
  );
  const activeRef = useRef(initialIndex);
  const lastProgressRef = useRef(initialIndex);
  const frameRef = useRef<number | null>(null);
  const recenteringRef = useRef(false);
  const [activeIndex, setActiveIndex] = useState(initialIndex);
  selectedIdRef.current = selectedId;
  const circular = accounts.length > 1;

  const materials = useMemo(() => accountMaterials(accounts), [accounts]);
  const slices = useMemo(
    () => distributionSlices(accounts, materials, total),
    [accounts, materials, total],
  );
  const distribution = useMemo(
    () => distributionLabel(accounts),
    [accounts],
  );

  // Aggiorna le carte con stili imperativi: durante lo scroll non serve
  // alcun setState per frame, solo quando cambia il conto attivo.
  const applyProgress = useCallback(
    (value: number) => {
      lastProgressRef.current = value;
      const count = accounts.length;
      if (count === 0) return;
      const floor = Math.floor(value);
      const current = ((floor % count) + count) % count;
      const fraction = value - floor;
      const active = ((activeRef.current % count) + count) % count;
      for (let index = 0; index < count; index += 1) {
        const node = cardRefs.current[index];
        if (!node) continue;
        const visual = reducedMotion
          ? reducedCardVisual(index, active, count)
          : cardVisual(index, current, fraction, count);
        node.style.transform = visual.transform;
        node.style.zIndex = String(visual.zIndex);
        node.style.filter = visual.filter;
      }
    },
    [accounts.length, reducedMotion],
  );

  useLayoutEffect(() => {
    applyProgress(lastProgressRef.current);
  }, [accounts, activeIndex, applyProgress]);

  useEffect(() => {
    const scroller = scrollRef.current;
    if (!scroller || accounts.length === 0) return;
    const count = accounts.length;
    const wrap = count > 1;
    const positionFor = (index: number) => (wrap ? index + 1 : index);

    const preferred = Math.max(
      0,
      accounts.findIndex((account) => account.id === selectedIdRef.current),
    );
    activeRef.current = preferred;
    scroller.scrollTo({ top: positionFor(preferred) * STEP, behavior: "auto" });
    applyProgress(preferred);
    setActiveIndex(preferred);
    if (accounts[preferred].id !== selectedIdRef.current) {
      onSelect(accounts[preferred].id);
    }

    let settleTimer: number | null = null;
    let restoreSnapFrame: number | null = null;
    let pointerActive = false;
    const clearSettleTimer = () => {
      if (settleTimer !== null) {
        window.clearTimeout(settleTimer);
        settleTimer = null;
      }
    };
    const scheduleSettle = (delay: number) => {
      if (pointerActive) return;
      if (settleTimer !== null) window.clearTimeout(settleTimer);
      settleTimer = window.setTimeout(() => {
        settleTimer = null;
        settle();
      }, delay);
    };
    const recenterTo = (position: number) => {
      recenteringRef.current = true;
      scroller.style.scrollSnapType = "none";
      scroller.scrollTop = position * STEP;
      if (restoreSnapFrame !== null) {
        window.cancelAnimationFrame(restoreSnapFrame);
      }
      restoreSnapFrame = window.requestAnimationFrame(() => {
        restoreSnapFrame = null;
        scroller.style.scrollSnapType = "";
        recenteringRef.current = false;
      });
    };
    const publish = (index: number) => {
      if (index !== activeRef.current) {
        activeRef.current = index;
        setActiveIndex(index);
        onSelect(accounts[index].id);
      }
      applyProgress(index);
    };
    const settle = () => {
      clearSettleTimer();
      if (pointerActive) return;
      const rawPosition = Math.round(scroller.scrollTop / STEP);
      if (!wrap) {
        publish(0);
        return;
      }
      const position = Math.min(count + 1, Math.max(0, rawPosition));
      if (position === 0) {
        recenterTo(count * STEP);
        publish(count - 1);
        return;
      }
      if (position === count + 1) {
        recenterTo(STEP);
        publish(0);
        return;
      }
      publish(position - 1);
    };

    const update = () => {
      if (recenteringRef.current) return;
      const raw = scroller.scrollTop / STEP;
      const offset = wrap ? raw - 1 : raw;
      const floor = Math.floor(offset);
      const base = ((floor % count) + count) % count;
      const fraction = offset - floor;
      const under = fraction >= 0.78;
      const next = wrap
        ? (base + (under ? 1 : 0)) % count
        : Math.min(count - 1, Math.max(0, base + (under ? 1 : 0)));
      const value = wrap ? offset : Math.min(count - 1, Math.max(0, offset));
      applyProgress(value);
      if (next !== activeRef.current) {
        activeRef.current = next;
        setActiveIndex(next);
        onSelect(accounts[next].id);
      }
    };

    if (!reducedMotion) update();
    scroller.addEventListener("scrollend", settle);

    const onPointerDown = () => {
      pointerActive = true;
      clearSettleTimer();
    };
    const onPointerEnd = () => {
      pointerActive = false;
      scheduleSettle(reducedMotion ? 140 : 160);
    };
    const onScroll = () => {
      if (reducedMotion) {
        scheduleSettle(140);
        return;
      }
      scheduleSettle(160);
      if (frameRef.current !== null) return;
      frameRef.current = window.requestAnimationFrame(() => {
        frameRef.current = null;
        update();
      });
    };
    scroller.addEventListener("scroll", onScroll, { passive: true });
    scroller.addEventListener("pointerdown", onPointerDown);
    scroller.addEventListener("pointerup", onPointerEnd);
    scroller.addEventListener("pointercancel", onPointerEnd);
    return () => {
      scroller.removeEventListener("scroll", onScroll);
      scroller.removeEventListener("scrollend", settle);
      scroller.removeEventListener("pointerdown", onPointerDown);
      scroller.removeEventListener("pointerup", onPointerEnd);
      scroller.removeEventListener("pointercancel", onPointerEnd);
      clearSettleTimer();
      if (frameRef.current !== null) {
        window.cancelAnimationFrame(frameRef.current);
        frameRef.current = null;
      }
      if (restoreSnapFrame !== null) {
        window.cancelAnimationFrame(restoreSnapFrame);
        restoreSnapFrame = null;
      }
      scroller.style.scrollSnapType = "";
      recenteringRef.current = false;
    };
  }, [accounts, applyProgress, onSelect, reducedMotion]);

  const goTo = (index: number) => {
    const scroller = scrollRef.current;
    if (!scroller || accounts.length === 0) return;
    const target = Math.max(0, Math.min(accounts.length - 1, index));
    const position = circular ? target + 1 : target;
    const reduce =
      reducedMotion ||
      window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    scroller.scrollTo({
      top: position * STEP,
      behavior: reduce ? "auto" : "smooth",
    });
    if (reduce) {
      if (target !== activeRef.current) {
        activeRef.current = target;
        setActiveIndex(target);
        onSelect(accounts[target].id);
      }
      applyProgress(target);
    }
  };

  useImperativeHandle(ref, () => ({ goTo }));

  const active = accounts[Math.min(activeIndex, accounts.length - 1)];
  const activeMaterial =
    materials.get(active.id) ?? accountMaterial(active, accounts);
  const dayContext = lastUsedContext();

  return (
    <div className="accounts-deck">
      <div
        className="accounts-deck-scroller"
        ref={scrollRef}
        role="region"
        aria-label="Mazzo dei conti: scorri per cambiare conto"
        tabIndex={0}
      >
        {circular && <div className="accounts-deck-step" aria-hidden="true" />}
        {accounts.map((account) => (
          <div
            className="accounts-deck-step"
            key={account.id}
            aria-hidden="true"
          />
        ))}
        {circular && <div className="accounts-deck-step" aria-hidden="true" />}
        <div className="accounts-deck-tail" aria-hidden="true" />
      </div>

      <div className={`accounts-deck-stage acc-mat-${activeMaterial}`}>
        <h1 className="visually-hidden">Conti</h1>
        <div className="accounts-deck-summary">
          <div className="accounts-deck-summary-row">
            <div>
              <span className="accounts-deck-eyebrow">Patrimonio</span>
              <p className="accounts-deck-label">Totale disponibile</p>
            </div>
            <button
              type="button"
              className="accounts-all"
              onClick={onOpenList}
              disabled={busy}
            >
              <Layers size={12} aria-hidden="true" />
              Tutti i conti
            </button>
          </div>
          <p className="accounts-deck-total tnum">{money(total)}</p>
          <div
            className="accounts-deck-bar"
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
        </div>

        <div className="accounts-deck-aura" aria-hidden="true" />

        <div className="accounts-deck-cards">
          {accounts.map((account, index) => (
            <div
              className="accounts-deck-card"
              key={account.id}
              ref={(node) => {
                cardRefs.current[index] = node;
              }}
              aria-hidden="true"
            >
              <AccountArt
                account={account}
                material={
                  materials.get(account.id) ??
                  accountMaterial(account, accounts)
                }
                bare
              />
            </div>
          ))}
        </div>

        <div className="accounts-deck-info-wrap">
          <div className="accounts-deck-info" key={active.id}>
            <p className="accounts-deck-name">{active.name}</p>
            <p className="accounts-deck-amount tnum">{money(active.balance)}</p>
            <p className="accounts-deck-last">
              Ultimo utilizzo · {lastUsedLabel(active.last_used_at, dayContext)}
            </p>
            <div className="accounts-deck-actions">
              <button
                type="button"
                className="accounts-pill accounts-deck-action"
                onClick={() => onEdit(active)}
                disabled={busy}
              >
                <Pencil size={14} aria-hidden="true" />
                Modifica
              </button>
              <button
                type="button"
                className="accounts-pill accounts-deck-action"
                onClick={() => onActions(active)}
                disabled={busy}
              >
                <MoreHorizontal size={14} aria-hidden="true" />
                Azioni
              </button>
            </div>
          </div>
        </div>

        <div className="accounts-deck-dots" aria-hidden="true">
          {accounts.map((account, index) => (
            <i
              key={account.id}
              className={index === activeIndex ? "is-active" : ""}
            />
          ))}
        </div>

        <p className="visually-hidden" aria-live="polite">
          {`${active.name}, ${accountTypeLabel(active)}, saldo ${money(active.balance)}.`}
        </p>

        <button
          type="button"
          className="accounts-deck-fab"
          onClick={onNew}
          disabled={busy}
          aria-label="Nuovo conto"
        >
          <Plus size={24} aria-hidden="true" />
        </button>
      </div>
    </div>
  );
});
