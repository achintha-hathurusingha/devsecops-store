import { useEffect, useState, type FormEvent } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Search, SlidersHorizontal } from 'lucide-react';
import { api } from '../api/client';
import { ListingCard } from '../components/ListingCard';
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
import { humanize } from '../utils/format';

const PAGE_SIZE = 12;
const DEVICE_TYPES: readonly DeviceType[] = ['PHONE', 'LAPTOP'];
const SORT_OPTIONS: readonly ListingSortOption[] = ['newest', 'price_asc', 'price_desc'];

const fieldClass = 'h-11 w-full rounded-xl border border-ink-300 bg-white px-3 text-base sm:text-sm';
const labelClass = 'mb-1 block text-sm font-medium text-ink-700';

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

/** How many filters are set, not counting the search text and sort order, which are always visible or harmless. */
function countFilters(filters: ParsedFilters): number {
  const { deviceType, condition, district, minPrice, maxPrice, minStorage } = filters;
  return [deviceType, condition, district, minPrice, maxPrice, minStorage].filter(Boolean).length;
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
      <h1 className="text-3xl font-bold tracking-tight text-ink-900">Used phones and laptops</h1>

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

      {loading && <p className="mt-6 text-sm text-ink-500">Loading listings...</p>}

      {!loading && !error && result && (
        <>
          <h2 className="mt-6 text-base font-medium text-ink-600">
            {result.totalElements === 1 ? '1 listing found' : `${result.totalElements} listings found`}
          </h2>

          {result.items.length === 0 ? (
            <NothingFound filtered={countFilters(filters) > 0 || filters.q !== ''} onShowAll={clearFilters} />
          ) : (
            <div className="mt-4 grid gap-4 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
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
                className="min-h-11 rounded-xl border border-ink-900 px-4 font-semibold text-ink-900 hover:bg-ink-100 disabled:border-ink-200 disabled:text-ink-400"
              >
                Previous
              </button>
              <span className="text-ink-500">
                Page {result.page + 1} of {result.totalPages}
              </span>
              <button
                type="button"
                disabled={result.page + 1 >= result.totalPages}
                onClick={() => goToPage(result.page + 1)}
                className="min-h-11 rounded-xl border border-ink-900 px-4 font-semibold text-ink-900 hover:bg-ink-100 disabled:border-ink-200 disabled:text-ink-400"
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

function NothingFound({ filtered, onShowAll }: Readonly<{ filtered: boolean; onShowAll: () => void }>) {
  return (
    <div className="mt-4 rounded-2xl border border-dashed border-ink-400 bg-white p-8">
      <p className="text-lg font-semibold text-ink-900">
        {filtered ? 'No listings match your search.' : 'Nothing is for sale yet.'}
      </p>
      <p className="mt-1 text-ink-600">
        {filtered ? 'Try fewer filters or a shorter search, such as just the brand.' : 'Yours could be the first.'}
      </p>
      {filtered ? (
        <button
          type="button"
          onClick={onShowAll}
          className="mt-4 rounded-xl border border-ink-900 px-4 py-2.5 font-semibold hover:bg-ink-100"
        >
          Show all listings
        </button>
      ) : (
        <Link
          to="/sell"
          className="mt-4 inline-block rounded-xl bg-brand-600 px-5 py-2.5 font-semibold text-white hover:bg-brand-700"
        >
          Sell something
        </Link>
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
  // Only matters on phones. Larger screens always show the filters.
  const [open, setOpen] = useState(false);
  const filterCount = countFilters(initial);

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
      className="mt-5"
    >
      <div className="flex gap-2">
        <div className="relative flex-1">
          <Search
            aria-hidden="true"
            className="pointer-events-none absolute left-3 top-1/2 h-5 w-5 -translate-y-1/2 text-ink-500"
          />
          <input
            type="text"
            aria-label="Search"
            maxLength={100}
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder="Title, brand or model"
            className="h-12 w-full rounded-xl border border-ink-900 bg-white pl-10 pr-3 text-base placeholder:text-ink-500"
          />
        </div>
        <button
          type="submit"
          className="h-12 rounded-xl bg-brand-600 px-5 font-semibold text-white hover:bg-brand-700"
        >
          Search
        </button>
      </div>

      <button
        type="button"
        aria-expanded={open}
        aria-controls="listing-filters"
        onClick={() => setOpen((shown) => !shown)}
        className="mt-3 flex min-h-11 items-center gap-2 rounded-xl border border-ink-300 bg-white px-4 font-semibold text-ink-800 sm:hidden"
      >
        <SlidersHorizontal aria-hidden="true" className="h-4 w-4" />
        {filterCount > 0 ? `Filters (${filterCount})` : 'Filters'}
      </button>

      <div
        id="listing-filters"
        className={`${open ? 'grid' : 'hidden'} mt-3 gap-4 rounded-2xl border border-ink-200 bg-white p-4 sm:grid sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-7`}
      >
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

      <button
        type="button"
        onClick={handleClear}
        className={`${open || filterCount > 0 ? 'block' : 'hidden'} mt-2 min-h-11 font-semibold text-brand-700 underline underline-offset-4 sm:block`}
      >
        Clear filters
      </button>
    </form>
  );
}
