import { useCallback, useEffect, useState, type FormEvent } from "react";
import {
  Check,
  Pencil,
  QrCode,
  RefreshCw,
  Smartphone,
  Trash2,
  X,
} from "lucide-react";
import { QRCodeSVG } from "qrcode.react";
import {
  api,
  type DevicePairing,
  type DeviceToken,
  type PairingCreated,
  type PairingStatus,
} from "../api";
import { formatDateTime, matchesQuery } from "../format";
import { QR_INK, QR_SURFACE } from "../theme";
import { ConfirmModal } from "./ConfirmModal";
import { SkeletonLines } from "./SkeletonLines";

const STATUS_LABEL: Record<string, string> = {
  pending: "In attesa del codice",
  claimed: "Da approvare",
  approved: "Approvato, in attesa del dispositivo",
  consumed: "Completato",
  rejected: "Rifiutato",
  expired: "Scaduto",
};

const POLL_INTERVAL_MS = 3000;
const TERMINAL_PAIRING_STATUSES: ReadonlySet<PairingStatus> = new Set([
  "consumed",
  "rejected",
  "expired",
]);

export function DevicesSection({ query }: { query: string }) {
  const [devices, setDevices] = useState<DeviceToken[]>([]);
  const [pairings, setPairings] = useState<DevicePairing[]>([]);
  const [created, setCreated] = useState<PairingCreated | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [editing, setEditing] = useState<number | null>(null);
  const [draft, setDraft] = useState("");
  const [confirmRevoke, setConfirmRevoke] = useState<DeviceToken | null>(null);
  const [confirmError, setConfirmError] = useState<string | null>(null);
  const [qrExpired, setQrExpired] = useState(false);

  const load = useCallback(async () => {
    setError(null);
    try {
      const [deviceResult, pairingResult] = await Promise.all([
        api.devices(),
        api.pairings(),
      ]);
      setDevices(deviceResult.devices);
      setPairings(pairingResult.pairings);
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Elenco dei dispositivi non disponibile.",
      );
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    if (!created) return;
    const pairingId = created.pairing.id;
    const expiresAt = Date.parse(created.pairing.expires_at);
    const isExpired = () =>
      Number.isFinite(expiresAt) && Date.now() >= expiresAt;
    let cancelled = false;
    let timer: number | null = null;

    if (isExpired() || TERMINAL_PAIRING_STATUSES.has(created.pairing.status)) {
      if (isExpired()) setQrExpired(true);
      return;
    }

    const schedule = () => {
      if (cancelled) return;
      if (isExpired()) {
        setQrExpired(true);
        return;
      }
      const remaining = Number.isFinite(expiresAt)
        ? Math.max(0, expiresAt - Date.now())
        : POLL_INTERVAL_MS;
      const delay = Math.min(POLL_INTERVAL_MS, remaining);
      timer = window.setTimeout(() => {
        timer = null;
        if (cancelled) return;
        if (isExpired()) {
          setQrExpired(true);
          return;
        }
        void poll();
      }, delay);
    };

    async function poll() {
      try {
        const result = await api.pairings();
        if (cancelled) return;
        setPairings(result.pairings);
        const current = result.pairings.find(
          (pairing) => pairing.id === pairingId,
        );
        if (current && TERMINAL_PAIRING_STATUSES.has(current.status)) {
          if (current.status === "expired") setQrExpired(true);
          return;
        }
      } catch {
        // Riprova al prossimo intervallo, salvo scadenza.
      }
      schedule();
    }

    schedule();
    return () => {
      cancelled = true;
      if (timer !== null) window.clearTimeout(timer);
    };
  }, [created]);

  async function generate() {
    setBusy(true);
    setError(null);
    setConfirmError(null);
    try {
      const result = await api.createPairing();
      setQrExpired(Date.parse(result.pairing.expires_at) <= Date.now());
      setCreated(result);
      await load();
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Generazione del codice QR non riuscita.",
      );
    } finally {
      setBusy(false);
    }
  }

  async function approve(pairing: DevicePairing) {
    setBusy(true);
    setError(null);
    try {
      await api.approvePairing(pairing.id);
      await load();
    } catch (err) {
      setError(
        err instanceof Error ? err.message : "Approvazione non riuscita.",
      );
    } finally {
      setBusy(false);
    }
  }

  async function reject(pairing: DevicePairing) {
    setBusy(true);
    setError(null);
    try {
      await api.rejectPairing(pairing.id);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Rifiuto non riuscito.");
    } finally {
      setBusy(false);
    }
  }

  async function revoke(device: DeviceToken) {
    setBusy(true);
    setConfirmError(null);
    try {
      await api.revokeDevice(device.id);
      setConfirmRevoke(null);
      setConfirmError(null);
      await load();
    } catch (err) {
      setConfirmError(
        err instanceof Error ? err.message : "Revoca non riuscita.",
      );
    } finally {
      setBusy(false);
    }
  }

  async function saveName(event: FormEvent, device: DeviceToken) {
    event.preventDefault();
    const name = draft.trim();
    if (!name || busy) return;
    setBusy(true);
    setError(null);
    try {
      await api.renameDevice(device.id, name);
      setEditing(null);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Rinomina non riuscita.");
    } finally {
      setBusy(false);
    }
  }

  if (!matchesQuery(query, "dispositivi device qr pairing token revoca accesso")) {
    return null;
  }

  const createdPairing = created
    ? pairings.find((pairing) => pairing.id === created.pairing.id)
    : undefined;
  const createdStatus =
    createdPairing?.status ?? created?.pairing.status ?? null;
  const createdExpired =
    Boolean(created) && (qrExpired || createdStatus === "expired");
  const qrValid =
    Boolean(created) && !createdExpired && createdStatus === "pending";

  return (
    <section className="profile-section">
      <div className="section-heading">
        <h2>Dispositivi</h2>
        <button
          type="button"
          className="secondary small-button"
          onClick={() => void load()}
          disabled={busy}
        >
          <RefreshCw size={14} aria-hidden="true" /> Aggiorna
        </button>
      </div>
      <p className="muted small">
        Dispositivi con un token di accesso. La sessione web corrente non
        compare in questo elenco.
      </p>

      {loading ? (
        <SkeletonLines
          variant="cards"
          rows={2}
          label="Caricamento dispositivi"
        />
      ) : devices.length === 0 ? (
        <p className="muted small">Nessun dispositivo associato.</p>
      ) : (
        <div className="device-list">
          {devices.map((device) => (
            <div className="device-row" key={device.id}>
              <span className="device-icon" aria-hidden="true">
                <Smartphone size={18} />
              </span>
              <div className="device-info">
                {editing === device.id ? (
                  <form
                    className="device-rename"
                    onSubmit={(event) => void saveName(event, device)}
                  >
                    <input
                      value={draft}
                      onChange={(event) => setDraft(event.target.value)}
                      aria-label="Nome del dispositivo"
                      maxLength={100}
                      autoFocus
                    />
                    <button
                      type="submit"
                      className="icon-button"
                      aria-label="Salva nome"
                      disabled={busy || !draft.trim()}
                    >
                      <Check size={16} />
                    </button>
                    <button
                      type="button"
                      className="icon-button"
                      aria-label="Annulla rinomina"
                      onClick={() => setEditing(null)}
                    >
                      <X size={16} />
                    </button>
                  </form>
                ) : (
                  <>
                    <strong>
                      {device.name || "Dispositivo"}
                      {device.is_current && (
                        <span className="device-badge">questo</span>
                      )}
                    </strong>
                    <span className="device-meta">
                      {device.platform} · {device.prefix}… · creato il{" "}
                      {formatDateTime(device.created_at, "—")}
                    </span>
                    <span className="device-meta">
                      Ultimo uso: {formatDateTime(device.last_used_at, "—")}
                    </span>
                  </>
                )}
              </div>
              {editing !== device.id && (
                <div className="device-actions">
                  <button
                    type="button"
                    className="secondary small-button"
                    onClick={() => {
                      setEditing(device.id);
                      setDraft(device.name || "");
                    }}
                    disabled={busy}
                  >
                    <Pencil size={14} aria-hidden="true" /> Rinomina
                  </button>
                  <button
                    type="button"
                    className="danger small-button"
                    onClick={() => {
                      setConfirmError(null);
                      setConfirmRevoke(device);
                    }}
                    disabled={busy}
                  >
                    <Trash2 size={14} aria-hidden="true" /> Revoca
                  </button>
                </div>
              )}
            </div>
          ))}
        </div>
      )}

      <div className="section-heading pairing-heading">
        <h2>Aggiungi un dispositivo</h2>
      </div>
      <p className="muted small">
        Genera un codice monouso valido 5 minuti, inseriscilo sul nuovo
        dispositivo e approva la richiesta da qui.
      </p>
      <div className="pairing-actions">
        <button type="button" onClick={() => void generate()} disabled={busy}>
          <QrCode size={16} aria-hidden="true" /> Genera QR
        </button>
        {created && (
          <button
            type="button"
            className="secondary"
            onClick={() => {
              setCreated(null);
              setQrExpired(false);
            }}
          >
            Chiudi QR
          </button>
        )}
      </div>

      {created && (
        <div className="pairing-box">
          {qrValid ? (
            <>
              <div className="pairing-qr">
                <QRCodeSVG
                  value={created.qr_payload}
                  size={190}
                  bgColor={QR_SURFACE}
                  fgColor={QR_INK}
                  level="M"
                  marginSize={2}
                  title="QR di associazione Spendy"
                />
              </div>
              <div className="pairing-details">
                <span className="stat-label">Codice</span>
                <code className="pairing-code">{created.code}</code>
                <span className="muted small">
                  Scade alle {formatDateTime(created.pairing.expires_at, "—")}
                </span>
                <span className="muted small">
                  Server: {created.server_url}
                </span>
                <span className="muted small">
                  Sul nuovo dispositivo inserisci indirizzo e codice, poi
                  approva qui.
                </span>
              </div>
            </>
          ) : (
            <div className="pairing-details">
              <strong>
                {createdExpired
                  ? "QR scaduto"
                  : createdStatus === "claimed"
                    ? "Codice inserito"
                    : createdStatus === "approved"
                      ? "Richiesta approvata"
                      : "QR non più valido"}
              </strong>
              <p className="muted small">
                {createdExpired
                  ? "Questo codice è scaduto e non può più essere usato. Genera un nuovo QR per aggiungere un dispositivo."
                  : createdStatus === "claimed"
                    ? "Il nuovo dispositivo ha inserito il codice: approva la richiesta qui sotto."
                    : createdStatus === "approved"
                      ? "Il nuovo dispositivo sta completando l'accesso."
                      : "Questo codice non è più attivo. Genera un nuovo QR per aggiungere un dispositivo."}
              </p>
            </div>
          )}
        </div>
      )}

      {pairings.length > 0 && (
        <div className="pairing-list">
          {pairings.map((pairing) => (
            <div className="pairing-row" key={pairing.id}>
              <div className="device-info">
                <strong>
                  {pairing.new_device_name || "Nuovo dispositivo"}
                </strong>
                <span className="device-meta">
                  {pairing.new_device_platform} ·{" "}
                  {STATUS_LABEL[pairing.status] ?? pairing.status}
                </span>
                <span className="device-meta">
                  Richiesto il {formatDateTime(pairing.created_at, "—")}
                </span>
              </div>
              <div className="device-actions">
                <button
                  type="button"
                  className="small-button"
                  onClick={() => void approve(pairing)}
                  disabled={busy || pairing.status !== "claimed"}
                >
                  <Check size={14} aria-hidden="true" /> Approva
                </button>
                <button
                  type="button"
                  className="danger small-button"
                  onClick={() => void reject(pairing)}
                  disabled={
                    busy ||
                    (pairing.status !== "pending" &&
                      pairing.status !== "claimed")
                  }
                >
                  <X size={14} aria-hidden="true" /> Rifiuta
                </button>
              </div>
            </div>
          ))}
        </div>
      )}

      {confirmRevoke && (
        <ConfirmModal
          title={`Revocare il dispositivo «${confirmRevoke.name || "senza nome"}»?`}
          summary={[
            "Il dispositivo perderà subito l'accesso ai dati Spendy.",
            "Per riusarlo servirà una nuova associazione con codice o QR.",
            "La revoca non si può annullare.",
          ]}
          confirmLabel="Revoca"
          busyLabel="Revoca in corso…"
          busy={busy}
          error={confirmError}
          onConfirm={() => void revoke(confirmRevoke)}
          onCancel={() => {
            setConfirmRevoke(null);
            setConfirmError(null);
          }}
        />
      )}

      {error && <p className="error">{error}</p>}
    </section>
  );
}
