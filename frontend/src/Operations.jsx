// K4 — Restaurant operations: live board (floor plan, walk-in, QR check-in, waitlist),
// special schedules (holidays / closures) and staff management.
import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { Link, Navigate, useLocation, useParams } from 'react-router-dom';
import { Client } from '@stomp/stompjs';
import { api, errorMessage, getSession, payload, subscribeSession } from './api';
import { useCatalog } from './catalog';

const tableStatus = {
  AVAILABLE: 'Available', OCCUPIED: 'Occupied', OVERSTAY: 'Overstay', UPCOMING_SOON: 'Booked soon', INACTIVE: 'Inactive',
};
const reservationStatus = {
  PENDING_PAYMENT: 'Awaiting deposit', PENDING_APPROVAL: 'Awaiting approval', CONFIRMED: 'Confirmed',
  CHECKED_IN: 'Seated', COMPLETED: 'Completed', CANCELLED: 'Cancelled', NO_SHOW: 'No-show',
  EXPIRED: 'Expired', REJECTED: 'Rejected',
};
const waitlistStatus = { WAITING: 'Waiting', CALLED: 'Called' };

const timeFormat = new Intl.DateTimeFormat('en-GB', { hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Ho_Chi_Minh' });
const clock = (value) => value ? timeFormat.format(new Date(value)) : '–';
const todayInVietnam = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Ho_Chi_Minh' }).format(new Date());

function useAction() {
  const [state, setState] = useState({});
  const run = useCallback(async (work, success) => {
    setState({ working: true });
    try {
      const result = await work();
      setState({ message: typeof success === 'function' ? success(result) : success });
      return result;
    } catch (failure) {
      setState({ error: errorMessage(failure) });
      return undefined;
    }
  }, []);
  return [state, run, () => setState({})];
}

function Status({ state }) {
  if (state.error) return <p role="alert" className="error">{state.error}</p>;
  if (state.message) return <p role="status">{state.message}</p>;
  return null;
}

function formValues(form) {
  return Object.fromEntries(new FormData(form).entries());
}

// ---------------------------------------------------------------- realtime

// Subscribes to /topic/restaurants/{id}/board. Calls onEvent for each board change.
export function useBoardSocket(restaurantId, onEvent) {
  const [connected, setConnected] = useState(false);
  const handler = useRef(onEvent);
  useEffect(() => { handler.current = onEvent; }, [onEvent]);

  useEffect(() => {
    if (!restaurantId) return undefined;
    const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws';
    const client = new Client({
      brokerURL: import.meta.env.VITE_WS_URL || `${scheme}://${window.location.host}/ws`,
      reconnectDelay: 5000,
      // the access token is short-lived, so read the current one before every (re)connect
      beforeConnect: () => {
        client.connectHeaders = { Authorization: 'Bearer ' + (getSession()?.accessToken || '') };
      },
      onConnect: () => {
        setConnected(true);
        client.subscribe(`/topic/restaurants/${restaurantId}/board`, (message) => {
          let event = {};
          try { event = JSON.parse(message.body); } catch { /* ignore malformed frames */ }
          handler.current?.(event);
        });
      },
      onWebSocketClose: () => setConnected(false),
      onStompError: () => setConnected(false),
    });
    client.activate();
    return () => { client.deactivate(); };
  }, [restaurantId]);

  return connected;
}

// ---------------------------------------------------------------- live board

export function LiveBoard({ endpoint, restaurantId }) {
  const [date, setDate] = useState(todayInVietnam);
  const [revision, setRevision] = useState(0);
  const [lastEvent, setLastEvent] = useState(null);
  const [selected, setSelected] = useState([]);
  const [seatingEntry, setSeatingEntry] = useState(null);
  const [suggestions, setSuggestions] = useState(null);
  const refresh = useCallback(() => setRevision((value) => value + 1), []);
  const board = useLatest(endpoint + '/live-board?date=' + date, revision);

  const connected = useBoardSocket(restaurantId, useCallback((event) => {
    setLastEvent(event);
    refresh();
  }, [refresh]));

  // without a socket connection the board still refreshes every 30 seconds
  useEffect(() => {
    if (connected) return undefined;
    const timer = setInterval(refresh, 30000);
    return () => clearInterval(timer);
  }, [connected, refresh]);

  const data = board.data;
  const isToday = date === todayInVietnam();
  const toggleTable = (id) => setSelected((current) => current.includes(id)
    ? current.filter((value) => value !== id) : [...current, id]);

  return <div className="stack">
    <div className="section-heading board-toolbar">
      <div>
        <h2>Live board</h2>
        <p className="muted">
          <span className={connected ? 'dot live' : 'dot'} aria-hidden="true" />
          {connected ? 'Live updates on' : 'Live updates offline · refreshing every 30 seconds'}
          {lastEvent?.type && <> · Last change: {lastEvent.type.replaceAll('_', ' ').toLowerCase()}</>}
        </p>
      </div>
      <div className="actions">
        <label className="inline">Date<input type="date" value={date} onChange={(event) => setDate(event.target.value)} /></label>
        <button type="button" className="secondary" onClick={refresh}>Refresh</button>
      </div>
    </div>
    {board.error && <p role="alert" className="error">{board.error}</p>}
    {!data && !board.error && <p role="status">Loading the board…</p>}
    {data && <>
      <Summary summary={data.summary} />
      <div className="board-layout">
        <div className="stack">
          <FloorPlan tables={data.tables} selected={selected} onToggle={toggleTable} />
          <ReservationList endpoint={endpoint} reservations={data.reservations} selected={selected}
            onChanged={refresh} onSuggestions={setSuggestions} />
        </div>
        <aside className="stack">
          {isToday && <WalkInForm endpoint={endpoint} tables={data.tables} selected={selected}
            entry={seatingEntry} onClearEntry={() => setSeatingEntry(null)}
            onDone={() => { setSelected([]); setSeatingEntry(null); refresh(); }} />}
          {isToday && <QrCheckIn endpoint={endpoint} onDone={refresh} />}
          {suggestions && <section className="panel stack">
            <h3>Suggested from the waitlist</h3>
            <p className="muted">{suggestions.freedCapacity} seats were freed.</p>
            {suggestions.candidates.length === 0 ? <p>No waiting party fits these seats.</p>
              : <ul className="rows">{suggestions.candidates.map((candidate) => <li key={candidate.id}>
                <div><strong>{candidate.queueNumber} · {candidate.contactName}</strong><p>{candidate.guestCount} guests</p></div>
                <button className="secondary" onClick={() => setSeatingEntry(candidate)}>Seat</button>
              </li>)}</ul>}
            <div><button className="plain" onClick={() => setSuggestions(null)}>Dismiss</button></div>
          </section>}
          <Waitlist endpoint={endpoint} entries={data.activeWaitlist} onChanged={refresh}
            onSeat={(entry) => setSeatingEntry(entry)} />
        </aside>
      </div>
    </>}
  </div>;
}

// keeps showing the previous board while the next one loads, so the screen does not flicker on every event
function useLatest(path, revision) {
  const result = useCatalog(path, revision);
  const [last, setLast] = useState({});
  useEffect(() => {
    if (result.data || result.error) setLast(result);
  }, [result]);
  return result.data || result.error ? result : last;
}

function Summary({ summary }) {
  const tiles = [
    ['Free tables', summary.availableTables + ' / ' + summary.totalTables],
    ['Occupied', summary.occupiedTables],
    ['Overstay', summary.overstayTables],
    ['Awaiting approval', summary.pendingApprovalCount],
    ['Confirmed', summary.confirmedCount],
    ['Seated', summary.checkedInCount],
    ['Waitlist', summary.waitingWaitlistCount],
  ];
  return <dl className="summary">{tiles.map(([label, value]) => <div key={label} className="tile">
    <dt>{label}</dt><dd>{value}</dd>
  </div>)}</dl>;
}

function FloorPlan({ tables, selected, onToggle }) {
  const active = tables.filter((table) => table.isActive);
  const positions = new Set(active.map((table) => table.posX + ':' + table.posY));
  // use the saved coordinates only when every table has its own cell; otherwise group by area
  const useGrid = active.length > 0 && positions.size === active.length;
  // skip empty leading rows and columns so the room fits the board panel
  const minX = Math.min(...active.map((table) => table.posX));
  const minY = Math.min(...active.map((table) => table.posY));
  const gridColumns = Math.max(...active.map((table) => table.posX - minX + 1));
  const tile = (table) => <button key={table.tableId} type="button"
    className={'table-tile ' + table.currentStatus.toLowerCase() + (selected.includes(table.tableId) ? ' selected' : '')}
    aria-pressed={selected.includes(table.tableId)} disabled={!table.isActive}
    style={useGrid ? { gridColumn: table.posX - minX + 1, gridRow: table.posY - minY + 1 } : undefined}
    onClick={() => onToggle(table.tableId)}>
    <strong>{table.tableCode}</strong>
    <span>{table.capacity} seats{table.isCombinable ? ' · combinable' : ''}</span>
    <span>{tableStatus[table.currentStatus] ?? table.currentStatus}</span>
    {table.currentBookingCode && <small>{table.currentBookingCode} · {table.currentGuestCount} guests
      {table.currentEndsAt && <> · until {clock(table.currentEndsAt)}</>}</small>}
  </button>;

  const areas = [...new Set(tables.map((table) => table.areaName))];
  return <section className="panel stack">
    <div className="section-heading"><h3>Floor plan</h3>
      <p className="muted">Select tables to seat a walk-in or move a party.{selected.length > 0 && ` ${selected.length} selected.`}</p></div>
    {tables.length === 0 && <p>No tables yet. Add them under Opening hours and tables.</p>}
    {useGrid ? <div className="layout-scroll"><div className="floor-grid" style={{ gridTemplateColumns:
      `repeat(${gridColumns}, minmax(78px, 1fr))` }}>{active.map(tile)}</div></div>
      : areas.map((area) => <div key={area} className="stack">
        <h4>{area}</h4>
        <div className="floor-flow">{tables.filter((table) => table.areaName === area).map(tile)}</div>
      </div>)}
    <ul className="legend">{Object.entries(tableStatus).map(([key, label]) =>
      <li key={key}><span className={'swatch ' + key.toLowerCase()} />{label}</li>)}</ul>
  </section>;
}

const reasonActions = { reject: 'Reason for rejecting', cancel: 'Reason for cancelling' };

function ReservationList({ endpoint, reservations, selected, onChanged, onSuggestions }) {
  const [state, run] = useAction();
  const [filter, setFilter] = useState('ACTIVE');
  const [reasonFor, setReasonFor] = useState(null);
  const active = ['PENDING_PAYMENT', 'PENDING_APPROVAL', 'CONFIRMED', 'CHECKED_IN'];
  const shown = reservations.filter((reservation) => filter === 'ALL' || active.includes(reservation.status));

  const act = (reservation, action, body, message) => run(async () => {
    const result = payload(await api.post(endpoint + '/reservations/' + reservation.id + '/' + action, body));
    if (action === 'complete') {
      onSuggestions({ freedCapacity: result.freedCapacity, candidates: result.suggestedWaitlistCandidates || [] });
    }
    if (action === 'extend' && result.hasOverlapConflict) {
      return 'Extended, but it now overlaps ' + result.conflictingReservations.map((r) => r.bookingCode).join(', ') + '. Move one of the parties.';
    }
    setReasonFor(null);
    onChanged();
    return message;
  }, (text) => text);

  function submitReason(event, reservation) {
    event.preventDefault();
    const { reason } = formValues(event.currentTarget);
    act(reservation, reasonFor.action, { reason }, reasonFor.action === 'reject' ? 'Booking rejected.' : 'Booking cancelled.');
  }

  return <section className="panel stack">
    <div className="section-heading"><h3>Bookings</h3>
      <label className="inline">Show<select value={filter} onChange={(event) => setFilter(event.target.value)}>
        <option value="ACTIVE">Upcoming and seated</option><option value="ALL">All of the day</option>
      </select></label></div>
    <Status state={state} />
    {shown.length === 0 && <p className="muted">No bookings to show.</p>}
    <ul className="rows booking-rows">{shown.map((reservation) => <li key={reservation.id}>
      <div>
        <strong>{clock(reservation.startsAt)}–{clock(reservation.endsAt)} · {reservation.contactName || 'Guest'} · {reservation.guestCount} guests</strong>
        <p>{reservation.bookingCode} · {reservation.source === 'WALK_IN' ? 'Walk-in' : 'Online'} ·{' '}
          <span className={'badge ' + reservation.status.toLowerCase()}>{reservationStatus[reservation.status] ?? reservation.status}</span>
          {reservation.overstay && <span className="badge overstay">Overstay</span>}
          {reservation.hasOverstayConflict && <span className="badge overstay">Table still occupied</span>}</p>
        <p>Tables: {reservation.assignedTables.map((table) => table.tableCode).join(', ') || '–'}
          {reservation.contactPhone && <> · {reservation.contactPhone}</>}</p>
        {reservation.note && <p>Guest note: {reservation.note}</p>}
        {reasonFor?.id === reservation.id && <form className="actions" onSubmit={(event) => submitReason(event, reservation)}>
          <label className="inline grow">{reasonActions[reasonFor.action]}<input name="reason" required maxLength={500} autoFocus /></label>
          <button disabled={state.working}>Confirm</button>
          <button type="button" className="plain" onClick={() => setReasonFor(null)}>Back</button>
        </form>}
      </div>
      <div className="actions">
        {reservation.status === 'PENDING_APPROVAL' && <>
          <button disabled={state.working} onClick={() => act(reservation, 'approve', {}, 'Booking approved.')}>Approve</button>
          <button className="secondary" onClick={() => setReasonFor({ id: reservation.id, action: 'reject' })}>Reject</button>
        </>}
        {reservation.status === 'CONFIRMED' && <>
          <button disabled={state.working} onClick={() => act(reservation, 'check-in', {}, 'Guest checked in.')}>Check in</button>
          <button className="secondary" disabled={state.working} onClick={() => act(reservation, 'no-show', {}, 'Marked as no-show.')}>No-show</button>
          <button className="plain" onClick={() => setReasonFor({ id: reservation.id, action: 'cancel' })}>Cancel</button>
        </>}
        {reservation.status === 'CHECKED_IN' && <>
          <button className="secondary" disabled={state.working}
            onClick={() => act(reservation, 'extend', { extraMinutes: 30, reason: 'Extended at the table' }, 'Extended by 30 minutes.')}>+30 min</button>
          <button className="secondary" disabled={state.working || selected.length === 0}
            title={selected.length === 0 ? 'Select the new tables on the floor plan first' : undefined}
            onClick={() => act(reservation, 'reassign-tables', { tableIds: selected, reason: 'Moved by staff' }, 'Party moved.')}>
            Move to selected</button>
          <button disabled={state.working} onClick={() => act(reservation, 'complete', {}, 'Table freed.')}>Complete</button>
        </>}
      </div>
    </li>)}</ul>
  </section>;
}

function WalkInForm({ endpoint, tables, selected, entry, onClearEntry, onDone }) {
  const [state, run] = useAction();
  const [formKey, setFormKey] = useState(0);
  const seats = tables.filter((table) => selected.includes(table.tableId)).reduce((sum, table) => sum + table.capacity, 0);

  function submit(event) {
    event.preventDefault();
    const values = formValues(event.currentTarget);
    run(async () => {
      await api.post(endpoint + '/reservations/walk-ins', {
        tableIds: selected, guestCount: Number(values.guestCount),
        contactName: values.contactName || null, contactPhone: values.contactPhone || null,
        note: values.note || null, waitlistEntryId: entry?.id ?? null,
      });
      setFormKey((value) => value + 1);
      onDone();
    }, entry ? `${entry.queueNumber} seated.` : 'Walk-in seated.');
  }

  return <form key={formKey + ':' + (entry?.id ?? '')} className="panel stack" onSubmit={submit}>
    <h3>{entry ? `Seat ${entry.queueNumber} from the waitlist` : 'Seat a walk-in'}</h3>
    <p className="muted">{selected.length === 0 ? 'Select one or more free tables on the floor plan.'
      : `${selected.length} table(s) selected · ${seats} seats`}</p>
    <div className="form-grid">
      <label>Guests<input name="guestCount" type="number" min="1" required defaultValue={entry?.guestCount ?? 2} /></label>
      <label>Name<input name="contactName" maxLength={150} defaultValue={entry?.contactName ?? ''} /></label>
      <label>Phone<input name="contactPhone" type="tel" maxLength={20} defaultValue={entry?.contactPhone ?? ''} /></label>
      <label>Note<input name="note" maxLength={255} /></label>
    </div>
    <Status state={state} />
    <div className="actions">
      <button disabled={state.working || selected.length === 0}>{state.working ? 'Seating…' : 'Seat now'}</button>
      {entry && <button type="button" className="plain" onClick={onClearEntry}>Not this party</button>}
    </div>
  </form>;
}

function QrCheckIn({ endpoint, onDone }) {
  const [state, run] = useAction();
  const [scanning, setScanning] = useState(false);
  const [code, setCode] = useState('');
  const video = useRef(null);
  const canScan = typeof window !== 'undefined' && 'BarcodeDetector' in window && navigator.mediaDevices?.getUserMedia;

  const checkIn = useCallback((qrToken) => run(async () => {
    const reservation = payload(await api.post(endpoint + '/reservations/check-in-by-qr', { qrToken: qrToken.trim() }));
    setCode('');
    onDone();
    return `${reservation.bookingCode} · ${reservation.contactName || 'Guest'} checked in.`;
  }, (text) => text), [endpoint, onDone, run]);

  useEffect(() => {
    if (!scanning) return undefined;
    let stream;
    let timer;
    let stopped = false;
    const detector = new window.BarcodeDetector({ formats: ['qr_code'] });
    navigator.mediaDevices.getUserMedia({ video: { facingMode: 'environment' } }).then((media) => {
      stream = media;
      if (stopped || !video.current) return;
      video.current.srcObject = media;
      video.current.play();
      timer = setInterval(async () => {
        if (!video.current || video.current.readyState < 2) return;
        const [found] = await detector.detect(video.current).catch(() => []);
        if (found?.rawValue) {
          setScanning(false);
          checkIn(found.rawValue);
        }
      }, 400);
    }).catch(() => { setScanning(false); });
    return () => {
      stopped = true;
      clearInterval(timer);
      stream?.getTracks().forEach((track) => track.stop());
    };
  }, [scanning, checkIn]);

  return <form className="panel stack" onSubmit={(event) => { event.preventDefault(); checkIn(code); }}>
    <h3>QR check-in</h3>
    <label>Booking QR code<input value={code} onChange={(event) => setCode(event.target.value)} required
      placeholder="Scan or paste the code" /></label>
    {scanning && <video ref={video} className="scanner" muted playsInline />}
    <Status state={state} />
    <div className="actions">
      <button disabled={state.working}>Check in</button>
      {canScan && <button type="button" className="secondary" onClick={() => setScanning((value) => !value)}>
        {scanning ? 'Stop camera' : 'Scan with camera'}</button>}
    </div>
  </form>;
}

// E23: a called party that has not come to the counter within 10 minutes can be skipped
const CALLED_TIMEOUT_MS = 10 * 60 * 1000;

function Waitlist({ endpoint, entries, onChanged, onSeat }) {
  const [state, run] = useAction();
  const [formKey, setFormKey] = useState(0);
  const [now, setNow] = useState(() => Date.now());
  const base = endpoint + '/waitlist';

  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 30000);
    return () => clearInterval(timer);
  }, []);

  function add(event) {
    event.preventDefault();
    const values = formValues(event.currentTarget);
    run(async () => {
      const entry = payload(await api.post(base, { ...values, guestCount: Number(values.guestCount), note: values.note || null }));
      setFormKey((value) => value + 1);
      onChanged();
      return `Added as ${entry.queueNumber}.`;
    }, (text) => text);
  }

  const act = (entry, action, message) => run(async () => {
    await api.post(base + '/' + entry.id + '/' + action);
    onChanged();
  }, message);

  return <section className="panel stack">
    <h3>Waitlist</h3>
    <Status state={state} />
    {entries.length === 0 ? <p className="muted">Nobody is waiting.</p>
      : <ul className="rows waitlist-rows">{entries.map((entry) => <li key={entry.id}>
        <div><strong>{entry.queueNumber} · {entry.contactName} · {entry.guestCount} guests</strong>
          <p>{waitlistStatus[entry.status] ?? entry.status} since {clock(entry.calledAt || entry.createdAt)} · {entry.contactPhone}
            {entry.status === 'CALLED' && entry.calledAt && now - new Date(entry.calledAt).getTime() > CALLED_TIMEOUT_MS
              && <> <span className="badge overstay">No show for 10+ min · skip?</span></>}</p>
          {entry.note && <p>{entry.note}</p>}</div>
        <div className="actions">
          {entry.status === 'WAITING' && <button className="secondary" disabled={state.working}
            onClick={() => act(entry, 'call', `${entry.queueNumber} called.`)}>Call</button>}
          <button disabled={state.working} onClick={() => onSeat(entry)}>Seat</button>
          <button className="plain" disabled={state.working} onClick={() => act(entry, 'skip', `${entry.queueNumber} skipped.`)}>Skip</button>
        </div>
      </li>)}</ul>}
    <form key={formKey} className="stack" onSubmit={add}>
      <h4>Add a party</h4>
      <div className="form-grid">
        <label>Name<input name="contactName" required maxLength={150} /></label>
        <label>Phone<input name="contactPhone" type="tel" required maxLength={20} /></label>
        <label>Guests<input name="guestCount" type="number" min="1" required defaultValue={2} /></label>
        <label>Note<input name="note" maxLength={255} /></label>
      </div>
      <div><button className="secondary" disabled={state.working}>Add to waitlist</button></div>
    </form>
  </section>;
}

