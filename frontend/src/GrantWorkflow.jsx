import { useState } from 'react'
import { api } from './api.js'
import { useJson } from './useJson.js'

const scores = [
  ['impactScore', 'Impact'],
  ['feasibilityScore', 'Feasibility'],
  ['budgetJustificationScore', 'Budget justification'],
]
const scoreValues = [1, 2, 3, 4, 5]

function useWrite(refresh) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function run(operation, onSuccess = refresh) {
    setBusy(true)
    setError('')
    try {
      await operation()
      onSuccess()
    } catch (failure) {
      setError(failure.message)
    } finally {
      setBusy(false)
    }
  }

  return { busy, error, setError, run }
}

function WorkflowError({ error }) {
  return error ? <p className="notice" role="alert">{error}</p> : null
}

function AssignmentRow({ assignment, busy, onDateChange, onRemove }) {
  const completed = assignment.reviewStatus === 'COMPLETED'
  return (
    <li className="assignment-row">
      <div>
        <strong>{assignment.reviewerName}</strong>
        <small>Due {assignment.dueDate}</small>
      </div>
      <div className="badges">
        <span className={'badge' + (completed ? ' state-decided' : '')}>
          {completed ? 'Completed' : assignment.reviewStatus === 'DRAFT' ? 'Draft saved' : 'Pending'}
        </span>
        {assignment.overdue && <span className="badge overdue">Overdue</span>}
      </div>
      {!completed && (
        <div className="assignment-controls">
          <form className="inline-form" onSubmit={(event) => {
            event.preventDefault()
            onDateChange(new FormData(event.currentTarget).get('dueDate'))
          }}>
            <label>Review due date<input type="date" name="dueDate" defaultValue={assignment.dueDate} required /></label>
            <button className="outline" disabled={busy}>Change date</button>
          </form>
          <button type="button" className="outline danger" onClick={onRemove} disabled={busy}>Remove assignment</button>
        </div>
      )}
    </li>
  )
}

export function OfficerWorkflow({ application, completedCount, refresh }) {
  const path = '/api/applications/' + application.id
  const assignments = useJson(path + '/assignments')
  const reviewers = useJson('/api/reviewers')
  const { busy, error, run } = useWrite(refresh)
  const activeIds = new Set(assignments.data?.map((assignment) => assignment.reviewerId))
  const available = (reviewers.data ?? []).filter((reviewer) => !activeIds.has(reviewer.id))

  function write(suffix, method = 'POST', body) {
    return run(() => api(path + suffix, { method, body }))
  }

  function assign(event) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    write('/assignments', 'POST', {
      reviewerId: Number(values.get('reviewerId')),
      dueDate: values.get('dueDate'),
    })
  }

  function decide(event) {
    event.preventDefault()
    const values = new FormData(event.currentTarget)
    write('/decision', 'POST', { decision: values.get('decision'), notes: values.get('notes').trim() })
  }

  return (
    <>
      <WorkflowError error={error || assignments.error || reviewers.error} />
      <div className="workflow-grid">
        <section className="panel">
          <h2>Reviewer assignments</h2>
          {assignments.loading && <p role="status">Loading assignments…</p>}
          {assignments.data?.length === 0 && <p className="section-empty">No reviewers assigned.</p>}
          <ul className="assignment-list">
            {assignments.data?.map((assignment) => (
              <AssignmentRow key={assignment.id} assignment={assignment} busy={busy}
                onDateChange={(dueDate) => write('/assignments/' + assignment.id + '/due-date', 'PUT', { dueDate })}
                onRemove={() => write('/assignments/' + assignment.id, 'DELETE')} />
            ))}
          </ul>
          {reviewers.data && assignments.data && (
            <form className="inline-form assign-form" onSubmit={assign}>
              <label>Reviewer
                <select name="reviewerId" defaultValue="" required>
                  <option value="" disabled>Select a reviewer</option>
                  {available.map((reviewer) => <option key={reviewer.id} value={reviewer.id}>{reviewer.fullName}</option>)}
                </select>
              </label>
              <label>Review due date<input type="date" name="dueDate" required /></label>
              <button disabled={busy || !available.length}>Assign reviewer</button>
            </form>
          )}
        </section>
        <section className="panel">
          <h2>Review lifecycle</h2>
          {application.status === 'SUBMITTED' && <p className="section-empty">Assign a reviewer to begin.</p>}
          {application.status === 'ASSIGNED' && (
            <div className="workflow-stack">
              <p>Move the application to Under review when reviewing is underway.</p>
              <button type="button" disabled={busy || !assignments.data?.length} onClick={() => write('/start-review')}>Start review</button>
            </div>
          )}
          {application.status === 'UNDER_REVIEW' && (
            <div className="workflow-stack">
              <p>{completedCount} completed {completedCount === 1 ? 'review' : 'reviews'}. Three are required for a decision.</p>
              {completedCount >= 3 && (
                <form className="workflow-stack" onSubmit={decide}>
                  <label>Funding decision
                    <select name="decision" defaultValue="" required>
                      <option value="" disabled>Select a decision</option>
                      <option value="APPROVED">Approve</option>
                      <option value="REJECTED">Reject</option>
                    </select>
                  </label>
                  <label>Decision notes (optional)<textarea name="notes" rows="3" maxLength="4000" /></label>
                  <button disabled={busy}>Record decision</button>
                </form>
              )}
            </div>
          )}
          {application.status === 'DECIDED' && <p className="section-empty">Funding decision recorded.</p>}
        </section>
      </div>
    </>
  )
}

