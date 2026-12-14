import {
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type KeyboardEvent as ReactKeyboardEvent,
  type PointerEvent as ReactPointerEvent,
} from "react";
import { ArrowDownLeft, ArrowUpRight } from "lucide-react";
import type { CategoryTotal, SeriesPoint } from "../api";
import { formatDate, money } from "../format";
import { CategoryIcon } from "./CategoryIcon";

export type { CategoryTotal, SeriesPoint } from "../api";

/** Etichetta compatta per le assi: stessa lingua e stesso separatore di money(). */
function shortEuro(value: number): string {
  const abs = Math.abs(value);
  if (abs >= 1000) {
    return `${(value / 1000).toLocaleString("it-IT", {
      maximumFractionDigits: 1,
    })}k\u00A0€`;
  }
  return `${value.toLocaleString("it-IT", { maximumFractionDigits: 0 })}\u00A0€`;
}

function shortDate(iso: string): string {
  const [, m, d] = iso.split("-");
  return `${d}/${m}`;
}

const CHART_W = 640;
const CHART_H = 220;
const CHART_PAD_B = 22;
const CHART_PAD_T = 10;
const CHART_LABEL_BASE = 11;

interface TrendGeometry {
  W: number;
  H: number;
  PAD_L: number;
  PAD_B: number;
  PAD_T: number;
  iw: number;
  x: (index: number) => number;
  y: (value: number) => number;
  ticks: { value: number; y: number; label: string }[];
  saldoPath: string;
  patrimonioPoints: string;
  dots: {
    date: string;
    x: number;
    saldoY: number;
    patrimonioY: number;
  }[];
  xLabels: {
    key: number;
    x: number;
    anchor: "start" | "middle" | "end";
    label: string;
  }[];
}

