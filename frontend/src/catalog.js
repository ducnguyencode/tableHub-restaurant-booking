import { useEffect, useState } from 'react';
import { api, errorMessage, payload } from './api';

export function useCatalog(path, revision = 0) {
  const [result, setResult] = useState({ key: null });
  const key = path ? JSON.stringify([path, revision]) : null;

  useEffect(() => {
    if (!path) return;
    const controller = new AbortController();
    api.get(path, { signal: controller.signal }).then((response) => {
      setResult({ key, data: payload(response) });
    }).catch((error) => {
      if (!controller.signal.aborted) setResult({ key, error: errorMessage(error), status: error.response?.status });
    });
    return () => controller.abort();
  }, [path, key]);

  const matching = key !== null && result.key === key;
  return matching ? result : { loading: Boolean(path) };
}

const currency = new Intl.NumberFormat('en-GB', { style: 'currency', currency: 'VND' });
export const money = (value) => currency.format(value);
export const arrivalTime = (date, time) => date && time ? date + 'T' + time + ':00+07:00' : undefined;
export const weekdays = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];

export function offerLabel(offer) {
  if (offer.promoType === 'DISCOUNT_PERCENT') return 'Save ' + offer.discountValue + '%';
  if (offer.promoType === 'DISCOUNT_FIXED') return 'Save ' + money(offer.discountValue);
  return 'Complimentary dish';
}
