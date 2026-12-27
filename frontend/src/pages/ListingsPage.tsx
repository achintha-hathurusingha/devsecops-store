import { useEffect, useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Laptop, Smartphone } from 'lucide-react';
import { api, listingPhotoUrl } from '../api/client';
import {
  DISTRICTS,
  ITEM_CONDITIONS,
  type DeviceType,
  type District,
  type ItemCondition,
  type ListingSearchParams,
  type ListingSortOption,
  type PagedResponse,
  type PublicListing,
} from '../types';
import { formatLkr, humanize } from '../utils/format';

const PAGE_SIZE = 12;
const DEVICE_TYPES: readonly DeviceType[] = ['PHONE', 'LAPTOP'];
const SORT_OPTIONS: readonly ListingSortOption[] = ['newest', 'price_asc', 'price_desc'];

const fieldClass =
  'w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-100';
const labelClass = 'mb-1 block text-xs font-semibold text-slate-700';

interface ParsedFilters {
  q: string;
  deviceType: DeviceType | '';
  condition: ItemCondition | '';
  district: District | '';
  minPrice: string;
  maxPrice: string;
  minStorage: string;
  sort: ListingSortOption;
  page: number;
}

function parseEnum<T extends string>(value: string | null, allowed: readonly T[]): T | '' {
  if (!value) return '';
  return allowed.find((item) => item === value) ?? '';
}

function parsePage(value: string | null): number {
  if (!value || !/^\d+$/.test(value)) return 0;
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) && parsed >= 0 ? parsed : 0;
}

function parseSearchParams(params: URLSearchParams): ParsedFilters {
  return {
    q: params.get('q')?.trim() ?? '',
    deviceType: parseEnum(params.get('deviceType'), DEVICE_TYPES),
    condition: parseEnum(params.get('condition'), ITEM_CONDITIONS),
    district: parseEnum(params.get('district'), DISTRICTS),
    minPrice: params.get('minPrice')?.trim() ?? '',
    maxPrice: params.get('maxPrice')?.trim() ?? '',
    minStorage: params.get('minStorage')?.trim() ?? '',
    sort: parseEnum(params.get('sort'), SORT_OPTIONS) || 'newest',
    page: parsePage(params.get('page')),
  };
}

function toRequestParams(filters: ParsedFilters): ListingSearchParams {
  const params: ListingSearchParams = {
    sort: filters.sort,
    page: filters.page,
    size: PAGE_SIZE,
  };
  if (filters.q) params.q = filters.q;
  if (filters.deviceType) params.deviceType = filters.deviceType;
  if (filters.condition) params.condition = filters.condition;
  if (filters.district) params.district = filters.district;
  if (filters.minPrice) params.minPrice = filters.minPrice;
  if (filters.maxPrice) params.maxPrice = filters.maxPrice;
  if (filters.minStorage) params.minStorage = filters.minStorage;
  return params;
}

function buildSearchParams(filters: Omit<ParsedFilters, 'page'> & { page?: number }): URLSearchParams {
  const qs = new URLSearchParams();
  if (filters.q) qs.set('q', filters.q);
  if (filters.deviceType) qs.set('deviceType', filters.deviceType);
  if (filters.condition) qs.set('condition', filters.condition);
  if (filters.district) qs.set('district', filters.district);
  if (filters.minPrice) qs.set('minPrice', filters.minPrice);
  if (filters.maxPrice) qs.set('maxPrice', filters.maxPrice);
  if (filters.minStorage) qs.set('minStorage', filters.minStorage);
  if (filters.sort !== 'newest') qs.set('sort', filters.sort);
  if (filters.page && filters.page > 0) qs.set('page', String(filters.page));
  return qs;
}

