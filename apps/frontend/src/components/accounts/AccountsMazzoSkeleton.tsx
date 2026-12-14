/** Skeleton coerente con showroom desktop e mazzo mobile. */
export function AccountsMazzoSkeleton() {
  const line = (width: string, extra = "") => (
    <span
      className={`skeleton accounts-sk-line ${extra}`.trim()}
      style={{ width }}
      aria-hidden="true"
    />
  );

  return (
    <div className="accounts-skeleton" role="status" aria-busy="true">
      <span className="visually-hidden">Caricamento conti…</span>
      <div className="accounts-skeleton-summary">
        <div className="accounts-sk-summary-top">
          {line("34%")}
          <span className="skeleton accounts-sk-pill" aria-hidden="true" />
        </div>
        <span className="skeleton accounts-sk-total" aria-hidden="true" />
        <span
          className="skeleton accounts-sk-bar accounts-sk-bar--segments"
          aria-hidden="true"
        >
          <i />
          <i />
          <i />
          <i />
        </span>
        <div className="accounts-sk-card-stack">
          <span className="skeleton accounts-sk-card accounts-sk-card--back" aria-hidden="true" />
          <span className="skeleton accounts-sk-card accounts-sk-card--mid" aria-hidden="true" />
          <span className="skeleton accounts-sk-card accounts-sk-card--top" aria-hidden="true" />
        </div>
        <div className="accounts-sk-deck-info">
          {line("38%")}
          {line("52%", "accounts-sk-total")}
          {line("44%")}
          <div className="accounts-sk-actions">
            <span className="skeleton accounts-sk-pill" aria-hidden="true" />
            <span className="skeleton accounts-sk-pill" aria-hidden="true" />
          </div>
        </div>
        <span className="skeleton accounts-sk-fab" aria-hidden="true" />
      </div>

      <div className="accounts-skeleton-rail">
        {line("42%")}
        {line("62%", "accounts-sk-title")}
        {line("72%", "accounts-sk-total")}
        <span
          className="skeleton accounts-sk-bar accounts-sk-bar--segments"
          aria-hidden="true"
        >
          <i />
          <i />
          <i />
          <i />
        </span>
        <div className="accounts-skeleton-rows">
          {[0, 1, 2, 3].map((index) => (
            <div className="accounts-skeleton-row" key={index}>
              <span className="skeleton accounts-sk-dot" aria-hidden="true" />
              <span className="skeleton accounts-sk-line" style={{ width: "58%" }} />
              <span className="skeleton accounts-sk-line" style={{ width: "24%" }} />
            </div>
          ))}
        </div>
        <span className="skeleton accounts-sk-button" aria-hidden="true" />
        <span className="skeleton accounts-sk-button" aria-hidden="true" />
      </div>

      <div className="accounts-skeleton-stage">
        <span className="skeleton accounts-sk-card-lg" aria-hidden="true" />
        <span
          className="skeleton accounts-sk-card-lg accounts-sk-card-back accounts-sk-card-back--a"
          aria-hidden="true"
        />
        <span
          className="skeleton accounts-sk-card-lg accounts-sk-card-back accounts-sk-card-back--b"
          aria-hidden="true"
        />
        <span
          className="skeleton accounts-sk-card-lg accounts-sk-card-back accounts-sk-card-back--c"
          aria-hidden="true"
        />
      </div>

      <div className="accounts-skeleton-detail">
        {line("34%")}
        {line("74%", "accounts-sk-title")}
        {line("58%", "accounts-sk-total")}
        <div className="accounts-skeleton-facts">
          {[0, 1].map((index) => (
            <div key={index}>
              <span className="skeleton accounts-sk-line" style={{ width: "38%" }} />
              <span className="skeleton accounts-sk-line" style={{ width: "28%" }} />
            </div>
          ))}
        </div>
        <span className="skeleton accounts-sk-button" aria-hidden="true" />
        <span className="skeleton accounts-sk-button" aria-hidden="true" />
        <span className="skeleton accounts-sk-button" aria-hidden="true" />
      </div>
    </div>
  );
}