export function ReviewerWorkflow({ application, refresh }) {
  const path = '/api/applications/' + application.id + '/review'
  const result = useJson(path)
  const { busy, error, setError, run } = useWrite(refresh)
  const review = result.data

  function submitReview(event) {
    event.preventDefault()
    const complete = event.nativeEvent.submitter?.value === 'complete'
    const values = new FormData(event.currentTarget)
    const body = { comments: values.get('comments').trim() }
    for (const [name] of scores) {
      const value = values.get(name)
      body[name] = value ? Number(value) : null
    }

    if (complete && (!body.comments || scores.some(([name]) => body[name] === null))) {
      setError('Enter all three scores and written comments before completing the review.')
      return
    }

    run(async () => {
      await api(path + '/draft', { method: 'PUT', body })
      if (complete) await api(path + '/complete', { method: 'POST' })
    })
  }

  function declareConflict(event) {
    event.preventDefault()
    const reason = new FormData(event.currentTarget).get('reason').trim()
    if (!reason) {
      setError('Enter a reason for the conflict.')
      return
    }
    run(() => api(path + '/conflict', { method: 'POST', body: { reason } }), () => {
      window.location.hash = '#/applications'
    })
  }

  if (result.loading) return <p role="status">Loading your review…</p>
  if (result.error) return <WorkflowError error={result.error} />
  if (!review) return null

  return (
    <>
      <WorkflowError error={error} />
      <section className="panel">
        <div className="results-heading">
          <h2>My review</h2>
          <span className="badge">Due {review.dueDate}</span>
        </div>
        {review.status === 'COMPLETED' ? <p className="section-empty">Your review is complete. Its scores and comments appear below.</p> : (
          <form className="workflow-stack" onSubmit={submitReview}>
            <div className="review-form-scores">
              {scores.map(([name, label]) => (
                <label key={name}>{label}
                  <select name={name} defaultValue={review[name] ?? ''}>
                    <option value="">Select a score</option>
                    {scoreValues.map((value) => <option key={value} value={value}>{value}</option>)}
                  </select>
                </label>
              ))}
            </div>
            <label>Written comments<textarea name="comments" rows="4" maxLength="6000" defaultValue={review.comments ?? ''} /></label>
            <div className="actions">
              <button className="outline" type="submit" value="draft" disabled={busy}>Save draft</button>
              <button type="submit" value="complete" disabled={busy}>Complete review</button>
              {review.status === 'DRAFT' && <span className="badge">Draft saved</span>}
            </div>
          </form>
        )}
      </section>
      {review.status !== 'COMPLETED' && (
        <section className="panel">
          <h2>Conflict of interest</h2>
          <form className="workflow-stack" onSubmit={declareConflict}>
            <p>Declaring a conflict withdraws your assignment.</p>
            <label>Reason<textarea name="reason" rows="2" maxLength="1000" required /></label>
            <button className="outline danger" disabled={busy}>Declare conflict</button>
          </form>
        </section>
      )}
    </>
  )
}