// ---------------------------------------------------------------- special schedules

export function SpecialSchedules({ endpoint }) {
  const [revision, setRevision] = useState(0);
  const [editing, setEditing] = useState(null);
  const [closed, setClosed] = useState(true);
  const [date, setDate] = useState('');
  const [impact, setImpact] = useState(null);
  const [confirmCancel, setConfirmCancel] = useState(false);
  const [state, run] = useAction();
  const schedules = useCatalog(endpoint + '/special-schedules', revision);

  function edit(schedule) {
    setEditing(schedule);
    setClosed(schedule ? schedule.isClosed : true);
    setDate(schedule?.specificDate ?? '');
    setConfirmCancel(false);
  }

  // E05: before closing a date, show which bookings would be cancelled and refunded.
  useEffect(() => {
    setImpact(null);
    setConfirmCancel(false);
    if (!closed || !date) return undefined;
    let active = true;
    api.get(endpoint + '/special-schedules/impact', { params: { date } })
      .then((response) => { if (active) setImpact(payload(response)); })
      .catch((failure) => { if (active) setImpact({ error: errorMessage(failure) }); });
    return () => { active = false; };
  }, [endpoint, closed, date, revision]);

  const affected = impact?.reservationCount ?? 0;
  const blocked = closed && affected > 0 && !confirmCancel;

  function save(event) {
    event.preventDefault();
    const form = event.currentTarget;
    const values = formValues(form);
    const data = new FormData(form);
    run(async () => {
      await api.put(endpoint + '/special-schedules', {
        specificDate: values.specificDate, isClosed: closed,
        opensAt: closed ? null : values.opensAt, closesAt: closed ? null : values.closesAt,
        forceDeposit: data.has('forceDeposit'),
        depositOverridePerGuest: values.depositOverridePerGuest ? Number(values.depositOverridePerGuest) : null,
        note: values.note || null,
        cancelAffectedReservations: closed && confirmCancel,
      });
      edit(null);
      setRevision((value) => value + 1);
    }, closed && confirmCancel && affected > 0
      ? `Special day saved. ${affected} booking${affected === 1 ? '' : 's'} cancelled and guests notified.`
      : 'Special day saved.');
  }

  return <section className="panel stack">
    <h2>Holidays and special days</h2>
    <p className="muted">Close for a holiday, open with special hours, or require a deposit on busy dates.
      Existing confirmed bookings on that date are checked before closing.</p>
    {schedules.error && <p role="alert" className="error">{schedules.error}</p>}
    {schedules.data?.length === 0 && <p>No upcoming special days.</p>}
    {schedules.data?.length > 0 && <ul className="rows editor-rows">{schedules.data.map((schedule) => <li key={schedule.id}>
      <div><strong>{schedule.specificDate} · {schedule.isClosed ? 'Closed'
        : `${schedule.opensAt?.slice(0, 5)} – ${schedule.closesAt?.slice(0, 5)}`}</strong>
        <p>{[schedule.note, schedule.forceDeposit && 'Deposit required',
          schedule.depositOverridePerGuest && `${schedule.depositOverridePerGuest.toLocaleString('vi-VN')} ₫ per guest`]
          .filter(Boolean).join(' · ') || '–'}</p></div>
      <button className="secondary" onClick={() => edit(schedule)}>Edit</button>
    </li>)}</ul>}
    <form key={editing?.id ?? 'new'} className="stack" onSubmit={save}>
      <h3>{editing ? 'Edit ' + editing.specificDate : 'Add a special day'}</h3>
      <div className="form-grid">
        <label>Date<input name="specificDate" type="date" required min={todayInVietnam()}
          value={date} onChange={(event) => setDate(event.target.value)} readOnly={Boolean(editing)} /></label>
        <label className="checkbox"><input type="checkbox" checked={closed} onChange={(event) => setClosed(event.target.checked)} />
          Closed all day</label>
        {!closed && <>
          <label>Opens at<input name="opensAt" type="time" required defaultValue={editing?.opensAt?.slice(0, 5) ?? ''} /></label>
          <label>Closes at<input name="closesAt" type="time" required defaultValue={editing?.closesAt?.slice(0, 5) ?? ''} /></label>
          <label className="checkbox"><input name="forceDeposit" type="checkbox" defaultChecked={editing?.forceDeposit} />
            Require a deposit for every booking</label>
          <label>Deposit per guest (VND)<input name="depositOverridePerGuest" type="number" min="0"
            defaultValue={editing?.depositOverridePerGuest ?? ''} /></label>
        </>}
        <label className="span-all">Note shown to guests<input name="note" maxLength={255} defaultValue={editing?.note ?? ''}
          placeholder="e.g. Closed for Tết" /></label>
      </div>
      {closed && date && <ClosureImpact impact={impact} confirmed={confirmCancel} onConfirm={setConfirmCancel} />}
      <Status state={state} />
      <div className="actions">
        <button disabled={state.working || blocked}>{editing ? 'Save changes' : 'Add special day'}</button>
        {editing && <button type="button" className="secondary" onClick={() => edit(null)}>Cancel</button>}
      </div>
    </form>
  </section>;
}

