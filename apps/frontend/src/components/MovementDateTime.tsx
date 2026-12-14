import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { Calendar, Clock, X } from "lucide-react";

const MONTHS = [
  "gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno",
  "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre",
];
const WEEKDAYS = ["L", "M", "M", "G", "V", "S", "D"];

const VIEWPORT_MARGIN = 8;
const POPOVER_GAP = 8;
const POPOVER_WIDTH = 320;
const FOCUSABLE =
  'button:not([disabled]), a[href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

type PopoverCoords = {
  left: number;
  top?: number;
  bottom?: number;
  maxHeight: number;
};

function getPopoverCoords(
  trigger: HTMLElement,
  options: { naturalHeight: number; align: "left" | "right" },
): PopoverCoords {
  const rect = trigger.getBoundingClientRect();
  const viewportWidth = window.innerWidth;
  const viewportHeight = window.innerHeight;
  const width = Math.min(
    POPOVER_WIDTH,
    Math.max(0, viewportWidth - VIEWPORT_MARGIN * 2),
  );
  const preferredLeft =
    options.align === "left" ? rect.left : rect.right - width;
  const left = Math.max(
    VIEWPORT_MARGIN,
    Math.min(preferredLeft, viewportWidth - width - VIEWPORT_MARGIN),
  );
  const spaceBelow = Math.max(
    0,
    viewportHeight - rect.bottom - POPOVER_GAP - VIEWPORT_MARGIN,
  );
  const spaceAbove = Math.max(
    0,
    rect.top - POPOVER_GAP - VIEWPORT_MARGIN,
  );
  const placeAbove =
    spaceBelow < options.naturalHeight && spaceAbove > spaceBelow;
  if (placeAbove) {
    return {
      left,
      bottom: viewportHeight - rect.top + POPOVER_GAP,
      maxHeight: spaceAbove,
    };
  }
  return {
    left,
    top: rect.bottom + POPOVER_GAP,
    maxHeight: spaceBelow,
  };
}

function trapPopoverTab(event: KeyboardEvent, popover: HTMLElement) {
  if (event.key !== "Tab") return;
  const focusables = Array.from(
    popover.querySelectorAll<HTMLElement>(FOCUSABLE),
  ).filter((element) => element.getClientRects().length > 0);
  if (focusables.length === 0) {
    event.preventDefault();
    popover.focus();
    return;
  }
  const first = focusables[0];
  const last = focusables[focusables.length - 1];
  const active = document.activeElement;
  const inside = active !== popover && popover.contains(active);
  if (!inside) {
    event.preventDefault();
    (event.shiftKey ? last : first).focus();
    return;
  }
  if (event.shiftKey) {
    if (active === first) {
      event.preventDefault();
      last.focus();
    }
  } else if (active === last) {
    event.preventDefault();
    first.focus();
  }
}

function parseISO(value: string): { y: number; m: number; d: number } | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) return null;
  return { y: Number(match[1]), m: Number(match[2]) - 1, d: Number(match[3]) };
}

function isoDate(y: number, m: number, d: number): string {
  return `${y}-${String(m + 1).padStart(2, "0")}-${String(d).padStart(2, "0")}`;
}

