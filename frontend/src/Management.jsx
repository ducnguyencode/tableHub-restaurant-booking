import { useRef, useState, useSyncExternalStore } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { api, errorMessage, getSession, payload, subscribeSession } from './api';
import { money, offerLabel, useCatalog, weekdays } from './catalog';
import RestaurantMap from './RestaurantMap';
import { FloorPlanEditor, LiveBoard, SpecialSchedules, StaffManagement } from './Operations';

const statusNames = {
  PENDING_APPROVAL: 'Pending approval', ACTIVE: 'Active', REJECTED: 'Rejected', SUSPENDED: 'Suspended',
  AVAILABLE: 'Available', OUT_OF_STOCK: 'Sold out', HIDDEN: 'Hidden',
};
const imageTypes = { COVER: 'Cover photo', SPACE: 'Dining area', MENU: 'Menu', FOOD: 'Dishes' };
const offerTypes = { DISCOUNT_PERCENT: 'Percentage discount', DISCOUNT_FIXED: 'Fixed discount', FREE_ITEM: 'Complimentary dish' };

function Feedback({ result }) {
  if (result.loading) return <p role="status">Loading…</p>;
  if (result.error) return <p role="alert" className="error">{result.error}{result.status === 401 &&
    <> <Link to="/login">Sign in</Link></>}</p>;
  return null;
}

function Fields({ fields, initial = {} }) {
  return <div className="form-grid">{fields.map(({ name, label, type = 'text', options, ...attributes }) => {
    const value = initial[name] ?? '';
    if (options) return <label key={name}>{label}<select name={name} defaultValue={String(value)} required={attributes.required}>
      {Object.entries(options).map(([key, title]) => <option key={key} value={key}>{title}</option>)}
    </select></label>;
    if (type === 'checkbox') return <label key={name} className="checkbox"><input name={name} type="checkbox"
      defaultChecked={Boolean(value)} />{label}</label>;
    const props = { name, defaultValue: value, ...attributes };
    return <label key={name} className={type === 'textarea' ? 'span-all' : undefined}>{label}
      {type === 'textarea' ? <textarea rows="3" {...props} /> : <input type={type} {...props} />}
    </label>;
  })}</div>;
}

function readForm(form, fields) {
  const data = new FormData(form);
  return Object.fromEntries(fields.map(({ name, type }) => {
    const value = data.get(name);
    if (type === 'checkbox') return [name, data.has(name)];
    if (type === 'number') return [name, value === '' ? null : Number(value)];
    return [name, value === '' ? null : value];
  }));
}

function RecordEditor({ title, singular, records, fields, defaults, endpoint, describe, onSaved, deactivation, format, additional, editable = true }) {
  const [editing, setEditing] = useState(null);
  const [working, setWorking] = useState(false);
  const [error, setError] = useState('');
  const [formKey, setFormKey] = useState(0);
  const current = records.find((record) => record.id === editing);

  async function save(event) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = readForm(form, fields);
    setWorking(true);
    setError('');
    try {
      const body = format ? format(data, form, current) : data;
      if (current) await api.put(endpoint + '/' + current.id, body);
      else await api.post(endpoint, body);
      setEditing(null);
      setFormKey((value) => value + 1);
      onSaved();
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setWorking(false);
    }
  }

  async function deactivate(record) {
    setWorking(true);
    setError('');
    try {
      await api.delete(endpoint + '/' + record.id);
      if (editing === record.id) setEditing(null);
      onSaved();
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setWorking(false);
    }
  }

  return <section className="panel stack">
    <h2>{title}</h2>
    {records.length > 0 && <ul className="rows editor-rows">{records.map((record) => <li key={record.id}>
      <div>{describe(record)}</div>
      <div className="actions">
        {editable && <button className="secondary" disabled={working}
          onClick={() => { setEditing(record.id); setError(''); }}>Edit</button>}
        {deactivation && !deactivation.disabled?.(record) && <button className="plain" disabled={working}
          onClick={() => deactivate(record)}>{deactivation.label}</button>}
      </div>
    </li>)}</ul>}
    <form className="stack" key={current?.id ?? 'new-' + formKey} onSubmit={save}>
      <h3>{current ? 'Edit ' : 'Add '}{singular}</h3>
      <Fields fields={fields} initial={current ?? defaults} />
      {additional?.(current)}
      {error && <p role="alert" className="error">{error}</p>}
      <div className="actions">
        <button disabled={working}>{working ? 'Saving…' : current ? 'Save changes' : 'Add ' + singular}</button>
        {current && <button type="button" className="secondary" onClick={() => setEditing(null)}>Cancel</button>}
      </div>
    </form>
  </section>;
}

