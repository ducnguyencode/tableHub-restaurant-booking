import { useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { arrivalTime, money, offerLabel, useCatalog, weekdays } from './catalog';
import RestaurantMap from './RestaurantMap';
import BookingSelection from './BookingSelection';

function Price({ restaurant }) {
  const { priceMin, priceMax } = restaurant;
  if (priceMin == null && priceMax == null) return null;
  if (priceMin == null) return <span>Up to {money(priceMax)}</span>;
  if (priceMax == null) return <span>From {money(priceMin)}</span>;
  return <span>{priceMin === priceMax ? money(priceMin) : money(priceMin) + ' – ' + money(priceMax)}</span>;
}

function RestaurantCard({ restaurant }) {
  return <article className="restaurant-card">
    <Link to={'/restaurants/' + restaurant.slug} className="card-link">
      <div className="cover">
        {restaurant.coverUrl && <img src={restaurant.coverUrl} alt="" loading="lazy" />}
      </div>
      <div className="card-text">
        {restaurant.cuisineType && <span className="kicker">{restaurant.cuisineType}</span>}
        <h3>{restaurant.name}</h3>
        <p>{restaurant.address}</p>
        <div className="card-bottom"><Price restaurant={restaurant} />
          {restaurant.reviewCount > 0 && <span>{restaurant.avgRating} · {restaurant.reviewCount} reviews</span>}
        </div>
      </div>
    </Link>
  </article>;
}

export function Discovery() {
  const [query, setQuery] = useSearchParams();
  const [map, setMap] = useState(false);
  const [locationError, setLocationError] = useState('');
  const [locating, setLocating] = useState(false);
  const brands = useCatalog('/brands');
  const search = new URLSearchParams(query);
  search.delete('date');
  search.delete('time');
  const startsAt = arrivalTime(query.get('date'), query.get('time'));
  if (startsAt) search.set('startsAt', startsAt);
  const results = useCatalog('/restaurants?' + search.toString());
  const records = results.data?.content || [];
  const near = query.has('lat') && query.has('lng');
  const latitude = Number(query.get('lat'));
  const longitude = Number(query.get('lng'));
  const center = near && Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180 ? [latitude, longitude] : null;

  function apply(event) {
    event.preventDefault();
    const input = Object.fromEntries(new FormData(event.currentTarget));
    const bookingFields = [input.date, input.time, input.guests].filter(Boolean);
    if (bookingFields.length > 0 && bookingFields.length !== 3) {
      setLocationError('Select an arrival date, time and party size to filter by availability.');
      return;
    }
    const next = new URLSearchParams();
    for (const [key, value] of Object.entries(input)) {
      if (String(value).trim() && (key !== 'radiusKm' || near)) next.set(key, String(value).trim());
    }
    if (near) {
      next.set('lat', query.get('lat'));
      next.set('lng', query.get('lng'));
    }
    setLocationError('');
    setQuery(next);
  }

  function findNearby() {
    if (!navigator.geolocation) {
      setLocationError('Your browser does not support geolocation.');
      return;
    }
    setLocationError('');
    setLocating(true);
    navigator.geolocation.getCurrentPosition(({ coords }) => {
      setQuery((current) => {
        const next = new URLSearchParams(current);
        next.set('lat', String(coords.latitude));
        next.set('lng', String(coords.longitude));
        next.set('radiusKm', current.get('radiusKm') || '5');
        next.delete('page');
        return next;
      });
      setMap(true);
      setLocating(false);
    }, () => {
      setLocating(false);
      setLocationError('We could not get your location. Check the location permissions in your browser.');
    }, { timeout: 10000 });
  }

  function changePage(number) {
    const next = new URLSearchParams(query);
    next.set('page', String(number));
    setQuery(next);
  }

  return <>
    <section className="hero">
      <div className="container hero-inner">
        <h1>Restaurants</h1>
        <p className="hero-lead">Search by name, city, or cuisine, then open a restaurant to see available times.</p>
        <form key={query.toString()} className="search panel" onSubmit={apply}>
          <div className="search-main">
            <label>Find a restaurant<input name="q" placeholder="Restaurant, cuisine or address" defaultValue={query.get('q') || ''} /></label>
            <label>City<input name="city" placeholder="e.g. Hanoi" defaultValue={query.get('city') || ''} /></label>
            <button>Search</button>
          </div>
          <details open={['district', 'cuisineType', 'brandId', 'minPrice', 'maxPrice', 'date'].some((key) => query.has(key)) || undefined}>
            <summary>Advanced filters</summary>
            <div className="form-grid filters">
              <label>District<input name="district" defaultValue={query.get('district') || ''} /></label>
              <label>Cuisine<input name="cuisineType" defaultValue={query.get('cuisineType') || ''} /></label>
              <label>Brand<select name="brandId" defaultValue={query.get('brandId') || ''}>
                <option value="">All</option>
                {brands.data?.map((brand) => <option key={brand.id} value={brand.id}>{brand.name}</option>)}
              </select></label>
              <label>Minimum price (VND)<input name="minPrice" type="number" min="0" defaultValue={query.get('minPrice') || ''} /></label>
              <label>Maximum price (VND)<input name="maxPrice" type="number" min="0" defaultValue={query.get('maxPrice') || ''} /></label>
              {near && <label>Radius (km)<input name="radiusKm" type="number" min="1" max="200" defaultValue={query.get('radiusKm') || '5'} /></label>}
              <label>Arrival date<input name="date" type="date" defaultValue={query.get('date') || ''} /></label>
              <label>Arrival time (Vietnam time)<input name="time" type="time" defaultValue={query.get('time') || ''} /></label>
              <label>Party size<input name="guests" type="number" min="1" defaultValue={query.get('guests') || ''} /></label>
            </div>
          </details>
          <div className="actions">
            <button type="button" className="secondary" onClick={findNearby} disabled={locating}>{locating ? 'Finding your location…' : 'Near me'}</button>
            {query.size > 0 && <button type="button" className="plain" onClick={() => { setQuery({}); setLocationError(''); }}>Clear filters</button>}
          </div>
          {locationError && <p role="alert" className="error">{locationError}</p>}
        </form>
      </div>
    </section>
    <section className="container page">
      <div className="section-heading">
        <div><h2>Discover restaurants</h2>{results.data && <p className="muted">
          {results.data.totalElements} {results.data.totalElements === 1 ? 'restaurant' : 'restaurants'}
          {near && ' within ' + (query.get('radiusKm') || '5') + ' km'}
        </p>}</div>
        <button className="secondary" onClick={() => setMap(!map)} aria-pressed={map}>{map ? 'Hide map' : 'Show map'}</button>
      </div>
      {results.loading && <div className="restaurant-grid" role="status" aria-label="Loading restaurants">
        {[0, 1, 2].map((item) => <div key={item} className="restaurant-card skeleton-row">
          <div className="card-link"><div className="cover" /><div className="card-text"><span className="skeleton-line" /><span className="skeleton-line short" /></div></div>
        </div>)}
      </div>}
      {results.error && <p role="alert" className="error">{results.error}</p>}
      {map && <RestaurantMap restaurants={records} center={center} />}
      {results.data && !records.length && <p>No restaurants match your search.</p>}
      <div className="restaurant-grid">{records.map((restaurant) => <RestaurantCard key={restaurant.id} restaurant={restaurant} />)}</div>
      {results.data?.totalPages > 1 && <nav className="pagination" aria-label="Pagination">
        <button className="secondary" disabled={results.data.number === 0} onClick={() => changePage(results.data.number - 1)}>Previous</button>
        <span>{results.data.number + 1} / {results.data.totalPages}</span>
        <button className="secondary" disabled={results.data.number + 1 >= results.data.totalPages} onClick={() => changePage(results.data.number + 1)}>Next</button>
      </nav>}
    </section>
  </>;
}

export function RestaurantDetails() {
  const { slug } = useParams();
  const details = useCatalog('/restaurants/' + encodeURIComponent(slug));
  const id = details.data?.restaurant.id;
  const menu = useCatalog(id ? '/restaurants/' + id + '/menu' : null);
  const promotions = useCatalog(id ? '/restaurants/' + id + '/promotions' : null);
  if (!details.data) return <section className="container page">
    {details.loading ? <p role="status">Loading…</p> : <p role="alert" className="error">{details.error}</p>}
    <Link to="/restaurants">Back to restaurants</Link>
  </section>;

  const { restaurant, description, phone, images, turnLimitMinutes } = details.data;
  const gallery = images.filter((image) => image.imageUrl !== restaurant.coverUrl);
  return <section className="container page">
    <Link to="/restaurants" className="back">← Discover restaurants</Link>
    <div className="detail-intro">
      <div>
        <p className="kicker">{[restaurant.brand?.name, restaurant.cuisineType].filter(Boolean).join(' · ')}</p>
        <h1>{restaurant.name}</h1>
        <p>{[restaurant.address, restaurant.district, restaurant.city].filter(Boolean).join(', ')}</p>
        <p><Price restaurant={restaurant} />{restaurant.reviewCount > 0 && ' · ' + restaurant.avgRating + ' · ' + restaurant.reviewCount + ' reviews'}</p>
        {phone && <p><a href={'tel:' + phone}>{phone}</a></p>}
        {description && <p className="description">{description}</p>}
      </div>
      {restaurant.coverUrl && <img className="detail-cover" src={restaurant.coverUrl} alt={restaurant.name} />}
    </div>
    <div className="detail-body">
      <div className="stack">
        {gallery.length > 0 && <section><h2>Photos</h2><div className="gallery">
          {gallery.map((image) => <a key={image.id} href={image.imageUrl} target="_blank" rel="noreferrer">
            <img src={image.imageUrl} alt={image.imageType === 'MENU' ? 'Menu photo' : 'Restaurant photo'} loading="lazy" />
          </a>)}
        </div></section>}
        <section><h2>Menu</h2>
          {menu.loading && <p role="status">Loading menu…</p>}
          {menu.error && <p className="error" role="alert">{menu.error}</p>}
          {menu.data?.items.length === 0 && <p>This restaurant has not published a menu yet.</p>}
          {menu.data?.categories.map((category) => {
            const items = menu.data.items.filter((item) => item.categoryId === category.id);
            if (!items.length) return null;
            return <div key={category.id}><h3>{category.name}</h3><ul className="rows">
              {items.map((item) => <li key={item.id}>
                {item.imageUrl && <img className="thumbnail" src={item.imageUrl} alt="" loading="lazy" />}
                <div><strong>{item.name}</strong>{item.signature && <span className="muted"> · Signature dish</span>}
                  {item.description && <p>{item.description}</p>}{item.status === 'OUT_OF_STOCK' && <p>Sold out</p>}
                </div><strong>{money(item.price)}</strong>
              </li>)}
            </ul></div>;
          })}
        </section>
        <section><h2>Offers</h2>
          {promotions.loading && <p role="status">Loading offers…</p>}
          {promotions.error && <p className="error" role="alert">{promotions.error}</p>}
          {promotions.data?.length === 0 && <p>No offers available.</p>}
          <ul className="rows">{promotions.data?.map((offer) => <li key={offer.id}>
            <div><strong>{offer.title}</strong><p>{offer.description}</p>
              <p className="muted">{[
                offer.applicableDays.map((day) => weekdays[day - 1]?.slice(0, 3)).filter(Boolean).join(', '),
                offer.startTime && offer.startTime.slice(0, 5) + ' – ' + offer.endTime.slice(0, 5),
                offer.minGuests > 1 && 'At least ' + offer.minGuests + ' guests',
                offer.validFrom && 'From ' + offer.validFrom, offer.validUntil && 'Until ' + offer.validUntil,
              ].filter(Boolean).join(' · ')}</p>
            </div><strong>{offerLabel(offer)}</strong>
          </li>)}</ul>
        </section>
        {restaurant.latitude != null && restaurant.longitude != null && <section><h2>Location</h2>
          <RestaurantMap restaurants={[restaurant]} />
        </section>}
      </div>
      <BookingSelection key={id} restaurant={restaurant} menu={menu.data} turnLimitMinutes={turnLimitMinutes} />
    </div>
  </section>;
}