export function ListingsPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const queryKey = searchParams.toString();
  const filters = parseSearchParams(searchParams);

  const [reloads, setReloads] = useState(0);
  const [result, setResult] = useState<PagedResponse<PublicListing> | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    // Ignore late responses from a search the user already replaced or navigated away from.
    let active = true;
    setLoading(true);
    setError(null);
    const current = parseSearchParams(new URLSearchParams(queryKey));
    api
      .searchListings(toRequestParams(current))
      .then((loaded) => {
        if (!active) return;
        setResult(loaded);
        setLoading(false);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setError(err instanceof Error ? err.message : 'Failed to load listings');
        setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [queryKey, reloads]);

  const applyFilters = (next: Omit<ParsedFilters, 'page'>) => {
    setSearchParams(buildSearchParams({ ...next, page: 0 }));
  };

  const clearFilters = () => {
    setSearchParams(new URLSearchParams());
  };

  const goToPage = (nextPage: number) => {
    setSearchParams(buildSearchParams({ ...filters, page: Math.max(0, nextPage) }));
  };

  return (
    <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
      <h1 className="text-2xl font-bold text-slate-900">Used phones and laptops</h1>

      <FilterForm key={queryKey} initial={filters} onApply={applyFilters} onClear={clearFilters} />

      {error && (
        <div
          role="alert"
          className="mt-6 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700"
        >
          <span>{error}</span>
          <button
            type="button"
            onClick={() => setReloads((count) => count + 1)}
            className="rounded-lg border border-rose-200 bg-white px-3 py-1.5 text-xs font-semibold text-rose-700 hover:bg-rose-100"
          >
            Try again
          </button>
        </div>
      )}

      {loading && <p className="mt-6 text-sm text-slate-500">Loading listings...</p>}

      {!loading && !error && result && (
        <>
          <p className="mt-6 text-sm font-medium text-slate-600">
            {result.totalElements === 1 ? '1 listing found' : `${result.totalElements} listings found`}
          </p>

          {result.items.length === 0 ? (
            <p className="mt-4 rounded-2xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
              No listings match your search.
            </p>
          ) : (
            <div className="mt-4 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {result.items.map((listing) => (
                <ListingCard key={listing.id} listing={listing} />
              ))}
            </div>
          )}

          {result.totalPages > 1 && (
            <div className="mt-6 flex items-center justify-between text-sm">
              <button
                type="button"
                disabled={result.page <= 0}
                onClick={() => goToPage(result.page - 1)}
                className="font-semibold text-indigo-700 disabled:text-slate-300"
              >
                Previous
              </button>
              <span className="text-slate-500">
                Page {result.page + 1} of {result.totalPages}
              </span>
              <button
                type="button"
                disabled={result.page + 1 >= result.totalPages}
                onClick={() => goToPage(result.page + 1)}
                className="font-semibold text-indigo-700 disabled:text-slate-300"
              >
                Next
              </button>
            </div>
          )}
        </>
      )}
    </div>
  );
}

interface FilterFormProps {
  initial: ParsedFilters;
  onApply: (next: Omit<ParsedFilters, 'page'>) => void;
  onClear: () => void;
}