function text(name, label, maxLength, required = false) { return { name, label, maxLength, required }; }
function number(name, label, min = 0, required = false, max) { return { name, label, type: 'number', min, max, required }; }
function select(name, label, options, required = false) { return { name, label, options, required }; }
function check(name, label) { return { name, label, type: 'checkbox' }; }

const brandFields = [
  text('name', 'Brand name', 200, true), text('slug', 'Brand URL slug', 200, true),
  { ...text('logoUrl', 'Logo URL', 2048), type: 'url' }, { ...text('description', 'Description', 16000), type: 'textarea' },
];

const shiftFields = [
  select('dayOfWeek', 'Day', Object.fromEntries(weekdays.map((day, index) => [index + 1, day])), true),
  text('shiftName', 'Shift name', 100, true),
  { name: 'opensAt', label: 'Opens at', type: 'time', required: true },
  { name: 'closesAt', label: 'Closes at', type: 'time', required: true },
];
const diningTableFields = [
  text('areaName', 'Dining area', 100, true), text('tableCode', 'Table code', 50, true),
  number('minPartySize', 'Minimum party size', 1, true), number('capacity', 'Capacity', 1, true),
  check('isCombinable', 'Can be combined with another table'),
];

// New tables take the first free cell of an 8-column floor plan; the layout editor moves them afterwards.
function firstFreeCell(tables) {
  const taken = new Set(tables.map((table) => table.posX + ':' + table.posY));
  for (let index = 0; ; index += 1) {
    const cell = { posX: index % 8, posY: Math.floor(index / 8) };
    if (!taken.has(cell.posX + ':' + cell.posY)) return cell;
  }
}

function RestaurantSetup({ endpoint, pending }) {
  const [shiftRevision, setShiftRevision] = useState(0);
  const [tableRevision, setTableRevision] = useState(0);
  const shifts = useCatalog(endpoint + '/opening-hours', shiftRevision);
  const tables = useCatalog(endpoint + '/tables', tableRevision);
  // keep the layout editor mounted (and its save message visible) while the table list reloads
  const loadedTables = useRef(null);
  if (tables.data) loadedTables.current = { endpoint, data: tables.data };
  const layoutTables = loadedTables.current?.endpoint === endpoint ? loadedTables.current.data : null;
  return <div className="stack">
    {pending && <p className="muted">Add at least one opening shift and one active table so an administrator can approve the restaurant.</p>}
    <Feedback result={shifts} />
    {shifts.data && <RecordEditor title="Opening hours" singular="shift" records={shifts.data} fields={shiftFields}
      defaults={{ dayOfWeek: 1 }} endpoint={endpoint + '/opening-hours'} editable={false}
      describe={(shift) => <><strong>{weekdays[shift.dayOfWeek - 1]} · {shift.shiftName}</strong>
        <p>{shift.opensAt.slice(0, 5)} – {shift.closesAt.slice(0, 5)}</p></>}
      format={(data) => ({ ...data, dayOfWeek: Number(data.dayOfWeek) })}
      deactivation={{ label: 'Remove' }} onSaved={() => setShiftRevision((revision) => revision + 1)} />}
    <Feedback result={tables} />
    {tables.data && <RecordEditor title="Dining tables" singular="table" records={tables.data} fields={diningTableFields}
      defaults={{ minPartySize: 1, capacity: 2 }} endpoint={endpoint + '/tables'}
      describe={(table) => <><strong>{table.tableCode} · {table.areaName}</strong>
        <p>Party size {table.minPartySize}–{table.capacity} · {table.isActive ? 'Active' : 'Inactive'}</p></>}
      additional={(current) => current && <Fields fields={[check('isActive', 'Active table')]} initial={current} />}
      format={(data, form, current) => {
        if (current) return { ...data, posX: current.posX, posY: current.posY, isActive: new FormData(form).has('isActive') };
        return { ...data, ...firstFreeCell(tables.data) };
      }}
      onSaved={() => setTableRevision((revision) => revision + 1)} />}
    {layoutTables && <FloorPlanEditor endpoint={endpoint} tables={layoutTables}
      onSaved={() => setTableRevision((revision) => revision + 1)} />}
    <SpecialSchedules endpoint={endpoint} />
  </div>;
}