function ClosureImpact({ impact, confirmed, onConfirm }) {
  if (!impact) return <p className="muted">Checking bookings on this date…</p>;
  if (impact.error) return <p role="alert" className="error">{impact.error}</p>;
  if (impact.reservationCount === 0) return <p className="muted">No active bookings on this date.</p>;
  return <div className="closure-impact stack" role="region" aria-label="Bookings affected by this closure">
    <p><strong>{impact.reservationCount} booking{impact.reservationCount === 1 ? '' : 's'} on {impact.specificDate}</strong>
      {impact.totalDeposit > 0 && <> · {impact.totalDeposit.toLocaleString('vi-VN')} ₫ in deposits to refund</>}</p>
    <ul className="rows compact">{impact.reservations.map((reservation) => <li key={reservation.id}>
      <span>{clock(reservation.startsAt)} · {reservation.bookingCode} · {reservation.contactName}</span>
      <span className="muted">{reservation.guestCount} guests · {reservationStatus[reservation.status] ?? reservation.status}
        {reservation.depositRequiredAmount > 0 && ` · ${reservation.depositRequiredAmount.toLocaleString('vi-VN')} ₫`}</span>
    </li>)}</ul>
    <label className="checkbox"><input type="checkbox" checked={confirmed} onChange={(event) => onConfirm(event.target.checked)} />
      Cancel these bookings, refund deposits in full and send guests an apology</label>
  </div>;
}

