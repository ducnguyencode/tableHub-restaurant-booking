import { lazy, StrictMode, Suspense } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { AdminHome, Layout, NotFound } from './Layout';
import Login from './Login';
import { Discovery, RestaurantDetails } from './Discovery';
import './styles.css';

const Management = lazy(() => import('./Management').then((module) => ({ default: module.Management })));
const RestaurantRegistration = lazy(() => import('./Management').then((module) => ({ default: module.RestaurantRegistration })));
const RestaurantWorkspace = lazy(() => import('./Management').then((module) => ({ default: module.RestaurantWorkspace })));

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <BrowserRouter>
      <Suspense fallback={<p role="status" className="container page">Loading page…</p>}><Routes>
        <Route element={<Layout section="public" />}>
          <Route index element={<Discovery />} />
          <Route path="restaurants" element={<Discovery />} />
          <Route path="restaurants/:slug" element={<RestaurantDetails />} />
          <Route path="login" element={<Login />} />
          <Route path="*" element={<NotFound />} />
        </Route>
        <Route path="management" element={<Layout section="management" />}>
          <Route index element={<Management />} />
          <Route path="new" element={<RestaurantRegistration />} />
          <Route path=":id" element={<RestaurantWorkspace />} />
        </Route>
        <Route path="admin" element={<Layout section="admin" />}>
          <Route index element={<AdminHome />} />
        </Route>
      </Routes></Suspense>
    </BrowserRouter>
  </StrictMode>,
);
