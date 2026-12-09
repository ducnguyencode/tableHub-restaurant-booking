import { useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { errorMessage, register } from './api';

export default function Register() {
  const navigate = useNavigate();
  const location = useLocation();
  const [error, setError] = useState('');
  const [working, setWorking] = useState(false);

  async function submit(event) {
    event.preventDefault();
    setError('');
    setWorking(true);
    try {
      await register(Object.fromEntries(new FormData(event.currentTarget)));
      navigate(location.state?.returnTo || '/restaurants', { replace: true });
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setWorking(false);
    }
  }

  return <section className="container page narrow">
    <h1>Create account</h1>
    <form className="panel stack" onSubmit={submit}>
      <label>Full name<input name="fullName" maxLength="150" autoComplete="name" required /></label>
      <label>Email<input name="email" type="email" maxLength="255" autoComplete="email" required /></label>
      <label>Password<input name="password" type="password" minLength="8" maxLength="72" autoComplete="new-password"
        aria-describedby="registration-password" required /></label>
      <p className="muted" id="registration-password">Use at least 8 characters.</p>
      {error && <p role="alert" className="error">{error}</p>}
      <button disabled={working}>{working ? 'Creating account…' : 'Create account'}</button>
      <p>Already have an account? <Link to="/login" state={location.state}>Sign in</Link></p>
    </form>
  </section>;
}
