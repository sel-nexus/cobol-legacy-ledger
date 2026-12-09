import { BrowserRouter, Link, Navigate, Route, Routes } from 'react-router-dom';
import LoginPage from './auth/LoginPage';
import RegisterPage from './auth/RegisterPage';
import { readSession } from './auth/session';
import Layout from './shared/Layout';
import AccountsPage from './accounts/AccountsPage';
import AccountDetailPage from './accounts/AccountDetailPage';
import MovementPage from './movement/MovementPage';
import HistoryPage from './history/HistoryPage';

/** Reject unsigned entry before mounting a protected page. */
function ProtectedHome() {
  return readSession() ? <Layout /> : <Navigate to="/login" replace />;
}

/** Render an explicit missing-page state without inventing future feature navigation. */
function NotFound() {
  return (
    <main className="portal-main">
      <p className="eyebrow">PAGE NOT FOUND</p>
      <h1>Let’s get you back.</h1>
      <p>This page is not available.</p>
      <Link to="/">Return to your portal</Link>
    </main>
  );
}

/** Own the only router and expose implemented protected customer routes. */
export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
        <Route element={<ProtectedHome />}>
          <Route path="/" element={<AccountsPage />} />
          <Route path="/accounts/:id" element={<AccountDetailPage />} />
          <Route path="/movement" element={<MovementPage />} />
          <Route path="/history" element={<HistoryPage />} />
        </Route>
        <Route path="*" element={readSession() ? <NotFound /> : <Navigate to="/login" replace />} />
      </Routes>
    </BrowserRouter>
  );
}