export function TrendChart({ points }: { points: SeriesPoint[] }) {
  const svgRef = useRef<SVGSVGElement | null>(null);
  const [labelSize, setLabelSize] = useState(CHART_LABEL_BASE);
  const [activeIndex, setActiveIndex] = useState<number | null>(null);
  const [visible, setVisible] = useState({ saldo: true, patrimonio: true });
  const instructionsId = useId();

  useEffect(() => {
    const svg = svgRef.current;
    if (!svg || typeof ResizeObserver === "undefined") return;
    const update = () => {
      const width = svg.getBoundingClientRect().width;
      if (!width) return;
      const scale = width / CHART_W;
      // Sotto la scala 1:1 le etichette SVG si rimpiccioliscono con il grafico:
      // si ingrandisce il corpo in unità utente per mantenere leggibile la resa.
      setLabelSize(
        scale < 1
          ? Math.min(30, Math.ceil(CHART_LABEL_BASE / scale))
          : CHART_LABEL_BASE,
      );
    };
    update();
    const observer = new ResizeObserver(update);
    observer.observe(svg);
    return () => observer.disconnect();
  }, []);

  useEffect(() => {
    setActiveIndex((current) =>
      current !== null && current < points.length ? current : null,
    );
  }, [points.length]);

  const geometry = useMemo<TrendGeometry | null>(() => {
    if (points.length < 2) return null;
    const values: number[] = [];
    for (const point of points) {
      if (visible.saldo) values.push(Number(point.saldo));
      if (visible.patrimonio) values.push(Number(point.patrimonio));
    }
    const visibleValues =
      values.length > 0
        ? values
        : points.flatMap((point) => [
            Number(point.saldo),
            Number(point.patrimonio),
          ]);

    const W = CHART_W;
    const H = CHART_H;
    const PAD_L = Math.max(56, Math.round(labelSize * 4.2));
    const PAD_B = CHART_PAD_B;
    const PAD_T = Math.max(CHART_PAD_T, Math.round(labelSize * 0.9));
    let min = Math.min(...visibleValues);
    let max = Math.max(...visibleValues);
    if (min === max) {
      min -= 1;
      max += 1;
    }
    const rawSpan = max - min || 1;
    min -= rawSpan * 0.06;
    max += rawSpan * 0.06;
    const span = max - min || 1;
    const iw = W - PAD_L - 8;
    const ih = H - PAD_T - PAD_B;
    const x = (i: number) =>
      PAD_L + (points.length === 1 ? 0 : (i / (points.length - 1)) * iw);
    const y = (value: number) => PAD_T + (1 - (value - min) / span) * ih;

    const ticks = [0, 1, 2, 3].map((index) => {
      const value = min + (span * index) / 3;
      return { value, y: y(value), label: shortEuro(value) };
    });
    const saldoPath = points
      .map(
        (point, index) =>
          `${index === 0 ? "M" : "L"}${x(index).toFixed(1)},${y(Number(point.saldo)).toFixed(1)}`,
      )
      .join(" ");
    const patrimonioPoints = points
      .map(
        (point, index) =>
          `${x(index).toFixed(1)},${y(Number(point.patrimonio)).toFixed(1)}`,
      )
      .join(" ");
    const showDots = points.length <= 24;
    const dots = showDots
      ? points.map((point, index) => ({
          date: point.date,
          x: x(index),
          saldoY: y(Number(point.saldo)),
          patrimonioY: y(Number(point.patrimonio)),
        }))
      : [];
    const xLabelIndices = Array.from(
      new Set([0, Math.floor((points.length - 1) / 2), points.length - 1]),
    );
    const xLabels = xLabelIndices.map((index) => ({
      key: index,
      x:
        index === 0
          ? PAD_L
          : index === points.length - 1
            ? W - 8
            : x(index),
      anchor:
        index === 0
          ? ("start" as const)
          : index === points.length - 1
            ? ("end" as const)
            : ("middle" as const),
      label: shortDate(points[index].date),
    }));

    return {
      W,
      H,
      PAD_L,
      PAD_B,
      PAD_T,
      iw,
      x,
      y,
      ticks,
      saldoPath,
      patrimonioPoints,
      dots,
      xLabels,
    };
  }, [points, visible, labelSize]);

  const dataLayer = useMemo(() => {
    if (!geometry) return null;
    const { W, PAD_L, ticks, dots } = geometry;
    return (
      <>
        {ticks.map((tick) => (
          <g key={tick.value}>
            <line
              x1={PAD_L}
              x2={W - 8}
              y1={tick.y}
              y2={tick.y}
              stroke="var(--line)"
              strokeWidth={1}
            />
            <text
              x={PAD_L - 6}
              y={tick.y + 4}
              textAnchor="end"
              fontSize={labelSize}
              fill="var(--muted)"
            >
              {tick.label}
            </text>
          </g>
        ))}
        {visible.patrimonio && (
          <polyline
            points={geometry.patrimonioPoints}
            fill="none"
            stroke="var(--muted)"
            strokeWidth={2}
            strokeDasharray="5 3"
            aria-hidden="true"
          />
        )}
        {visible.saldo && (
          <path
            d={geometry.saldoPath}
            fill="none"
            stroke="var(--accent)"
            strokeWidth={2.5}
            strokeLinejoin="round"
            aria-hidden="true"
          />
        )}
        {dots.map((dot) => (
          <g key={dot.date} aria-hidden="true">
            {visible.patrimonio && (
              <circle
                cx={dot.x}
                cy={dot.patrimonioY}
                r={2}
                fill="var(--muted)"
              />
            )}
            {visible.saldo && (
              <circle cx={dot.x} cy={dot.saldoY} r={2.2} fill="var(--accent)" />
            )}
          </g>
        ))}
      </>
    );
  }, [geometry, labelSize, visible]);

  const axisLabelLayer = useMemo(() => {
    if (!geometry) return null;
    const { H, xLabels } = geometry;
    return xLabels.map((item) => (
      <text
        key={item.key}
        x={item.x}
        y={H - 6}
        textAnchor={item.anchor}
        fontSize={labelSize}
        fill="var(--muted)"
      >
        {item.label}
      </text>
    ));
  }, [geometry, labelSize]);

  const hiddenTable = useMemo(
    () => (
      <table className="visually-hidden">
        <caption>Valori del saldo e del patrimonio nel periodo</caption>
        <thead>
          <tr>
            <th scope="col">Data</th>
            <th scope="col">Saldo</th>
            <th scope="col">Patrimonio</th>
          </tr>
        </thead>
        <tbody>
          {points.map((point) => (
            <tr key={point.date}>
              <th scope="row">{formatDate(point.date)}</th>
              <td>{money(point.saldo)}</td>
              <td>{money(point.patrimonio)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    ),
    [points],
  );

  if (!geometry) {
    return (
      <p className="muted">Dati insufficienti per il grafico di andamento.</p>
    );
  }

  const { W, H, PAD_L, PAD_B, PAD_T, iw, x, y } = geometry;
  const active =
    activeIndex === null ? null : (points[activeIndex] ?? null);
  const activeX =
    active !== null && activeIndex !== null ? x(activeIndex) : 0;
  const activeTop =
    active === null
      ? 0
      : Math.min(
          ...(visible.saldo ? [y(Number(active.saldo))] : []),
          ...(visible.patrimonio ? [y(Number(active.patrimonio))] : []),
        );
  const tooltipAlign =
    activeIndex === null
      ? "center"
      : activeIndex === 0
        ? "start"
        : activeIndex === points.length - 1
          ? "end"
          : "center";

  function selectFromClientX(clientX: number) {
    const svg = svgRef.current;
    if (!svg) return;
    const rect = svg.getBoundingClientRect();
    if (!rect.width) return;
    const chartX = ((clientX - rect.left) / rect.width) * W;
    const raw = ((chartX - PAD_L) / iw) * (points.length - 1);
    const index = Math.max(
      0,
      Math.min(points.length - 1, Math.round(raw)),
    );
    setActiveIndex((current) => (current === index ? current : index));
  }

  function handlePointerMove(event: ReactPointerEvent<SVGSVGElement>) {
    if (event.pointerType === "mouse" || event.buttons > 0) {
      selectFromClientX(event.clientX);
    }
  }

  function handlePointerDown(event: ReactPointerEvent<SVGSVGElement>) {
    event.currentTarget.setPointerCapture?.(event.pointerId);
    selectFromClientX(event.clientX);
  }

  function handlePointerUp(event: ReactPointerEvent<SVGSVGElement>) {
    if (event.currentTarget.hasPointerCapture?.(event.pointerId)) {
      event.currentTarget.releasePointerCapture(event.pointerId);
    }
  }

  function handleKeyDown(event: ReactKeyboardEvent<SVGSVGElement>) {
    if (points.length === 0) return;
    const current = activeIndex ?? points.length - 1;
    if (event.key === "ArrowLeft" || event.key === "ArrowRight") {
      event.preventDefault();
      const delta = event.key === "ArrowLeft" ? -1 : 1;
      setActiveIndex(
        Math.max(0, Math.min(points.length - 1, current + delta)),
      );
    } else if (event.key === "Home") {
      event.preventDefault();
      setActiveIndex(0);
    } else if (event.key === "End") {
      event.preventDefault();
      setActiveIndex(points.length - 1);
    } else if (event.key === "Escape") {
      setActiveIndex(null);
    }
  }

  function toggleSeries(key: "saldo" | "patrimonio") {
    setVisible((current) => {
      const next = { ...current, [key]: !current[key] };
      return next.saldo || next.patrimonio ? next : current;
    });
  }

  return (
    <figure className="chart">
      <div className="chart-canvas">
        <svg
          ref={svgRef}
          viewBox={`0 0 ${W} ${H}`}
          role="img"
          aria-label="Andamento del saldo e del patrimonio nel periodo. Usa le frecce per esplorare i punti."
          aria-describedby={instructionsId}
          tabIndex={0}
          onFocus={() =>
            setActiveIndex((current) =>
              current === null ? points.length - 1 : current,
            )
          }
          onBlur={() => setActiveIndex(null)}
          onPointerMove={handlePointerMove}
          onPointerDown={handlePointerDown}
          onPointerUp={handlePointerUp}
          onPointerCancel={handlePointerUp}
          onPointerLeave={(event) => {
            if (document.activeElement !== event.currentTarget) {
              setActiveIndex(null);
            }
          }}
          onKeyDown={handleKeyDown}
        >
          {dataLayer}
          {active && (
            <g aria-hidden="true">
              <line
                x1={activeX}
                x2={activeX}
                y1={PAD_T}
                y2={H - PAD_B}
                stroke="var(--accent)"
                strokeWidth={1}
                strokeDasharray="3 3"
              />
              {visible.patrimonio && (
                <circle
                  cx={activeX}
                  cy={y(Number(active.patrimonio))}
                  r={4}
                  fill="var(--bg1)"
                  stroke="var(--muted)"
                  strokeWidth={2}
                />
              )}
              {visible.saldo && (
                <circle
                  cx={activeX}
                  cy={y(Number(active.saldo))}
                  r={4.5}
                  fill="var(--bg1)"
                  stroke="var(--accent)"
                  strokeWidth={2.5}
                />
              )}
            </g>
          )}
          {axisLabelLayer}
        </svg>
        {active && (
          <div
            className={`chart-tooltip ${tooltipAlign}`}
            style={{
              left: `${(activeX / W) * 100}%`,
              top: `${(Math.max(PAD_T, activeTop) / H) * 100}%`,
            }}
          >
            <strong>{formatDate(active.date)}</strong>
            {visible.saldo && (
              <span>
                <span className="chart-dot saldo" aria-hidden="true" />
                Saldo {money(active.saldo)}
              </span>
            )}
            {visible.patrimonio && (
              <span>
                <span className="chart-dot patrimonio" aria-hidden="true" />
                Patrimonio {money(active.patrimonio)}
              </span>
            )}
          </div>
        )}
      </div>

      <div className="chart-legend" role="group" aria-label="Serie del grafico">
        <button
          type="button"
          className={visible.saldo ? "chart-legend-item active" : "chart-legend-item"}
          aria-pressed={visible.saldo}
          onClick={() => toggleSeries("saldo")}
        >
          <span className="chart-line saldo" aria-hidden="true" />
          Saldo totale
        </button>
        <button
          type="button"
          className={
            visible.patrimonio ? "chart-legend-item active" : "chart-legend-item"
          }
          aria-pressed={visible.patrimonio}
          onClick={() => toggleSeries("patrimonio")}
        >
          <span className="chart-line patrimonio" aria-hidden="true" />
          Patrimonio
        </button>
      </div>

      <div className="chart-readout" role="status">
        {active ? (
          <>
            <strong>{formatDate(active.date)}</strong>
            {visible.saldo && <span>Saldo {money(active.saldo)}</span>}
            {visible.patrimonio && (
              <span>Patrimonio {money(active.patrimonio)}</span>
            )}
          </>
        ) : (
          <span className="muted small">
            Passa il mouse o tocca il grafico per i valori; da tastiera usa le
            frecce.
          </span>
        )}
      </div>

      <span id={instructionsId} className="visually-hidden">
        Grafico a due serie. Frecce sinistra e destra per cambiare punto, Home
        ed End per gli estremi, Esc per chiudere il dettaglio. La legenda
        mostra o nasconde le serie.
      </span>

      {hiddenTable}
    </figure>
  );
}

export function InOutBars({
  income,
  expense,
}: {
  income: string;
  expense: string;
}) {
  const inc = Number(income);
  const exp = Number(expense);
  const total = inc + exp;
  const incShare = total > 0 ? (inc / total) * 100 : 0;
  const expShare = total > 0 ? (exp / total) * 100 : 0;
  const pct = (value: number) =>
    `${value.toLocaleString("it-IT", { maximumFractionDigits: 0 })}%`;
  return (
    <div className="inout">
      <div className="inout-cards">
        <div className="inout-card up">
          <span className="inout-card-head">
            <ArrowDownLeft size={14} aria-hidden="true" /> Entrate
          </span>
          <strong>{money(inc)}</strong>
          <span className="muted">{pct(incShare)} del totale</span>
        </div>
        <div className="inout-card down">
          <span className="inout-card-head">
            <ArrowUpRight size={14} aria-hidden="true" /> Uscite
          </span>
          <strong>{money(exp)}</strong>
          <span className="muted">{pct(expShare)} del totale</span>
        </div>
      </div>
      <div
        className="inout-track"
        role="img"
        aria-label={`Entrate ${pct(incShare)}, uscite ${pct(expShare)}`}
      >
        <div className="inout-seg up" style={{ width: `${incShare}%` }} />
        <div className="inout-seg down" style={{ width: `${expShare}%` }} />
      </div>
    </div>
  );
}

export function CategoryBars({ rows }: { rows: CategoryTotal[] }) {
  if (rows.length === 0) {
    return <p className="muted">Nessuna spesa nel periodo.</p>;
  }
  const max = Math.max(...rows.map((r) => Number(r.total)), 1);
  return (
    <div className="chart-bars">
      {rows.map((row) => (
        <div key={row.id} className="chart-bar-row">
          <span className="chart-bar-label">
            <CategoryIcon name={row.icon} size={14} />
            {row.name}
          </span>
          <div
            className="chart-bar-track"
            role="img"
            aria-label={`${row.name}: ${money(row.total)}`}
          >
            <div
              className="chart-bar-fill"
              style={{
                width: `${(Number(row.total) / max) * 100}%`,
                background: "var(--accent)",
              }}
            />
          </div>
          <strong className="chart-bar-value">{money(row.total)}</strong>
        </div>
      ))}
    </div>
  );
}
