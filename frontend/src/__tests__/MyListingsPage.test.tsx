import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { MyListingsPage } from '../pages/MyListingsPage';
import type { MyListing, PagedResponse } from '../types';

const phoneListing: MyListing = {
  id: 11,
  deviceType: 'PHONE',
  title: 'Pixel 8 Pro',
  brand: 'Google',
  model: 'GC3VE',
  description: 'Clean screen and box',
  condition: 'LIKE_NEW',
  storageGb: 256,
  batteryHealth: 94,
  imei: '123456789012345',
  priceLkr: 195000,
  newPriceLkr: null,
  status: 'ACTIVE',
  saleState: 'FOR_SALE',
  photoIds: [],
  createdAt: '2026-12-28T10:00:00Z',
  updatedAt: '2026-12-28T10:00:00Z',
};

const laptopListing: MyListing = {
  id: 12,
  deviceType: 'LAPTOP',
  title: 'ThinkPad T14',
  brand: 'Lenovo',
  model: 'Gen 3',
  description: 'Light office use',
  condition: 'GOOD',
  storageGb: 512,
  batteryHealth: null,
  imei: null,
  priceLkr: 240000,
  newPriceLkr: null,
  status: 'PAUSED',
  saleState: 'FOR_SALE',
  photoIds: [],
  createdAt: '2026-12-28T11:00:00Z',
  updatedAt: '2026-12-28T11:00:00Z',
};

function paged(items: MyListing[], page = 0, totalPages = 1): PagedResponse<MyListing> {
  return {
    items,
    page,
    size: 10,
    totalElements: items.length,
    totalPages,
    hasNext: page + 1 < totalPages,
    hasPrevious: page > 0,
    sort: 'created_at_desc',
  };
}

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
        <MyListingsPage />
      </AuthProvider>
    </MemoryRouter>,
  );
}

describe('MyListingsPage', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('asks guests to sign in', () => {
    const load = vi.spyOn(api, 'listMyListings');
    renderPage(false);

    expect(screen.getByRole('link', { name: /sign in to continue/i })).toHaveAttribute('href', '/auth');
    expect(load).not.toHaveBeenCalled();
  });

  it('shows listings with details, links and empty state', async () => {
    vi.spyOn(api, 'listMyListings').mockResolvedValueOnce(paged([phoneListing, laptopListing]));
    renderPage();

    expect(await screen.findByRole('heading', { name: 'My listings' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'New listing' })).toHaveAttribute('href', '/sell/listings/new');
    expect(screen.getByRole('heading', { name: 'Pixel 8 Pro' })).toBeInTheDocument();
    expect(screen.getByText('LKR 195,000')).toBeInTheDocument();
    expect(screen.getByText('Google · GC3VE · Like New · 256 GB')).toBeInTheDocument();
    expect(screen.getByText('Active')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Edit Pixel 8 Pro' })).toHaveAttribute(
      'href',
      '/sell/listings/11/edit',
    );
    expect(screen.getByText('Paused')).toBeInTheDocument();
  });

  it('shows empty message when there are no listings', async () => {
    vi.spyOn(api, 'listMyListings').mockResolvedValue(paged([]));
    renderPage();

    expect(await screen.findByText('You have no listings yet.')).toBeInTheDocument();
  });

  it('tells unapproved sellers to apply first on 403', async () => {
    vi.spyOn(api, 'listMyListings').mockRejectedValue(new ApiError(403, 'Seller approval required'));
    renderPage();

    expect(await screen.findByText('You need to be an approved seller first.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /seller/i })).toHaveAttribute('href', '/sell');
  });

  it('pauses and then resumes a listing, disabling the button while running', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'listMyListings').mockResolvedValue(paged([phoneListing]));
    let finishPause: (value: MyListing) => void = () => {};
    const pause = vi.spyOn(api, 'pauseListing').mockImplementation(
      () =>
        new Promise((resolve) => {
          finishPause = resolve;
        }),
    );
    const resume = vi.spyOn(api, 'resumeListing').mockResolvedValue(phoneListing);
    renderPage();

    const pauseBtn = await screen.findByRole('button', { name: 'Pause Pixel 8 Pro' });
    await user.click(pauseBtn);
    expect(pauseBtn).toBeDisabled();

    await act(async () => finishPause({ ...phoneListing, status: 'PAUSED' }));
    expect(pause).toHaveBeenCalledWith('jwt', 11);
    expect(screen.getByText('Paused')).toBeInTheDocument();

    const resumeBtn = screen.getByRole('button', { name: 'Resume Pixel 8 Pro' });
    expect(resumeBtn).toBeEnabled();
    await user.click(resumeBtn);

    expect(await screen.findByText('Active')).toBeInTheDocument();
    expect(resume).toHaveBeenCalledWith('jwt', 11);
  });

  it('shows the conflict error when resuming a phone already in another active listing', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'listMyListings').mockResolvedValue(paged([{ ...phoneListing, status: 'PAUSED' }]));
    vi.spyOn(api, 'resumeListing').mockRejectedValue(
      new ApiError(409, 'This phone is already in another active listing'),
    );
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Resume Pixel 8 Pro' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'This phone is already in another active listing',
    );
    expect(screen.getByText('Paused')).toBeInTheDocument();
  });

  it('moves between pages and can retry after a failed load', async () => {
    const user = userEvent.setup();
    const list = vi
      .spyOn(api, 'listMyListings')
      .mockResolvedValueOnce(paged([phoneListing], 0, 2))
      .mockRejectedValueOnce(new ApiError(500, 'Server is down'))
      .mockResolvedValueOnce(paged([laptopListing], 1, 2))
      .mockResolvedValue(paged([phoneListing], 0, 2));
    renderPage();

    expect(await screen.findByText('Page 1 of 2')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Next' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Server is down');

    await user.click(screen.getByRole('button', { name: 'Next' }));
    expect(await screen.findByText('Page 2 of 2')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'ThinkPad T14' })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Previous' }));
    expect(await screen.findByText('Page 1 of 2')).toBeInTheDocument();
    expect(list).toHaveBeenLastCalledWith('jwt', 0, 10);
  });

  it('points to the deal instead of offering changes once someone is buying', async () => {
    vi.spyOn(api, 'listMyListings').mockResolvedValue(
      paged([
        { ...phoneListing, saleState: 'RESERVED' },
        { ...laptopListing, saleState: 'SOLD' },
      ]),
    );
    renderPage();

    expect(await screen.findByText('Reserved')).toBeInTheDocument();
    expect(screen.getByText('Sold')).toBeInTheDocument();
    expect(screen.getAllByRole('link', { name: 'See the deal' })).toHaveLength(2);
    expect(screen.queryByRole('link', { name: /^(Edit|View)/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^(Pause|Resume)/ })).not.toBeInTheDocument();
  });
});