export function Management() {
  const [revision, setRevision] = useState(0);
  const restaurants = useCatalog('/management/restaurants', revision);
  const brands = useCatalog('/management/brands', revision);
  return <section className="container page stack">
    <div className="section-heading"><h1>My restaurants</h1><Link className="button" to="/management/new">Register a restaurant</Link></div>
    <Feedback result={restaurants} />
    {restaurants.data?.length === 0 && <p>You do not manage any restaurants yet.</p>}
    <ul className="rows">{restaurants.data?.map((record) => <li key={record.id}>
      <div><Link to={'/management/' + record.id}><strong>{record.profile.name}</strong></Link>
        <p className="muted">{record.profile.address}</p></div>
      <span>{statusNames[record.status] ?? record.status}</span>
    </li>)}</ul>
    {brands.data && <RecordEditor title="My brands" singular="brand" fields={brandFields} records={brands.data}
      endpoint="/management/brands" describe={(brand) => <><strong>{brand.name}</strong><p>{brand.slug}</p></>}
      onSaved={() => setRevision((current) => current + 1)} />}
  </section>;
}

function RestaurantForm({ restaurant, brands, onSaved }) {
  const [working, setWorking] = useState(false);
  const [error, setError] = useState('');
  const profile = restaurant?.profile || {};
  const [coordinates, setCoordinates] = useState([profile.latitude ?? '', profile.longitude ?? '']);
  const brandOptions = Object.fromEntries(brands.map(({ id, name }) => [id, name]));
  if (profile.brandId && !brandOptions[profile.brandId]) brandOptions[profile.brandId] = 'Current brand';
  const details = [
    text('name', 'Restaurant name', 200, true),
    { ...text('slug', 'Restaurant URL slug', 200, true), pattern: '[a-z0-9]+(-[a-z0-9]+)*', placeholder: 'restaurant-name' },
    text('address', 'Address', 255, true), text('district', 'District', 100), text('city', 'City', 100),
    { ...text('phone', 'Phone', 20), type: 'tel' }, text('cuisineType', 'Cuisine', 100),
    select('brandId', 'Brand', { '': 'Independent restaurant', ...brandOptions }),
    number('priceMin', 'Minimum price (VND)'), number('priceMax', 'Maximum price (VND)'),
    { ...text('description', 'About the restaurant', 16000), type: 'textarea' },
  ];
  const booking = [
    select('slotStepMinutes', 'Booking slot interval', { 15: '15 minutes', 30: '30 minutes' }),
    number('estimatedTurnMinutes', 'Seating duration (minutes)', 1, false, 1440),
    number('minAdvanceMinutes', 'Minimum advance notice (minutes)'),
    number('maxAdvanceDays', 'Booking window (days)', 1, false, 365),
    number('freeCancelCutoffMinutes', 'Free cancellation cutoff (minutes)'),
    number('gracePeriodMinutes', 'Arrival grace period (minutes)', 0, false, 1440),
    select('confirmationMode', 'Confirmation mode', { AUTO: 'Automatic', MANUAL: 'Manual approval' }),
    select('depositPolicy', 'Deposit policy', { NONE: 'No deposit required', ALWAYS: 'Always required',
      LARGE_PARTY: 'Large parties', PREORDER_ONLY: 'For pre-orders' }),
    number('depositMinGuests', 'Minimum party size for a deposit', 1),
    select('depositAmountType', 'Deposit calculation', { '': 'Unconfigured', FIXED_ORDER: 'Fixed amount per booking',
      PER_GUEST: 'Per guest', PREORDER_PERCENT: 'Percentage of pre-order subtotal' }),
    number('depositValue', 'Deposit amount', 1),
    check('showTurnLimitNote', 'Show seating duration to guests'),
  ];

  async function save(event) {
    event.preventDefault();
    setWorking(true);
    setError('');
    const input = readForm(event.currentTarget, [...details, ...booking]);
    const body = { ...input, brandId: input.brandId && Number(input.brandId), slotStepMinutes: Number(input.slotStepMinutes),
      latitude: coordinates[0] === '' ? null : Number(coordinates[0]),
      longitude: coordinates[1] === '' ? null : Number(coordinates[1]) };
    try {
      const result = restaurant ? await api.patch('/management/restaurants/' + restaurant.id, body)
        : await api.post('/restaurants', body);
      onSaved(payload(result));
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setWorking(false);
    }
  }

  const validCoordinates = coordinates.every((value, i) => value !== '' && Number.isFinite(Number(value))
    && Math.abs(Number(value)) <= [90, 180][i]);

  return <form className="panel stack" onSubmit={save}>
    <h2>Restaurant profile</h2><Fields fields={details} initial={profile} />
    <div className="form-grid">
      {['Latitude', 'Longitude'].map((label, index) => <label key={label}>{label}<input type="number" step="any"
        min={[-90, -180][index]} max={[90, 180][index]} value={coordinates[index]}
        onChange={(event) => { const value = event.target.value; setCoordinates((current) => current.map((coord, i) => i === index ? value : coord)); }} /></label>)}
    </div>
    <details><summary>Pick a location on the map</summary>
      <LocationPicker coordinates={validCoordinates ? coordinates.map(Number) : null} onPick={(lat, lng) => setCoordinates([lat, lng])} />
    </details>
    <details><summary>Booking settings</summary>
      <Fields fields={booking} initial={{ slotStepMinutes: 30, confirmationMode: 'AUTO', depositPolicy: 'NONE', ...profile }} />
    </details>
    {error && <p role="alert" className="error">{error}</p>}
    <div><button disabled={working}>{working ? 'Saving…' : restaurant ? 'Save profile' : 'Submit registration'}</button></div>
  </form>;
}

