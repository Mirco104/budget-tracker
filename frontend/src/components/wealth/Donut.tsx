import { Cell, Pie, PieChart, ResponsiveContainer, Tooltip } from 'recharts'
import { formatEuro } from '../../format'

export interface Slice {
  name: string
  value: number
}

const LIMIT = 10

/** R64: at most the largest 10 slices and "Weitere n"; series colors on the marks only. */
export function Donut({ slices, label }: { slices: Slice[]; label: string }) {
  const sorted = [...slices].filter((s) => s.value > 0).sort((a, b) => b.value - a.value)
  const shown = sorted.slice(0, LIMIT)
  const rest = sorted.slice(LIMIT)
  if (rest.length > 0) {
    shown.push({ name: `Weitere ${rest.length}`, value: rest.reduce((sum, s) => sum + s.value, 0) })
  }
  if (shown.length === 0) {
    return null
  }
  return (
    <div className="donut" role="img" aria-label={label}>
      <ResponsiveContainer width="100%" height={180}>
        <PieChart>
          <Pie data={shown} dataKey="value" nameKey="name" innerRadius="62%" outerRadius="95%" stroke="none" isAnimationActive={false}>
            {shown.map((slice, index) => (
              <Cell key={slice.name} fill={`var(--alloc-${(index % LIMIT) + 1})`} />
            ))}
          </Pie>
          <Tooltip formatter={(value) => formatEuro(Number(value))} />
        </PieChart>
      </ResponsiveContainer>
    </div>
  )
}
