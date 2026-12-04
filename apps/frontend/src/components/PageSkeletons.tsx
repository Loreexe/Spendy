import { useLocation } from "react-router-dom";
import { AccountsMazzoSkeleton } from "./accounts/AccountsMazzoSkeleton";
import { GroupPageSkeleton } from "./groups/GroupUI";
import { HomeSkeleton } from "./HomeSkeleton";

/**
 * Skeleton di pagina condivisi: riproducono la struttura delle schermate reali
 * (heading, card, righe, form) per evitare il salto di layout al caricamento.
 * Usano solo token (`--bg2`/`--line`) tramite le classi `sk-*` di styles.css.
 */

function SkeletonHeading({
  title,
  eyebrow,
  action = false,
}: {
  title: string;
  eyebrow?: string;
  action?: boolean;
}) {
  return (
    <section className="page-heading">
      <div>
        {eyebrow ? <p className="eyebrow">{eyebrow}</p> : null}
        <h1>{title}</h1>
      </div>
      {action ? (
        <span className="skeleton sk-button" aria-hidden="true" />
      ) : null}
    </section>
  );
}

function SkeletonLine({
  width,
  tall = false,
}: {
  width: number;
  tall?: boolean;
}) {
  return (
    <span
      className={`skeleton sk-line${tall ? " tall" : ""}`}
      style={{ width: `${width}%` }}
      aria-hidden="true"
    />
  );
}

function SkeletonRows({
  rows,
  avatar = false,
}: {
  rows: number;
  avatar?: boolean;
}) {
  return (
    <div className="sk-rows">
      {Array.from({ length: rows }, (_, index) => (
        <div className="sk-row" key={index}>
          {avatar ? (
            <span className="skeleton sk-avatar" aria-hidden="true" />
          ) : null}
          <SkeletonLine width={avatar ? 52 : 62} />
          <SkeletonLine width={18} />
        </div>
      ))}
    </div>
  );
}

function SkeletonCard({
  rows = 4,
  avatar = false,
  heading = true,
}: {
  rows?: number;
  avatar?: boolean;
  heading?: boolean;
}) {
  return (
    <section className="card">
      {heading ? (
        <div className="card-heading">
          <SkeletonLine width={28} tall />
        </div>
      ) : null}
      <SkeletonRows rows={rows} avatar={avatar} />
    </section>
  );
}

function SkeletonFields({ fields = 3 }: { fields?: number }) {
  return (
    <div className="sk-field-grid">
      {Array.from({ length: fields }, (_, index) => (
        <span className="skeleton sk-field" key={index} aria-hidden="true" />
      ))}
    </div>
  );
}

/** Investimenti: riepilogo a due colonne + elenco posizioni. */
function InvestmentsSkeleton() {
  return (
    <div className="stack-page" aria-busy="true">
      <SkeletonHeading title="Investimenti" eyebrow="Patrimonio" action />
      <section className="card invest-summary">
        <div className="invest-summary-main">
          <SkeletonLine width={35} />
          <span
            className="skeleton sk-line tall sk-stat-value"
            aria-hidden="true"
          />
          <SkeletonLine width={52} />
        </div>
        <div className="invest-summary-side">
          {[0, 1, 2, 3].map((index) => (
            <div key={index}>
              <SkeletonLine width={62} />
              <SkeletonLine width={38} />
            </div>
          ))}
        </div>
      </section>
      <SkeletonCard rows={3} avatar />
    </div>
  );
}

/** Impostazioni/Profilo: sezioni con campi. */
function SettingsSkeleton({ title = "Impostazioni" }: { title?: string }) {
  return (
    <div className="stack-page profile-page" aria-busy="true">
      <section className="settings-intro">
        <div className="settings-intro-text">
          <p className="eyebrow">Account</p>
          <h1>{title}</h1>
        </div>
        <span className="skeleton sk-search" aria-hidden="true" />
      </section>
      {[0, 1, 2].map((index) => (
        <section className="card" key={index}>
          <div className="card-heading">
            <SkeletonLine width={24} tall />
          </div>
          <SkeletonFields fields={index === 0 ? 3 : 2} />
        </section>
      ))}
    </div>
  );
}

function ProfileSkeleton() {
  return (
    <div className="stack-page profile-page" aria-busy="true">
      <SectionHeroSkeleton />
      {[0, 1].map((index) => (
        <section className="card" key={index}>
          <div className="card-heading">
            <SkeletonLine width={22} tall />
          </div>
          <SkeletonFields fields={2} />
        </section>
      ))}
    </div>
  );
}

function SectionHeroSkeleton() {
  return (
    <section className="card">
      <div className="sk-profile-head">
        <span className="skeleton sk-avatar large" aria-hidden="true" />
        <div className="sk-profile-lines">
          <SkeletonLine width={45} tall />
          <SkeletonLine width={65} />
        </div>
      </div>
    </section>
  );
}

/** Amministrazione: prima card con titolo, poi sezioni. */
function AdminSkeleton() {
  return (
    <div className="stack-page" aria-busy="true">
      <section className="card">
        <SkeletonLine width={22} />
        <span className="skeleton sk-line tall" style={{ width: "58%" }} aria-hidden="true" />
        <SkeletonFields fields={2} />
      </section>
      {[0, 1, 2, 3].map((index) => (
        <SkeletonCard key={index} rows={index < 2 ? 2 : 3} />
      ))}
    </div>
  );
}

