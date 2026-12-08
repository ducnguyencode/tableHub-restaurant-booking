import axios from 'axios';

const options = { baseURL: import.meta.env.VITE_API_URL || '/api/v1', withCredentials: true };
const auth = axios.create(options);
export const api = axios.create(options);
let accessToken;
let refreshing;
let sessionRevision = 0;
let rejectedRefreshRevision;
const sessionListeners = new Set();

export const hasSession = () => Boolean(accessToken);
export function subscribeSession(listener) {
  sessionListeners.add(listener);
  return () => sessionListeners.delete(listener);
}

function publishToken(token) {
  accessToken = token;
  sessionListeners.forEach((listener) => listener());
}

export const payload = (response) => {
  const body = response.data;
  return body && Object.hasOwn(body, 'data') ? body.data : body;
};

export function setAccessToken(token) {
  sessionRevision += 1;
  publishToken(token);
}

function refresh() {
  if (!refreshing) {
    const revision = sessionRevision;
    refreshing = auth.post('/auth/refresh').then((response) => {
      const token = payload(response)?.accessToken;
      if (!token || revision !== sessionRevision) throw new Error('Your session has ended.');
      publishToken(token);
      return token;
    }).catch((error) => {
      if (revision === sessionRevision) {
        publishToken(undefined);
        if ([401, 403, 404].includes(error.response?.status)) rejectedRefreshRevision = revision;
      }
      throw error;
    }).finally(() => { refreshing = undefined; });
  }
  return refreshing;
}

api.interceptors.request.use((request) => {
  if (accessToken) request.headers.set('Authorization', 'Bearer ' + accessToken);
  else request.headers.delete('Authorization');
  request.sessionRevision = sessionRevision;
  return request;
});

api.interceptors.response.use((response) => response, async (error) => {
  const request = error.config;
  if (error.response?.status !== 401 || !request || request.retried || request.skipRefresh
      || request.sessionRevision !== sessionRevision || rejectedRefreshRevision === sessionRevision) throw error;
  request.retried = true;
  if (!accessToken || request.headers.get('Authorization') === 'Bearer ' + accessToken) {
    try {
      await refresh();
    } catch {
      throw error;
    }
  }
  return api(request);
});

export async function login(credentials) {
  const session = payload(await auth.post('/auth/login', credentials));
  if (!session?.accessToken) throw new Error('The server did not return a session.');
  setAccessToken(session.accessToken);
}

export async function logout() {
  try {
    await api.post('/auth/logout', null, { skipRefresh: true });
  } finally {
    setAccessToken(undefined);
  }
}

export const errorMessage = (error) =>
  error.response?.data?.detail || error.response?.data?.message || error.message || 'Something went wrong.';
