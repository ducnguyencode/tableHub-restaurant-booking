import { useState, useSyncExternalStore } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { api, errorMessage, getSession, payload, subscribeSession } from './api';
import { money, offerLabel, useCatalog } from './catalog';

const vietnamDate = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Ho_Chi_Minh' });
const clock = new Intl.DateTimeFormat('en-GB', { timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit' });

export default function BookingSelection({ restaurant, menu, turnLimitMinutes }) {
  const location = useLocation();
  const session = useSyncExternalStore(subscribeSession, getSession);
  const canBook = session?.platformRole === 'USER';
  const signInState = { returnTo: location.pathname + location.search };
  const [date, setDate] = useState(vietnamDate.format(new Date()));
  const [guests, setGuests] = useState('2');
  const [startsAt, setStartsAt] = useState('');
  const [promotionId, setPromotionId] = useState('');
  const [quantities, setQuantities] = useState({});
  const [submission, setSubmission] = useState({});
  const validParty = date && Number.isInteger(Number(guests)) && Number(guests) > 0;
  const base = '/restaurants/' + restaurant.id;
  const slotQuery = new URLSearchParams({ date, guestCount: guests });
  const bookingSlots = useCatalog(validParty ? base + '/availability?' + slotQuery : null);
  const usePreview = validParty && [404, 501].includes(bookingSlots.status);
  const preview = useCatalog(usePreview ? base + '/booking-options?' + slotQuery : null);
  const slots = usePreview ? preview : bookingSlots;
  const rawSlots = Array.isArray(slots.data) ? slots.data : slots.data?.slots || [];
  const available = rawSlots.filter((slot) => slot.available !== false && typeof slot.startsAt === 'string'
    && !Number.isNaN(Date.parse(slot.startsAt)));
  const activeSlot = available.find((slot) => slot.startsAt === startsAt);
  const offers = useCatalog(activeSlot ? base + '/promotions?' + new URLSearchParams({ startsAt, guests }) : null);
  const items = menu?.items.filter((item) => item.status === 'AVAILABLE' && item.availablePreorder) || [];
  const selected = items.filter((item) => quantities[item.id] > 0);
  const subtotal = selected.reduce((sum, item) => sum + item.price * quantities[item.id], 0);

  function resetTime() {
    setStartsAt('');
    setPromotionId('');
    setSubmission({});
  }

  async function submit(event) {
    event.preventDefault();
    if (!canBook || usePreview || !activeSlot || submission.working) return;
    const contact = Object.fromEntries(new FormData(event.currentTarget));
    setSubmission({ working: true });
    try {
      const reservation = payload(await api.post('/reservations', {
        restaurantId: restaurant.id,
        startsAt,
        guestCount: Number(guests),
        contactName: contact.contactName,
        contactPhone: contact.contactPhone,
        promotionId: offers.data?.some((offer) => String(offer.id) === promotionId) ? Number(promotionId) : null,
        preorderItems: selected.map((item) => ({ menuItemId: item.id, quantity: quantities[item.id] })),
      }));
      setSubmission({ reservation });
    } catch (error) {
      const status = error.response?.status;
      setSubmission({ error: status === 404 || status === 501
        ? 'Online bookings are currently unavailable.' : errorMessage(error) });
    }
  }

  return <aside className="panel booking">
    <h2>Book a table</h2>
    {submission.reservation ? <p role="status">Booking request submitted.
      {submission.reservation.bookingCode && <> Booking code <strong>{submission.reservation.bookingCode}</strong>.</>}</p> :
      <form className="stack" onSubmit={submit}>
        <div className="form-grid">
          <label>Arrival date<input type="date" value={date} min={vietnamDate.format(new Date())} required
            disabled={submission.working} onChange={(event) => { setDate(event.target.value); resetTime(); }} /></label>
          <label>Party size<input type="number" min="1" value={guests} required disabled={submission.working}
            onChange={(event) => { setGuests(event.target.value); resetTime(); }} /></label>
        </div>
        {slots.loading && <p role="status">Checking availability…</p>}
        {slots.error && <p role="status" className="muted">{[404, 501].includes(slots.status)
          ? 'Online availability is currently unavailable.' : slots.error}</p>}
        {slots.data && !available.length && <p>No times are available for this date and party size.</p>}
        {available.length > 0 && <label>Arrival time<select value={startsAt} required disabled={submission.working} onChange={(event) => {
          setStartsAt(event.target.value); setPromotionId(''); setSubmission({});
        }}>
          <option value="">Select a time</option>
          {available.map((slot) => <option key={slot.startsAt} value={slot.startsAt}>{clock.format(new Date(slot.startsAt))}</option>)}
        </select></label>}
        {turnLimitMinutes && <p className="muted">Estimated seating time is {turnLimitMinutes} minutes.</p>}
        {items.length > 0 && <details>
          <summary>Pre-order dishes</summary>
          <div className="preorder">
            {items.map((item) => <label key={item.id} className="quantity">
              <span>{item.name} <small>{money(item.price)}</small></span>
              <input type="number" min="0" step="1" value={quantities[item.id] ?? ''} placeholder="0"
                disabled={submission.working} onChange={(event) => setQuantities((current) =>
                  ({ ...current, [item.id]: event.target.value === '' ? '' : Number(event.target.value) }))} />
            </label>)}
            {selected.length > 0 && <p>Pre-order subtotal <strong>{money(subtotal)}</strong></p>}
          </div>
        </details>}
        {offers.loading && <p role="status">Checking offers…</p>}
        {offers.error && <p className="error" role="alert">{offers.error}</p>}
        {offers.data?.length > 0 && <label>Offers<select value={promotionId} disabled={submission.working} onChange={(event) => setPromotionId(event.target.value)}>
          <option value="">No offer</option>
          {offers.data.map((offer) => <option key={offer.id} value={offer.id}>{offer.title} · {offerLabel(offer)}</option>)}
        </select></label>}
        {canBook && activeSlot && !usePreview && <>
          <label>Contact name<input name="contactName" maxLength="150" autoComplete="name" required disabled={submission.working} /></label>
          <label>Phone number<input name="contactPhone" type="tel" maxLength="20" autoComplete="tel" required disabled={submission.working} /></label>
        </>}
        {submission.error && <p className="error" role="alert">{submission.error}</p>}
        {usePreview && <p className="muted">You can preview available times, dishes and offers. Online bookings are currently unavailable.</p>}
        {!usePreview && canBook && <button disabled={!activeSlot || submission.working}>
          {submission.working ? 'Submitting…' : 'Request a table'}
        </button>}
        {!usePreview && session === null && <div className="actions">
          <Link className="button" to="/login" state={signInState}>Sign in to book</Link>
          <Link className="button secondary" to="/register" state={signInState}>Create account</Link>
        </div>}
        {!usePreview && session && !canBook && <p className="muted">Use a customer account to book a table.</p>}
      </form>}
  </aside>;
}
