import { useState, useSyncExternalStore } from 'react';
import { Link, NavLink, Outlet, useNavigate } from 'react-router-dom';
import { errorMessage, hasSession, logout, subscribeSession } from './api';

const sections = {
  public: [['/restaurants', 'Discover'], ['/management', 'For restaurants']],
  management: [['/management', 'My restaurants'], ['/management/new', 'Register a restaurant'], ['/restaurants', 'Discover']],
  admin: [['/restaurants', 'Back to the booking portal']],
};

export function Layout({ section }) {
  const loggedIn = useSyncExternalStore(subscribeSession, hasSession);
  const navigate = useNavigate();
  const [error, setError] = useState('');
  async function signOut() {
    try {
      await logout();
      setError('');
      navigate('/');
    } catch (failure) {
      setError(errorMessage(failure));
    }
  }

  return <>
    <header className="site-header">
      <div className="container header-inner">
        <Link className="brand" to="/">Table<span>Hub</span></Link>
        <nav aria-label="Main navigation">
          {sections[section].map(([to, label]) => <NavLink key={to} end to={to}>{label}</NavLink>)}
        </nav>
        {loggedIn ? <button className="secondary" onClick={signOut}>Sign out</button>
          : <Link className="button secondary" to="/login">Sign in</Link>}
      </div>
    </header>
    <main>{error && <p className="container error" role="alert">{error}</p>}<Outlet /></main>
    <footer className="container footer">TableHub · Restaurant reservations</footer>
  </>;
}

export function AdminHome() {
  return <section className="container page"><h1>Platform administration</h1></section>;
}

export function NotFound() {
  return <section className="container page"><h1>Page not found</h1><Link to="/">Back to home</Link></section>;
}
