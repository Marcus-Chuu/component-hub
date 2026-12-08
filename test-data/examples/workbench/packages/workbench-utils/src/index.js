export function formatPercentage(value, total) {
  return `${total > 0 ? Math.round(value / total * 100) : 0}%`
}