// ---------------------------------------------------------------- floor plan editor

const layoutKey = (x, y) => x + ':' + y;

// Keep saved coordinates; tables sharing a cell (e.g. never placed) go to the next free cell.
function arrangeTables(tables) {
  const taken = new Set();
  const placed = {};
  const pending = [];
  for (const table of [...tables].sort((a, b) => a.id - b.id)) {
    const key = layoutKey(table.posX, table.posY);
    if (taken.has(key)) pending.push(table);
    else { taken.add(key); placed[table.id] = { x: table.posX, y: table.posY }; }
  }
  const columns = Math.max(8, ...Object.values(placed).map((cell) => cell.x + 1));
  let index = 0;
  for (const table of pending) {
    while (taken.has(layoutKey(index % columns, Math.floor(index / columns)))) index += 1;
    const cell = { x: index % columns, y: Math.floor(index / columns) };
    taken.add(layoutKey(cell.x, cell.y));
    placed[table.id] = cell;
  }
  return placed;
}

export function FloorPlanEditor({ endpoint, tables, onSaved }) {
  const [layout, setLayout] = useState(() => arrangeTables(tables));
  const [picked, setPicked] = useState(null);
  const [dragging, setDragging] = useState(null);
  const [state, run] = useAction();
  useEffect(() => { setLayout(arrangeTables(tables)); setPicked(null); }, [tables]);

  const cells = Object.values(layout);
  const columns = Math.max(8, ...cells.map((cell) => cell.x + 1));
  const rows = Math.max(4, ...cells.map((cell) => cell.y + 2)); // always one spare row to drag into
  const occupant = new Map(Object.entries(layout).map(([id, cell]) => [layoutKey(cell.x, cell.y), Number(id)]));
  const changed = tables.filter((table) => layout[table.id]
    && (layout[table.id].x !== table.posX || layout[table.id].y !== table.posY));

  function move(id, x, y) {
    if (x < 0 || y < 0 || x >= columns + 1) return;
    setLayout((current) => {
      const from = current[id];
      const other = Object.keys(current).find((key) => Number(key) !== id && current[key].x === x && current[key].y === y);
      const next = { ...current, [id]: { x, y } };
      if (other) next[other] = from; // dropping onto a table swaps the two
      return next;
    });
  }

  function onKey(event, id) {
    const steps = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };
    if (event.key === 'Escape') { setPicked(null); return; }
    if (!steps[event.key]) return;
    event.preventDefault();
    const [dx, dy] = steps[event.key];
    move(id, layout[id].x + dx, layout[id].y + dy);
  }

  function save() {
    run(async () => {
      for (const table of changed) {
        await api.put(endpoint + '/tables/' + table.id, {
          areaName: table.areaName, tableCode: table.tableCode, minPartySize: table.minPartySize,
          capacity: table.capacity, isCombinable: table.isCombinable, isActive: table.isActive,
          posX: layout[table.id].x, posY: layout[table.id].y,
        });
      }
      onSaved?.();
    }, `Floor plan saved (${changed.length} table${changed.length === 1 ? '' : 's'} moved).`);
  }

  if (tables.length === 0) return null;
  const drop = (x, y) => (event) => {
    event.preventDefault();
    const id = Number(event.dataTransfer.getData('text/plain')) || dragging;
    if (id) move(id, x, y);
    setDragging(null);
  };

  return <section className="panel stack">
    <div className="section-heading"><h2>Floor plan layout</h2>
      <p className="muted">Drag tables to match the room. On a touch screen, tap a table and then tap a cell;
        with a keyboard, focus a table and use the arrow keys. Dropping onto another table swaps them.</p></div>
    <div className="layout-scroll">
      <div className="layout-grid" style={{ gridTemplateColumns: `repeat(${columns}, minmax(84px, 1fr))` }}>
        {Array.from({ length: rows * columns }, (_, index) => {
          const x = index % columns;
          const y = Math.floor(index / columns);
          return <div key={'cell' + index} className={'layout-cell' + (picked && !occupant.has(layoutKey(x, y)) ? ' target' : '')}
            style={{ gridColumn: x + 1, gridRow: y + 1 }} onDragOver={(event) => event.preventDefault()} onDrop={drop(x, y)}
            onClick={() => { if (picked) { move(picked, x, y); setPicked(null); } }} />;
        })}
        {tables.map((table) => {
          const cell = layout[table.id];
          if (!cell) return null;
          const moved = cell.x !== table.posX || cell.y !== table.posY;
          return <button key={table.id} type="button" draggable
            className={'layout-tile' + (table.isActive ? '' : ' inactive') + (picked === table.id ? ' picked' : '') + (moved ? ' moved' : '')}
            style={{ gridColumn: cell.x + 1, gridRow: cell.y + 1 }}
            aria-label={`${table.tableCode}, ${table.areaName}, column ${cell.x + 1}, row ${cell.y + 1}`}
            aria-pressed={picked === table.id}
            onDragStart={(event) => { event.dataTransfer.setData('text/plain', String(table.id)); setDragging(table.id); }}
            onDragEnd={() => setDragging(null)} onDragOver={(event) => event.preventDefault()} onDrop={drop(cell.x, cell.y)}
            onClick={() => {
              if (picked && picked !== table.id) { move(picked, cell.x, cell.y); setPicked(null); }
              else setPicked(picked === table.id ? null : table.id);
            }}
            onKeyDown={(event) => onKey(event, table.id)}>
            <strong>{table.tableCode}</strong>
            <span>{table.capacity} seats</span>
            <small>{table.areaName}{table.isActive ? '' : ' · inactive'}</small>
          </button>;
        })}
      </div>
    </div>
    <Status state={state} />
    <div className="actions">
      <button type="button" disabled={state.working || changed.length === 0} onClick={save}>
        Save layout{changed.length > 0 && ` (${changed.length})`}</button>
      <button type="button" className="secondary" disabled={state.working || changed.length === 0}
        onClick={() => { setLayout(Object.fromEntries(tables.map((table) => [table.id, { x: table.posX, y: table.posY }]))); setPicked(null); }}>
        Discard changes</button>
    </div>
  </section>;
}

