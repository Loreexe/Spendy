import { useCallback, useEffect, useRef, useState } from "react";
import { useLocation } from "react-router-dom";
import { Monitor, Moon, Search, Sun, X } from "lucide-react";
import { api } from "../api";
import { useAuth } from "../auth";
import { matchesQuery } from "../format";
import { applyTheme, getInitialTheme, type Theme } from "../theme";
import { DevicesSection } from "../components/DevicesSection";
import { ImportExportSection } from "../components/ImportExportSection";
import { McpSection } from "../components/McpSection";
import { SessionsSection } from "../components/SessionsSection";
import { TwoFactorSection } from "../components/TwoFactorSection";

const THEME_CHOICES: { value: Theme; label: string; icon: typeof Moon }[] = [
  { value: "dark", label: "Scuro", icon: Moon },
  { value: "light", label: "Chiaro", icon: Sun },
  { value: "system", label: "Sistema", icon: Monitor },
];

function AppearanceSection({ query }: { query: string }) {
  const [theme, setTheme] = useState<Theme | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const loadTheme = useCallback(async () => {
    setLoading(true);
    setLoadError(null);
    try {
      const profile = await api.profile();
      setTheme(profile.theme);
    } catch {
      // Fallback coerente con il tema già applicato nella sessione:
      // i pulsanti restano utilizzabili e si può riprovare il caricamento.
      setTheme(getInitialTheme());
      setLoadError(
        "Preferenza del tema non caricata: resta quella attiva. Riprova.",
      );
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadTheme();
  }, [loadTheme]);

  async function choose(next: Theme) {
    if (next === theme) return;
    setError(null);
    setBusy(true);
    try {
      const updated = await api.updateTheme(next);
      setTheme(updated.theme);
      applyTheme(updated.theme);
      setLoadError(null);
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Salvataggio del tema non riuscito.",
      );
    } finally {
      setBusy(false);
    }
  }

  if (!matchesQuery(query, "aspetto tema scuro chiaro sistema interfaccia colori")) {
    return null;
  }

  return (
    <section className="profile-section">
      <div className="section-heading">
        <h2>Aspetto</h2>
      </div>
      <div
        className="theme-choices"
        role="radiogroup"
        aria-label="Tema dell'interfaccia"
      >
        {THEME_CHOICES.map(({ value, label, icon: Icon }) => (
          <button
            key={value}
            type="button"
            role="radio"
            aria-checked={theme === value}
            className={`theme-choice${theme === value ? " selected" : ""}`}
            disabled={busy || loading || theme === null}
            onClick={() => void choose(value)}
          >
            <Icon size={20} aria-hidden="true" />
            <span>{label}</span>
          </button>
        ))}
      </div>
      {loadError && (
        <>
          <p className="error">{loadError}</p>
          <div className="actions">
            <button
              type="button"
              className="secondary small-button"
              onClick={() => void loadTheme()}
              disabled={loading || busy}
            >
              Riprova
            </button>
          </div>
        </>
      )}
      {error && <p className="error">{error}</p>}
    </section>
  );
}

export function SettingsPage() {
  const { user } = useAuth();
  const location = useLocation();
  const [query, setQuery] = useState("");
  const importExportScrolled = useRef(false);
  const importExportVisible =
    !!user &&
    !user.is_global_admin &&
    matchesQuery(
      query,
      "import export esporta ripristina archivio csv backup importa movimenti zip",
    );

  // Dal menu del profilo "Import/Export" porta direttamente alla sezione.
  // Lo scroll avviene una volta sola per hash attivo, ma si ripete se la
  // sezione era nascosta dalla ricerca e torna visibile.
  useEffect(() => {
    if (location.hash !== "#import-export" || !importExportVisible) {
      importExportScrolled.current = false;
      return;
    }
    if (importExportScrolled.current) return;
    const target = document.getElementById("import-export");
    if (!target) return;
    importExportScrolled.current = true;
    const reduceMotion =
      window.matchMedia?.("(prefers-reduced-motion: reduce)").matches ?? false;
    target.scrollIntoView({
      behavior: reduceMotion ? "auto" : "smooth",
      block: "start",
    });
  }, [location.hash, importExportVisible]);

  if (!user) return null;

  const appearance = matchesQuery(
    query,
    "aspetto tema scuro chiaro sistema interfaccia colori",
  );
  const data = importExportVisible;
  const devices = matchesQuery(
    query,
    "dispositivi device qr pairing token revoca accesso telefono",
  );
  const sessions = matchesQuery(
    query,
    "sessioni sessione sicurezza accesso dispositivi inattività",
  );
  const mcp =
    !user.is_global_admin &&
    matchesQuery(
      query,
      "mcp endpoint token client claude hermes permessi operazioni lettura scrittura",
    );
  const security =
    user.is_global_admin &&
    matchesQuery(
      query,
      "sicurezza 2fa due fattori autenticazione codice recupero",
    );
  const nothing =
    !appearance && !data && !devices && !sessions && !security && !mcp;

  return (
    <div className="stack-page profile-page">
      <section className="settings-intro">
        <div className="settings-intro-text">
          <p className="eyebrow">Account</p>
          <h1>Impostazioni</h1>
        </div>
        <div className="settings-search">
          <Search size={18} aria-hidden="true" />
          <input
            type="search"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Cerca tra le impostazioni"
            aria-label="Cerca tra le impostazioni"
          />
          {query && (
            <button
              type="button"
              className="search-clear"
              aria-label="Cancella ricerca"
              onClick={() => setQuery("")}
            >
              <X size={16} aria-hidden="true" />
            </button>
          )}
        </div>
      </section>

      <SessionsSection query={query} />

      {user.is_global_admin && <TwoFactorSection query={query} />}

      {!user.is_global_admin && <McpSection query={query} />}

      {!user.is_global_admin && <AppearanceSection query={query} />}

      {!user.is_global_admin && <DevicesSection query={query} />}

      {!user.is_global_admin && <ImportExportSection query={query} />}

      {nothing && (
        <p className="muted">
          Nessuna impostazione trovata per «{query.trim()}».
        </p>
      )}
    </div>
  );
}
