import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { ListingCard } from '../components/ListingCard';
import type { PublicListing } from '../types';
import { savingOf } from '../utils/format';

const listing: PublicListing = {
  id: 7,
  deviceType: 'PHONE',
  title: 'iPhone 13',
  brand: 'Apple',
  model: 'A2633',
  description: 'With box',
  condition: 'GOOD',
  storageGb: 128,
  batteryHealth: 87,
  priceLkr: 142000,
  newPriceLkr: 239900,
  sellerName: 'Nimali Mobiles',
  sellerDistrict: 'KANDY',
  photoIds: [1],
  createdAt: '2026-12-28T10:00:00Z',
};

function renderCard(changes: Partial<PublicListing> = {}) {
  render(
    <MemoryRouter>
      <ListingCard listing={{ ...listing, ...changes }} />
    </MemoryRouter>,
  );
  return screen.getByRole('link');
}

describe('savingOf', () => {
  it.each([
    [{ priceLkr: 142000, newPriceLkr: 239900 }, { amount: 97900, percent: 40 }],
    [{ priceLkr: 1, newPriceLkr: 3 }, { amount: 2, percent: 66 }],
  ])('rounds the percentage down for %o', (prices, saving) => {
    expect(savingOf({ condition: 'GOOD', ...prices })).toEqual(saving);
  });

  it.each([
    ['no figure was given', 100, null],
    ['the prices are equal', 100, 100],
    ['the price was later raised above the new price', 120, 100],
    ['the saving is under 1%', 199, 200],
  ])('shows nothing when %s', (_, priceLkr, newPriceLkr) => {
    expect(savingOf({ condition: 'GOOD', priceLkr, newPriceLkr })).toBeNull();
  });

  it('never compares an item sold for parts with a working new one', () => {
    expect(savingOf({ condition: 'FOR_PARTS', priceLkr: 14500, newPriceLkr: 58900 })).toBeNull();
  });
});

describe('ListingCard', () => {
  it('shows the price, the saving and whose figure it is', () => {
    const card = renderCard();
    expect(card).toHaveTextContent('LKR 142,000');
    expect(card).toHaveTextContent('40% less than new');
    expect(card).toHaveTextContent("Saving uses the seller's new price.");
  });

  it('claims no saving without a price when new', () => {
    const card = renderCard({ newPriceLkr: null, photoIds: [] });
    expect(card).not.toHaveTextContent(/less than new|Saving/);
    expect(card).toHaveTextContent('No photo yet');
  });
});
