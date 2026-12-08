import { useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { errorMessage, login } from './api';

export default function Login() {
  const navigate = useNavigate();
  const location = useLocation();
  const [error, setError] = useState('');
  const [working, setWorking] = useState(false);

  async function submit(event) {
    event.preventDefault();
    setWorking(true);
    setError('');
    try {
      const session = await login(Object.fromEntries(new FormData(event.currentTarget)));
      navigate(location.state?.returnTo || (session.platformRole === 'ADMIN' ? '/admin' : '/restaurants'), { replace: true });
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setWorking(false);
    }
  }

  return <section className="container page narrow">
    <h1>Sign in</h1>
    <form className="panel stack" onSubmit={submit}>
      <label>Email<input name="email" type="email" autoComplete="email" required /></label>
      <label>Password<input name="password" type="password" autoComplete="current-password" required /></label>
      {error && <p role="alert" className="error">{error}</p>}
      <button disabled={working}>{working ? 'Signing in…' : 'Sign in'}</button>
      <p>New to TableHub? <Link to="/register" state={location.state}>Create an account</Link></p>
    </form>
  </section>;
}
