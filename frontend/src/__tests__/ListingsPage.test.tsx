import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useNavigate } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { ListingsPage } from '../pages/ListingsPage';
import type { PagedResponse, PublicListing } from '../types';

const phoneListing: PublicListing = {
  id: 11,
  deviceType: 'PHONE',
  title: 'Pixel 8 Pro',
  brand: 'Google',
  model: 'GC3VE',
  description: 'Clean screen and box',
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

function paged(
  items: PublicListing[],
  page = 0,
  totalPages = 1,
  totalElements = items.length,
): PagedResponse<PublicListing> {
  return {
    items,
    page,
    size: 12,
    totalElements,
    totalPages,
    hasNext: page + 1 < totalPages,
    hasPrevious: page > 0,
    sort: 'newest',
  };
}

function BackButton() {
  const navigate = useNavigate();
  return (
    <button type="button" onClick={() => navigate(-1)}>
      Back
    </button>
  );
}

function renderPage(initialEntry = '/listings') {
  render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <BackButton />
      <Routes>
        <Route path="/listings" element={<ListingsPage />} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('ListingsPage', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('reads filters from the URL, sends them exactly and renders listing cards', async () => {
    const search = vi.spyOn(api, 'searchListings').mockResolvedValue(paged([phoneListing], 2, 3, 1));
    renderPage(
      '/listings?q=pixel&deviceType=PHONE&condition=LIKE_NEW&district=NUWARA_ELIYA&minPrice=100000&maxPrice=250000&minStorage=128&sort=price_asc&page=2',
    );

    expect(await screen.findByRole('heading', { name: 'Used phones and laptops' })).toBeInTheDocument();
    expect(search).toHaveBeenCalledWith({
      q: 'pixel',
      deviceType: 'PHONE',
      condition: 'LIKE_NEW',
      district: 'NUWARA_ELIYA',
      minPrice: '100000',
      maxPrice: '250000',
      minStorage: '128',
      sort: 'price_asc',
      page: 2,
      size: 12,
    });

    expect(screen.getByLabelText('Search')).toHaveValue('pixel');
    expect(screen.getByLabelText('Device type')).toHaveValue('PHONE');
    expect(screen.getByLabelText('Condition')).toHaveValue('LIKE_NEW');
    expect(screen.getByLabelText('District')).toHaveValue('NUWARA_ELIYA');
    expect(screen.getByLabelText('Min price (LKR)')).toHaveValue(100000);
    expect(screen.getByLabelText('Max price (LKR)')).toHaveValue(250000);
    expect(screen.getByLabelText('Min storage (GB)')).toHaveValue(128);
    expect(screen.getByLabelText('Sort by')).toHaveValue('price_asc');

    expect(await screen.findByText('1 listing found')).toBeInTheDocument();
    const cardLink = screen.getByRole('link', { name: /Pixel 8 Pro/i });
    expect(cardLink).toHaveAttribute('href', '/listings/11');
    expect(screen.getByRole('heading', { name: 'Pixel 8 Pro' })).toBeInTheDocument();
    expect(screen.getByText('LKR 195,000')).toBeInTheDocument();
    expect(cardLink).toHaveTextContent('ConditionLike New');
    expect(cardLink).toHaveTextContent('Battery94%');
    expect(cardLink).toHaveTextContent('Storage256 GB');
    expect(cardLink).toHaveTextContent('Approved seller, Nuwara Eliya');
  });

  it('ignores invalid URL values', async () => {
    const search = vi.spyOn(api, 'searchListings').mockResolvedValue(paged([laptopListing], 0, 1, 1));
    renderPage('/listings?deviceType=TABLET&condition=BROKEN&district=MARS&sort=random&page=-2');

    expect(await screen.findByRole('heading', { name: 'ThinkPad T14' })).toBeInTheDocument();
    expect(search).toHaveBeenCalledWith({
      sort: 'newest',
      page: 0,
      size: 12,
    });
    expect(screen.getByLabelText('Device type')).toHaveValue('');
    expect(screen.getByLabelText('Condition')).toHaveValue('');
    expect(screen.getByLabelText('District')).toHaveValue('');
    expect(screen.getByLabelText('Sort by')).toHaveValue('newest');
    expect(screen.getByRole('link', { name: /ThinkPad T14/ })).toHaveTextContent('BatteryNot stated');
  });

  it('applies filters on submit and resets page to 0', async () => {
    const user = userEvent.setup();
    const search = vi
      .spyOn(api, 'searchListings')
      .mockResolvedValueOnce(paged([phoneListing], 2, 3, 25))
      .mockResolvedValueOnce(paged([laptopListing], 0, 1, 1));
    renderPage('/listings?q=old&page=2');

    expect(await screen.findByText('25 listings found')).toBeInTheDocument();

    await user.clear(screen.getByLabelText('Search'));
    await user.type(screen.getByLabelText('Search'), 'thinkpad');
    await user.selectOptions(screen.getByLabelText('Device type'), 'LAPTOP');
    await user.selectOptions(screen.getByLabelText('Condition'), 'GOOD');
    await user.selectOptions(screen.getByLabelText('District'), 'COLOMBO');
    await user.type(screen.getByLabelText('Min price (LKR)'), '150000');
    await user.type(screen.getByLabelText('Max price (LKR)'), '300000');
    await user.type(screen.getByLabelText('Min storage (GB)'), '512');
    await user.selectOptions(screen.getByLabelText('Sort by'), 'price_desc');
    expect(search).toHaveBeenCalledTimes(1);

    await user.click(screen.getByRole('button', { name: 'Search' }));

    expect(await screen.findByRole('heading', { name: 'ThinkPad T14' })).toBeInTheDocument();
    expect(search).toHaveBeenLastCalledWith({
      q: 'thinkpad',
      deviceType: 'LAPTOP',
      condition: 'GOOD',
      district: 'COLOMBO',
      minPrice: '150000',
      maxPrice: '300000',
      minStorage: '512',
      sort: 'price_desc',
      page: 0,
      size: 12,
    });
  });

  it('clears all filters and resets the form', async () => {
    const user = userEvent.setup();
    const search = vi
      .spyOn(api, 'searchListings')
      .mockResolvedValueOnce(paged([phoneListing], 1, 2, 13))
      .mockResolvedValueOnce(paged([phoneListing, laptopListing], 0, 1, 2));
    renderPage('/listings?q=pixel&deviceType=PHONE&sort=price_asc&page=1');

    expect(await screen.findByText('13 listings found')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Clear filters' }));

    expect(await screen.findByText('2 listings found')).toBeInTheDocument();
    expect(search).toHaveBeenLastCalledWith({
      sort: 'newest',
      page: 0,
      size: 12,
    });
    expect(screen.getByLabelText('Search')).toHaveValue('');
    expect(screen.getByLabelText('Device type')).toHaveValue('');
    expect(screen.getByLabelText('Sort by')).toHaveValue('newest');
  });

  it('moves between pages', async () => {
    const user = userEvent.setup();
    const search = vi
      .spyOn(api, 'searchListings')
      .mockResolvedValueOnce(paged([phoneListing], 0, 2, 13))
      .mockResolvedValueOnce(paged([laptopListing], 1, 2, 13))
      .mockResolvedValueOnce(paged([phoneListing], 0, 2, 13));
    renderPage('/listings?q=device');

    expect(await screen.findByText('Page 1 of 2')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Previous' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Next' })).toBeEnabled();

    await user.click(screen.getByRole('button', { name: 'Next' }));
    expect(await screen.findByText('Page 2 of 2')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'ThinkPad T14' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Previous' })).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Next' })).toBeDisabled();
    expect(search).toHaveBeenLastCalledWith({
      q: 'device',
      sort: 'newest',
      page: 1,
      size: 12,
    });

    await user.click(screen.getByRole('button', { name: 'Previous' }));
    expect(await screen.findByText('Page 1 of 2')).toBeInTheDocument();
    expect(search).toHaveBeenLastCalledWith({
      q: 'device',
      sort: 'newest',
      page: 0,
      size: 12,
    });
  });

  it('shows empty state when no listings match', async () => {
    vi.spyOn(api, 'searchListings').mockResolvedValue(paged([], 0, 0, 0));
    renderPage('/listings?q=nokia');

    expect(await screen.findByText('0 listings found')).toBeInTheDocument();
    expect(screen.getByText('No listings match your search.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Next' })).not.toBeInTheDocument();

    await userEvent.setup().click(screen.getByRole('button', { name: 'Show all listings' }));
    expect(await screen.findByText('Nothing is for sale yet.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Sell something' })).toHaveAttribute('href', '/sell');
  });

  it('says how many filters are set and opens them on request', async () => {
    vi.spyOn(api, 'searchListings').mockResolvedValue(paged([phoneListing]));
    renderPage('/listings?q=pixel&deviceType=PHONE&minPrice=1000&sort=price_asc');

    const toggle = await screen.findByRole('button', { name: 'Filters (2)' });
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    await userEvent.setup().click(toggle);
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
  });

  it('shows error and repeats search when Try again is clicked', async () => {
    const user = userEvent.setup();
    const search = vi
      .spyOn(api, 'searchListings')
      .mockRejectedValueOnce(new ApiError(500, 'Server is down'))
      .mockResolvedValueOnce(paged([phoneListing], 0, 1, 1));
    renderPage();

    expect(await screen.findByRole('alert')).toHaveTextContent('Server is down');
    await user.click(screen.getByRole('button', { name: 'Try again' }));

    expect(await screen.findByRole('heading', { name: 'Pixel 8 Pro' })).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(search).toHaveBeenCalledTimes(2);
  });

  it('ignores a slow earlier answer after a newer search starts', async () => {
    const user = userEvent.setup();
    let finishFirst: (value: PagedResponse<PublicListing>) => void = () => {};
    vi.spyOn(api, 'searchListings')
      .mockImplementationOnce(
        () =>
          new Promise((resolve) => {
            finishFirst = resolve;
          }),
      )
      .mockResolvedValueOnce(paged([laptopListing], 0, 1, 1));
    renderPage();

    await user.type(screen.getByLabelText('Search'), 'thinkpad');
    await user.click(screen.getByRole('button', { name: 'Search' }));

    expect(await screen.findByRole('heading', { name: 'ThinkPad T14' })).toBeInTheDocument();

    await act(async () => finishFirst(paged([phoneListing], 0, 1, 1)));

    expect(screen.getByRole('heading', { name: 'ThinkPad T14' })).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Pixel 8 Pro' })).not.toBeInTheDocument();
  });

  it('restores form values and repeats the previous search on browser Back', async () => {
    const user = userEvent.setup();
    const search = vi
      .spyOn(api, 'searchListings')
      .mockResolvedValueOnce(paged([phoneListing], 0, 1, 1))
      .mockResolvedValueOnce(paged([laptopListing], 0, 1, 1))
      .mockResolvedValueOnce(paged([phoneListing], 0, 1, 1));
    renderPage('/listings?q=pixel&deviceType=PHONE');

    expect(await screen.findByRole('heading', { name: 'Pixel 8 Pro' })).toBeInTheDocument();

    await user.clear(screen.getByLabelText('Search'));
    await user.type(screen.getByLabelText('Search'), 'thinkpad');
    await user.selectOptions(screen.getByLabelText('Device type'), 'LAPTOP');
    await user.click(screen.getByRole('button', { name: 'Search' }));

    expect(await screen.findByRole('heading', { name: 'ThinkPad T14' })).toBeInTheDocument();
    expect(screen.getByLabelText('Search')).toHaveValue('thinkpad');
    expect(screen.getByLabelText('Device type')).toHaveValue('LAPTOP');

    await user.click(screen.getByRole('button', { name: 'Back' }));

    expect(await screen.findByRole('heading', { name: 'Pixel 8 Pro' })).toBeInTheDocument();
    expect(screen.getByLabelText('Search')).toHaveValue('pixel');
    expect(screen.getByLabelText('Device type')).toHaveValue('PHONE');
    expect(search).toHaveBeenLastCalledWith({
      q: 'pixel',
      deviceType: 'PHONE',
      sort: 'newest',
      page: 0,
      size: 12,
    });
  });

  it('shows the cover photo when available and device placeholders when there are no photos', async () => {
    vi.spyOn(api, 'searchListings').mockResolvedValue(
      paged([{ ...phoneListing, photoIds: [101, 102] }, laptopListing], 0, 1, 2),
    );
    renderPage();

    const phoneCard = await screen.findByRole('link', { name: /Pixel 8 Pro/i });
    const cover = phoneCard.querySelector('img');
    expect(cover).not.toBeNull();
    expect(cover).toHaveAttribute('src', '/api/v1/listings/11/photos/101');
    expect(cover).toHaveAttribute('alt', '');
    expect(cover).toHaveAttribute('loading', 'lazy');

    const laptopCard = screen.getByRole('link', { name: /ThinkPad T14/i });
    expect(laptopCard.querySelector('img')).toBeNull();
    expect(laptopCard.querySelector('svg')).toBeInTheDocument();
  });

  it('shows a phone placeholder icon when a phone listing has no photos', async () => {
    vi.spyOn(api, 'searchListings').mockResolvedValue(paged([phoneListing], 0, 1, 1));
    renderPage();

    const phoneCard = await screen.findByRole('link', { name: /Pixel 8 Pro/i });
    expect(phoneCard.querySelector('img')).toBeNull();
    expect(phoneCard.querySelector('svg')).toBeInTheDocument();
  });
});
