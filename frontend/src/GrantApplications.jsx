import { useState } from 'react'
import { api } from './api.js'
import { amount, formatTimestamp, statusLabels } from './format.js'
import { useJson } from './useJson.js'
import { OfficerWorkflow, ReviewerWorkflow } from './GrantWorkflow.jsx'

const PAGE_SIZE = 12
const appPath = (id) => '/api/applications/' + id
const detailLink = (id) => '#/applications/' + id
const officerOnly = (user) => user.role === 'PROGRAM_OFFICER'

function ErrorNotice({ message }) {
  return message ? <p className="notice" role="alert">{message}</p> : null
}

function StatusBadge({ status }) {
  return <span className={'badge state-' + status.toLowerCase()}>{statusLabels[status] ?? status}</span>
}

function ApplicationFilters({ rounds, owners, onApply, onClear }) {
  function apply(event) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    const query = new URLSearchParams()
    for (const [name, value] of values) {
      if (value.trim()) query.set(name, value.trim())
    }
    onApply(query.toString())
  }

  return (
    <form className="panel application-filters" onSubmit={apply} onReset={onClear}>
      <label>Search<input type="search" name="q" placeholder="Organization or contact email" /></label>
      <label>Funding round
        <select name="roundId">
          <option value="">All funding rounds</option>
          {rounds.map((round) => <option value={round.id} key={round.id}>{round.name}</option>)}
        </select>
      </label>
      <label>Status
        <select name="status">
          <option value="">All statuses</option>
          {Object.entries(statusLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </label>
      <label>Program officer
        <select name="officerId">
          <option value="">All program officers</option>
          {owners.map((owner) => <option value={owner.id} key={owner.id}>{owner.fullName}</option>)}
        </select>
      </label>
      <label>Sort by
        <select name="sortBy" defaultValue="submissionDate">
          <option value="submissionDate">Submission date</option>
          <option value="amountRequested">Amount requested</option>
          <option value="status">Lifecycle status</option>
        </select>
      </label>
      <label>Order
        <select name="direction" defaultValue="desc">
          <option value="desc">Descending</option>
          <option value="asc">Ascending</option>
        </select>
      </label>
      <div className="filter-checks">
        <label><input type="checkbox" name="overdueOnly" value="true" /> Overdue only</label>
        <label><input type="checkbox" name="includeArchived" value="true" /> Include archived</label>
      </div>
      <div className="actions">
        <button type="submit">Apply filters</button>
        <button type="reset" className="outline">Reset</button>
      </div>
    </form>
  )
}

export function Applications({ user }) {
  const [query, setQuery] = useState('')
  const [page, setPage] = useState(1)
  const isOfficer = officerOnly(user)
  const params = new URLSearchParams(query)
  params.set('page', page)
  params.set('pageSize', PAGE_SIZE)
  const result = useJson('/api/applications?' + params)
  const rounds = useJson('/api/funding-rounds')
  const owners = useJson('/api/application-owners')
  const data = result.data
  const lastPage = data ? Math.max(1, Math.ceil(data.total / data.pageSize)) : 1

  function applyQuery(value) {
    setQuery(value)
    setPage(1)
  }

  return (
    <>
      <header className="page-heading">
        <h1>{isOfficer ? 'Applications' : 'My assignments'}</h1>
        {isOfficer && <a className="action-link" href="#/applications/new">New application</a>}
      </header>
      <ErrorNotice message={rounds.error || owners.error} />
      <ApplicationFilters rounds={rounds.data ?? []} owners={owners.data ?? []} onApply={applyQuery} onClear={() => applyQuery('')} />
      <ErrorNotice message={result.error} />
      {result.loading && <p role="status">Loading applications…</p>}
      {data && (
        <section className="panel application-results">
          <div className="results-heading"><h2>Matches</h2><span>{data.total} total</span></div>
          {!data.items.length && <p>No applications on this page.</p>}
          {!!data.items.length && (
            <div className="table-scroll">
              <table>
                <thead><tr>
                  <th scope="col">Organization</th><th scope="col">Funding round</th><th scope="col">Status</th>
                  <th scope="col">{isOfficer ? 'Program officer' : 'Review due'}</th>
                  <th scope="col">Submitted</th><th scope="col">Amount requested</th>
                </tr></thead>
                <tbody>
                  {data.items.map((app) => (
                    <tr key={app.id}>
                      <th scope="row"><a href={detailLink(app.id)}>{app.organizationName}</a><small>{app.contactEmail}</small></th>
                      <td>{app.fundingRoundName}</td>
                      <td><div className="badges"><StatusBadge status={app.status} />
                        {app.archived && <span className="badge">Archived</span>}
                        {app.overdue && <span className="badge overdue">Overdue</span>}
                      </div></td>
                      <td>{isOfficer ? app.owningOfficerName : app.reviewDueDate ?? '—'}</td>
                      <td>{app.submissionDate}</td><td>{amount(app.amountRequested)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          <nav className="page-controls" aria-label="Application pages">
            <button type="button" className="outline" disabled={page <= 1} onClick={() => setPage(page - 1)}>Previous</button>
            <span>Page {page} of {lastPage}</span>
            <button type="button" className="outline" disabled={page >= lastPage} onClick={() => setPage(page + 1)}>Next</button>
          </nav>
        </section>
      )}
    </>
  )
}

export function ApplicationForm({ id, user }) {
  const current = useJson(id ? appPath(id) : null)
  const rounds = useJson('/api/funding-rounds')
  const officers = useJson('/api/program-officers')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const title = id ? 'Edit application' : 'New application'
  const app = current.data
  const failure = current.error || rounds.error || officers.error
  const loading = current.loading || rounds.loading || officers.loading

  async function save(event) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const body = {
      organizationName: fields.get('organizationName').trim(),
      contactEmail: fields.get('contactEmail').trim(),
      fundingRoundId: Number(fields.get('fundingRoundId')),
      amountRequested: Number(fields.get('amountRequested')),
      submissionDate: fields.get('submissionDate'),
      owningOfficerId: Number(fields.get('owningOfficerId')),
    }
    setBusy(true)
    setError('')
    try {
      const saved = await api(id ? appPath(id) : '/api/applications', { method: id ? 'PUT' : 'POST', body })
      window.location.hash = detailLink(id || saved.id)
    } catch (failure) {
      setError(failure.message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <header className="page-heading">
        <h1>{title}</h1>
        <a href={id ? detailLink(id) : '#/applications'}>Cancel</a>
      </header>
      <ErrorNotice message={failure || error} />
      {loading && <p role="status">Loading form…</p>}
      {!loading && !failure && (
        <form className="panel form-grid" onSubmit={save}>
          <label>Applicant organization<input name="organizationName" required maxLength="200" defaultValue={app?.organizationName} /></label>
          <label>Contact email<input name="contactEmail" type="email" required maxLength="255" defaultValue={app?.contactEmail} /></label>
          <label>Funding round
            <select name="fundingRoundId" defaultValue={app?.fundingRoundId ?? ''} required>
              <option value="" disabled>Select a funding round</option>
              {rounds.data.map((round) => <option value={round.id} key={round.id}>{round.name}</option>)}
            </select>
          </label>
          <label>Owning program officer
            <select name="owningOfficerId" defaultValue={app?.owningOfficerId ?? user.id} required>
              <option value="" disabled>Select an officer</option>
              {officers.data.map((officer) => <option value={officer.id} key={officer.id}>{officer.fullName}</option>)}
            </select>
          </label>
          <label>Amount requested<input name="amountRequested" type="number" inputMode="decimal" min="0.01" max="999999999999.99" step="0.01" required defaultValue={app?.amountRequested} /></label>
          <label>Submission date<input name="submissionDate" type="date" required defaultValue={app?.submissionDate} /></label>
          <div className="actions full-width">
            <button type="submit" disabled={busy}>{busy ? 'Saving…' : id ? 'Save changes' : 'Create application'}</button>
            <a href={id ? detailLink(id) : '#/applications'}>Cancel</a>
          </div>
        </form>
      )}
    </>
  )
}

const eventLabels = {
  CREATED: 'Application created',
  ARCHIVED: 'Application archived',
  RESTORED: 'Application restored',
  STATUS_CHANGED: 'Status changed',
  REVIEWER_ASSIGNED: 'Reviewer assigned',
  REVIEWER_REMOVED: 'Reviewer removed',
  ASSIGNMENT_DUE_DATE_CHANGED: 'Review due date changed',
  REVIEW_COMPLETED: 'Review completed',
  CONFLICT_DECLARED: 'Conflict declared',
  COMMENT: 'Comment',
}

function TimelineEntry({ entry }) {
  const transition = entry.oldStatus && entry.newStatus
  return (
    <li>
      <strong>{eventLabels[entry.eventType] ?? entry.eventType}</strong>
      <small>{entry.actorName ?? 'System'} · {formatTimestamp(entry.occurredAt)}</small>
      {transition && <p>{statusLabels[entry.oldStatus]} → {statusLabels[entry.newStatus]}</p>}
      {entry.reviewerName && <p>Reviewer: {entry.reviewerName}</p>}
      {entry.dueDate && <p>Due {entry.dueDate}</p>}
      {entry.message && <p className="preserve">{entry.message}</p>}
    </li>
  )
}

function History({ history, onComment, busy }) {
  const [comment, setComment] = useState('')
  async function submit(event) {
    event.preventDefault()
    if (await onComment(comment.trim())) setComment('')
  }

  return (
    <>
      <section className="panel">
        <h2>Completed reviews</h2>
        {history.completedReviews.length === 0 && <p className="section-empty">No completed reviews yet.</p>}
        {history.completedReviews.map((review) => (
          <article className="review-summary" key={review.id}>
            <div className="results-heading"><strong>{review.reviewerName}</strong><small>{formatTimestamp(review.completedAt)}</small></div>
            <dl className="score-grid">
              <div><dt>Impact</dt><dd>{review.impactScore}/5</dd></div>
              <div><dt>Feasibility</dt><dd>{review.feasibilityScore}/5</dd></div>
              <div><dt>Budget justification</dt><dd>{review.budgetJustificationScore}/5</dd></div>
            </dl>
            <p className="preserve">{review.comments}</p>
          </article>
        ))}
      </section>
      <section className="panel">
        <h2>Application timeline</h2>
        <form className="comment-form" onSubmit={submit}>
          <label>Add a comment<textarea required rows="3" maxLength="3000" value={comment} onChange={(event) => setComment(event.target.value)} /></label>
          <button type="submit" disabled={busy || !comment.trim()}>Post comment</button>
        </form>
        <ol className="timeline">
          {history.timeline.map((entry) => <TimelineEntry key={entry.eventType + '-' + entry.id} entry={entry} />)}
        </ol>
      </section>
    </>
  )
}

export function ApplicationDetail({ id, user, onWorkflowChanged }) {
  const [revision, setRevision] = useState(0)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const application = useJson(appPath(id), revision)
  const history = useJson(appPath(id) + '/history', revision)
  const app = application.data

  function refreshDetail() {
    setRevision((current) => current + 1)
    onWorkflowChanged()
  }

  async function action(path, body) {
    setBusy(true)
    setError('')
    try {
      await api(appPath(id) + path, { method: 'POST', body })
      refreshDetail()
      return true
    } catch (failure) {
      setError(failure.message)
      return false
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <a className="back-link" href="#/applications">{officerOnly(user) ? 'All applications' : 'My assignments'}</a>
      <ErrorNotice message={error || application.error || history.error} />
      {application.loading && <p role="status">Loading application…</p>}
      {app && (
        <>
          <header className="page-heading">
            <div>
              <h1>{app.organizationName}</h1>
              <div className="badges detail-status"><StatusBadge status={app.status} />{app.archived && <span className="badge">Archived</span>}</div>
            </div>
            {officerOnly(user) && (
              <div className="actions">
                <a className="action-link" href={detailLink(id) + '/edit'}>Edit</a>
                <button className="outline" type="button" disabled={busy} onClick={() => action(app.archived ? '/restore' : '/archive')}>
                  {app.archived ? 'Restore' : 'Archive'}
                </button>
              </div>
            )}
          </header>
          <section className="panel">
            <h2>Application details</h2>
            <dl className="facts">
              <div><dt>Contact email</dt><dd>{app.contactEmail}</dd></div>
              <div><dt>Funding round</dt><dd>{app.fundingRoundName}</dd></div>
              <div><dt>Amount requested</dt><dd>{amount(app.amountRequested)}</dd></div>
              <div><dt>Submitted</dt><dd>{app.submissionDate}</dd></div>
              <div><dt>Owning program officer</dt><dd>{app.owningOfficerName}</dd></div>
              {app.decision && <div><dt>Funding decision</dt><dd>{app.decision === 'APPROVED' ? 'Approved' : 'Rejected'}</dd></div>}
            </dl>
            {app.decisionNotes && <><h3>Decision notes</h3><p className="preserve">{app.decisionNotes}</p></>}
          </section>
          {officerOnly(user)
            ? <OfficerWorkflow application={app}
                completedCount={history.data?.completedReviews.length ?? 0}
                refresh={refreshDetail} />
            : <ReviewerWorkflow application={app} refresh={refreshDetail} />}
        </>
      )}
      {history.loading && <p role="status">Loading history…</p>}
      {history.data && <History history={history.data} busy={busy} onComment={(comment) => action('/comments', { comment })} />}
    </>
  )
}
