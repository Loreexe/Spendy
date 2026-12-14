import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ChangeEvent,
} from "react";
import { Link } from "react-router-dom";
import {
  api,
  errorText,
  type ImportAnalysis,
  type ImportFormat,
  type ImportResult,
  type ImportRow,
  type ImportRowInput,
} from "../api";
import { ConfirmModal } from "../components/ConfirmModal";
import { money } from "../format";

type Step = "upload" | "review" | "summary" | "done";

type EditableRow = ImportRowInput & { rowKey: number };

function toInput(row: ImportRow): ImportRowInput {
  const time = row.time?.trim();
  return {
    date: row.date,
    time: time || undefined,
    description: row.description,
    category: row.category,
    account: row.account,
    amount: row.amount,
    not_duplicate: row.not_duplicate,
  };
}

/** L'ora vuota non viene inviata: il server applica il valore predefinito. */
function sanitizeRows(rows: ImportRowInput[]): ImportRowInput[] {
  return rows.map((row) => {
    const time = row.time?.trim();
    return {
      date: row.date,
      time: time || undefined,
      description: row.description,
      category: row.category,
      account: row.account,
      amount: row.amount,
      not_duplicate: row.not_duplicate,
    };
  });
}

function kindLabel(row: ImportRow): string {
  if (row.kind === "opening") return "Apertura";
  if (row.kind === "income") return "Entrata";
  if (row.kind === "expense") return "Uscita";
  return "—";
}

