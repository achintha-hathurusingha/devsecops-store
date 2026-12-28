import type { PublicListing } from '../types';

/** Formats a price such as 125000 as "LKR 125,000". */
export function formatLkr(amount: number): string {
  return `LKR ${amount.toLocaleString('en-US', { maximumFractionDigits: 2 })}`;
}

export interface Saving {
  amount: number;
  percent: number;
}

/**
 * How much less a listing costs than the same item new, based on the seller's figure. Returns null when
 * there is nothing honest to show: no figure, a saving that would round down to 0%, or an item sold for
 * parts, which cannot be compared with a working new one.
 */
export function savingOf(
  listing: Pick<PublicListing, 'condition' | 'priceLkr' | 'newPriceLkr'>,
): Saving | null {
  if (listing.condition === 'FOR_PARTS') return null;
  // During a rolling deploy an older backend may leave the field out, so this also covers undefined.
  if (!listing.newPriceLkr || listing.newPriceLkr <= listing.priceLkr) return null;
  const amount = listing.newPriceLkr - listing.priceLkr;
  // Rounded down, so the site never claims more than the real saving.
  const percent = Math.floor((amount / listing.newPriceLkr) * 100);
  return percent < 1 ? null : { amount, percent };
}

/** Turns an API constant such as NUWARA_ELIYA into "Nuwara Eliya". */
export function humanize(value: string): string {
  return value
    .toLowerCase()
    .split('_')
    .map((word) => word.charAt(0).toUpperCase() + word.slice(1))
    .join(' ');
}
