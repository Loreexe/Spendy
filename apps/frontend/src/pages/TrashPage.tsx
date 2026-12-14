import { useCallback, useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { api, type TrashItem, type TrashType } from "../api";
import { ConfirmModal } from "../components/ConfirmModal";
import { EmptyState } from "../components/EmptyState";
import { SkeletonLines } from "../components/SkeletonLines";
import { useToast } from "../components/Toast";
import { isoDate } from "../format";

const TYPE_LABELS: Record<TrashType, string> = {
  movement: "Movimenti",
  account: "Conti",
  savings: "Salvadanai",
  automation: "Automazioni",
  position: "Posizioni",
  operation: "Operazioni",
  category: "Categorie",
  tag: "Tag",
};

function formatDate(iso: string | null): string {
  if (!iso) return "—";
  return new Date(iso).toLocaleDateString("it-IT", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
  });
}

function localDay(iso: string): string | null {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  return isoDate(date);
}

export function TrashPage() {
  const { notify } = useToast();
  const [items, setItems] = useState<TrashItem[]>([]);
  const [totalCount, setTotalCount] = useState(0);
  const [filterType, setFilterType] = useState<"" | TrashType>("");
  const [filterFrom, setFilterFrom] = useState("");
  const [filterTo, setFilterTo] = useState("");
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [modalError, setModalError] = useState<string | null>(null);
  const [confirmPurge, setConfirmPurge] = useState<TrashItem | null>(null);
  const [confirmEmpty, setConfirmEmpty] = useState(false);
  const loadSeq = useRef(0);

  const load = useCallback(async () => {
    const seq = ++loadSeq.current;
    setLoading(true);
    setError(null);
    try {
      const [data, allData] = await Promise.all([
        api.trash(filterType || undefined),
        filterType ? api.trash() : Promise.resolve(null),
      ]);
      if (seq !== loadSeq.current) return;
      setItems(data.items);
      setTotalCount(allData ? allData.count : data.count);
    } catch (err) {
      if (seq !== loadSeq.current) return;
      setError(err instanceof Error ? err.message : "Caricamento non riuscito.");
    } finally {
      if (seq === loadSeq.current) setLoading(false);
    }
  }, [filterType]);

  useEffect(() => {
    void load();
  }, [load]);

  async function handleRestore(item: TrashItem) {
    setError(null);
    setBusy(true);
    try {
      await api.restoreTrash(item.type, item.id);
      notify(`«${item.label}» ripristinato.`);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Ripristino non riuscito.");
    } finally {
      setBusy(false);
    }
  }

  async function handlePurge(item: TrashItem) {
    setModalError(null);
    setBusy(true);
    try {
      await api.purgeTrash(item.type, item.id);
      notify("Elemento eliminato definitivamente.");
      setModalError(null);
      setConfirmPurge(null);
      await load();
    } catch (err) {
      setModalError(
        err instanceof Error ? err.message : "Eliminazione non riuscita.",
      );
    } finally {
      setBusy(false);
    }
  }

  async function handleEmpty() {
    setModalError(null);
    setBusy(true);
    try {
      const result = await api.emptyTrash();
      notify(`Cestino svuotato (${result.purged} elementi).`);
      setModalError(null);
      setConfirmEmpty(false);
      await load();
    } catch (err) {
      setModalError(
        err instanceof Error ? err.message : "Operazione non riuscita.",
      );
    } finally {
      setBusy(false);
    }
  }

  const visibleItems = items.filter((item) => {
    if (!filterFrom && !filterTo) return true;
    if (!item.deleted_at) return false;
    const day = localDay(item.deleted_at);
    if (!day) return false;
    if (filterFrom && day < filterFrom) return false;
    if (filterTo && day > filterTo) return false;
    return true;
  });
  const hasFilters = Boolean(filterType || filterFrom || filterTo);

  return (
    <div className="stack-page">
      <section className="page-heading">
        <div>
          <p className="eyebrow">Cestino</p>
          <h1>Elementi eliminati</h1>
        </div>
        {totalCount > 0 && (
          <button
            type="button"
            className="danger"
            disabled={busy || loading}
            onClick={() => {
              setModalError(null);
              setConfirmEmpty(true);
            }}
          >
            Svuota tutto il cestino
          </button>
        )}
      </section>

      {error && <p className="error">{error}</p>}

      <section className="card">
        <div className="filters">
          <label>
            <span className="small muted">Tipo</span>
            <select
              value={filterType}
              onChange={(event) =>
                setFilterType(event.target.value as "" | TrashType)
              }
            >
              <option value="">Tutti i tipi</option>
              {(Object.keys(TYPE_LABELS) as TrashType[]).map((type) => (
                <option key={type} value={type}>
                  {TYPE_LABELS[type]}
                </option>
              ))}
            </select>
          </label>
          <label>
            <span className="small muted">Dal</span>
            <input
              type="date"
              value={filterFrom}
              onChange={(event) => setFilterFrom(event.target.value)}
            />
          </label>
          <label>
            <span className="small muted">Al</span>
            <input
              type="date"
              value={filterTo}
              onChange={(event) => setFilterTo(event.target.value)}
            />
          </label>
          {hasFilters && (
            <div className="actions">
              <button
                type="button"
                className="secondary"
                onClick={() => {
                  setFilterType("");
                  setFilterFrom("");
                  setFilterTo("");
                }}
              >
                Mostra tutto
              </button>
            </div>
          )}
        </div>
        {hasFilters && totalCount > 0 && (
          <p className="muted small">
            I filtri non limitano «Svuota tutto il cestino»: verranno eliminati
            tutti i {totalCount} elementi presenti nel cestino.
          </p>
        )}
        {loading ? (
          <SkeletonLines rows={4} label="Caricamento cestino" />
        ) : visibleItems.length === 0 ? (
          <EmptyState
            illustration="trash"
            title={
              totalCount === 0
                ? "Il cestino è vuoto"
                : "Nessun elemento per questo filtro"
            }
            description={
              totalCount === 0
                ? "Gli elementi eliminati restano qui per 30 giorni prima della rimozione definitiva."
                : "Prova a cambiare tipo o intervallo di date per trovare gli elementi eliminati."
            }
            actionLabel={totalCount === 0 ? undefined : "Mostra tutto"}
            onAction={
              totalCount === 0
                ? undefined
                : () => {
                    setFilterType("");
                    setFilterFrom("");
                    setFilterTo("");
                  }
            }
          />
        ) : (
          <ul className="entity-list">
            {visibleItems.map((item) => (
              <li key={`${item.type}-${item.id}`}>
                <div>
                  <strong>{item.label}</strong>
                  <span className="muted small">
                    {" "}
                    · {TYPE_LABELS[item.type]} · eliminato il{" "}
                    {formatDate(item.deleted_at)}
                    {item.deleted_by ? ` · da ${item.deleted_by}` : ""}
                  </span>
                </div>
                <span className="entity-side">
                  <button
                    type="button"
                    className="secondary"
                    disabled={busy}
                    onClick={() => void handleRestore(item)}
                  >
                    Ripristina
                  </button>
                  <button
                    type="button"
                    className="danger"
                    disabled={busy}
                    onClick={() => {
                      setModalError(null);
                      setConfirmPurge(item);
                    }}
                  >
                    Elimina
                  </button>
                </span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <p className="muted small">
        <Link to="/movements">Torna al registro</Link>
      </p>

      {confirmPurge && (
        <ConfirmModal
          title="Eliminare definitivamente?"
          summary={[
            `«${confirmPurge.label}» (${TYPE_LABELS[confirmPurge.type]}).`,
            "L'eliminazione definitiva non si può annullare.",
          ]}
          error={modalError}
          busy={busy}
          onConfirm={() => void handlePurge(confirmPurge)}
          onCancel={() => {
            setModalError(null);
            setConfirmPurge(null);
          }}
        />
      )}
      {confirmEmpty && (
        <ConfirmModal
          title="Svuotare tutto il cestino?"
          summary={[
            totalCount === 1
              ? "L'unico elemento presente nel cestino sarà eliminato definitivamente."
              : `Tutti i ${totalCount} elementi presenti nel cestino saranno eliminati definitivamente.`,
            ...(hasFilters
              ? [
                  "I filtri attivi non limitano l'operazione: viene svuotato l'intero cestino.",
                ]
              : []),
            "L'operazione non si può annullare.",
          ]}
          confirmLabel="Svuota tutto"
          busyLabel="Svuotamento…"
          error={modalError}
          busy={busy}
          onConfirm={() => void handleEmpty()}
          onCancel={() => {
            setModalError(null);
            setConfirmEmpty(false);
          }}
        />
      )}
    </div>
  );
}
