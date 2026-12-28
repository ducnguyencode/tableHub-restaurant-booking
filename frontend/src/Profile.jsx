import { useState, useSyncExternalStore } from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { errorMessage, getSession, subscribeSession, updateProfile } from './api';
import { useCatalog } from './catalog';

export default function Profile() {
  const session = useSyncExternalStore(subscribeSession, getSession);
  const location = useLocation();
  const profile = useCatalog(session ? '/me' : null);

  if (session === null) return <Navigate replace to="/login" state={{ returnTo: location.pathname }} />;
  return <section className="container page narrow stack">
    <h1>Edit profile</h1>
    {(session === undefined || profile.loading) && <p role="status">Loading profile…</p>}
    {profile.error && <p className="error" role="alert">{profile.error}</p>}
    {profile.data && <ProfileForm key={profile.data.email} profile={profile.data} />}
  </section>;
}

function ProfileForm({ profile }) {
  const [name, setName] = useState(profile.fullName);
  const [phone, setPhone] = useState(profile.phone ?? '');
  const [working, setWorking] = useState(false);
  const [feedback, setFeedback] = useState({});

  async function save(event) {
    event.preventDefault();
    setWorking(true);
    setFeedback({});
    try {
      const saved = await updateProfile({ fullName: name, phone });
      setName(saved.fullName);
      setPhone(saved.phone ?? '');
      setFeedback({ saved: true });
    } catch (failure) {
      setFeedback({ error: errorMessage(failure) });
    } finally {
      setWorking(false);
    }
  }

  return <form className="panel stack" onSubmit={save}>
    <label>Full name<input name="fullName" autoComplete="name" value={name} maxLength="150" required disabled={working}
      onChange={(event) => setName(event.target.value)} /></label>
    <label>Sign-in email<input type="email" value={profile.email} readOnly aria-describedby="profile-email-note" /></label>
    <p className="muted" id="profile-email-note">Your sign-in email is fixed.</p>
    <label>Phone number<input name="phone" type="tel" autoComplete="tel" value={phone} maxLength="20" disabled={working}
      onChange={(event) => setPhone(event.target.value)} /></label>
    {feedback.saved && <p role="status">Profile saved.</p>}
    {feedback.error && <p className="error" role="alert">{feedback.error}</p>}
    <button disabled={working}>{working ? 'Saving…' : 'Save profile'}</button>
  </form>;
}
