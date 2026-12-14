import {
  useEffect,
  useId,
  useLayoutEffect,
  useRef,
  useState,
  type KeyboardEvent as ReactKeyboardEvent,
} from "react";
import { createPortal } from "react-dom";
import { ChevronDown, Tag } from "lucide-react";
import type { Category } from "../api";
import { CategoryIcon } from "./CategoryIcon";

interface CategoryOption {
  id: string;
  name: string;
  icon: string | null;
}

interface ListCoords {
  left: number;
  width: number;
  maxHeight: number;
  top?: number;
  bottom?: number;
}

const VIEWPORT_MARGIN = 8;
const LIST_GAP = 6;
const LIST_MAX_HEIGHT = 256;
const OPTION_ESTIMATED_HEIGHT = 44;

/**
 * Selettore di categoria accessibile (listbox) con le icone del catalogo
 * DC-117. Usato nel form dei movimenti e nei filtri del registro.
 */
export function CategorySelect({
  categories,
  value,
  onChange,
  emptyLabel = "Tutte le categorie",
  ariaLabel,
  disabled = false,
}: {
  categories: Category[];
  value: string;
  onChange: (value: string) => void;
  emptyLabel?: string;
  ariaLabel: string;
  disabled?: boolean;
}) {
  const listId = useId();
  const wrapperRef = useRef<HTMLDivElement | null>(null);
  const triggerRef = useRef<HTMLButtonElement | null>(null);
  const listRef = useRef<HTMLUListElement | null>(null);
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const [coords, setCoords] = useState<ListCoords | null>(null);
  const optionCount = categories.length + 1;

  useLayoutEffect(() => {
    if (!open) {
      setCoords(null);
      return;
    }
    const update = () => {
      const trigger = triggerRef.current;
      if (!trigger) return;
      const rect = trigger.getBoundingClientRect();
      const viewportWidth = window.innerWidth;
      const viewportHeight = window.innerHeight;
      const maxAvailableWidth = Math.max(0, viewportWidth - VIEWPORT_MARGIN * 2);
      const width = Math.min(
        Math.max(rect.width, 240),
        maxAvailableWidth,
      );
      const left = Math.max(
        VIEWPORT_MARGIN,
        Math.min(rect.left, viewportWidth - width - VIEWPORT_MARGIN),
      );
      const spaceBelow = Math.max(
        0,
        viewportHeight - rect.bottom - LIST_GAP - VIEWPORT_MARGIN,
      );
      const spaceAbove = Math.max(
        0,
        rect.top - LIST_GAP - VIEWPORT_MARGIN,
      );
      const naturalHeight = Math.min(
        LIST_MAX_HEIGHT,
        optionCount * OPTION_ESTIMATED_HEIGHT + 12,
      );
      const placeAbove = spaceBelow < naturalHeight && spaceAbove > spaceBelow;
      if (placeAbove) {
        setCoords({
          left,
          width,
          bottom: viewportHeight - rect.top + LIST_GAP,
          maxHeight: Math.min(LIST_MAX_HEIGHT, spaceAbove),
        });
      } else {
        setCoords({
          left,
          width,
          top: rect.bottom + LIST_GAP,
          maxHeight: Math.min(LIST_MAX_HEIGHT, spaceBelow),
        });
      }
    };
    update();
    window.addEventListener("resize", update);
    return () => window.removeEventListener("resize", update);
  }, [open, optionCount]);

  useEffect(() => {
    if (!open) return;
    const onScroll = (event: Event) => {
      // Lo scorrimento interno della listbox non deve chiuderla.
      if (event.target instanceof Node && listRef.current?.contains(event.target)) return;
      setOpen(false);
    };
    window.addEventListener("scroll", onScroll, true);
    return () => window.removeEventListener("scroll", onScroll, true);
  }, [open]);

  const options: CategoryOption[] = [
    { id: "", name: emptyLabel, icon: null },
    ...categories.map((category) => ({
      id: String(category.id),
      name: category.name,
      icon: category.icon ?? null,
    })),
  ];
  const selectedIndex = options.findIndex((option) => option.id === value);
  const selected = options[selectedIndex >= 0 ? selectedIndex : 0];

  useEffect(() => {
    if (!open) return;
    const onPointer = (event: MouseEvent | TouchEvent) => {
      const target = event.target as Node;
      if (!wrapperRef.current?.contains(target) && !listRef.current?.contains(target)) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", onPointer);
    document.addEventListener("touchstart", onPointer);
    return () => {
      document.removeEventListener("mousedown", onPointer);
      document.removeEventListener("touchstart", onPointer);
    };
  }, [open]);

  // Aprendo, l'opzione attiva parte da quella selezionata.
  useEffect(() => {
    if (!open) return;
    setActive(Math.max(selectedIndex, 0));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open]);

  // Il focus entra nella listbox solo quando il portale è effettivamente montato.
  useEffect(() => {
    if (!open || !coords) return;
    const list = listRef.current;
    if (!list) return;
    if (document.activeElement !== list) list.focus({ preventScroll: true });
  }, [open, coords]);

  useEffect(() => {
    if (!open || !coords) return;
    const option = listRef.current?.children[active] as HTMLElement | undefined;
    option?.scrollIntoView({ block: "nearest" });
  }, [open, coords, active]);

  function choose(index: number) {
    const option = options[index];
    if (!option) return;
    onChange(option.id);
    setOpen(false);
    triggerRef.current?.focus();
  }

  function handleListKeyDown(event: ReactKeyboardEvent<HTMLUListElement>) {
    switch (event.key) {
      case "ArrowDown":
        event.preventDefault();
        setActive((current) => Math.min(current + 1, options.length - 1));
        break;
      case "ArrowUp":
        event.preventDefault();
        setActive((current) => Math.max(current - 1, 0));
        break;
      case "Home":
        event.preventDefault();
        setActive(0);
        break;
      case "End":
        event.preventDefault();
        setActive(options.length - 1);
        break;
      case "Enter":
      case " ":
        event.preventDefault();
        choose(active);
        break;
      case "Escape":
        event.preventDefault();
        setOpen(false);
        triggerRef.current?.focus();
        break;
      case "Tab":
        setOpen(false);
        triggerRef.current?.focus();
        break;
      default:
        break;
    }
  }

  return (
    <div className="category-select" ref={wrapperRef}>
      <button
        ref={triggerRef}
        type="button"
        className="category-select-trigger"
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-controls={listId}
        aria-label={ariaLabel}
        disabled={disabled}
        onClick={() => setOpen((current) => !current)}
        onKeyDown={(event) => {
          if (event.key === "ArrowDown" || event.key === "ArrowUp") {
            event.preventDefault();
            setOpen(true);
          }
        }}
      >
        <CategoryIcon name={selected.icon} size={16} />
        <span className="category-select-label">{selected.name}</span>
        <ChevronDown
          className="category-select-chevron"
          size={16}
          aria-hidden="true"
          focusable="false"
        />
      </button>

      {open && coords && createPortal(
        <ul
          id={listId}
          ref={listRef}
          className="category-select-list category-select-list-portal"
          role="listbox"
          aria-label={ariaLabel}
          tabIndex={-1}
          aria-activedescendant={`${listId}-${active}`}
          style={{
            top: coords.top ?? "auto",
            bottom: coords.bottom ?? "auto",
            left: coords.left,
            width: coords.width,
            maxHeight: coords.maxHeight,
          }}
          onKeyDown={handleListKeyDown}
          onWheel={(event) => event.stopPropagation()}
        >
          {options.map((option, index) => (
            <li
              key={option.id || "all"}
              id={`${listId}-${index}`}
              role="option"
              aria-selected={option.id === value}
              className={`category-select-option${index === active ? " active" : ""}`}
              onMouseEnter={() => setActive(index)}
              onMouseDown={(event) => {
                event.preventDefault();
                choose(index);
              }}
            >
              {option.icon ? (
                <CategoryIcon name={option.icon} size={16} />
              ) : (
                <Tag
                  className="category-icon"
                  size={16}
                  aria-hidden="true"
                  focusable="false"
                />
              )}
              <span>{option.name}</span>
            </li>
          ))}
        </ul>,
        document.body,
      )}
    </div>
  );
}
