import { useState, useSyncExternalStore } from 'react';
import { Link, Navigate, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { errorMessage, getSession, logout, subscribeSession } from './api';

const sections = {
  public: [['/restaurants', 'Discover']],
  management: [['/management', 'My restaurants'], ['/management/new', 'Register a restaurant'], ['/restaurants', 'Discover']],
  admin: [['/restaurants', 'Back to the booking portal']],
};

export function Layout({ section }) {
  const session = useSyncExternalStore(subscribeSession, getSession);
  const location = useLocation();
  const navigate = useNavigate();
  const [error, setError] = useState('');
  const authState = location.pathname === '/management/new'
    ? { returnTo: location.pathname + location.search } : location.state;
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
          {section === 'public' && (session
            ? <NavLink to="/management">For restaurants</NavLink>
            : <NavLink to="/management/new">Register a restaurant</NavLink>)}
          {session?.platformRole === 'ADMIN' && section !== 'admin' && <NavLink to="/admin">Administration</NavLink>}
        </nav>
        {session ? <div className="header-account">
            <div className="header-account-details">
              {session.fullName && <strong>{session.fullName}</strong>}
              {session.email && <small className="muted">{session.email}</small>}
              <NavLink to="/profile">Edit profile</NavLink>
            </div>
            <button className="secondary" onClick={signOut}>Sign out</button>
          </div>
          : <div className="actions">
            <Link className="button secondary" to="/login" state={authState}>Sign in</Link>
            <Link className="button" to="/register" state={authState}>Create account</Link>
          </div>}
      </div>
    </header>
    <main>{error && <p className="container error" role="alert">{error}</p>}<Outlet /></main>
    <footer className="container footer">TableHub · Restaurant reservations</footer>
  </>;
}

export function AdminLayout() {
  const session = useSyncExternalStore(subscribeSession, getSession);
  const location = useLocation();
  if (session === undefined) return <p className="container page" role="status">Checking your session…</p>;
  if (session === null) return <Navigate replace to="/login" state={{ returnTo: location.pathname }} />;
  if (session.platformRole !== 'ADMIN') {
    return <section className="container page"><h1>Access denied</h1><Link to="/">Back to home</Link></section>;
  }
  return <Layout section="admin" />;
}

export function NotFound() {
  return <section className="container page"><h1>Page not found</h1><Link to="/">Back to home</Link></section>;
}
