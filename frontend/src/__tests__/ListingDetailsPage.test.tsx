import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { ListingDetailsPage } from '../pages/ListingDetailsPage';
import type { PublicListing } from '../types';

const phoneListing: PublicListing = {
  id: 11,
  deviceType: 'PHONE',
  title: 'Pixel 8 Pro',
  brand: 'Google',
  model: 'GC3VE',
  description: 'Clean screen\nOriginal box included',
  condition: 'LIKE_NEW',
  storageGb: 256,
  batteryHealth: 94,
  priceLkr: 195000,
  sellerName: 'Nimali Mobiles',
  sellerDistrict: 'NUWARA_ELIYA',
  createdAt: '2026-12-28T10:00:00Z',
};

const laptopListing: PublicListing = {
  id: 12,
  deviceType: 'LAPTOP',
  title: 'ThinkPad T14',
  brand: 'Lenovo',
  model: 'Gen 3',
  description: 'Light office use',
  condition: 'GOOD',
  storageGb: 512,
  batteryHealth: null,
  priceLkr: 240000,
  sellerName: 'Colombo Tech',
  sellerDistrict: 'COLOMBO',
  createdAt: '2026-12-28T11:00:00Z',
};

function renderPage(initialEntry: string) {
  render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <Routes>
        <Route path="/listings/:id" element={<ListingDetailsPage />} />
        <Route path="/listings" element={<p>Listings page</p>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('ListingDetailsPage', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('shows details for a phone including IMEI privacy note', async () => {
    const get = vi.spyOn(api, 'getListing').mockResolvedValue(phoneListing);
    renderPage('/listings/11');

    expect(await screen.findByRole('heading', { name: 'Pixel 8 Pro' })).toBeInTheDocument();
    expect(get).toHaveBeenCalledWith(11);
    expect(screen.getByText('LKR 195,000')).toBeInTheDocument();
    expect(screen.getByText('Phone')).toBeInTheDocument();
    expect(screen.getByText('Google')).toBeInTheDocument();
    expect(screen.getByText('GC3VE')).toBeInTheDocument();
    expect(screen.getByText('Like New')).toBeInTheDocument();
    expect(screen.getByText('256 GB')).toBeInTheDocument();
    expect(screen.getByText('94%')).toBeInTheDocument();
    expect(screen.getByText(/Original box included/)).toBeInTheDocument();
    expect(screen.getByText('Sold by Nimali Mobiles, Nuwara Eliya')).toBeInTheDocument();
    expect(screen.getByText('Listed on 28 December 2026')).toBeInTheDocument();
    expect(
      screen.getByText("The seller gave this phone's IMEI. It is kept private to protect the owner."),
    ).toBeInTheDocument();
    expect(screen.getByText('Buying is coming soon. Never pay a seller outside this site.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Back to listings' })).toHaveAttribute('href', '/listings');
  });

  it('shows details for a laptop without battery health and omits the IMEI note', async () => {
    vi.spyOn(api, 'getListing').mockResolvedValue(laptopListing);
    renderPage('/listings/12');

    expect(await screen.findByRole('heading', { name: 'ThinkPad T14' })).toBeInTheDocument();
    expect(screen.getByText('Laptop')).toBeInTheDocument();
    expect(screen.getByText('Not stated')).toBeInTheDocument();
    expect(screen.getByText('Sold by Colombo Tech, Colombo')).toBeInTheDocument();
    expect(
      screen.queryByText("The seller gave this phone's IMEI. It is kept private to protect the owner."),
    ).not.toBeInTheDocument();
  });

  it('shows unavailable message on 404', async () => {
    const get = vi.spyOn(api, 'getListing').mockRejectedValue(new ApiError(404, 'Not found'));
    renderPage('/listings/99');

    expect(await screen.findByText('This listing is no longer available.')).toBeInTheDocument();
    expect(get).toHaveBeenCalledWith(99);
    expect(screen.getByRole('link', { name: 'Back to listings' })).toHaveAttribute('href', '/listings');
  });

  it.each(['/listings/abc', '/listings/0', '/listings/-3'])(
    'does not call the api and shows unavailable message for bad id %s',
    (entry) => {
      const get = vi.spyOn(api, 'getListing');
      renderPage(entry);

      expect(screen.getByText('This listing is no longer available.')).toBeInTheDocument();
      expect(screen.getByRole('link', { name: 'Back to listings' })).toHaveAttribute('href', '/listings');
      expect(get).not.toHaveBeenCalled();
    },
  );

  it('shows an alert for other errors', async () => {
    vi.spyOn(api, 'getListing').mockRejectedValue(new ApiError(500, 'Server is down'));
    renderPage('/listings/11');

    expect(await screen.findByRole('alert')).toHaveTextContent('Server is down');
    expect(screen.getByRole('link', { name: 'Back to listings' })).toHaveAttribute('href', '/listings');
  });
});
