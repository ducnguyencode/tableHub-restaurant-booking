import { useState } from 'react';
import { api, errorMessage } from './api';
import { useCatalog } from './catalog';

const requirements = [
  ['activeOwner', 'Active owner'],
  ['openingHours', 'At least one opening shift'],
  ['activeTable', 'At least one active table'],
];

export default function AdminHome() {
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [rejectionId, setRejectionId] = useState(null);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState({});
  const pending = useCatalog('/admin/restaurants?page=' + page, revision);

  async function review(restaurant, action, reason) {
    setBusy(true);
    setFeedback({});
    try {
      await api.post('/admin/restaurants/' + restaurant.id + '/approval', { action, reason });
      setRejectionId(null);
      setFeedback({ status: restaurant.name + (action === 'APPROVE' ? ' was approved.' : ' was rejected.') });
      if (pending.data.content.length === 1 && page > 0) setPage(page - 1);
      else setRevision((current) => current + 1);
    } catch (failure) {
      setFeedback({ error: errorMessage(failure) });
      if (failure.response?.status === 409) setRevision((current) => current + 1);
    } finally {
      setBusy(false);
    }
  }

  return <section className="container page stack">
    <h1>Platform administration</h1>
    <h2>Restaurants pending approval</h2>
    {feedback.status && <p role="status">{feedback.status}</p>}
    {feedback.error && <p className="error" role="alert">{feedback.error}</p>}
    {pending.loading && <p role="status">Loading applications…</p>}
    {pending.error && <p className="error" role="alert">{pending.error}</p>}
    {pending.data?.totalElements === 0 && <p>No restaurants are waiting for approval.</p>}
    {pending.data?.content.map((restaurant) => {
      const canApprove = requirements.every(([key]) => restaurant.requirements[key]);
      return <article className="panel stack" key={restaurant.id}>
        <div>
          <h3>{restaurant.name}</h3>
          <p className="muted">{[restaurant.address, restaurant.district, restaurant.city].filter(Boolean).join(', ')}</p>
        </div>
        <ul>{requirements.map(([key, label]) =>
          <li key={key}>{label} · {restaurant.requirements[key] ? 'Ready' : 'Missing'}</li>)}</ul>
        {rejectionId === restaurant.id ? <form className="stack" onSubmit={(event) => {
          event.preventDefault();
          const reason = new FormData(event.currentTarget).get('reason').trim();
          if (!reason) {
            setFeedback({ error: 'Enter a rejection reason.' });
            return;
          }
          review(restaurant, 'REJECT', reason);
        }}>
          <label>Rejection reason<textarea name="reason" rows="3" maxLength="500" required disabled={busy} /></label>
          <div className="actions">
            <button disabled={busy}>Reject application</button>
            <button type="button" className="secondary" disabled={busy} onClick={() => setRejectionId(null)}>Cancel</button>
          </div>
        </form> : <div className="actions">
          <button disabled={!canApprove || busy} onClick={() => review(restaurant, 'APPROVE')}>Approve</button>
          <button className="secondary" disabled={busy} onClick={() => {
            setFeedback({});
            setRejectionId(restaurant.id);
          }}>Reject</button>
        </div>}
      </article>;
    })}
    {(page > 0 || pending.data?.totalPages > 1) && <nav className="pagination" aria-label="Approval queue pagination">
      <button className="secondary" disabled={page === 0 || busy} onClick={() => { setPage(page - 1); setRejectionId(null); }}>Previous</button>
      <span>Page {page + 1}</span>
      <button className="secondary" disabled={busy || !pending.data || page + 1 >= pending.data.totalPages}
        onClick={() => { setPage(page + 1); setRejectionId(null); }}>Next</button>
    </nav>}
  </section>;
}
