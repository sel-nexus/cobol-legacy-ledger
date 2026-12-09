import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import RegisterPage from './RegisterPage';

/** Mount signup with real, observable link navigation. */
function mount() {
  render(
    <MemoryRouter initialEntries={['/register']}>
      <Routes>
        <Route path="/register" element={<RegisterPage />} />
        <Route path="/login" element={<h1>Sign in destination</h1>} />
      </Routes>
    </MemoryRouter>,
  );
}

/** Enter valid customer credentials through labeled controls. */
async function fill() {
  const user = userEvent.setup();
  await user.type(screen.getByLabelText('Full name'), ' Nora Reed ');
  await user.type(screen.getByLabelText('Email address'), 'NORA@EXAMPLE.COM');
  await user.type(screen.getByLabelText('Password'), 'New-customer-2026');
  return user;
}

describe('Customer registration', () => {
  it('renders the returned identity without storing a session and links to sign-in', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({
      id: 'new-id', name: 'Nora Reed', email: 'nora@example.com',
    }), { status: 201 }));
    mount();
    const user = await fill();
    await user.click(screen.getByRole('button', { name: /^Create profile$/ }));
    expect(await screen.findByRole('status')).toHaveTextContent('Your profile is ready, Nora Reed.');
    expect(screen.getByText(/Registered as nora@example.com/)).toBeVisible();
    expect(sessionStorage.length).toBe(0);
    expect(fetch.mock.calls[0][0]).toBe('/api/v1/auth/register');
    expect(JSON.parse(fetch.mock.calls[0][1]?.body as string)).toEqual({
      name: 'Nora Reed', email: 'nora@example.com', password: 'New-customer-2026',
    });
    await user.click(screen.getByRole('link', { name: 'Continue to sign in' }));
    expect(await screen.findByRole('heading', { name: 'Sign in destination' })).toBeVisible();
  });

  it('marks empty fields accessibly and blocks invalid names and UTF-8 overflow locally', async () => {
    const fetch = vi.spyOn(globalThis, 'fetch');
    mount();
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: /^Create profile$/ }));
    expect(screen.getAllByRole('alert')).toHaveLength(3);
    expect(screen.getByLabelText('Full name')).toHaveAttribute('aria-describedby', 'name-error');
    await user.type(screen.getByLabelText('Full name'), '<script>');
    await user.type(screen.getByLabelText('Email address'), 'nora@example.com');
    await user.type(screen.getByLabelText('Password'), 'é'.repeat(37));
    await user.click(screen.getByRole('button', { name: /^Create profile$/ }));
    expect(screen.getByLabelText('Full name')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByLabelText('Password')).toHaveAttribute('aria-invalid', 'true');
    expect(fetch).not.toHaveBeenCalled();
  });

  it('shows duplicate field feedback and preserves credentials for correction', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response(JSON.stringify({
      code: 'DUPLICATE_EMAIL', message: 'Sign in instead.', errors: { email: 'This email is already registered.' },
    }), { status: 409 }));
    mount();
    const user = await fill();
    await user.click(screen.getByRole('button', { name: /^Create profile$/ }));
    expect(await screen.findByText('This email is already registered.')).toBeVisible();
    expect(screen.getByLabelText('Email address')).toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByLabelText('Password')).toHaveValue('New-customer-2026');
    expect(screen.getByRole('button', { name: /^Create profile$/ })).toBeEnabled();
    expect(sessionStorage.length).toBe(0);
  });

  it('shows network errors and server validation and permits a retry', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new TypeError('offline'))
      .mockResolvedValueOnce(new Response(JSON.stringify({
        code: 'VALIDATION_ERROR', message: 'Check the highlighted fields.', errors: { name: 'Use a valid name.' },
      }), { status: 400 }));
    mount();
    const user = await fill();
    await user.click(screen.getByRole('button', { name: /^Create profile$/ }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Unable to connect. Please try again.');
    await user.click(screen.getByRole('button', { name: /^Create profile$/ }));
    expect(await screen.findByText('Use a valid name.')).toBeVisible();
    expect(screen.getByLabelText('Full name')).toHaveValue(' Nora Reed ');
  });

  it('announces loading and prevents repeated submissions until completion', async () => {
    let resolve!: (response: Response) => void;
    const fetch = vi.spyOn(globalThis, 'fetch').mockImplementation(() => new Promise((done) => { resolve = done; }));
    mount();
    const user = await fill();
    await user.click(screen.getByRole('button', { name: /^Create profile$/ }));
    expect(screen.getByRole('status')).toHaveTextContent('Creating your customer identity…');
    expect(screen.getByLabelText('Full name')).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Creating profile…' }));
    expect(fetch).toHaveBeenCalledTimes(1);
    await act(async () => resolve(new Response(JSON.stringify({ id: 'id', name: 'Nora Reed', email: 'nora@example.com' }), { status: 201 })));
    expect(await screen.findByText('Your profile is ready, Nora Reed.')).toBeVisible();
  });

  it('provides sign-in navigation before registration', async () => {
    mount();
    await userEvent.setup().click(screen.getByRole('link', { name: /^Sign in$/ }));
    expect(await screen.findByRole('heading', { name: 'Sign in destination' })).toBeVisible();
  });
});
