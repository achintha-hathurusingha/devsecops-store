import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { AuthPage } from '../pages/AuthPage';

describe('AuthPage', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('toggles between sign-in and registration modes and shows redirect notice', async () => {
    const user = userEvent.setup();
    render(
      <MemoryRouter initialEntries={[{ pathname: '/auth', state: { message: 'Sign in first.' } }]}>
        <AuthProvider>
          <AuthPage />
        </AuthProvider>
      </MemoryRouter>,
    );

    expect(screen.getByText('Sign in first.')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: /sign in to safehand/i })).toBeInTheDocument();
    expect(screen.queryByLabelText(/full name/i)).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /create an account/i }));
    expect(screen.getByRole('heading', { name: /create your account/i })).toBeInTheDocument();
    expect(screen.getByLabelText(/full name/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /^sign in$/i }));
    expect(screen.getByRole('heading', { name: /sign in to safehand/i })).toBeInTheDocument();
  });

  it('logs in and registers successfully and displays field and generic errors', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'login')
      .mockRejectedValueOnce(new ApiError(400, 'Validation failed', { email: 'Email invalid' }))
      .mockResolvedValueOnce({
        token: 'jwt-login',
        user: { id: 1, email: 'ada@test.local', fullName: 'Ada', role: 'CUSTOMER' },
      });
    vi.spyOn(api, 'me').mockResolvedValue({
      id: 1,
      email: 'ada@test.local',
      fullName: 'Ada',
      role: 'CUSTOMER',
    });
    vi.spyOn(api, 'register')
      .mockRejectedValueOnce(new Error('Account exists'))
      .mockResolvedValueOnce({
        token: 'jwt-reg',
        user: { id: 2, email: 'grace@test.local', fullName: 'Grace', role: 'CUSTOMER' },
      });

    render(
      <MemoryRouter initialEntries={['/auth']}>
        <AuthProvider>
          <Routes>
            <Route path="/auth" element={<AuthPage />} />
            <Route path="/" element={<div>Home Redirected</div>} />
          </Routes>
        </AuthProvider>
      </MemoryRouter>,
    );

    await user.type(screen.getByLabelText(/email address/i), 'ada@test.local');
    await user.type(screen.getByLabelText(/password/i), 'StrongPass123!');
    await user.click(screen.getByRole('button', { name: /^sign in$/i }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Email invalid');

    await user.click(screen.getByRole('button', { name: /^sign in$/i }));
    await waitFor(() => {
      expect(screen.getByText('Home Redirected')).toBeInTheDocument();
    });
    expect(localStorage.getItem('devops_store_token')).toBe('jwt-login');

    // Also test registration error & success
    localStorage.clear();
    render(
      <MemoryRouter initialEntries={['/auth']}>
        <AuthProvider>
          <Routes>
            <Route path="/auth" element={<AuthPage />} />
            <Route path="/" element={<div>Registered Home</div>} />
          </Routes>
        </AuthProvider>
      </MemoryRouter>,
    );

    await user.click(screen.getByRole('button', { name: /create an account/i }));
    await user.type(screen.getByLabelText(/full name/i), 'Grace Hopper');
    await user.type(screen.getAllByLabelText(/email address/i)[0], 'grace@test.local');
    await user.type(screen.getAllByLabelText(/password/i)[0], 'StrongPass123!');
    await user.click(screen.getByRole('button', { name: /create account/i }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Account exists');

    await user.click(screen.getByRole('button', { name: /create account/i }));
    await waitFor(() => {
      expect(screen.getByText('Registered Home')).toBeInTheDocument();
    });
  });
});
