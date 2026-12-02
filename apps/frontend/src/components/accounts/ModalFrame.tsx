import { useEffect, useRef, type ReactNode, type RefObject } from "react";
import { X } from "lucide-react";

const FOCUSABLE =
  'button:not([disabled]), a[href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

/**
 * Contenitore delle modali e dei fogli del Mazzo vivo: focus trap, Esc,
 * ripristino del focus e blocco dello scroll di pagina (DC-128).
 */
export function ModalFrame({
  label,
  children,
  onClose,
  variant = "modal",
  dismissible = true,
  initialFocusRef,
  className = "",
  role = "dialog",
}: {
  label: string;
  children: ReactNode;
  onClose: () => void;
  variant?: "modal" | "sheet";
  dismissible?: boolean;
  initialFocusRef?: RefObject<HTMLElement | null>;
  className?: string;
  role?: "dialog" | "alertdialog";
}) {
  const dialogRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null;
    const dialog = dialogRef.current;
    const target =
      initialFocusRef?.current ??
      dialog?.querySelector<HTMLElement>(FOCUSABLE) ??
      dialog;
    target?.focus();
    return () => {
      previous?.focus?.();
    };
  }, [initialFocusRef]);

  useEffect(() => {
    function onKeyDown(event: KeyboardEvent) {
      if (event.key === "Escape") {
        event.preventDefault();
        if (dismissible) onClose();
        return;
      }
      if (event.key !== "Tab") return;
      const dialog = dialogRef.current;
      if (!dialog) return;
      const focusables = Array.from(
        dialog.querySelectorAll<HTMLElement>(FOCUSABLE),
      ).filter((element) => element.offsetParent !== null);
      if (focusables.length === 0) {
        event.preventDefault();
        dialog.focus();
        return;
      }
      const first = focusables[0];
      const last = focusables[focusables.length - 1];
      const active = document.activeElement;
      if (event.shiftKey) {
        if (active === first || !dialog.contains(active)) {
          event.preventDefault();
          last.focus();
        }
      } else if (active === last || !dialog.contains(active)) {
        event.preventDefault();
        first.focus();
      }
    }
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [dismissible, onClose]);

  useEffect(() => {
    const previous = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.body.style.overflow = previous;
    };
  }, []);

  return (
    <div
      className={`modal-backdrop accounts-backdrop ${
        variant === "sheet" ? "accounts-backdrop--sheet" : ""
      }`}
      onClick={() => {
        if (dismissible) onClose();
      }}
    >
      <div
        ref={dialogRef}
        className={`modal accounts-modal ${
          variant === "sheet" ? "accounts-sheet" : ""
        } ${className}`}
        role={role}
        aria-modal="true"
        aria-label={label}
        tabIndex={-1}
        onClick={(event) => event.stopPropagation()}
      >
        {variant === "sheet" && (
          <span className="accounts-sheet-grab" aria-hidden="true" />
        )}
        <button
          type="button"
          className="modal-close accounts-modal-close"
          aria-label="Chiudi"
          onClick={onClose}
          disabled={!dismissible}
        >
          <X size={18} aria-hidden="true" />
        </button>
        {children}
      </div>
    </div>
  );
}
