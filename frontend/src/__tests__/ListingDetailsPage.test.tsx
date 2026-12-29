import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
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
  newPriceLkr: null,
  sellerName: 'Nimali Mobiles',
  sellerDistrict: 'NUWARA_ELIYA',
  photoIds: [],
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
  newPriceLkr: null,
  sellerName: 'Colombo Tech',
  sellerDistrict: 'COLOMBO',
  photoIds: [],
  createdAt: '2026-12-28T11:00:00Z',
};

function renderPage(initialEntry: string) {
  render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <AuthProvider>
        <Routes>
          <Route path="/listings/:id" element={<ListingDetailsPage />} />
          <Route path="/listings" element={<p>Listings page</p>} />
        </Routes>
      </AuthProvider>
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
    expect(screen.getByRole('link', { name: 'Sign in to buy' })).toBeInTheDocument();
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

  it('shows the saving and says whose figure it is', async () => {
    vi.spyOn(api, 'getListing').mockResolvedValue({ ...phoneListing, newPriceLkr: 300000 });
    renderPage('/listings/11');

    expect(await screen.findByText('LKR 105,000 less than new (35%)')).toBeInTheDocument();
    expect(screen.getByText(/The seller says it costs LKR 300,000 new/)).toBeInTheDocument();
    expect(screen.getByText(/Nobody from this site has inspected the item/)).toBeInTheDocument();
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

  it('shows nothing for photos when there are none', async () => {
    vi.spyOn(api, 'getListing').mockResolvedValue(phoneListing);
    renderPage('/listings/11');

    expect(await screen.findByRole('heading', { name: 'Pixel 8 Pro' })).toBeInTheDocument();
    expect(screen.queryByRole('img')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /show photo/i })).not.toBeInTheDocument();
  });

  it('shows a single large photo without thumbnails', async () => {
    vi.spyOn(api, 'getListing').mockResolvedValue({ ...phoneListing, photoIds: [101] });
    renderPage('/listings/11');

    const img = await screen.findByRole('img', { name: 'Photo 1 of Pixel 8 Pro' });
    expect(img).toHaveAttribute('src', '/api/v1/listings/11/photos/101');
    expect(screen.queryByRole('button', { name: /show photo/i })).not.toBeInTheDocument();
  });

  it('switches the large photo when thumbnail buttons are clicked', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getListing').mockResolvedValue({ ...phoneListing, photoIds: [101, 102, 103] });
    renderPage('/listings/11');

    const mainImg = await screen.findByRole('img', { name: 'Photo 1 of Pixel 8 Pro' });
    expect(mainImg).toHaveAttribute('src', '/api/v1/listings/11/photos/101');

    const thumb1 = screen.getByRole('button', { name: 'Show photo 1' });
    const thumb2 = screen.getByRole('button', { name: 'Show photo 2' });
    const thumb3 = screen.getByRole('button', { name: 'Show photo 3' });
    expect(thumb1).toHaveAttribute('aria-pressed', 'true');
    expect(thumb2).toHaveAttribute('aria-pressed', 'false');
    expect(thumb3).toHaveAttribute('aria-pressed', 'false');

    await user.click(thumb2);

    const updatedImg = screen.getByRole('img', { name: 'Photo 2 of Pixel 8 Pro' });
    expect(updatedImg).toHaveAttribute('src', '/api/v1/listings/11/photos/102');
    expect(thumb1).toHaveAttribute('aria-pressed', 'false');
    expect(thumb2).toHaveAttribute('aria-pressed', 'true');
  });
});
