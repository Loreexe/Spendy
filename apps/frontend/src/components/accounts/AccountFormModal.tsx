import {
  useRef,
  useState,
  type FormEvent,
  type KeyboardEvent as ReactKeyboardEvent,
} from "react";
import { Archive } from "lucide-react";
import type { Account, AccountColor, AccountType } from "../../api";
import { InlineMessage } from "../InlineMessage";
import {
  ACCOUNT_TYPE_OPTIONS,
  accountColorOptions,
  defaultAccountColor,
} from "./materials";
import { ModalFrame } from "./ModalFrame";

export interface AccountFormValues {
  name: string;
  type: AccountType;
  color: AccountColor;
  initial_balance: string;
}

/** Modale di creazione/modifica del conto, con archiviazione in modifica. */
export function AccountFormModal({
  mode,
  account,
  busy,
  error,
  onClose,
  onSubmit,
  onArchive,
}: {
  mode: "create" | "edit";
  account?: Account;
  busy: boolean;
  error: string | null;
  onClose: () => void;
  onSubmit: (values: AccountFormValues) => void;
  onArchive?: () => void;
}) {
  const [name, setName] = useState(account?.name ?? "");
  const [type, setType] = useState<AccountType>(account?.type ?? "cash");
  const [color, setColor] = useState<AccountColor>(
    account?.color || defaultAccountColor(account?.type ?? "cash"),
  );
  const [initialBalance, setInitialBalance] = useState("0.00");
  const nameRef = useRef<HTMLInputElement | null>(null);
  const colorRefs = useRef<Array<HTMLButtonElement | null>>([]);
  const title = mode === "create" ? "Nuovo conto" : "Modifica conto";
  const colorOptions = accountColorOptions(type);
  const selectedColorIndex = Math.max(
    0,
    colorOptions.findIndex((option) => option.value === color),
  );

  function handleTypeChange(next: AccountType) {
    setType(next);
    if (!accountColorOptions(next).some((option) => option.value === color)) {
      setColor(defaultAccountColor(next));
    }
  }

  function handleColorKeyDown(
    event: ReactKeyboardEvent<HTMLButtonElement>,
    index: number,
  ) {
    let nextIndex: number;
    switch (event.key) {
      case "ArrowRight":
      case "ArrowDown":
        nextIndex = (index + 1) % colorOptions.length;
        break;
      case "ArrowLeft":
      case "ArrowUp":
        nextIndex = (index - 1 + colorOptions.length) % colorOptions.length;
        break;
      case "Home":
        nextIndex = 0;
        break;
      case "End":
        nextIndex = colorOptions.length - 1;
        break;
      default:
        return;
    }
    event.preventDefault();
    const nextOption = colorOptions[nextIndex];
    if (!nextOption) return;
    setColor(nextOption.value);
    colorRefs.current[nextIndex]?.focus();
  }

  function handleSubmit(event: FormEvent) {
    event.preventDefault();
    onSubmit({
      name: name.trim(),
      type,
      color,
      initial_balance: initialBalance,
    });
  }

  return (
    <ModalFrame
      label={title}
      onClose={onClose}
      dismissible={!busy}
      initialFocusRef={nameRef}
    >
      <form className="accounts-form" onSubmit={handleSubmit}>
        <h2 className="accounts-modal-title">{title}</h2>
        {error && <InlineMessage tone="error">{error}</InlineMessage>}
        <label>
          Nome
          <input
            ref={nameRef}
            value={name}
            onChange={(event) => setName(event.target.value)}
            placeholder="Contanti, Carta 1, Banca…"
            maxLength={80}
            required
          />
        </label>
        <label>
          Tipo
          <select
            value={type}
            onChange={(event) =>
              handleTypeChange(event.target.value as AccountType)
            }
          >
            {ACCOUNT_TYPE_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
        <fieldset className="accounts-color-field">
          <legend>Colore</legend>
          <div
            className="accounts-color-options"
            role="radiogroup"
            aria-label="Colore del conto"
          >
            {colorOptions.map((option, index) => (
              <button
                key={option.value}
                ref={(node) => {
                  colorRefs.current[index] = node;
                }}
                type="button"
                role="radio"
                aria-checked={color === option.value}
                tabIndex={index === selectedColorIndex ? 0 : -1}
                className={`accounts-color-option acc-mat-${option.value}`}
                onClick={() => setColor(option.value)}
                onKeyDown={(event) => handleColorKeyDown(event, index)}
                disabled={busy}
              >
                <span className="accounts-color-swatch" aria-hidden="true" />
                {option.label}
              </button>
            ))}
          </div>
        </fieldset>
        {mode === "create" && (
          <label>
            Saldo iniziale
            <input
              type="number"
              step="0.01"
              inputMode="decimal"
              value={initialBalance}
              onChange={(event) => setInitialBalance(event.target.value)}
            />
          </label>
        )}
        <div className="actions accounts-form-actions">
          <button type="submit" disabled={busy}>
            {busy
              ? mode === "create"
                ? "Creazione…"
                : "Salvataggio…"
              : mode === "create"
                ? "Crea conto"
                : "Salva"}
          </button>
          <button
            type="button"
            className="secondary"
            onClick={onClose}
            disabled={busy}
          >
            Annulla
          </button>
        </div>
        {mode === "edit" && onArchive && (
          <button
            type="button"
            className="secondary accounts-form-archive"
            onClick={onArchive}
            disabled={busy}
          >
            <Archive size={16} aria-hidden="true" />
            Archivia conto
          </button>
        )}
      </form>
    </ModalFrame>
  );
}