function LocationPicker({ coordinates, onPick }) {
  const [shown, setShown] = useState(false);
  return shown ? <RestaurantMap restaurants={[]} center={coordinates} onPick={onPick} />
    : <button type="button" className="secondary" onClick={() => setShown(true)}>Open map</button>;
}

export function RestaurantRegistration() {
  const session = useSyncExternalStore(subscribeSession, getSession);
  const location = useLocation();
  const canRegister = session?.platformRole === 'USER';
  const brands = useCatalog(canRegister ? '/management/brands' : null);
  const navigate = useNavigate();
  const authState = { returnTo: location.pathname + location.search };
  return <section className="container page stack">
    <h1>Register a restaurant</h1>
    {session === undefined && <p role="status">Checking your session…</p>}
    {session === null && <div className="panel stack">
      <p>Sign in or create an account to submit your restaurant. You can track its approval status in My restaurants.</p>
      <div className="actions">
        <Link className="button secondary" to="/login" state={authState}>Sign in</Link>
        <Link className="button" to="/register" state={authState}>Create account</Link>
      </div>
    </div>}
    {session && !canRegister && <p>Sign out, then sign in with a customer account to register a restaurant.</p>}
    <Feedback result={brands} />
    {canRegister && brands.data && <RestaurantForm brands={brands.data}
      onSaved={(restaurant) => navigate('/management/' + restaurant.id, { replace: true })} />}
  </section>;
}

const imageFields = [
  { ...text('imageUrl', 'Image URL', 2048, true), type: 'url' }, select('imageType', 'Image type', imageTypes),
  number('sortOrder', 'Sort order', 0, true), check('cover', 'Use as cover photo'),
];

function ImageManagement({ endpoint, images, refresh }) {
  const [error, setError] = useState('');
  const [uploading, setUploading] = useState(false);

  async function upload(event) {
    event.preventDefault();
    const form = event.currentTarget;
    setUploading(true);
    setError('');
    try {
      const data = new FormData(form);
      data.set('cover', String(data.has('cover')));
      await api.post(endpoint + '/images/upload', data);
      form.reset();
      refresh();
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setUploading(false);
    }
  }

  return <>
    <RecordEditor title="Restaurant photos" singular="image from a URL" fields={imageFields}
      records={images} defaults={{ sortOrder: 0, imageType: 'SPACE' }} endpoint={endpoint + '/images'}
      describe={(image) => <div className="image-row"><img src={image.imageUrl} className="thumbnail" alt="" />
        <span>{imageTypes[image.imageType]}{image.cover ? ' · Cover photo' : ''}</span></div>}
      deactivation={{ label: 'Remove photo' }} onSaved={refresh}
      format={(data, form, current) => ({ ...data, sortOrder: data.sortOrder ?? 0,
        cloudinaryPublicId: current?.imageUrl === data.imageUrl ? current.cloudinaryPublicId : null })} />
    <form className="panel stack" onSubmit={upload}>
      <h3>Upload to Cloudinary</h3>
      <label>JPEG, PNG or WebP, up to 5 MB<input name="file" type="file" accept="image/jpeg,image/png,image/webp" required /></label>
      <Fields fields={imageFields.slice(1)} initial={{ imageType: 'SPACE', sortOrder: 0 }} />
      {error && <p role="alert" className="error">{error}</p>}
      <div><button disabled={uploading}>{uploading ? 'Uploading…' : 'Upload photo'}</button></div>
    </form>
  </>;
}

