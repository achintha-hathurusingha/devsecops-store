import { useRef, useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { ApiError, api } from '../api/client';
import { useAuth } from '../context/AuthContext';
import type { PublicListing } from '../types';
import { generateIdempotencyKey } from '../utils/idempotency';
import { fieldClass, primaryButtonClass, secondaryButtonClass } from '../utils/styles';
import { Field } from './Field';

export function BuyBox({ listing }: Readonly<{ listing: PublicListing }>) {
  const { token } = useAuth();
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const [open, setOpen] = useState(false);
  const [deliveryAddress, setDeliveryAddress] = useState('');
  const [sending, setSending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // Kept for the whole visit, so trying again after a lost connection cannot reserve twice.
  const key = useRef<string | null>(null);

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (!token) return;
    setError(null);
    setSending(true);
    key.current ??= generateIdempotencyKey();
    try {
      const deal = await api.startDeal(
        token,
        { listingId: listing.id, expectedPriceLkr: listing.priceLkr, deliveryAddress },
        key.current,
      );
      navigate(`/deals/${deal.summary.id}`);
    } catch (err) {
      const details = err instanceof ApiError && err.fieldErrors && Object.values(err.fieldErrors).join('. ');
      setError(details || (err instanceof Error ? err.message : 'Unable to reserve this item'));
      setSending(false);
    }
  };

  let action = (
    <button type="button" onClick={() => setOpen(true)} className={`w-full ${primaryButtonClass}`}>
      Buy this item
    </button>
  );
  if (!token) {
    action = (
      <Link to="/auth" state={{ from: pathname }} className={`w-full ${primaryButtonClass}`}>
        Sign in to buy
      </Link>
    );
  } else if (open) {
    action = (
      <form onSubmit={handleSubmit} className="space-y-4">
        <Field
          id="deliveryAddress"
          label="Delivery address (made-up)"
          hint="The seller sees it only after you have paid. Never use a real address."
        >
          <textarea
            id="deliveryAddress"
            required
            minLength={10}
            maxLength={500}
            rows={3}
            value={deliveryAddress}
            onChange={(e) => setDeliveryAddress(e.target.value)}
            aria-describedby="deliveryAddress-hint"
            className={fieldClass}
          />
        </Field>
        <div className="flex flex-wrap gap-3">
          <button type="submit" disabled={sending} className={primaryButtonClass}>
            {sending ? 'Reserving...' : 'Reserve it for me'}
          </button>
          <button
            type="button"
            disabled={sending}
            onClick={() => setOpen(false)}
            className={`${secondaryButtonClass} py-2.5`}
          >
            Go back
          </button>
        </div>
      </form>
    );
  }

  return (
    <section aria-label="Buy" className="mt-5 rounded-2xl border border-ink-900 bg-white p-4">
      {action}
      {error && (
        <div role="alert" className="mt-3 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}
      <p className="mt-3 text-sm text-ink-700">
        The site holds your payment until you accept the item. This demo uses test money only. Never pay a seller
        outside this site.
      </p>
    </section>
  );
}
