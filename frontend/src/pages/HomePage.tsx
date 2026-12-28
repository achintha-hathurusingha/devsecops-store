import { useEffect, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Search } from 'lucide-react';
import { api } from '../api/client';
import { ListingCard } from '../components/ListingCard';
import type { PublicListing } from '../types';

/** One beside the headline and eight below it. */
const LATEST_COUNT = 9;

export function HomePage() {
  const navigate = useNavigate();
  const [query, setQuery] = useState('');
  const [latest, setLatest] = useState<PublicListing[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let active = true;
    setFailed(false);
    api
      .searchListings({ sort: 'newest', page: 0, size: LATEST_COUNT })
      .then((found) => {
        if (active) setLatest(found.items);
      })
      .catch(() => {
        if (active) setFailed(true);
      });
    return () => {
      active = false;
    };
  }, [attempt]);

  const handleSearch = (e: FormEvent) => {
    e.preventDefault();
    const q = query.trim();
    navigate(q ? `/listings?${new URLSearchParams({ q }).toString()}` : '/listings');
  };

  return (
    <div className="mx-auto max-w-7xl px-4 pb-16 sm:px-6 lg:px-8">
      <section className="grid items-center gap-8 py-8 lg:grid-cols-2 lg:gap-12 lg:py-10">
        <div>
          <h1 className="text-4xl font-bold leading-[1.05] tracking-tight text-ink-900 sm:text-5xl xl:text-6xl">
            Know the phone before you buy it.
          </h1>
          <p className="mt-4 max-w-xl text-lg text-ink-600">
            Used phones and laptops from approved sellers across Sri Lanka, with battery, storage and condition
            shown before you ask.
          </p>
          <form onSubmit={handleSearch} role="search" className="mt-6 flex max-w-2xl gap-2">
            <div className="relative flex-1">
              <Search
                aria-hidden="true"
                className="pointer-events-none absolute left-3.5 top-1/2 h-5 w-5 -translate-y-1/2 text-ink-500"
              />
              <input
                type="search"
                aria-label="Search phones and laptops"
                maxLength={100}
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="iPhone 13, Galaxy, ThinkPad"
                className="h-13 w-full rounded-xl border border-ink-900 bg-white pl-11 pr-3 text-base placeholder:text-ink-500"
              />
            </div>
            <button
              type="submit"
              className="h-13 rounded-xl bg-brand-600 px-5 text-base font-semibold text-white hover:bg-brand-700 sm:px-7"
            >
              Search
            </button>
          </form>
          <p className="mt-4 flex flex-wrap gap-x-5 gap-y-2 text-base">
            <Link to="/listings?deviceType=PHONE" className="py-1 font-semibold text-brand-700 underline underline-offset-4">
              All phones
            </Link>
            <Link to="/listings?deviceType=LAPTOP" className="py-1 font-semibold text-brand-700 underline underline-offset-4">
              All laptops
            </Link>
          </p>
        </div>
        <Newest latest={latest} failed={failed} onRetry={() => setAttempt((count) => count + 1)} />
      </section>

      {latest !== null && latest.length > 1 && (
        <section aria-labelledby="latest-heading">
          <div className="flex items-baseline justify-between gap-4">
            <h2 id="latest-heading" className="text-2xl font-bold tracking-tight text-ink-900">
              Just listed
            </h2>
            <Link to="/listings" className="py-1 font-semibold text-brand-700 underline underline-offset-4">
              See all
            </Link>
          </div>
          <div className="mt-4 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {latest.slice(1).map((listing) => (
              <ListingCard key={listing.id} listing={listing} />
            ))}
          </div>
        </section>
      )}

      <section aria-labelledby="safe-heading" className="mt-16 border-t border-ink-900 pt-8">
        <h2 id="safe-heading" className="text-2xl font-bold tracking-tight text-ink-900">
          How buying will work
        </h2>
        <p className="mt-2 max-w-2xl text-ink-600">
          Paying through the site is not open yet. Until it is, please don&apos;t send money to any seller.
        </p>
        <ol className="mt-6 grid gap-6 sm:grid-cols-3">
          <Step number={1} title="You pay the site">
            Your money is held. The seller can see it is there, but cannot take it.
          </Step>
          <Step number={2} title="The seller sends the item">
            You get the tracking details, and time to check the item when it arrives.
          </Step>
          <Step number={3} title="You say it is right">
            Only then is the seller paid. If something is wrong, you can ask for your money back.
          </Step>
        </ol>
      </section>
    </div>
  );
}

interface NewestProps {
  latest: PublicListing[] | null;
  failed: boolean;
  onRetry: () => void;
}

/** The newest listing, or a useful message in the same place when there is none to show. */
function Newest({ latest, failed, onRetry }: Readonly<NewestProps>) {
  if (failed) {
    return (
      <div role="alert" className="rounded-2xl border border-ink-300 bg-white p-6">
        <p>The latest listings didn&apos;t load.</p>
        <button
          type="button"
          onClick={onRetry}
          className="mt-3 rounded-xl border border-ink-900 px-4 py-2 font-semibold hover:bg-ink-100"
        >
          Try again
        </button>
      </div>
    );
  }
  if (latest === null) {
    return (
      <p role="status" className="text-ink-600">
        Loading listings...
      </p>
    );
  }
  if (latest.length === 0) {
    return (
      <div className="rounded-2xl border border-dashed border-ink-400 bg-white p-8">
        <p className="text-lg font-semibold">Nothing is for sale yet.</p>
        <p className="mt-1 text-ink-600">Have a phone or laptop you no longer use? Yours could be the first.</p>
        <Link
          to="/sell"
          className="mt-4 inline-block rounded-xl bg-brand-600 px-5 py-2.5 font-semibold text-white hover:bg-brand-700"
        >
          Sell something
        </Link>
      </div>
    );
  }
  return <ListingCard listing={latest[0]} large />;
}

function Step({ number, title, children }: Readonly<{ number: number; title: string; children: string }>) {
  return (
    <li>
      <span aria-hidden="true" className="text-3xl font-bold text-brand-600">
        {number}
      </span>
      <h3 className="mt-1 text-lg font-semibold text-ink-900">{title}</h3>
      <p className="mt-1 text-ink-600">{children}</p>
    </li>
  );
}
