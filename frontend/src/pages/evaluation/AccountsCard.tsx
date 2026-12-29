import { useRef, useState, type MouseEvent as ReactMouseEvent } from "react";
import {
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { useAccounts } from "../../api/accounts";
import type { EvaluationAccount, EvaluationData } from "../../api/types";
import { AccountDialog } from "../../components/AccountDialog";
import { RowMenu } from "../../components/ui/RowMenu";
import { Segmented } from "../../components/ui/Segmented";
import {
  balanceDateFor,
  formatEuro,
  formatMonth,
  formatMonthShort,
  formatWholeNumber,
  shiftMonth,
} from "../../format";
import { valueAxis } from "./chart";
import { Card } from "./common";

type View = "sum" | "each";

/** Colors of the accounts in the order of the list, so an account keeps its color when the view changes. */
const ACCOUNT_COLORS = [
  "var(--primary)",
  "var(--saving)",
  "var(--income)",
  "var(--muted)",
  "var(--ink)",
];

interface Series {
  key: string;
  name: string;
  color: string;
  values: (number | null)[];
  gaps: (number | null)[];
  entered: boolean[];
}

/** "Lücke +140 €": a gap of the line (E22). */
function gapText(value: number): string {
  return `Lücke ${value > 0 ? "+" : "−"}${formatEuro(Math.abs(value))}`;
}

/**
 * Display only: splits each line at its gaps into runs and adds a short line per gap from the month before it to the
 * month after it, which the chart draws dashed in orange (E22).
 */
function chartRows(months: string[], series: Series[]) {
  const rows: Record<string, string | number | null>[] = months.map(
    (month) => ({ month }),
  );
  const runs: { key: string; series: Series }[] = [];
  const gaps: { key: string; series: Series; index: number }[] = [];
  for (const s of series) {
    let run = 0;
    s.values.forEach((value, i) => {
      rows[i][`${s.key}-r${run}`] = value;
      if (s.gaps[i] !== null && i + 1 < months.length) {
        const key = `${s.key}-g${i}`;
        rows[i][key] = value;
        rows[i + 1][key] = s.values[i + 1];
        gaps.push({ key, series: s, index: i });
        run++;
      }
    });
    for (let r = 0; r <= run; r++) {
      runs.push({ key: `${s.key}-r${r}`, series: s });
    }
  }
  return { rows, runs, gaps };
}

/** Which account the user meant: the one whose line lies nearest to the click (display only). */
function nearest(
  series: Series[],
  index: number,
  y: number,
  top: number,
  height: number,
  domain: [number, number],
) {
  let best: Series | null = null;
  let distance = Infinity;
  for (const s of series) {
    const value = s.values[index];
    if (value === null) {
      continue;
    }
    const pixel =
      top + ((domain[1] - value) / (domain[1] - domain[0])) * height;
    if (Math.abs(pixel - y) < distance) {
      distance = Math.abs(pixel - y);
      best = s;
    }
  }
  return best;
}

function checkText(account: EvaluationAccount) {
  // Decision 153: the purchases of a Bestand are not booked, so nothing says whether the bookings add up
  if (account.holdings && account.gaps === 0) {
    return <span className="hint">nicht geprüft</span>;
  }
  if (account.checks === 0) {
    return (
      <span className="hint">
        nicht geprüft (
        {account.statements === 1
          ? "nur 1 Kontostand"
          : "keine zwei Kontostände im Zeitraum"}
        )
      </span>
    );
  }
  if (account.gaps > 0) {
    return (
      <span className="negative">
        {account.gaps === 1 ? "1 Lücke" : `${account.gaps} Lücken`}, zusammen{" "}
        {formatEuro(account.gapTotal)}
      </span>
    );
  }
  return <span className="positive">Buchungen gehen auf</span>;
}

/** E22: opens the account window of the page Konten with the day of the balance set. */
function EditAccount({
  id,
  date,
  onClose,
}: {
  id: number;
  date: string;
  onClose: () => void;
}) {
  const account = (useAccounts().data ?? [])
    .flatMap((group) => group.accounts)
    .find((a) => a.id === id);
  return account ? (
    <AccountDialog account={account} initialDate={date} onClose={onClose} />
  ) : null;
}

/**
 * R43, E22: the money on the accounts at the end of each month, counted back from the nearest balance from the bank;
 * a gap shows where the bookings between two balances do not add up. A click opens the account window.
 */
export function AccountsCard({ data }: { data: EvaluationData }) {
  const [view, setView] = useState<View>("sum");
  const [chooser, setChooser] = useState<{
    month: string;
    x: number;
    y: number;
  } | null>(null);
  const [editing, setEditing] = useState<{ id: number; date: string } | null>(
    null,
  );
  const frame = useRef<HTMLDivElement>(null);

  const months = data.history.map((m) => m.month);
  const first = months[0];
  const last = months[months.length - 1];
  const counted = data.accounts.filter((a) => a.statements > 0);
  const colorOf = (account: EvaluationAccount) =>
    ACCOUNT_COLORS[data.accounts.indexOf(account) % ACCOUNT_COLORS.length];
  const each = view === "each" && counted.length > 1;
  const series: Series[] = each
    ? counted.map((a) => ({
        key: `a${a.id}`,
        name: a.name,
        color: colorOf(a),
        values: a.months.map((m) => m.balance),
        gaps: a.months.map((m) => m.gap),
        entered: a.months.map((m) => m.entered),
      }))
    : [
        {
          key: "sum",
          name: "Summe der Konten",
          color: "var(--primary)",
          values: data.history.map((m) => m.balance),
          gaps: data.history.map((m) => m.balanceGap),
          entered: months.map((_, i) =>
            counted.some((a) => a.months[i].entered),
          ),
        },
      ];
  const { rows, runs, gaps } = chartRows(months, series);
  const axis = valueAxis(series.flatMap((s) => s.values));

  function open(id: number, month: string) {
    setChooser(null);
    setEditing({ id, date: balanceDateFor(month) });
  }

  function handleClick(index: number, event: ReactMouseEvent) {
    const month = months[index];
    const box = frame.current?.getBoundingClientRect();
    if (month === undefined || !box) {
      return;
    }
    if (!each) {
      if (data.accounts.length === 1) {
        open(data.accounts[0].id, month);
      } else {
        // The menu stays inside the card, also on a narrow screen
        const x = Math.min(
          Math.max(event.clientX - box.left, 130),
          Math.max(box.width - 130, 130),
        );
        setChooser({ month, x, y: event.clientY - box.top });
      }
      return;
    }
    // The grid covers exactly the plot area, so it gives the scale of the value axis
    const grid = frame.current
      ?.querySelector(".recharts-cartesian-grid")
      ?.getBoundingClientRect();
    const target =
      grid &&
      nearest(series, index, event.clientY, grid.top, grid.height, axis.domain);
    const account = target && counted.find((a) => `a${a.id}` === target.key);
    if (account) {
      open(account.id, month);
    }
  }

  const anyGap = gaps.length > 0;
  const gapCount = data.accounts.reduce((sum, a) => sum + a.gaps, 0);
  const withoutBalance = data.accounts.length - counted.length;
  const issues = [
    gapCount > 0 && (gapCount === 1 ? "1 Lücke" : `${gapCount} Lücken`),
    withoutBalance > 0 &&
      (withoutBalance === 1
        ? "1 Konto ohne Kontostand"
        : `${withoutBalance} Konten ohne Kontostand`),
  ].filter((text): text is string => typeof text === "string");
  return (
    <Card
      title="Dein Geld auf den Konten"
      note="Am Monatsende, vom nächsten eingetragenen Kontostand aus gerechnet. Ein Konto ohne Kontostand zählt nicht mit."
      action={
        counted.length > 1 && (
          <Segmented
            label="Ansicht"
            options={[
              { value: "sum", label: "Summe" },
              { value: "each", label: "Je Konto" },
            ]}
            value={view}
            onChange={setView}
          />
        )
      }
    >
      {counted.length === 0 ? (
        <p className="hint">
          Trag bei einem Konto einen Kontostand ein, dann siehst du hier dein
          Geld.
        </p>
      ) : (
        <div className="balance-chart" ref={frame}>
          <div
            className="history-chart small"
            role="img"
            aria-label={
              each
                ? "Diagramm Geld je Konto am Monatsende"
                : "Diagramm Summe der Konten am Monatsende"
            }
          >
            <ResponsiveContainer width="100%" height={180}>
              <LineChart
                data={rows}
                margin={{ top: 20, right: 12, bottom: 0, left: 0 }}
                onClick={(state, event) => {
                  const index = Number(
                    state.activeIndex ?? state.activeTooltipIndex,
                  );
                  if (Number.isInteger(index)) {
                    handleClick(index, event);
                  }
                }}
                style={{ cursor: "pointer" }}
              >
                <CartesianGrid strokeDasharray="3 3" vertical={false} />
                <XAxis
                  dataKey="month"
                  tickFormatter={formatMonthShort}
                  fontSize={12}
                />
                <YAxis
                  {...axis}
                  tickFormatter={formatWholeNumber}
                  fontSize={12}
                  width={56}
                />
                <Tooltip
                  content={({ active, label }) => {
                    const index = months.indexOf(String(label));
                    if (!active || index < 0) {
                      return null;
                    }
                    return (
                      <div className="chart-tooltip">
                        <strong>{formatMonth(months[index])}</strong>
                        {series.map((s) => (
                          <span key={s.key}>
                            {s.name}: {formatEuro(s.values[index])}
                            {s.entered[index] && " · Kontostand eingetragen"}
                          </span>
                        ))}
                        {series.map(
                          (s) =>
                            s.gaps[index] !== null && (
                              <span key={`${s.key}-gap`} className="negative">
                                {each ? `${s.name}: ` : ""}
                                {gapText(s.gaps[index] ?? 0)} bis{" "}
                                {formatMonthShort(
                                  months[index + 1] ?? months[index],
                                )}
                              </span>
                            ),
                        )}
                        <span className="hint">Klick: Konto bearbeiten</span>
                      </div>
                    );
                  }}
                />
                {runs.map(({ key, series: s }) => (
                  <Line
                    key={key}
                    dataKey={key}
                    name={s.name}
                    stroke={s.color}
                    strokeWidth={2}
                    isAnimationActive={false}
                    activeDot={{ r: 5 }}
                    dot={(props: {
                      cx?: number;
                      cy?: number;
                      index?: number;
                    }) =>
                      props.index !== undefined &&
                      s.entered[props.index] &&
                      props.cx !== undefined &&
                      props.cy !== undefined ? (
                        <circle
                          key={`${key}-${props.index}`}
                          cx={props.cx}
                          cy={props.cy}
                          r={5}
                          fill={s.color}
                          stroke="var(--surface)"
                          strokeWidth={2}
                        />
                      ) : (
                        <g key={`${key}-${props.index}`} />
                      )
                    }
                  />
                ))}
                {gaps.map(({ key, series: s, index }) => (
                  <Line
                    key={key}
                    dataKey={key}
                    name={`${s.name}, Lücke`}
                    stroke="var(--warn)"
                    strokeWidth={2}
                    strokeDasharray="4 3"
                    isAnimationActive={false}
                    dot={false}
                    activeDot={false}
                    tooltipType="none"
                    label={(props: {
                      x?: number | string;
                      y?: number | string;
                      index?: number;
                    }) =>
                      props.index === index ? (
                        <text
                          key={`${key}-label`}
                          x={Number(props.x) + 6}
                          y={Number(props.y) - 8}
                          fontSize={11}
                          fontWeight={600}
                          fill="var(--warn)"
                          // An outline in the card color keeps the label readable where it crosses the line
                          stroke="var(--surface)"
                          strokeWidth={4}
                          paintOrder="stroke"
                        >
                          {gapText(s.gaps[index] ?? 0)}
                        </text>
                      ) : (
                        <g key={`${key}-label-${props.index}`} />
                      )
                    }
                  />
                ))}
              </LineChart>
            </ResponsiveContainer>
          </div>
          {chooser && (
            <div
              className="balance-chooser"
              style={{ left: chooser.x, top: chooser.y }}
            >
              <RowMenu
                label={`Konto bearbeiten, ${formatMonth(chooser.month)}`}
                onClose={() => setChooser(null)}
              >
                <p className="menu-head hint">
                  Welches Konto? {formatMonth(chooser.month)}
                </p>
                {data.accounts.map((a) => {
                  const month = a.months.find((m) => m.month === chooser.month);
                  return (
                    <button
                      key={a.id}
                      type="button"
                      className="menu-item"
                      onClick={() => open(a.id, chooser.month)}
                    >
                      <span>
                        {a.name}
                        <small className="hint">
                          {a.statements === 0
                            ? "noch kein Kontostand"
                            : month?.entered
                              ? `Kontostand eingetragen, ${formatEuro(month.balance)}`
                              : `gerechnet ${formatEuro(month?.balance ?? null)}`}
                        </small>
                      </span>
                    </button>
                  );
                })}
              </RowMenu>
            </div>
          )}
          <p className="eval-legend">
            {series.map((s) => (
              <span key={s.key}>
                <i style={{ background: s.color }} />
                {s.name}
              </span>
            ))}
            <span>
              <i style={{ background: "var(--ink)" }} />
              Punkt = eingetragener Kontostand
            </span>
            {anyGap && (
              <span>
                <i className="gap" />
                Lücke: Buchungen gehen nicht auf
              </span>
            )}
          </p>
        </div>
      )}
      {/* Closed by default; the summary names what the check found, so nothing important is hidden */}
      <details className="eval-details">
        <summary>
          Je Konto als Tabelle
          {issues.length > 0 && (
            <span className="negative"> · {issues.join(" · ")}</span>
          )}
        </summary>
        <table className="history" aria-label="Konten">
          <thead>
            <tr>
              <th>Konto</th>
              <th className="number optional">
                Ende {formatMonthShort(shiftMonth(first, -1))}
              </th>
              <th className="number">Ende {formatMonthShort(last)}</th>
              <th className="number">Veränderung</th>
              <th className="account-check-column">Prüfung</th>
            </tr>
          </thead>
          <tbody>
            {data.accounts.map((account) => {
              const check =
                account.statements === 0 ? (
                  <>
                    <span className="negative">
                      kein Kontostand, zählt nicht mit
                    </span>{" "}
                    <button
                      type="button"
                      className="link-button"
                      onClick={() => open(account.id, last)}
                    >
                      Kontostand eintragen
                    </button>
                  </>
                ) : (
                  checkText(account)
                );
              return (
                <tr key={account.id}>
                  <td>
                    {account.name}
                    {/* On a narrow screen the check stands below the name instead of in its own column */}
                    <span className="account-check">{check}</span>
                  </td>
                  <td className="number nowrap optional">
                    {account.start === null ? "–" : formatEuro(account.start)}
                  </td>
                  <td className="number nowrap">
                    {account.end === null ? "–" : formatEuro(account.end)}
                  </td>
                  <td
                    className={`number nowrap${account.change !== null && account.change < 0 ? " negative" : account.change !== null && account.change > 0 ? " positive" : ""}`}
                  >
                    {account.change === null
                      ? "–"
                      : `${account.change > 0 ? "+" : account.change < 0 ? "−" : ""}${formatEuro(Math.abs(account.change))}`}
                  </td>
                  <td className="account-check-column">{check}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </details>
      {editing && (
        <EditAccount
          id={editing.id}
          date={editing.date}
          onClose={() => setEditing(null)}
        />
      )}
    </Card>
  );
}
