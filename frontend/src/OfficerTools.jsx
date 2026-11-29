import { useState } from 'react'
import { api } from './api.js'
import { useJson } from './useJson.js'

function Notice({ error }) {
  return error ? <p className="notice" role="alert">{error}</p> : null
}

function RoundOptions({ rounds }) {
  return (
    <>
      <option value="">Select a funding round</option>
      {rounds.map((round) => <option key={round.id} value={round.id}>{round.name}</option>)}
    </>
  )
}

export function RoundTools({ refreshAlerts }) {
  const roundResult = useJson('/api/funding-rounds')
  const reviewerResult = useJson('/api/reviewers')
  const [exportRound, setExportRound] = useState('')
  const [report, setReport] = useState(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const rounds = roundResult.data ?? []
  const reviewers = reviewerResult.data ?? []

  async function assignRound(event) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const reviewerIds = fields.getAll('reviewerId').map(Number)
    if (!reviewerIds.length) {
      setError('Select at least one reviewer.')
      return
    }

    setBusy(true)
    setError('')
    setReport(null)
    try {
      const result = await api('/api/assignments/bulk', {
        method: 'POST',
        body: { fundingRoundId: Number(fields.get('fundingRoundId')), reviewerIds, dueDate: fields.get('dueDate') },
      })
      setReport(result)
      refreshAlerts()
    } catch (failure) {
      setError(failure.message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <h1>Round tools</h1>
      <Notice error={error || roundResult.error || reviewerResult.error} />
      <div className="workflow-grid">
        <section className="panel">
          <h2>Assign reviewers in bulk</h2>
          <form className="workflow-stack" onSubmit={assignRound}>
            <label>Funding round
              <select name="fundingRoundId" defaultValue="" required><RoundOptions rounds={rounds} /></select>
            </label>
            <label>Review due date<input name="dueDate" type="date" required /></label>
            <fieldset className="reviewer-picker">
              <legend>Reviewers</legend>
              {reviewerResult.loading && <p role="status">Loading reviewers…</p>}
              {!reviewerResult.loading && !reviewers.length && <p>No reviewers available.</p>}
              <div className="filter-checks">
                {reviewers.map((reviewer) => (
                  <label key={reviewer.id}>
                    <input type="checkbox" name="reviewerId" value={reviewer.id} /> {reviewer.fullName}
                  </label>
                ))}
              </div>
            </fieldset>
            <button disabled={busy || !reviewers.length || !rounds.length}>
              {busy ? 'Assigning…' : 'Assign reviewers'}
            </button>
          </form>
        </section>
        <section className="panel">
          <h2>Export completed reviews</h2>
          <div className="workflow-stack">
            <label>Funding round
              <select value={exportRound} onChange={(event) => setExportRound(event.target.value)}>
                <RoundOptions rounds={rounds} />
              </select>
            </label>
            <p>One CSV row per scored criterion in each completed review.</p>
            <div className="actions">
              {exportRound
                ? <a className="action-link" href={'/api/funding-rounds/' + exportRound + '/completed-reviews.csv'}>Download CSV</a>
                : <button type="button" disabled>Download CSV</button>}
            </div>
          </div>
        </section>
      </div>
      {report && (
        <section className="panel">
          <div className="results-heading">
            <h2>Assignment results</h2>
            <p role="status">{report.succeeded} succeeded · {report.refused} refused</p>
          </div>
          {!report.entries.length ? <p className="section-empty">This round has no applications.</p> : (
            <div className="table-scroll">
              <table>
                <thead><tr>
                  <th scope="col">Application</th><th scope="col">Reviewer</th>
                  <th scope="col">Result</th><th scope="col">Details</th>
                </tr></thead>
                <tbody>
                  {report.entries.map((entry) => (
                    <tr key={entry.applicationId + '-' + entry.reviewerId}>
                      <th scope="row"><a href={'#/applications/' + entry.applicationId}>{entry.organizationName}</a></th>
                      <td>{entry.reviewerName}</td>
                      <td><span className={'badge ' + (entry.succeeded ? 'state-decided' : 'overdue')}>
                        {entry.succeeded ? 'Succeeded' : 'Refused'}
                      </span></td>
                      <td>{entry.message}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}
    </>
  )
}

export function AlertsPage({ alerts, refreshAlerts }) {
  const [pending, setPending] = useState(null)
  const [error, setError] = useState('')
  const data = alerts.data

  async function dismiss(alert) {
    setPending(alert.assignmentId)
    setError('')
    try {
      await api('/api/alerts/' + alert.assignmentId + '/dismiss', {
        method: 'POST',
        body: { dueDateRevision: alert.dueDateRevision },
      })
      refreshAlerts()
    } catch (failure) {
      setError(failure.message)
      if (failure.status === 409) refreshAlerts()
    } finally {
      setPending(null)
    }
  }

  return (
    <>
      <h1>Overdue alerts</h1>
      <Notice error={error || alerts.error} />
      {alerts.loading && <p role="status">Loading alerts…</p>}
      {data && (
        <section className="panel">
          <div className="results-heading"><h2>Active alerts</h2><p>{data.count} overdue</p></div>
          {!data.items.length ? <p className="section-empty">No overdue alerts.</p> : (
            <div className="table-scroll">
              <table>
                <thead><tr>
                  <th scope="col">Application</th><th scope="col">Reviewer</th>
                  <th scope="col">Due date</th><th scope="col">Action</th>
                </tr></thead>
                <tbody>
                  {data.items.map((alert) => (
                    <tr key={alert.assignmentId}>
                      <th scope="row"><a href={'#/applications/' + alert.applicationId}>{alert.organizationName}</a></th>
                      <td>{alert.reviewerName}</td>
                      <td>{alert.dueDate}</td>
                      <td><button className="outline" type="button" disabled={pending !== null}
                        onClick={() => dismiss(alert)} aria-label={'Dismiss alert for ' + alert.organizationName + ', ' + alert.reviewerName}>
                        {pending === alert.assignmentId ? 'Dismissing…' : 'Dismiss'}
                      </button></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}
    </>
  )
}