export function ImportPage() {
  const [step, setStep] = useState<Step>("upload");
  const [rows, setRows] = useState<EditableRow[]>([]);
  const [analysis, setAnalysis] = useState<ImportAnalysis | null>(null);
  const [analysisVersion, setAnalysisVersion] = useState(-1);
  const [result, setResult] = useState<ImportResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [reading, setReading] = useState(false);
  const [stale, setStale] = useState(false);
  const [dirty, setDirty] = useState(false);
  const [format, setFormat] = useState<ImportFormat | null>(null);
  const [sourceFile, setSourceFile] = useState<File | null>(null);
  const [pendingDelimiter, setPendingDelimiter] = useState<string | null>(null);
  const pending = useRef(false);
  const formatRef = useRef<ImportFormat | null>(null);
  const fileInput = useRef<HTMLInputElement>(null);
  const rowKeySeq = useRef(0);
  const rowsVersion = useRef(0);
  const requestSeq = useRef(0);

  const editableRows = useCallback((data: ImportAnalysis): EditableRow[] => {
    return data.rows.map((row) => ({
      ...toInput(row),
      rowKey: ++rowKeySeq.current,
    }));
  }, []);

  const reset = useCallback(() => {
    requestSeq.current += 1;
    rowsVersion.current += 1;
    pending.current = false;
    setStep("upload");
    setRows([]);
    setAnalysis(null);
    setAnalysisVersion(-1);
    setResult(null);
    setFormat(null);
    setSourceFile(null);
    formatRef.current = null;
    setError(null);
    setStale(false);
    setBusy(false);
    setReading(false);
    setDirty(false);
    setPendingDelimiter(null);
  }, []);

  const invalidateAnalysis = useCallback(() => {
    setAnalysisVersion(-1);
    setStale(true);
    setAnalysis((current) =>
      current
        ? {
            ...current,
            summary: { ...current.summary, can_confirm: false },
          }
        : current,
    );
  }, []);

  const runAnalyze = useCallback(
    async (nextRows: EditableRow[]) => {
      if (!nextRows.length) {
        reset();
        return;
      }
      const version = rowsVersion.current;
      const seq = ++requestSeq.current;
      setBusy(true);
      setReading(false);
      setError(null);
      try {
        const data = await api.analyzeImportRows(
          sanitizeRows(nextRows),
          formatRef.current,
        );
        if (seq !== requestSeq.current || version !== rowsVersion.current) {
          return;
        }
        setAnalysis(data);
        setAnalysisVersion(version);
        setStale(false);
      } catch (err) {
        if (seq !== requestSeq.current || version !== rowsVersion.current) {
          return;
        }
        setError(errorText(err));
        invalidateAnalysis();
      } finally {
        if (seq === requestSeq.current) setBusy(false);
      }
    },
    [invalidateAnalysis, reset],
  );

  useEffect(() => {
    if (!pending.current) return;
    const timer = window.setTimeout(() => {
      if (!pending.current) return;
      pending.current = false;
      void runAnalyze(rows);
    }, 450);
    return () => window.clearTimeout(timer);
  }, [rows, runAnalyze]);

  function updateRow(index: number, patch: Partial<ImportRowInput>) {
    rowsVersion.current += 1;
    setRows((current) =>
      current.map((row, position) =>
        position === index ? { ...row, ...patch } : row,
      ),
    );
    setAnalysisVersion(-1);
    setStale(true);
    setError(null);
    setDirty(true);
    pending.current = true;
  }

  function discardRow(index: number) {
    const next = rows.filter((_, position) => position !== index);
    if (!next.length) {
      reset();
      return;
    }
    rowsVersion.current += 1;
    setRows(next);
    setAnalysis((current) =>
      current
        ? {
            ...current,
            rows: current.rows.filter((_, position) => position !== index),
            summary: { ...current.summary, can_confirm: false },
          }
        : current,
    );
    setAnalysisVersion(-1);
    setStale(true);
    setError(null);
    setDirty(true);
    pending.current = true;
  }

  async function handleFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    if (!file) return;
    const seq = ++requestSeq.current;
    setReading(true);
    setBusy(false);
    setError(null);
    try {
      const data = await api.analyzeImportFile(file);
      if (seq !== requestSeq.current) return;
      rowsVersion.current += 1;
      setAnalysis(data);
      setAnalysisVersion(rowsVersion.current);
      setRows(editableRows(data));
      setSourceFile(file);
      setFormat(data.format);
      formatRef.current = data.format;
      setStep("review");
      setStale(false);
      setDirty(false);
      setPendingDelimiter(null);
      pending.current = false;
    } catch (err) {
      if (seq !== requestSeq.current) return;
      setError(errorText(err));
    } finally {
      if (seq === requestSeq.current) setReading(false);
      if (fileInput.current) fileInput.current.value = "";
    }
  }

  async function downloadTemplate() {
    setError(null);
    try {
      await api.downloadImportTemplate();
    } catch (err) {
      setError(errorText(err));
    }
  }

  function requestFormatChange(patch: Partial<ImportFormat>) {
    if (busy || reading) return;
    if (
      patch.delimiter &&
      sourceFile &&
      dirty &&
      patch.delimiter !== format?.delimiter
    ) {
      setError(null);
      setPendingDelimiter(patch.delimiter);
      return;
    }
    void changeFormat(patch);
  }

  async function changeFormat(patch: Partial<ImportFormat>) {
    if (!format) return;
    const next = { ...format, ...patch };
    setError(null);
    if (patch.delimiter && sourceFile) {
      const version = rowsVersion.current;
      const seq = ++requestSeq.current;
      setReading(true);
      setBusy(false);
      setStale(true);
      setAnalysisVersion(-1);
      try {
        const data = await api.analyzeImportFile(sourceFile, next);
        if (seq !== requestSeq.current || version !== rowsVersion.current) {
          return;
        }
        rowsVersion.current += 1;
        setAnalysis(data);
        setAnalysisVersion(rowsVersion.current);
        setRows(editableRows(data));
        setFormat(data.format);
        formatRef.current = data.format;
        setStale(false);
        setDirty(false);
        setPendingDelimiter(null);
        pending.current = false;
      } catch (err) {
        if (seq !== requestSeq.current || version !== rowsVersion.current) {
          return;
        }
        setError(errorText(err));
        invalidateAnalysis();
      } finally {
        if (seq === requestSeq.current) setReading(false);
      }
      return;
    }
    setFormat(next);
    formatRef.current = next;
    await runAnalyze(rows);
  }

  async function confirmImport() {
    if (!canConfirm) return;
    const seq = ++requestSeq.current;
    setBusy(true);
    setReading(false);
    setError(null);
    try {
      const data = await api.confirmImport(sanitizeRows(rows), format);
      if (seq !== requestSeq.current) return;
      setResult(data);
      setStep("done");
      setDirty(false);
    } catch (err) {
      if (seq !== requestSeq.current) return;
      setError(errorText(err));
    } finally {
      if (seq === requestSeq.current) setBusy(false);
    }
  }

  const canConfirm = Boolean(
    analysis &&
      analysis.summary.can_confirm &&
      analysisVersion === rowsVersion.current &&
      rows.length === analysis.rows.length &&
      !stale &&
      !busy &&
      !reading,
  );
  const canAdvance = canConfirm && !error;

  return (
    <div className="stack-page">
      <div className="page-heading">
        <div>
          <p className="eyebrow">Movimenti</p>
          <h1>Importa movimenti</h1>
        </div>
        {step !== "upload" && step !== "done" && (
          <button
            type="button"
            className="secondary"
            onClick={reset}
            disabled={busy || reading}
          >
            Annulla
          </button>
        )}
      </div>

      {error && <div className="error">{error}</div>}

      {step === "upload" && (
        <>
          <section className="card">
            <h2 className="card-heading">1. Scarica il modello</h2>
            <p className="muted small">
              Colonne del modello: data, descrizione, categoria, conto, importo,
              ora (facoltativa, HH:MM; se manca vale 12:00).
            </p>
            <button type="button" onClick={downloadTemplate}>
              Scarica modello CSV
            </button>
          </section>

          <section className="card">
            <h2 className="card-heading">2. Carica il file compilato</h2>
            <input
              ref={fileInput}
              type="file"
              accept=".csv,text/csv"
              onChange={handleFile}
              disabled={reading}
            />
            {reading && <p className="muted small">Analisi in corso…</p>}
          </section>
        </>
      )}

      {step === "review" && analysis && (
        <>
          <section className="card">
            <div className="page-heading">
              <h2 className="card-heading">Anteprima</h2>
              <span className="muted small">
                {analysis.summary.rows_ok}/{analysis.summary.rows_total} righe
                valide · {analysis.summary.accounts_to_create} conti da creare
              </span>
            </div>

            {busy ? (
              <p className="muted small">Verifica in corso…</p>
            ) : stale && !error ? (
              <p className="muted small">
                Le modifiche alle righe non sono ancora state verificate.
              </p>
            ) : null}

            {format && (
              <div className="format-bar">
                <label>
                  <span className="small muted">Separatore colonne</span>
                  <select
                    value={format.delimiter}
                    onChange={(event) =>
                      requestFormatChange({ delimiter: event.target.value })
                    }
                    disabled={busy || reading}
                  >
                    <option value=";">Punto e virgola (;)</option>
                    <option value=",">Virgola (,)</option>
                    <option value={"	"}>Tab</option>
                    <option value="|">Barra verticale (|)</option>
                  </select>
                </label>
                <label>
                  <span className="small muted">Formato data</span>
                  <select
                    value={format.date_format}
                    onChange={(event) =>
                      requestFormatChange({ date_format: event.target.value })
                    }
                    disabled={busy || reading}
                  >
                    <option value="DD-MM-YYYY">GG-MM-AAAA</option>
                    <option value="DD/MM/YYYY">GG/MM/AAAA</option>
                    <option value="YYYY-MM-DD">AAAA-MM-GG</option>
                    <option value="YYYY/MM/DD">AAAA/MM/GG</option>
                    <option value="DD.MM.YYYY">GG.MM.AAAA</option>
                    <option value="MM-DD-YYYY">MM-GG-AAAA</option>
                    <option value="MM/DD/YYYY">MM/GG/AAAA</option>
                  </select>
                </label>
                <label>
                  <span className="small muted">Separatore decimali</span>
                  <select
                    value={format.decimal_separator}
                    onChange={(event) =>
                      requestFormatChange({
                        decimal_separator: event.target.value,
                      })
                    }
                    disabled={busy || reading}
                  >
                    <option value=",">Virgola (1234,56)</option>
                    <option value=".">Punto (1234.56)</option>
                  </select>
                </label>
                {format.ambiguous && (
                  <p className="error-text">
                    Date ambigue: giorno e mese sono entrambi ≤ 12. Verifica il
                    formato della data prima di confermare.
                  </p>
                )}
              </div>
            )}

            {analysis.file_errors.length > 0 && (
              <div className="error">
                <strong>Errori nel file</strong>
                <ul>
                  {analysis.file_errors.map((issue, position) => (
                    <li key={`${position}-${issue.code}`}>{issue.message}</li>
                  ))}
                </ul>
              </div>
            )}

            <div className="table-wrap">
              <table className="import-table">
                <thead>
                  <tr>
                    <th>#</th>
                    <th>Data</th>
                    <th>Descrizione</th>
                    <th>Categoria</th>
                    <th>Conto</th>
                    <th>Importo</th>
                    <th>Ora</th>
                    <th>Tipo</th>
                    <th>Esito</th>
                    <th />
                  </tr>
                </thead>
                <tbody>
                  {analysis.rows.map((row, index) => (
                    <tr
                      key={rows[index]?.rowKey ?? `row-${row.row_number}`}
                      className={row.errors.length ? "row-error" : undefined}
                    >
                      <td className="muted small">{row.row_number}</td>
                      <td>
                        <input
                          value={rows[index]?.date ?? ""}
                          onChange={(event) =>
                            updateRow(index, { date: event.target.value })
                          }
                          aria-label={`Data riga ${row.row_number}`}
                          disabled={reading}
                        />
                      </td>
                      <td>
                        <input
                          value={rows[index]?.description ?? ""}
                          onChange={(event) =>
                            updateRow(index, { description: event.target.value })
                          }
                          aria-label={`Descrizione riga ${row.row_number}`}
                          disabled={reading}
                        />
                      </td>
                      <td>
                        <input
                          value={rows[index]?.category ?? ""}
                          readOnly
                          className="muted"
                          aria-label={`Categoria riga ${row.row_number}`}
                        />
                      </td>
                      <td>
                        <input
                          value={rows[index]?.account ?? ""}
                          onChange={(event) =>
                            updateRow(index, { account: event.target.value })
                          }
                          aria-label={`Conto riga ${row.row_number}`}
                          disabled={reading}
                        />
                      </td>
                      <td>
                        <input
                          value={rows[index]?.amount ?? ""}
                          onChange={(event) =>
                            updateRow(index, { amount: event.target.value })
                          }
                          aria-label={`Importo riga ${row.row_number}`}
                          disabled={reading}
                        />
                      </td>
                      <td>
                        <input
                          type="text"
                          inputMode="numeric"
                          placeholder="HH:MM"
                          maxLength={5}
                          value={rows[index]?.time ?? ""}
                          onChange={(event) =>
                            updateRow(index, { time: event.target.value })
                          }
                          aria-label={`Ora riga ${row.row_number}`}
                          aria-invalid={
                            row.errors.some((issue) => issue.field === "time") ||
                            undefined
                          }
                          disabled={reading}
                        />
                      </td>
                      <td className="small">{kindLabel(row)}</td>
                      <td className="small">
                        {row.errors.map((issue) => (
                          <span key={issue.code} className="error-text">
                            {issue.message}
                          </span>
                        ))}
                        {row.warnings.map((issue) => (
                          <span key={issue.code} className="muted">
                            {issue.message}
                          </span>
                        ))}
                        {row.errors.some(
                          (issue) =>
                            issue.code === "duplicate_in_file" ||
                            issue.code === "duplicate_in_database",
                        ) && (
                          <label className="checkbox-row">
                            <input
                              type="checkbox"
                              checked={rows[index]?.not_duplicate ?? false}
                              onChange={(event) =>
                                updateRow(index, {
                                  not_duplicate: event.target.checked,
                                })
                              }
                              disabled={reading}
                            />
                            Non è un duplicato
                          </label>
                        )}
                      </td>
                      <td>
                        <button
                          type="button"
                          className="danger"
                          onClick={() => discardRow(index)}
                          disabled={busy || reading}
                        >
                          Scarta
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>

          <div className="two-columns">
            <section className="card">
              <h2 className="card-heading">Conti</h2>
              <ul className="balance-list">
                {analysis.accounts.map((account) => (
                  <li key={account.normalized}>
                    <span>
                      <strong>{account.name}</strong>{" "}
                      <span className="muted small">
                        ({account.rows} righe)
                      </span>
                    </span>
                    <span className="small">
                      {account.state === "existing" && "esistente"}
                      {account.state === "new" && "verrà creato"}
                      {account.state === "similar" && (
                        <span className="error-text">
                          simile a «{account.similar_to}»: verrà creato un nuovo
                          conto
                        </span>
                      )}
                      {account.state === "existing" &&
                        account.balance_before !== undefined && (
                          <span className="muted small">
                            {" "}
                            · saldo di partenza{" "}
                            {money(account.balance_before)}
                            {account.start_date
                              ? ` al ${new Date(
                                  `${account.start_date}T12:00:00`,
                                ).toLocaleDateString("it-IT")}`
                              : ""}
                          </span>
                        )}
                      {account.state === "existing" &&
                        account.first_movement &&
                        account.start_date &&
                        account.first_movement > account.start_date && (
                          <span className="muted small">
                            {" "}
                            · il conto ha movimenti dal{" "}
                            {new Date(
                              `${account.first_movement}T12:00:00`,
                            ).toLocaleDateString("it-IT")}
                          </span>
                        )}
                    </span>
                  </li>
                ))}
              </ul>
            </section>

            <section className="card">
              <h2 className="card-heading">Avvisi</h2>
              {analysis.overlaps.length === 0 ? (
                <p className="muted small">Nessuna sovrapposizione di periodo.</p>
              ) : (
                <ul className="balance-list">
                  {analysis.overlaps.map((overlap) => (
                    <li key={overlap.account}>
                      <span>{overlap.account}</span>
                      <span className="small muted">
                        {overlap.movements} movimenti già presenti
                      </span>
                    </li>
                  ))}
                </ul>
              )}
            </section>
          </div>

          <div className="actions">
            <button
              type="button"
              onClick={() => setStep("summary")}
              disabled={!canAdvance}
            >
              Avanti
            </button>
            {!canAdvance && (
              <span className="muted small">
                {busy || reading
                  ? "Verifica in corso…"
                  : error
                    ? "Controlla le righe e riprova."
                    : "Correggi o scarta le righe con errori per proseguire."}
              </span>
            )}
          </div>
        </>
      )}

      {step === "summary" && analysis && (
        <>
          <section className="card">
            <h2 className="card-heading">Riepilogo</h2>
            <div className="stat-grid">
              <div className="stat">
                <span className="stat-label">Righe</span>
                <strong>{analysis.summary.rows_ok}</strong>
              </div>
              <div className="stat">
                <span className="stat-label">Conti da creare</span>
                <strong>{analysis.summary.accounts_to_create}</strong>
              </div>
              <div className="stat">
                <span className="stat-label">Entrate del periodo</span>
                <strong>{money(analysis.summary.income_total)}</strong>
              </div>
              <div className="stat">
                <span className="stat-label">Uscite del periodo</span>
                <strong>{money(analysis.summary.expense_total)}</strong>
              </div>
              <div className="stat">
                <span className="stat-label">Aperture (saldi iniziali)</span>
                <strong>{money(analysis.summary.openings_total)}</strong>
              </div>
              <div className="stat">
                <span className="stat-label">Uscite coperte dalle aperture</span>
                <strong>{money(analysis.summary.covered_by_openings)}</strong>
              </div>
              <div className="stat">
                <span className="stat-label">Netto importato</span>
                <strong>{money(analysis.summary.net_total)}</strong>
              </div>
            </div>
            <p className="muted small">
              Totale disponibile: {money(analysis.summary.available_total)} =
              aperture {money(analysis.summary.openings_total)} + entrate{" "}
              {money(analysis.summary.income_total)}.
            </p>

            <h3>Saldi dopo l&apos;import</h3>
            <ul className="balance-list">
              {analysis.summary.balances.map((balance) => (
                <li key={balance.name}>
                  <span>{balance.name}</span>
                  <strong>{money(balance.final_balance)}</strong>
                </li>
              ))}
            </ul>

            <div className="actions">
              <button
                type="button"
                onClick={confirmImport}
                disabled={!canConfirm}
              >
                {busy ? "Importazione…" : "Conferma e importa"}
              </button>
              <button
                type="button"
                className="secondary"
                onClick={() => {
                  setError(null);
                  setStep("review");
                }}
                disabled={busy || reading}
              >
                Torna all&apos;anteprima
              </button>
            </div>
          </section>
        </>
      )}

      {step === "done" && result && (
        <section className="card">
          <h2 className="card-heading">Import completato</h2>
          <p className="notice">
            {result.created_transactions} movimenti inseriti
            {result.created_accounts.length === 1
              ? ", 1 conto creato"
              : result.created_accounts.length > 1
                ? `, ${result.created_accounts.length} conti creati`
                : ""}
            .
          </p>
          <div className="stat-grid">
            <div className="stat">
              <span className="stat-label">Entrate del periodo</span>
              <strong>{money(result.income_total)}</strong>
            </div>
            <div className="stat">
              <span className="stat-label">Uscite del periodo</span>
              <strong>{money(result.expense_total)}</strong>
            </div>
            <div className="stat">
              <span className="stat-label">Aperture (saldi iniziali)</span>
              <strong>{money(result.openings_total)}</strong>
            </div>
            <div className="stat">
              <span className="stat-label">Uscite coperte dalle aperture</span>
              <strong>{money(result.covered_by_openings)}</strong>
            </div>
            <div className="stat">
              <span className="stat-label">Netto importato</span>
              <strong>{money(result.net_total)}</strong>
            </div>
          </div>
          <p className="muted small">
            Totale disponibile: {money(result.available_total)} = aperture{" "}
            {money(result.openings_total)} + entrate {money(result.income_total)}.
          </p>

          <h3>Saldi</h3>
          <ul className="balance-list">
            {result.accounts.map((account) => (
              <li key={account.name}>
                <span>{account.name}</span>
                <strong>{money(account.balance)}</strong>
              </li>
            ))}
          </ul>

          <div className="actions">
            <Link className="button" to="/movements">
              Vai ai movimenti
            </Link>
            <button type="button" className="secondary" onClick={reset}>
              Importa un altro file
            </button>
          </div>
        </section>
      )}

      {pendingDelimiter !== null && (
        <ConfirmModal
          title="Cambiare il separatore delle colonne?"
          summary={[
            "Le modifiche manuali alle righe andranno perse.",
            "Le righe verranno rilette dal file caricato con il nuovo separatore.",
          ]}
          confirmLabel="Cambia separatore"
          busyLabel="Rilettura…"
          error={error}
          onConfirm={() => {
            const delimiter = pendingDelimiter;
            setPendingDelimiter(null);
            void changeFormat({ delimiter });
          }}
          onCancel={() => setPendingDelimiter(null)}
        />
      )}
    </div>
  );
}
