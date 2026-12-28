import { lazy, StrictMode, Suspense, useEffect } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { AdminLayout, Layout, NotFound } from './Layout';
import Login from './Login';
import Register from './Register';
import { Discovery, RestaurantDetails } from './Discovery';
import { restoreSession } from './api';
import './styles.css';

const Management = lazy(() => import('./Management').then((module) => ({ default: module.Management })));
const RestaurantRegistration = lazy(() => import('./Management').then((module) => ({ default: module.RestaurantRegistration })));
const RestaurantWorkspace = lazy(() => import('./Management').then((module) => ({ default: module.RestaurantWorkspace })));
const AcceptInvitation = lazy(() => import('./Operations').then((module) => ({ default: module.AcceptInvitation })));
const AdminHome = lazy(() => import('./AdminHome'));
const Profile = lazy(() => import('./Profile'));

function RestoreSession() {
  useEffect(() => { restoreSession(); }, []);
  return null;
}

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <BrowserRouter>
      <RestoreSession />
      <Suspense fallback={<p role="status" className="container page">Loading page…</p>}><Routes>
        <Route element={<Layout section="public" />}>
          <Route index element={<Discovery />} />
          <Route path="restaurants" element={<Discovery />} />
          <Route path="restaurants/:slug" element={<RestaurantDetails />} />
          <Route path="login" element={<Login />} />
          <Route path="profile" element={<Profile />} />
          <Route path="register" element={<Register />} />
          <Route path="invitations/:token/accept" element={<AcceptInvitation />} />
          <Route path="*" element={<NotFound />} />
        </Route>
        <Route path="management" element={<Layout section="management" />}>
          <Route index element={<Management />} />
          <Route path="new" element={<RestaurantRegistration />} />
          <Route path=":id" element={<RestaurantWorkspace />} />
        </Route>
        <Route path="admin" element={<AdminLayout />}>
          <Route index element={<AdminHome />} />
        </Route>
      </Routes></Suspense>
    </BrowserRouter>
  </StrictMode>,
);
