import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import LoginPage from './LoginPage';
import { clearSession, readSession, saveSession } from './session';
import { api } from '../shared/api';
import type { AuthResponse } from '../shared/types';

const issued: AuthResponse = {
  token: 'a'.repeat(43), expiresAt: '2099-01-01T00:00:00Z',
  user: { id: 'customer-id', name: 'Maya Bennett', email: 'maya@example.com' },
};

/** Mount the real page with observable navigation rather than mocking router hooks. */
function renderLogin() {
  return render(
    <MemoryRouter initialEntries={['/login']}>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/" element={<h1>Authenticated portal</h1>} />
      </Routes>
    </MemoryRouter>,
  );
}

/** Fill the documented seed through its customer selector. */
async function selectDemo() {
  const user = userEvent.setup();
  await user.selectOptions(screen.getByLabelText('Try a demo customer'), 'maya@example.com');
  return user;
}

describe('Customer sign-in', () => {
  it('fills seeded credentials and stores a server session before navigating', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify(issued)));
    renderLogin();
    const user = await selectDemo();
    expect(screen.getByLabelText('Email address')).toHaveValue('maya@example.com');
    expect(screen.getByLabelText('Password')).toHaveValue('Riverbank-demo-2026');
    await user.click(screen.getByRole('button', { name: /^Sign in$/ }));
    expect(await screen.findByRole('heading', { name: 'Authenticated portal' })).toBeVisible();
    expect(readSession()).toEqual(issued);
    expect(sessionStorage.length).toBe(1);
    expect(fetch.mock.calls[0][0]).toBe('/api/v1/auth/login');
    expect(JSON.parse(fetch.mock.calls[0][1]?.body as string)).toEqual({
      email: 'maya@example.com', password: 'Riverbank-demo-2026',
    });
  });

  it('shows credential rejection and permits retry without storing identity', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({
      code: 'INVALID_CREDENTIALS', message: 'Email or password is incorrect.', errors: {},
    }), { status: 401 }));
    renderLogin();
    const user = await selectDemo();
    await user.click(screen.getByRole('button', { name: /^Sign in$/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Email or password is incorrect.');
    expect(screen.getByRole('button', { name: /^Sign in$/ })).toBeEnabled();
    expect(readSession()).toBeNull();
    expect(screen.queryByText('Authenticated portal')).not.toBeInTheDocument();
  });

  it('announces loading and disables repeated submissions until the response arrives', async () => {
    let resolve!: (response: Response) => void;
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(() => new Promise((done) => { resolve = done; }));
    renderLogin();
    const user = await selectDemo();
    await user.click(screen.getByRole('button', { name: /^Sign in$/ }));
    expect(screen.getByRole('button', { name: 'Signing in…' })).toBeDisabled();
    expect(screen.getByRole('status')).toHaveTextContent('Checking your credentials…');
    expect(screen.getByLabelText('Email address')).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Signing in…' }));
    expect(fetch).toHaveBeenCalledTimes(1);
    await act(async () => resolve(new Response(JSON.stringify(issued))));
    expect(await screen.findByText('Authenticated portal')).toBeVisible();
  });

  it('marks missing fields and rejects excessive UTF-8 bytes before any network call', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch');
    renderLogin();
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: /^Sign in$/ }));
    expect(screen.getByLabelText('Email address')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByLabelText('Password')).toHaveAttribute('aria-describedby', 'password-error');
    await user.type(screen.getByLabelText('Email address'), 'maya@example.com');
    await user.type(screen.getByLabelText('Password'), 'é'.repeat(37));
    await user.click(screen.getByRole('button', { name: /^Sign in$/ }));
    expect(screen.getByText('Use 12 to 72 UTF-8 bytes for your password.')).toBeVisible();
    expect(fetch).not.toHaveBeenCalled();
  });

  it('renders network failure and server field feedback without losing entered credentials', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new TypeError('offline'))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        code: 'VALIDATION_ERROR', message: 'Check the highlighted fields.', errors: { email: 'Use a valid email.' },
      }), { status: 400 }));
    renderLogin();
    const user = await selectDemo();
    await user.click(screen.getByRole('button', { name: /^Sign in$/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Unable to connect. Please try again.');
    await user.click(screen.getByRole('button', { name: /^Sign in$/ }));
    expect(await screen.findByText('Use a valid email.')).toBeVisible();
    expect(screen.getByLabelText('Email address')).toHaveValue('maya@example.com');
    expect(fetch).toHaveBeenCalledTimes(2);
  });

  it('clears malformed and expired storage and notifies listeners on sign-out', () => {
    for (const raw of ['invalid-json', 'null', JSON.stringify({ ...issued, token: 'short' }),
      JSON.stringify({ ...issued, expiresAt: '2000-01-01T00:00:00Z' })]) {
      sessionStorage.setItem('modern-banking.session', raw);
      expect(readSession()).toBeNull();
      expect(sessionStorage.length).toBe(0);
    }
    saveSession(issued);
    const ended = vi.fn();
    window.addEventListener('banking:session-ended', ended);
    clearSession();
    expect(readSession()).toBeNull();
    expect(ended).toHaveBeenCalledOnce();
    window.removeEventListener('banking:session-ended', ended);
  });

  it('clears protected 401 sessions but does not clear them for login rejection', async () => {
    saveSession(issued);
    vi.spyOn(globalThis, 'fetch').mockImplementation(async () => new Response(JSON.stringify({
      code: 'UNAUTHORIZED', message: 'Sign in to continue.', errors: {},
    }), { status: 401 }));
    await expect(api('/auth/login')).rejects.toThrow('Sign in to continue.');
    expect(readSession()).toEqual(issued);
    await expect(api('/auth/me')).rejects.toThrow('Sign in to continue.');
    await waitFor(() => expect(readSession()).toBeNull());
  });
});
