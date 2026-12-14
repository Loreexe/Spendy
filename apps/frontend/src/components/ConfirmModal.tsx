import { useId, useRef } from "react";
import { useModalBehavior } from "./useModalBehavior";

export function ConfirmModal({
  title,
  summary,
  confirmLabel = "Elimina",
  busyLabel,
  busy = false,
  error,
  onConfirm,
  onCancel,
}: {
  title: string;
  summary: string[];
  confirmLabel?: string;
  busyLabel?: string;
  busy?: boolean;
  /** Errore dell'operazione: la finestra resta aperta e lo mostra. */
  error?: string | null;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  const titleId = useId();
  const summaryId = useId();
  const dialogRef = useRef<HTMLDivElement | null>(null);
  const cancelRef = useRef<HTMLButtonElement | null>(null);
  const backdropPointerDownRef = useRef(false);

  useModalBehavior({
    dialogRef,
    onClose: onCancel,
    dismissible: !busy,
    initialFocusRef: cancelRef,
  });

  return (
    <div
      className="modal-backdrop"
      onPointerDown={(event) => {
        backdropPointerDownRef.current = event.target === event.currentTarget;
      }}
      onClick={(event) => {
        if (event.target !== event.currentTarget) return;
        const startedOnBackdrop = backdropPointerDownRef.current;
        backdropPointerDownRef.current = false;
        if (startedOnBackdrop && !busy) onCancel();
      }}
    >
      <div
        ref={dialogRef}
        className="modal"
        role="alertdialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={summaryId}
        tabIndex={-1}
        onClick={(event) => event.stopPropagation()}
      >
        <h2 id={titleId}>{title}</h2>
        <ul className="stack" id={summaryId}>
          {summary.map((line, index) => (
            <li key={index} className="muted">
              {line}
            </li>
          ))}
        </ul>
        {error && (
          <p className="error accounts-confirm-error" role="alert">
            {error}
          </p>
        )}
        <div className="actions">
          <button
            type="button"
            className="danger"
            disabled={busy}
            onClick={() => {
              if (!busy) onConfirm();
            }}
          >
            {busy ? (busyLabel ?? `${confirmLabel}…`) : confirmLabel}
          </button>
          <button
            ref={cancelRef}
            type="button"
            className="secondary"
            disabled={busy}
            onClick={() => {
              if (!busy) onCancel();
            }}
          >
            Annulla
          </button>
        </div>
      </div>
    </div>
  );
}