// ---------------------------------------------------------------- staff

const roles = { OWNER: 'Owner', STAFF: 'Staff' };
const memberStatus = { ACTIVE: 'Active', INACTIVE: 'Inactive' };
const invitationStatus = { PENDING: 'Pending', ACCEPTED: 'Accepted', EXPIRED: 'Expired', REVOKED: 'Revoked' };

export function StaffManagement({ endpoint }) {
  const session = useSyncExternalStore(subscribeSession, getSession);
  const [revision, setRevision] = useState(0);
  const [state, run] = useAction();
  const [formKey, setFormKey] = useState(0);
  const members = useCatalog(endpoint + '/members', revision);
  const invitations = useCatalog(endpoint + '/invitations', revision);
  const refresh = () => setRevision((value) => value + 1);

  const update = (member, changes, message) => run(async () => {
    await api.put(endpoint + '/members/' + member.id, { memberRole: member.memberRole, status: member.status, ...changes });
    refresh();
  }, message);

  function invite(event) {
    event.preventDefault();
    const values = formValues(event.currentTarget);
    run(async () => {
      await api.post(endpoint + '/invitations', values);
      setFormKey((value) => value + 1);
      refresh();
    }, `Invitation sent to ${values.email}.`);
  }

  return <div className="stack">
    <section className="panel stack">
      <h2>Team</h2>
      <Status state={state} />
      {members.error && <p role="alert" className="error">{members.error}</p>}
      <ul className="rows editor-rows">{members.data?.map((member) => {
        const self = session?.email && member.email === session.email;
        return <li key={member.id}>
          <div><strong>{member.fullName || 'User #' + member.userId}{self && ' (you)'}</strong>
            <p>{member.email} · {roles[member.memberRole]} · {memberStatus[member.status] ?? member.status}</p></div>
          {!self && <div className="actions">
            <button className="secondary" disabled={state.working}
              onClick={() => update(member, { memberRole: member.memberRole === 'OWNER' ? 'STAFF' : 'OWNER' }, 'Role updated.')}>
              Make {member.memberRole === 'OWNER' ? 'staff' : 'owner'}</button>
            <button className="plain" disabled={state.working}
              onClick={() => update(member, { status: member.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE' }, 'Access updated.')}>
              {member.status === 'ACTIVE' ? 'Remove access' : 'Restore access'}</button>
          </div>}
        </li>;
      })}</ul>
    </section>
    <section className="panel stack">
      <h2>Invite a team member</h2>
      <p className="muted">They receive an email link that is valid for 48 hours and must sign in with the invited address to accept.</p>
      <form key={formKey} className="form-grid" onSubmit={invite}>
        <label>Email<input name="email" type="email" required maxLength={255} /></label>
        <label>Role<select name="invitedRole" defaultValue="STAFF">
          {Object.entries(roles).map(([key, label]) => <option key={key} value={key}>{label}</option>)}</select></label>
        <div><button disabled={state.working}>Send invitation</button></div>
      </form>
      {invitations.data?.length > 0 && <>
        <h3>Invitations</h3>
        <ul className="rows">{invitations.data.map((invitation) => <li key={invitation.id}>
          <div><strong>{invitation.email}</strong>
            <p>{roles[invitation.invitedRole]} · expires {new Date(invitation.expiresAt).toLocaleString('en-GB')}</p></div>
          <span>{invitationStatus[invitation.status] ?? invitation.status}</span>
        </li>)}</ul>
      </>}
    </section>
  </div>;
}

// ---------------------------------------------------------------- accept invitation page

export function AcceptInvitation() {
  const { token } = useParams();
  const location = useLocation();
  const session = useSyncExternalStore(subscribeSession, getSession);
  const [state, run] = useAction();
  const [member, setMember] = useState(null);

  if (session === undefined) return <p className="container page" role="status">Checking your session…</p>;
  if (session === null) return <Navigate replace to="/login" state={{ returnTo: location.pathname }} />;

  const accept = () => run(async () => {
    setMember(payload(await api.post('/invitations/' + encodeURIComponent(token) + '/accept')));
  }, 'Invitation accepted.');

  return <section className="container page narrow stack">
    <h1>Join a restaurant team</h1>
    {member ? <>
      <p role="status">You are now {member.memberRole === 'OWNER' ? 'an owner' : 'a staff member'} of this restaurant.</p>
      <Link className="button" to={'/management/' + member.restaurantId}>Open the restaurant</Link>
    </> : <>
      <p>You are signed in as <strong>{session.email}</strong>. The invitation only works for the address it was sent to.</p>
      <Status state={state} />
      <div><button disabled={state.working} onClick={accept}>{state.working ? 'Accepting…' : 'Accept invitation'}</button></div>
    </>}
  </section>;
}