/** Import: modello, caricamento e anteprima in tre card. */
function ImportSkeleton() {
  return (
    <div className="stack-page" aria-busy="true">
      <SkeletonHeading title="Importa movimenti" eyebrow="Movimenti" />
      <section className="card">
        <SkeletonLine width={32} tall />
        <SkeletonLine width={64} />
        <div className="sk-actions">
          <span className="skeleton sk-button" aria-hidden="true" />
        </div>
      </section>
      <section className="card">
        <SkeletonLine width={32} tall />
        <span className="skeleton sk-dropzone" aria-hidden="true" />
        <div className="sk-actions">
          <span className="skeleton sk-button" aria-hidden="true" />
        </div>
      </section>
      <SkeletonCard rows={3} />
    </div>
  );
}

/** Accesso/setup/pending: logo, titolo e form nella card stretta. */
function AuthSkeleton() {
  return (
    <div className="sk-auth" aria-busy="true">
      <div className="card narrow">
        <span className="skeleton sk-auth-logo" aria-hidden="true" />
        <span className="skeleton sk-line tall" style={{ width: "48%" }} aria-hidden="true" />
        <SkeletonLine width={82} />
        <SkeletonFields fields={2} />
        <div className="sk-actions">
          <span className="skeleton sk-button" aria-hidden="true" />
        </div>
        <SkeletonLine width={55} />
      </div>
    </div>
  );
}

function NotFoundSkeleton() {
  return (
    <div className="stack-page" aria-busy="true">
      <SkeletonHeading title="Pagina" />
      <SkeletonCard rows={2} />
    </div>
  );
}

export function MovementsSkeleton() {
  return (
    <div className="stack-page" aria-busy="true">
      <SkeletonHeading title="Movimenti" eyebrow="Registro" />
      <div className="movement-composer-launch" aria-hidden="true">
        <span className="skeleton sk-button" />
        <span className="skeleton sk-button" />
      </div>
      <section className="card">
        <div className="sk-filters">
          <span className="skeleton sk-pill" aria-hidden="true" />
          <span className="skeleton sk-pill" aria-hidden="true" />
          <span className="skeleton sk-field" aria-hidden="true" />
          <span className="skeleton sk-field" aria-hidden="true" />
        </div>
      </section>
      <SkeletonCard rows={5} avatar />
    </div>
  );
}

export function AccountsSkeleton() {
  return <AccountsMazzoSkeleton />;
}

export function SavingsSkeleton() {
  return (
    <div className="stack-page" aria-busy="true">
      <SkeletonHeading title="Salvadanai" eyebrow="Accantonamenti" />
      <div className="two-columns matched">
        <section className="card">
          <SkeletonLine width={34} tall />
          <SkeletonFields fields={2} />
          <div className="sk-actions">
            <span className="skeleton sk-button" aria-hidden="true" />
          </div>
        </section>
        <section className="card">
          <SkeletonLine width={40} tall />
          <SkeletonRows rows={3} avatar />
        </section>
      </div>
    </div>
  );
}

export function AutomationsSkeleton() {
  return (
    <div className="stack-page" aria-busy="true">
      <SkeletonHeading
        title="Automazioni"
        eyebrow="Accantonamenti ricorrenti"
        action
      />
      <div className="two-columns fill-row">
        <section className="card">
          <SkeletonLine width={38} tall />
          <SkeletonFields fields={4} />
          <div className="sk-actions">
            <span className="skeleton sk-button" aria-hidden="true" />
          </div>
        </section>
        <section className="card">
          <SkeletonLine width={44} tall />
          <SkeletonRows rows={2} avatar />
        </section>
      </div>
    </div>
  );
}

export function InvestmentsPageSkeleton() {
  return <InvestmentsSkeleton />;
}

export function GroupsSkeleton() {
  return <GroupPageSkeleton />;
}

export function TrashSkeleton() {
  return (
    <div className="stack-page" aria-busy="true">
      <SkeletonHeading title="Elementi eliminati" eyebrow="Cestino" />
      <section className="card">
        <div className="sk-filters">
          <span className="skeleton sk-field" aria-hidden="true" />
          <span className="skeleton sk-field" aria-hidden="true" />
          <span className="skeleton sk-field" aria-hidden="true" />
        </div>
      </section>
      <SkeletonCard rows={4} avatar />
    </div>
  );
}

export function SettingsPageSkeleton() {
  return <SettingsSkeleton />;
}

export function ProfilePageSkeleton() {
  return <ProfileSkeleton />;
}

export function ImportPageSkeleton() {
  return <ImportSkeleton />;
}

export function AdminPageSkeleton() {
  return <AdminSkeleton />;
}

export function AuthPageSkeleton() {
  return <AuthSkeleton />;
}

export function NotFoundPageSkeleton() {
  return <NotFoundSkeleton />;
}

/**
 * Skeleton del percorso corrente: usato come fallback dei guard di route
 * (setup/auth) così ogni pagina mostra subito la propria forma.
 */
export function RouteSkeleton() {
  const { pathname } = useLocation();
  if (pathname === "/") return <HomeSkeleton />;
  if (pathname === "/movements") return <MovementsSkeleton />;
  if (pathname === "/accounts") return <AccountsSkeleton />;
  if (pathname === "/savings") return <SavingsSkeleton />;
  if (pathname === "/automations") return <AutomationsSkeleton />;
  if (pathname === "/investments") return <InvestmentsPageSkeleton />;
  if (pathname.startsWith("/groups")) return <GroupsSkeleton />;
  if (pathname === "/trash") return <TrashSkeleton />;
  if (pathname === "/import") return <ImportPageSkeleton />;
  if (pathname === "/account") return <ProfilePageSkeleton />;
  if (pathname === "/settings") return <SettingsPageSkeleton />;
  if (pathname === "/admin") return <AdminPageSkeleton />;
  if (
    pathname === "/login" ||
    pathname === "/register" ||
    pathname === "/pending" ||
    pathname === "/setup"
  ) {
    return <AuthPageSkeleton />;
  }
  return <NotFoundPageSkeleton />;
}