const categoryFields = [text('name', 'Category name', 150, true), number('sortOrder', 'Sort order', 0, true), check('active', 'Visible')];
const offerFields = [
  text('title', 'Offer name', 200, true), select('promoType', 'Offer type', offerTypes), number('discountValue', 'Value'),
  number('minGuests', 'Minimum party size', 1), { name: 'startTime', label: 'Start time', type: 'time' },
  { name: 'endTime', label: 'End time', type: 'time' }, { name: 'validFrom', label: 'Valid from', type: 'date' },
  { name: 'validUntil', label: 'Valid until', type: 'date' }, { ...text('description', 'Offer description', 16000), type: 'textarea' },
  check('active', 'Visible'),
];

function OfferManagement({ endpoint, offers, refresh }) {
  return <RecordEditor title="Offers" singular="offer" endpoint={endpoint + '/promotions'}
    records={offers} fields={offerFields} defaults={{ active: true, minGuests: 1, promoType: 'DISCOUNT_PERCENT' }}
    describe={(offer) => <><strong>{offer.title}</strong><p>{offerLabel(offer)}{offer.active ? '' : ' · Hidden'}</p></>}
    deactivation={{ label: 'Deactivate offer', disabled: (offer) => !offer.active }}
    onSaved={refresh} format={(data, form) => ({ ...data,
      applicableDays: new FormData(form).getAll('applicableDays').map(Number) })}
    additional={(current) => <fieldset><legend>Applicable days</legend><div className="actions">
      {weekdays.map((day, index) => <label className="checkbox" key={day}>
        <input name="applicableDays" type="checkbox" value={index + 1} defaultChecked={current?.applicableDays.includes(index + 1)} />
        {day}</label>)}
    </div><p className="muted">Leave all days unchecked to apply the offer every day.</p></fieldset>} />;
}

function MenuManagement({ endpoint, owner }) {
  const [revision, setRevision] = useState(0);
  const [error, setError] = useState('');
  const [working, setWorking] = useState(null);
  const menu = useCatalog(endpoint + '/menu', revision);
  const offers = useCatalog(owner ? endpoint + '/promotions' : null, revision);
  const refresh = () => setRevision((value) => value + 1);

  const categories = menu.data?.categories || [];
  const itemFields = [
    select('categoryId', 'Category', { '': 'Select a category', ...Object.fromEntries(categories.map(({ id, name }) => [id, name])) }, true),
    text('name', 'Dish name', 200, true), number('price', 'Price (VND)', 0, true),
    { ...text('imageUrl', 'Dish image URL', 2048), type: 'url' }, select('status', 'Status', {
      AVAILABLE: statusNames.AVAILABLE, OUT_OF_STOCK: statusNames.OUT_OF_STOCK, HIDDEN: statusNames.HIDDEN,
    }),
    { ...text('description', 'Dish description', 16000), type: 'textarea' }, check('signature', 'Signature dish'),
    check('availablePreorder', 'Available for pre-order'),
  ];

  async function changeStock(item) {
    setWorking(item.id);
    setError('');
    try {
      await api.patch(endpoint + '/menu-items/' + item.id + '/stock', {
        status: item.status === 'AVAILABLE' ? 'OUT_OF_STOCK' : 'AVAILABLE',
      });
      refresh();
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setWorking(null);
    }
  }

  return <div className="stack">
    <Feedback result={menu} />
    {menu.data && (owner ? <>
      <RecordEditor title="Menu categories" singular="category" endpoint={endpoint + '/menu-categories'}
        records={categories} fields={categoryFields} defaults={{ sortOrder: 0, active: true }} onSaved={refresh}
        describe={(category) => <><strong>{category.name}</strong>{!category.active && <p>Hidden</p>}</>}
        deactivation={{ label: 'Hide category', disabled: (category) => !category.active }} />
      {categories.length > 0 && <RecordEditor title="Dishes" singular="dish" endpoint={endpoint + '/menu-items'}
        records={menu.data.items} fields={itemFields} defaults={{ status: 'AVAILABLE', availablePreorder: true }}
        describe={(item) => <><strong>{item.name}</strong><p>{money(item.price)} · {statusNames[item.status]}</p></>}
        format={(data) => ({ ...data, categoryId: Number(data.categoryId) })} onSaved={refresh}
        deactivation={{ label: 'Hide dish', disabled: (item) => item.status === 'HIDDEN' }} />}
    </> : <section className="panel"><h2>Dish availability</h2>
      {error && <p role="alert" className="error">{error}</p>}
      <ul className="rows">{menu.data.items.filter((item) => item.status !== 'HIDDEN').map((item) => <li key={item.id}>
        <div><strong>{item.name}</strong><p>{statusNames[item.status]}</p></div>
        <button className="secondary" onClick={() => changeStock(item)} disabled={working !== null}>
          {item.status === 'AVAILABLE' ? 'Mark as sold out' : 'Mark as available'}
        </button>
      </li>)}</ul>
    </section>)}
    {owner && <Feedback result={offers} />}
    {offers.data && <OfferManagement endpoint={endpoint} offers={offers.data} refresh={refresh} />}
  </div>;
}

