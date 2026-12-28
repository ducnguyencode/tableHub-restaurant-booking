import axios from 'axios';

const options = { baseURL: import.meta.env.VITE_API_URL || '/api/v1', withCredentials: true };
const auth = axios.create(options);
export const api = axios.create(options);
let currentSession;
let refreshing;
let sessionRevision = 0;
let rejectedRefreshRevision;
const sessionListeners = new Set();

export const getSession = () => currentSession;
export function subscribeSession(listener) {
  sessionListeners.add(listener);
  return () => sessionListeners.delete(listener);
}

function publishSession(session) {
  currentSession = session;
  sessionListeners.forEach((listener) => listener());
}

export const payload = (response) => {
  const body = response.data;
  return body && Object.hasOwn(body, 'data') ? body.data : body;
};

function replaceSession(session) {
  sessionRevision += 1;
  publishSession(session);
}

function refresh() {
  if (!refreshing) {
    const revision = sessionRevision;
    refreshing = auth.post('/auth/refresh', {}).then((response) => {
      const session = payload(response);
      if (!session?.accessToken || revision !== sessionRevision) throw new Error('Your session has ended.');
      publishSession(session);
      return session;
    }).catch((error) => {
      if (revision === sessionRevision) {
        publishSession(null);
        if ([401, 403, 404].includes(error.response?.status)) rejectedRefreshRevision = revision;
      }
      throw error;
    }).finally(() => { refreshing = undefined; });
  }
  return refreshing;
}

api.interceptors.request.use((request) => {
  const accessToken = currentSession?.accessToken;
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
  const accessToken = currentSession?.accessToken;
  if (!accessToken || request.headers.get('Authorization') === 'Bearer ' + accessToken) {
    try {
      await refresh();
    } catch {
      throw error;
    }
  }
  return api(request);
});

async function startSession(path, credentials) {
  if (refreshing) await refreshing.catch(() => undefined);
  const session = payload(await auth.post(path, credentials));
  if (!session?.accessToken) throw new Error('The server did not return a session.');
  replaceSession(session);
  return session;
}

export const login = (credentials) => startSession('/auth/login', credentials);
export const register = (account) => startSession('/auth/register', account);

export async function updateProfile(changes) {
  const revision = sessionRevision;
  const profile = payload(await api.patch('/me', changes));
  if (refreshing) await refreshing.catch(() => undefined);
  if (currentSession && revision === sessionRevision) {
    publishSession({ ...currentSession, fullName: profile.fullName });
  }
  return profile;
}

export async function logout() {
  if (refreshing) await refreshing.catch(() => undefined);
  await auth.post('/auth/logout', {});
  replaceSession(null);
}

export function restoreSession() {
  if (currentSession === undefined) return refresh().catch(() => null);
  return Promise.resolve(currentSession);
}

export const errorMessage = (error) =>
  error.response?.data?.detail || error.response?.data?.message || error.message || 'Something went wrong.';
