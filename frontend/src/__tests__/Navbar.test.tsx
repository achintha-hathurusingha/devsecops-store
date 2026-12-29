import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api/client';
import { Navbar } from '../components/Navbar';
import { AuthProvider } from '../context/AuthContext';
import { CartProvider } from '../context/CartContext';

describe('Navbar', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('renders guest sign-in link when unauthenticated', () => {
    render(
      <MemoryRouter>
        <AuthProvider>
          <CartProvider>
            <Navbar />
          </CartProvider>
        </AuthProvider>
      </MemoryRouter>,
    );

    expect(screen.getByRole('link', { name: /sign in/i })).toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /orders/i })).not.toBeInTheDocument();
    expect(screen.queryByRole('link', { name: /admin/i })).not.toBeInTheDocument();
    // The cart belongs to the old gear shop, so it stays out of the way until it holds something.
    expect(screen.queryByRole('link', { name: /cart/i })).not.toBeInTheDocument();
  });

  it('renders admin link, cart badge, and signs out cleanly', async () => {
    const user = userEvent.setup();
    localStorage.setItem('devops_store_token', 'admin-jwt');
    vi.spyOn(api, 'me').mockResolvedValue({
      id: 1,
      email: 'admin@devopsstore.local',
      fullName: 'Store Admin',
      role: 'ADMIN',
    });
    vi.spyOn(api, 'getCart').mockResolvedValue({
      items: [],
      totalItems: 3,
      subtotal: 150,
    });

    render(
      <MemoryRouter>
        <AuthProvider>
          <CartProvider>
            <Navbar />
          </CartProvider>
        </AuthProvider>
      </MemoryRouter>,
    );

    await waitFor(() => {
      expect(screen.getByText('Store Admin')).toBeInTheDocument();
    });
    expect(screen.getByRole('link', { name: /admin/i })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Deals' })).toHaveAttribute('href', '/deals');
    expect(screen.getByRole('link', { name: 'Disputes' })).toHaveAttribute('href', '/moderation');
    expect(screen.getByRole('link', { name: /orders/i })).toBeInTheDocument();
    expect(screen.getByTestId('cart-badge')).toHaveTextContent('3');

    await user.click(screen.getByRole('button', { name: /sign out/i }));
    expect(screen.getByRole('link', { name: /sign in/i })).toBeInTheDocument();
    expect(localStorage.getItem('devops_store_token')).toBeNull();
  });
});