function FilterForm({ initial, onApply, onClear }: Readonly<FilterFormProps>) {
  const [q, setQ] = useState(initial.q);
  const [deviceType, setDeviceType] = useState<DeviceType | ''>(initial.deviceType);
  const [condition, setCondition] = useState<ItemCondition | ''>(initial.condition);
  const [district, setDistrict] = useState<District | ''>(initial.district);
  const [minPrice, setMinPrice] = useState(initial.minPrice);
  const [maxPrice, setMaxPrice] = useState(initial.maxPrice);
  const [minStorage, setMinStorage] = useState(initial.minStorage);
  const [sort, setSort] = useState<ListingSortOption>(initial.sort);

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    onApply({
      q: q.trim(),
      deviceType,
      condition,
      district,
      minPrice: minPrice.trim(),
      maxPrice: maxPrice.trim(),
      minStorage: minStorage.trim(),
      sort,
    });
  };

  const handleClear = () => {
    setQ('');
    setDeviceType('');
    setCondition('');
    setDistrict('');
    setMinPrice('');
    setMaxPrice('');
    setMinStorage('');
    setSort('newest');
    onClear();
  };

  return (
    <form
      onSubmit={handleSubmit}
      className="mt-6 rounded-2xl border border-slate-200 bg-white p-5 shadow-xs"
    >
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <div>
          <label htmlFor="q" className={labelClass}>
            Search
          </label>
          <input
            id="q"
            type="text"
            maxLength={100}
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder="Title, brand or model"
            className={fieldClass}
          />
        </div>
        <div>
          <label htmlFor="deviceType" className={labelClass}>
            Device type
          </label>
          <select
            id="deviceType"
            value={deviceType}
            onChange={(e) => setDeviceType(e.target.value as DeviceType | '')}
            className={fieldClass}
          >
            <option value="">Any</option>
            <option value="PHONE">Phone</option>
            <option value="LAPTOP">Laptop</option>
          </select>
        </div>
        <div>
          <label htmlFor="condition" className={labelClass}>
            Condition
          </label>
          <select
            id="condition"
            value={condition}
            onChange={(e) => setCondition(e.target.value as ItemCondition | '')}
            className={fieldClass}
          >
            <option value="">Any</option>
            {ITEM_CONDITIONS.map((c) => (
              <option key={c} value={c}>
                {humanize(c)}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="district" className={labelClass}>
            District
          </label>
          <select
            id="district"
            value={district}
            onChange={(e) => setDistrict(e.target.value as District | '')}
            className={fieldClass}
          >
            <option value="">Any</option>
            {DISTRICTS.map((d) => (
              <option key={d} value={d}>
                {humanize(d)}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="minPrice" className={labelClass}>
            Min price (LKR)
          </label>
          <input
            id="minPrice"
            type="number"
            min={0}
            value={minPrice}
            onChange={(e) => setMinPrice(e.target.value)}
            className={fieldClass}
          />
        </div>
        <div>
          <label htmlFor="maxPrice" className={labelClass}>
            Max price (LKR)
          </label>
          <input
            id="maxPrice"
            type="number"
            min={0}
            value={maxPrice}
            onChange={(e) => setMaxPrice(e.target.value)}
            className={fieldClass}
          />
        </div>
        <div>
          <label htmlFor="minStorage" className={labelClass}>
            Min storage (GB)
          </label>
          <input
            id="minStorage"
            type="number"
            min={0}
            value={minStorage}
            onChange={(e) => setMinStorage(e.target.value)}
            className={fieldClass}
          />
        </div>
        <div>
          <label htmlFor="sort" className={labelClass}>
            Sort by
          </label>
          <select
            id="sort"
            value={sort}
            onChange={(e) => setSort(e.target.value as ListingSortOption)}
            className={fieldClass}
          >
            <option value="newest">Newest</option>
            <option value="price_asc">Price: low to high</option>
            <option value="price_desc">Price: high to low</option>
          </select>
        </div>
      </div>

      <div className="mt-4 flex flex-wrap items-center gap-3">
        <button
          type="submit"
          className="rounded-xl bg-indigo-600 px-5 py-2 text-sm font-semibold text-white shadow-sm hover:bg-indigo-500"
        >
          Search
        </button>
        <button
          type="button"
          onClick={handleClear}
          className="rounded-xl border border-slate-200 px-4 py-2 text-sm font-semibold text-slate-700 hover:bg-slate-50"
        >
          Clear filters
        </button>
      </div>
    </form>
  );
}

interface ListingCardProps {
  listing: PublicListing;
}

function ListingCard({ listing }: Readonly<ListingCardProps>) {
  const coverId = listing.photoIds[0];

  return (
    <Link
      to={`/listings/${listing.id}`}
      className="block overflow-hidden rounded-2xl border border-slate-200 bg-white transition hover:border-indigo-300 hover:shadow-sm"
    >
      {coverId !== undefined ? (
        <img
          src={listingPhotoUrl(listing.id, coverId)}
          alt=""
          loading="lazy"
          className="h-48 w-full object-cover"
        />
      ) : (
        <div className="flex h-48 w-full items-center justify-center bg-slate-100 text-slate-400">
          {listing.deviceType === 'PHONE' ? (
            <Smartphone aria-hidden="true" className="h-12 w-12" />
          ) : (
            <Laptop aria-hidden="true" className="h-12 w-12" />
          )}
        </div>
      )}
      <div className="p-6">
        <h2 className="font-bold text-slate-900">{listing.title}</h2>
        <p className="mt-1 text-base font-semibold text-indigo-700">{formatLkr(listing.priceLkr)}</p>
        <p className="mt-2 text-xs text-slate-600">
          {listing.brand} · {listing.model} · {humanize(listing.condition)} · {listing.storageGb} GB
          {listing.batteryHealth !== null ? ` · Battery ${listing.batteryHealth}%` : ''}
        </p>
        <p className="mt-2 text-xs text-slate-500">{humanize(listing.sellerDistrict)}</p>
      </div>
    </Link>
  );
}
