import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { SellPage } from '../pages/SellPage';
import type { SellerProfile } from '../types';

const pending: SellerProfile = {
  id: 3,
  displayName: 'Nimali Mobiles',
  district: 'NUWARA_ELIYA',
  phone: '0700000000',
  bio: 'Used phones',
  status: 'PENDING',
  rejectionReason: null,
  submittedAt: '2026-12-28T10:00:00Z',
  decidedAt: null,
};

function renderPage(signedIn = true) {
  if (signedIn) {
    localStorage.setItem('devops_store_token', 'jwt');
    vi.spyOn(api, 'me').mockResolvedValue({
      id: 7,
      email: 'nimali@devopsstore.local',
      fullName: 'Nimali Perera',
      role: 'CUSTOMER',
    });
  }
  render(
    <MemoryRouter>
      <AuthProvider>
        <SellPage />
      </AuthProvider>
    </MemoryRouter>,
  );
}

describe('SellPage', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('asks guests to sign in', () => {
    const load = vi.spyOn(api, 'getSellerProfile');
    renderPage(false);

    expect(screen.getByRole('link', { name: /sign in to continue/i })).toHaveAttribute('href', '/auth');
    expect(load).not.toHaveBeenCalled();
  });

  it('lets a new seller apply and then shows the application is pending', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getSellerProfile').mockRejectedValue(new ApiError(404, 'Not applied'));
    const apply = vi.spyOn(api, 'applyAsSeller').mockResolvedValue(pending);
    renderPage();

    expect(await screen.findByText(/never enter a real NIC/i)).toBeInTheDocument();
    await user.type(screen.getByLabelText(/display name/i), 'Nimali Mobiles');
    await user.selectOptions(screen.getByLabelText(/district/i), 'Nuwara Eliya');
    await user.type(screen.getByLabelText(/phone number/i), '0700000000');
    await user.type(screen.getByLabelText(/introduce yourself/i), 'Used phones');
    await user.click(screen.getByRole('button', { name: /send application/i }));

    expect(await screen.findByRole('heading', { name: /being reviewed/i })).toBeInTheDocument();
    expect(apply).toHaveBeenCalledWith('jwt', {
      displayName: 'Nimali Mobiles',
      district: 'NUWARA_ELIYA',
      phone: '0700000000',
      bio: 'Used phones',
    });
  });

  it('shows why an application was rejected, keeps the details and reports server errors', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getSellerProfile').mockResolvedValue({
      ...pending,
      status: 'REJECTED',
      rejectionReason: 'Please add more detail',
    });
    vi.spyOn(api, 'applyAsSeller').mockRejectedValue(
      new ApiError(400, 'Validation failed', { bio: 'Introduction is too long' }),
    );
    renderPage();

    expect(await screen.findByText('Please add more detail')).toBeInTheDocument();
    expect(screen.getByLabelText(/display name/i)).toHaveValue('Nimali Mobiles');
    await user.click(screen.getByRole('button', { name: /send application/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Introduction is too long');
    expect(screen.getByRole('button', { name: /send application/i })).toBeEnabled();
  });

  it('confirms approval', async () => {
    vi.spyOn(api, 'getSellerProfile').mockResolvedValue({ ...pending, status: 'APPROVED' });
    renderPage();

    expect(await screen.findByRole('heading', { name: /approved seller/i })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /manage my listings/i })).toHaveAttribute('href', '/sell/listings');
    expect(screen.queryByRole('button', { name: /send application/i })).not.toBeInTheDocument();
  });

  it('does not offer the form when the profile could not be loaded', async () => {
    vi.spyOn(api, 'getSellerProfile').mockRejectedValue(new ApiError(500, 'Server is down'));
    renderPage();

    expect(await screen.findByRole('alert')).toHaveTextContent('Server is down');
    expect(screen.queryByRole('button', { name: /send application/i })).not.toBeInTheDocument();
  });
});
