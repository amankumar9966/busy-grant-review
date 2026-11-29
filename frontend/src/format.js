const decimal = new Intl.NumberFormat('en', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

export const statusLabels = {
  SUBMITTED: 'Submitted', ASSIGNED: 'Assigned', UNDER_REVIEW: 'Under review', DECIDED: 'Decided',
}

export function amount(value) {
  return decimal.format(value)
}

export function formatTimestamp(value) {
  return value ? new Date(value).toLocaleString() : '—'
}