export function RestaurantWorkspace() {
  const { id } = useParams();
  return <Workspace key={id} id={id} />;
}

function Workspace({ id }) {
  const [revision, setRevision] = useState(0);
  const [status, setStatus] = useState({});
  const [chosenTab, setTab] = useState(null);
  const restaurants = useCatalog('/management/restaurants', revision);
  const record = restaurants.data?.find((entry) => String(entry.id) === id);
  const owner = record?.memberRole === 'OWNER';
  // the live board needs an approved restaurant; until then owners start on the profile
  const tabs = owner
    ? [['profile', 'Profile'], ['setup', 'Opening hours and tables'], ['board', 'Live board'], ['staff', 'Staff'],
      ['images', 'Photos'], ['menu', 'Menu and offers']]
    : [['board', 'Live board'], ['menu', 'Menu']];
  const tab = chosenTab ?? (owner && record?.status !== 'ACTIVE' ? 'profile' : 'board');
  const brands = useCatalog(owner ? '/management/brands' : null);
  const endpoint = '/management/restaurants/' + encodeURIComponent(id);
  const refresh = () => setRevision((value) => value + 1);

  async function resubmit() {
    setStatus({ working: true });
    try {
      await api.post(endpoint + '/resubmit');
      setStatus({ message: 'Profile resubmitted for review.' });
      refresh();
    } catch (failure) {
      setStatus({ error: errorMessage(failure) });
    }
  }

  return <section className="container page stack">
    <Link className="back" to="/management">← My restaurants</Link>
    <Feedback result={restaurants} />
    {restaurants.data && !record && <p>This restaurant is not in your management list.</p>}
    {record && <>
      <div className="section-heading"><h1>{record.profile.name}</h1><p>{statusNames[record.status] || record.status}</p></div>
      {owner && record.status === 'PENDING_APPROVAL' && <div className="panel stack">
        <p role="status">Your restaurant registration was received. Your restaurant will be listed in Discover once an administrator approves it.</p>
        {tab !== 'setup' && <div><button className="secondary" onClick={() => setTab('setup')}>Set up opening hours and tables</button></div>}
      </div>}
      {record.statusReason && <p>{record.statusReason}</p>}
      {status.error && <p role="alert" className="error">{status.error}</p>}
      {status.message && <p role="status">{status.message}</p>}
      {owner && record.status === 'REJECTED' && <div><button disabled={status.working} onClick={resubmit}>Resubmit for review</button></div>}
      <nav className="actions" aria-label="Restaurant management">
        {tabs.map(([key, label]) => <button key={key} type="button"
            className={tab === key ? '' : 'secondary'} aria-pressed={tab === key} onClick={() => setTab(key)}>{label}</button>)}
      </nav>
      {owner && tab === 'profile' && <><Feedback result={brands} />
        {brands.data && <RestaurantForm key={revision} restaurant={record} brands={brands.data}
          onSaved={() => { setStatus({ message: 'Profile saved.' }); refresh(); }} />}</>}
      {owner && tab === 'images' && <ImageManagement endpoint={endpoint} images={record.images} refresh={refresh} />}
      {owner && tab === 'setup' && <RestaurantSetup endpoint={endpoint} pending={record.status === 'PENDING_APPROVAL'} />}
      {tab === 'board' && <LiveBoard endpoint={endpoint} restaurantId={record.id} />}
      {owner && tab === 'staff' && <StaffManagement endpoint={endpoint} />}
      {tab === 'menu' && <MenuManagement endpoint={endpoint} owner={owner} />}
    </>}
  </section>;
}
