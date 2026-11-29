import { useEffect, useState } from 'react'
import { api } from './api.js'

function SignIn({ onSignedIn }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function signIn(event) {
    event.preventDefault()
    const fields = new URLSearchParams(new FormData(event.currentTarget))
    setBusy(true)
    setError('')

    try {
      await api('/api/login', { method: 'POST', body: fields })
      onSignedIn(await api('/api/session'))
    } catch (failure) {
      setError(failure.status === 401 ? 'Email or password did not match.' : failure.message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <main className="login">
      <div className="login-intro">
        <span className="brand">Grant Review</span>
        <h1>Review grant applications</h1>
        <p>Manage assignments, independent reviews, and funding decisions.</p>
      </div>
      <form className="panel login-form" onSubmit={signIn}>
        <h2>Sign in</h2>
        <label>Email address<input type="email" name="email" autoComplete="username" required /></label>
        <label>Password<input type="password" name="password" autoComplete="current-password" required /></label>
        {error && <p className="notice" role="alert">{error}</p>}
        <button type="submit" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
      </form>
    </main>
  )
}

const number = new Intl.NumberFormat('en')
const decimal = new Intl.NumberFormat('en', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const weekLabel = new Intl.DateTimeFormat('en', { month: 'short', day: 'numeric', timeZone: 'UTC' })
const statusLabels = {
  SUBMITTED: 'Submitted', ASSIGNED: 'Assigned', UNDER_REVIEW: 'Under review', DECIDED: 'Decided',
}

function Dashboard() {
  const [data, setData] = useState(null)
  const [error, setError] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    api('/api/dashboard', { signal: controller.signal })
      .then(setData)
      .catch((failure) => {
        if (!controller.signal.aborted) setError(failure.message)
      })
    return () => controller.abort()
  }, [])

  if (error) return <p className="notice" role="alert">{error}</p>
  if (!data) return <p role="status">Loading dashboard…</p>

  const { headline, byStatus, byFundingRound, decisionsByWeek } = data
  const metrics = [
    ['Open applications', number.format(headline.openApplications)],
    ['Applications overdue for review', number.format(headline.overdueApplications)],
    ['Ready for decision', number.format(headline.readyForDecision)],
    ['Amount requested this month', decimal.format(headline.amountRequestedThisMonth)],
  ]
  const peak = Math.max(1, ...decisionsByWeek.map((week) => week.count))

  return (
    <>
      <dl className="metric-grid">
        {metrics.map(([label, value]) => (
          <div className="panel metric" key={label}><dt>{label}</dt><dd>{value}</dd></div>
        ))}
      </dl>
      <div className="dashboard-grid">
        <section className="panel">
          <h2>Decisions by week</h2>
          <ol className="chart" aria-label="Applications decided in the last eight weeks">
            {decisionsByWeek.map((week) => (
              <li key={week.label}>
                <strong>{week.count}</strong>
                <div className="bar-track" aria-hidden="true">
                  <div className="bar" style={{ height: (week.count / peak * 100) + '%' }} />
                </div>
                <span>{weekLabel.format(new Date(week.label + 'T00:00:00Z'))}</span>
              </li>
            ))}
          </ol>
        </section>
        <section className="panel">
          <h2>Applications by status</h2>
          <dl className="status-list">
            {byStatus.map((item) => (
              <div key={item.label}><dt>{statusLabels[item.label]}</dt><dd>{item.count}</dd></div>
            ))}
          </dl>
        </section>
      </div>
      <section className="panel">
        <h2>Funding rounds</h2>
        {byFundingRound.length ? (
          <div className="table-scroll">
            <table>
              <thead><tr><th scope="col">Round</th><th scope="col">Applications</th><th scope="col">Amount requested</th></tr></thead>
              <tbody>
                {byFundingRound.map((round) => (
                  <tr key={round.name}><th scope="row">{round.name}</th><td>{round.count}</td><td>{decimal.format(round.amountRequested)}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : <p>No applications in your funding rounds.</p>}
      </section>
    </>
  )
}

export default function App() {
  const [user, setUser] = useState(undefined)
  const [error, setError] = useState('')
  const [leaving, setLeaving] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    api('/api/session', { signal: controller.signal })
      .then(setUser)
      .catch((failure) => {
        if (controller.signal.aborted) return
        if (failure.status === 401) setUser(null)
        else setError(failure.message)
      })
    return () => controller.abort()
  }, [])

  async function signOut() {
    setLeaving(true)
    setError('')
    try {
      await api('/api/logout', { method: 'POST' })
      setUser(null)
    } catch (failure) {
      setError(failure.message)
    } finally {
      setLeaving(false)
    }
  }

  if (user === undefined) {
    return <main className="workspace">{error
      ? <p className="notice" role="alert">{error}</p>
      : <p role="status">Checking your session…</p>}</main>
  }
  if (!user) return <SignIn onSignedIn={setUser} />

  return (
    <>
      <header className="topbar">
        <span className="brand">Grant Review</span>
        <div className="account">
          <div><strong>{user.fullName}</strong>
            <span>{user.role === 'PROGRAM_OFFICER' ? 'Program officer' : 'Reviewer'}</span></div>
          <button type="button" className="secondary" onClick={signOut} disabled={leaving}>
            {leaving ? 'Signing out…' : 'Sign out'}
          </button>
        </div>
      </header>
      <main className="workspace">
        <h1>Review dashboard</h1>
        {error && <p className="notice" role="alert">{error}</p>}
        <Dashboard />
      </main>
    </>
  )
}