export function DateField({
  value,
  onChange,
  ariaLabel = "Data",
}: {
  value: string;
  onChange: (value: string) => void;
  ariaLabel?: string;
}) {
  const [open, setOpen] = useState(false);
  const initial = parseISO(value) ?? { y: new Date().getFullYear(), m: new Date().getMonth(), d: new Date().getDate() };
  const [view, setView] = useState({ y: initial.y, m: initial.m });
  const wrapperRef = useRef<HTMLDivElement | null>(null);
  const triggerRef = useRef<HTMLButtonElement | null>(null);
  const popoverRef = useRef<HTMLDivElement | null>(null);
  const [coords, setCoords] = useState<PopoverCoords | null>(null);

  useLayoutEffect(() => {
    if (!open) {
      setCoords(null);
      return;
    }
    const update = () => {
      const trigger = triggerRef.current;
      if (!trigger) return;
      setCoords(
        getPopoverCoords(trigger, { naturalHeight: 360, align: "left" }),
      );
    };
    update();
    window.addEventListener("resize", update);
    window.addEventListener("scroll", update, true);
    return () => {
      window.removeEventListener("resize", update);
      window.removeEventListener("scroll", update, true);
    };
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const onOutside = (event: MouseEvent) => {
      const target = event.target as Node;
      if (!wrapperRef.current?.contains(target) && !popoverRef.current?.contains(target)) setOpen(false);
    };
    const onKey = (event: KeyboardEvent) => {
      const popover = popoverRef.current;
      if (!popover) return;
      if (event.key === "Escape") {
        event.preventDefault();
        setOpen(false);
        triggerRef.current?.focus();
        return;
      }
      trapPopoverTab(event, popover);
    };
    document.addEventListener("mousedown", onOutside);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("mousedown", onOutside);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);

  // A popover montato, il focus entra nel calendario (giorno selezionato o contenitore).
  useEffect(() => {
    if (!open || !coords) return;
    const popover = popoverRef.current;
    if (!popover || popover.contains(document.activeElement)) return;
    const target =
      popover.querySelector<HTMLElement>(".dt-day.selected") ?? popover;
    target.focus({ preventScroll: true });
  }, [open, coords]);

  const selected = parseISO(value);
  const daysInMonth = new Date(view.y, view.m + 1, 0).getDate();
  const start = (new Date(view.y, view.m, 1).getDay() + 6) % 7;

  function toggleOpen() {
    if (!open) {
      const parsed = parseISO(value);
      if (parsed) setView({ y: parsed.y, m: parsed.m });
    }
    setOpen((current) => !current);
  }

  function closeAndRestoreFocus() {
    setOpen(false);
    triggerRef.current?.focus();
  }

  function move(delta: number) {
    const next = new Date(view.y, view.m + delta, 1);
    setView({ y: next.getFullYear(), m: next.getMonth() });
  }

  function choose(day: number) {
    onChange(isoDate(view.y, view.m, day));
    closeAndRestoreFocus();
  }

  return (
    <div className="dt-field" ref={wrapperRef}>
      <span className="dt-label">{ariaLabel}</span>
      <button
        ref={triggerRef}
        type="button"
        className="dt-trigger"
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={ariaLabel}
        onClick={toggleOpen}
      >
        <Calendar size={17} aria-hidden="true" />
        <span>{value ? value.split("-").reverse().join("/") : "Scegli data"}</span>
      </button>
      {open && coords && createPortal(
        <div
          ref={popoverRef}
          className="dt-popover dt-popover-portal"
          role="dialog"
          aria-label="Calendario"
          tabIndex={-1}
          style={{
            left: coords.left,
            top: coords.top ?? "auto",
            bottom: coords.bottom ?? "auto",
            maxHeight: coords.maxHeight,
          }}
        >
          <div className="dt-popover-head">
            <div className="dt-nav">
              <button type="button" className="dt-nav-btn" aria-label="Anno precedente" onClick={() => move(-12)}>«</button>
              <button type="button" className="dt-nav-btn" aria-label="Mese precedente" onClick={() => move(-1)}>‹</button>
              <strong>{MONTHS[view.m]} {view.y}</strong>
              <button type="button" className="dt-nav-btn" aria-label="Mese successivo" onClick={() => move(1)}>›</button>
              <button type="button" className="dt-nav-btn" aria-label="Anno successivo" onClick={() => move(12)}>»</button>
            </div>
            <button type="button" className="dt-close" aria-label="Chiudi" onClick={closeAndRestoreFocus}>
              <X size={16} aria-hidden="true" />
            </button>
          </div>
          <div className="dt-calendar">
            {WEEKDAYS.map((day, index) => (
              <span key={`${day}-${index}`} className="dt-weekday">{day}</span>
            ))}
            {Array.from({ length: start }, (_, index) => (
              <span key={`empty-${index}`} />
            ))}
            {Array.from({ length: daysInMonth }, (_, index) => {
              const day = index + 1;
              const isSelected = selected?.y === view.y && selected.m === view.m && selected.d === day;
              return (
                <button
                  key={day}
                  type="button"
                  className={`dt-day${isSelected ? " selected" : ""}`}
                  aria-pressed={isSelected}
                  onClick={() => choose(day)}
                >
                  {day}
                </button>
              );
            })}
          </div>
        </div>,
        document.body,
      )}
    </div>
  );
}

export function TimeField({
  value,
  onChange,
  ariaLabel = "Ora",
}: {
  value: string;
  onChange: (value: string) => void;
  ariaLabel?: string;
}) {
  const [open, setOpen] = useState(false);
  const wrapperRef = useRef<HTMLDivElement | null>(null);
  const triggerRef = useRef<HTMLButtonElement | null>(null);
  const popoverRef = useRef<HTMLDivElement | null>(null);
  const hourRef = useRef<HTMLDivElement | null>(null);
  const minuteRef = useRef<HTMLDivElement | null>(null);
  const [coords, setCoords] = useState<PopoverCoords | null>(null);
  const hour = Number(value.slice(0, 2)) || 0;
  const minute = Number(value.slice(3, 5)) || 0;

  useLayoutEffect(() => {
    if (!open) {
      setCoords(null);
      return;
    }
    const update = () => {
      const trigger = triggerRef.current;
      if (!trigger) return;
      setCoords(
        getPopoverCoords(trigger, { naturalHeight: 360, align: "right" }),
      );
    };
    update();
    window.addEventListener("resize", update);
    window.addEventListener("scroll", update, true);
    return () => {
      window.removeEventListener("resize", update);
      window.removeEventListener("scroll", update, true);
    };
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const onOutside = (event: MouseEvent) => {
      const target = event.target as Node;
      if (!wrapperRef.current?.contains(target) && !popoverRef.current?.contains(target)) setOpen(false);
    };
    const onKey = (event: KeyboardEvent) => {
      const popover = popoverRef.current;
      if (!popover) return;
      if (event.key === "Escape") {
        event.preventDefault();
        setOpen(false);
        triggerRef.current?.focus();
        return;
      }
      trapPopoverTab(event, popover);
    };
    document.addEventListener("mousedown", onOutside);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("mousedown", onOutside);
      document.removeEventListener("keydown", onKey);
    };
  }, [open]);

  // A popover montato, il focus entra nell'orario (ora selezionata o contenitore).
  useEffect(() => {
    if (!open || !coords) return;
    const popover = popoverRef.current;
    if (!popover || popover.contains(document.activeElement)) return;
    const target =
      popover.querySelector<HTMLElement>(".dt-time-scroll button.selected") ??
      popover;
    target.focus({ preventScroll: true });
  }, [open, coords]);

  useEffect(() => {
    if (!open || !coords) return;
    const scrollToSelected = (container: HTMLDivElement | null, selector: string) => {
      const selected = container?.querySelector<HTMLElement>(selector);
      if (selected && container) {
        container.scrollTop = Math.max(0, selected.offsetTop - container.clientHeight / 2 + selected.offsetHeight / 2);
      }
    };
    scrollToSelected(hourRef.current, "[data-hour].selected");
    scrollToSelected(minuteRef.current, "[data-minute].selected");
  }, [open, coords, hour, minute]);

  function closeAndRestoreFocus() {
    setOpen(false);
    triggerRef.current?.focus();
  }

  function setTime(nextHour: number, nextMinute: number) {
    onChange(`${String(nextHour).padStart(2, "0")}:${String(nextMinute).padStart(2, "0")}`);
  }

  return (
    <div className="dt-field" ref={wrapperRef}>
      <span className="dt-label">{ariaLabel}</span>
      <button
        ref={triggerRef}
        type="button"
        className="dt-trigger"
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={ariaLabel}
        onClick={() => setOpen((current) => !current)}
      >
        <Clock size={17} aria-hidden="true" />
        <span>{value || "Scegli ora"}</span>
      </button>
      {open && coords && createPortal(
        <div
          ref={popoverRef}
          className="dt-popover dt-time-popover dt-popover-portal"
          role="dialog"
          aria-label="Orario"
          tabIndex={-1}
          style={{
            left: coords.left,
            top: coords.top ?? "auto",
            bottom: coords.bottom ?? "auto",
            maxHeight: coords.maxHeight,
          }}
        >
          <div className="dt-popover-head">
            <strong>Orario</strong>
            <button type="button" className="dt-close" aria-label="Chiudi" onClick={closeAndRestoreFocus}>
              <X size={16} aria-hidden="true" />
            </button>
          </div>
          <div className="dt-time-columns">
            <div className="dt-time-column">
              <span className="dt-time-title">Ore</span>
              <div className="dt-time-scroll" ref={hourRef}>
                {Array.from({ length: 24 }, (_, index) => (
                  <button
                    key={index}
                    type="button"
                    data-hour
                    className={index === hour ? "selected" : ""}
                    aria-pressed={index === hour}
                    onClick={() => setTime(index, minute)}
                  >
                    {String(index).padStart(2, "0")}
                  </button>
                ))}
              </div>
            </div>
            <div className="dt-time-column">
              <span className="dt-time-title">Minuti</span>
              <div className="dt-time-scroll" ref={minuteRef}>
                {Array.from({ length: 60 }, (_, index) => (
                  <button
                    key={index}
                    type="button"
                    data-minute
                    className={index === minute ? "selected" : ""}
                    aria-pressed={index === minute}
                    onClick={() => setTime(hour, index)}
                  >
                    {String(index).padStart(2, "0")}
                  </button>
                ))}
              </div>
            </div>
          </div>
          <div className="dt-time-actions">
            <button type="button" onClick={() => setTime(new Date().getHours(), new Date().getMinutes())}>Ora</button>
            <button type="button" onClick={() => setTime(0, 0)}>Azzera</button>
          </div>
        </div>,
        document.body,
      )}
    </div>
  );
}
