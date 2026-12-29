import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { BuyBox } from '../components/BuyBox';
import { AuthProvider } from '../context/AuthContext';
import { AuthPage } from '../pages/AuthPage';
import type { DealDetails, PublicListing } from '../types';

const listing = { id: 11, priceLkr: 195000 } as PublicListing;

function renderBox() {
  render(
    <MemoryRouter initialEntries={['/listings/11']}>
      <AuthProvider>
        <Routes>
          <Route path="/listings/11" element={<BuyBox listing={listing} />} />
          <Route path="/auth" element={<AuthPage />} />
          <Route path="/deals/9" element={<p>Deal page</p>} />
        </Routes>
      </AuthProvider>
    </MemoryRouter>,
  );
}

describe('BuyBox', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('brings a guest back to the item after they sign in', async () => {
    const user = userEvent.setup();
    const buyer = { id: 7, email: 'n@example.com', fullName: 'N', role: 'CUSTOMER' as const };
    vi.spyOn(api, 'login').mockResolvedValue({ token: 'jwt', user: buyer });
    vi.spyOn(api, 'me').mockResolvedValue(buyer);
    renderBox();

    await user.click(screen.getByRole('link', { name: 'Sign in to buy' }));
    await user.type(screen.getByLabelText(/email/i), 'n@example.com');
    await user.type(screen.getByLabelText(/password/i), 'MadeUpPass123!');
    await user.click(screen.getByRole('button', { name: /^sign in$/i }));
    expect(await screen.findByRole('button', { name: 'Buy this item' })).toBeInTheDocument();
  });

  it('sends the price the buyer saw, and the same key when they try again', async () => {
    const user = userEvent.setup();
    localStorage.setItem('devops_store_token', 'jwt');
    vi.spyOn(api, 'me').mockResolvedValue({ id: 7, email: 'n@example.com', fullName: 'N', role: 'CUSTOMER' });
    const start = vi
      .spyOn(api, 'startDeal')
      .mockRejectedValueOnce(new ApiError(503, 'Please try again'))
      .mockResolvedValueOnce({ summary: { id: 9 } } as DealDetails);
    renderBox();

    await user.click(screen.getByRole('button', { name: 'Buy this item' }));
    await user.type(screen.getByLabelText('Delivery address (made-up)'), '12 Made-up Road, Galle');
    await user.click(screen.getByRole('button', { name: 'Reserve it for me' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Please try again');
    await user.click(screen.getByRole('button', { name: 'Reserve it for me' }));

    expect(await screen.findByText('Deal page')).toBeInTheDocument();
    expect(start).toHaveBeenLastCalledWith(
      'jwt',
      { listingId: 11, expectedPriceLkr: 195000, deliveryAddress: '12 Made-up Road, Galle' },
      expect.stringMatching(/^[A-Za-z0-9-]{8,64}$/),
    );
    expect(start.mock.calls[0][2]).toBe(start.mock.calls[1][2]);
  });
});
