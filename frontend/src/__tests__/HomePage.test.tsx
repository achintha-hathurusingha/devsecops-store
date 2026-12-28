import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api/client';
import { HomePage } from '../pages/HomePage';
import type { PagedResponse, PublicListing } from '../types';

function listing(id: number, title: string): PublicListing {
  return {
    id,
    deviceType: 'PHONE',
    title,
    brand: 'Apple',
    model: 'A1',
    description: 'With box',
    condition: 'GOOD',
    storageGb: 128,
    batteryHealth: 90,
    priceLkr: 100000 + id,
    newPriceLkr: null,
    sellerName: 'Nimali Mobiles',
    sellerDistrict: 'KANDY',
    photoIds: [],
    createdAt: '2026-12-28T10:00:00Z',
  };
}

function page(items: PublicListing[]): PagedResponse<PublicListing> {
  return {
    items,
    page: 0,
    size: 9,
    totalElements: items.length,
    totalPages: 1,
    hasNext: false,
    hasPrevious: false,
    sort: 'newest',
  };
}

function Where() {
  const { pathname, search } = useLocation();
  return <p>{`At ${pathname}${search}`}</p>;
}

function renderHome() {
  render(
    <MemoryRouter>
      <Routes>
        <Route path="/" element={<HomePage />} />
        <Route path="/listings" element={<Where />} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('HomePage', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('shows the newest listing first and the others below, without repeating it', async () => {
    const search = vi.spyOn(api, 'searchListings').mockResolvedValue(page([listing(2, 'Newest'), listing(1, 'Older')]));
    renderHome();

    expect(await screen.findByRole('heading', { name: 'Just listed' })).toBeInTheDocument();
    expect(search).toHaveBeenCalledWith({ sort: 'newest', page: 0, size: 9 });
    expect(screen.getAllByRole('link', { name: /Newest/ })).toHaveLength(1);
    expect(screen.getByRole('link', { name: /Older/ })).toHaveAttribute('href', '/listings/1');
  });

  it('does not claim that protected payment is available', async () => {
    vi.spyOn(api, 'searchListings').mockResolvedValue(page([]));
    renderHome();

    expect(await screen.findByText('Nothing is for sale yet.')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Just listed' })).not.toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'How buying will work' })).toBeInTheDocument();
    expect(screen.getByText(/Paying through the site is not open yet/)).toBeInTheDocument();
  });

  it('searches safely with whatever the visitor types', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'searchListings').mockResolvedValue(page([]));
    renderHome();

    await user.type(screen.getByLabelText('Search phones and laptops'), '  S22 & case ');
    await user.click(screen.getByRole('button', { name: 'Search' }));
    expect(screen.getByText('At /listings?q=S22+%26+case')).toBeInTheDocument();
  });

  it('recovers when the listings fail to load', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'searchListings')
      .mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce(page([listing(3, 'Back again')]));
    renderHome();

    expect(await screen.findByRole('alert')).toHaveTextContent("didn't load");
    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('link', { name: /Back again/ })).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });
});
