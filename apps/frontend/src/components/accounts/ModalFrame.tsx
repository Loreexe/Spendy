import { useRef, type ReactNode, type RefObject } from "react";
import { X } from "lucide-react";
import { useModalBehavior } from "../useModalBehavior";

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
  useModalBehavior({
    dialogRef,
    onClose,
    dismissible,
    initialFocusRef,
  });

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
