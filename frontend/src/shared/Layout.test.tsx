import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import Layout from './Layout';
import { readSession, saveSession } from '../auth/session';
import type { AuthResponse } from './types';

const issued: AuthResponse = {
  token: 'a'.repeat(43),
  expiresAt: new Date(Date.now() + 60 * 60 * 1000).toISOString(),
  user: { id: 'customer-id', name: 'Maya Bennett', email: 'maya@example.com' },
};

/** Observe the real layout and router without rendering unrelated feature pages. */
function renderLayout() {
  saveSession(issued);
  return render(
    <MemoryRouter initialEntries={['/']}>
      <Routes>
        <Route element={<Layout />}>
          <Route path="/" element={<h1>Protected account content</h1>} />
        </Route>
        <Route path="/login" element={<h1>Sign-in destination</h1>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Shared protected layout', () => {
  it('shows verification failure without redirecting and recovers through a pending retry', async () => {
    let resolveRetry!: (response: Response) => void;
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response(JSON.stringify({
        code: 'UNAVAILABLE', message: 'Session verification is temporarily unavailable.', errors: {},
      }), { status: 503 }))
      .mockImplementationOnce(() => new Promise((resolve) => { resolveRetry = resolve; }));
    renderLayout();
    const user = userEvent.setup();

    expect(await screen.findByRole('alert')).toHaveTextContent('Session verification is temporarily unavailable.');
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
    expect(screen.queryByText('Protected account content')).not.toBeInTheDocument();
    expect(screen.queryByText('Sign-in destination')).not.toBeInTheDocument();
    expect(readSession()).toEqual(issued);
    expect(screen.getByRole('button', { name: 'Try again' })).toBeEnabled();

    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(screen.getByRole('status')).toHaveTextContent('Verifying your session…');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument();
    expect(screen.queryByText('Protected account content')).not.toBeInTheDocument();
    await act(async () => resolveRetry(new Response(JSON.stringify(issued.user))));

    expect(await screen.findByRole('heading', { name: 'Welcome, Maya Bennett' })).toBeVisible();
    expect(screen.getByText('maya@example.com')).toBeVisible();
    expect(screen.getByRole('heading', { name: 'Protected account content' })).toBeVisible();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeEnabled();
    expect(readSession()).toEqual(issued);
    expect(fetch).toHaveBeenCalledTimes(2);
    for (const [url, options] of fetch.mock.calls) {
      expect(url).toBe('/api/v1/auth/me');
      expect(new Headers(options?.headers).get('Authorization')).toBe(`Bearer ${issued.token}`);
    }
  });

  it('retains credentials on failed logout, restores controls, and clears them only after a successful revocation retry', async () => {
    let rejectLogout!: (reason: Error) => void;
    let resolveRetry!: (response: Response) => void;
    const fetch = vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response(JSON.stringify(issued.user)))
      .mockImplementationOnce(() => new Promise((_resolve, reject) => { rejectLogout = reject; }))
      .mockImplementationOnce(() => new Promise((resolve) => { resolveRetry = resolve; }));
    renderLayout();
    const user = userEvent.setup();
    expect(await screen.findByRole('heading', { name: 'Protected account content' })).toBeVisible();

    await user.click(screen.getByRole('button', { name: 'Sign out' }));
    expect(screen.getByRole('button', { name: 'Signing out…' })).toBeDisabled();
    expect(readSession()).toEqual(issued);
    expect(screen.queryByText('Sign-in destination')).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Signing out…' }));
    expect(fetch).toHaveBeenCalledTimes(2);
    await act(async () => rejectLogout(new TypeError('offline')));

    expect(await screen.findByRole('alert')).toHaveTextContent('Unable to connect. Please try again.');
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeEnabled();
    expect(screen.getByRole('heading', { name: 'Protected account content' })).toBeVisible();
    expect(screen.queryByText('Sign-in destination')).not.toBeInTheDocument();
    expect(readSession()).toEqual(issued);

    await user.click(screen.getByRole('button', { name: 'Sign out' }));
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Signing out…' })).toBeDisabled();
    expect(readSession()).toEqual(issued);
    expect(screen.queryByText('Sign-in destination')).not.toBeInTheDocument();
    expect(fetch).toHaveBeenCalledTimes(3);
    for (const [url, options] of fetch.mock.calls.slice(1)) {
      expect(url).toBe('/api/v1/auth/logout');
      expect(options?.method).toBe('POST');
      expect(new Headers(options?.headers).get('Authorization')).toBe(`Bearer ${issued.token}`);
    }
    await act(async () => resolveRetry(new Response(null, { status: 204 })));

    expect(await screen.findByRole('heading', { name: 'Sign-in destination' })).toBeVisible();
    expect(readSession()).toBeNull();
    expect(sessionStorage.length).toBe(0);
    expect(screen.queryByText('Protected account content')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Signing out…' })).not.toBeInTheDocument();
  });
});
