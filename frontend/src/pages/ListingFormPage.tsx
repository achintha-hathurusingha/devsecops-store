import { useEffect, useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { Store } from 'lucide-react';
import { ApiError, api } from '../api/client';
import { PhotoManager } from '../components/PhotoManager';
import { useAuth } from '../context/AuthContext';
import { ITEM_CONDITIONS, type DeviceType, type ItemCondition, type ListingPayload, type MyListing } from '../types';
import { humanize } from '../utils/format';

const fieldClass =
  'w-full rounded-xl border border-ink-200 px-3.5 py-2.5 text-sm focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-100';
const labelClass = 'mb-1 block text-xs font-semibold text-ink-700';

/** Starts afresh for each listing, so going back to "New listing" never shows the previous one's details. */
export function ListingFormPage() {
  const { id } = useParams<{ id?: string }>();
  return <ListingForm key={id ?? 'new'} id={id} />;
}

function ListingForm({ id }: Readonly<{ id?: string }>) {
  const isEdit = Boolean(id);
  const listingId = Number(id);
  const location = useLocation();
  const navigate = useNavigate();
  const { token, loading: authLoading } = useAuth();
  const justCreated = isEdit && Boolean((location.state as { created?: boolean } | null)?.created);

  const [listing, setListing] = useState<MyListing | null>(null);
  const [loadingListing, setLoadingListing] = useState(isEdit);
  const [loadError, setLoadError] = useState<string | null>(null);

  const [deviceType, setDeviceType] = useState<DeviceType>('PHONE');
  const [title, setTitle] = useState('');
  const [brand, setBrand] = useState('');
  const [model, setModel] = useState('');
  const [condition, setCondition] = useState<ItemCondition>('LIKE_NEW');
  const [storageGb, setStorageGb] = useState('');
  const [batteryHealth, setBatteryHealth] = useState('');
  const [imei, setImei] = useState('');
  const [priceLkr, setPriceLkr] = useState('');
  const [newPriceLkr, setNewPriceLkr] = useState('');
  const [description, setDescription] = useState('');

  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!token || !isEdit) return;
    let active = true;
    setLoadingListing(true);
    setLoadError(null);
    api
      .getMyListing(token, listingId)
      .then((loaded) => {
        if (!active) return;
        setListing(loaded);
        setDeviceType(loaded.deviceType);
        setTitle(loaded.title);
        setBrand(loaded.brand);
        setModel(loaded.model);
        setCondition(loaded.condition);
        setStorageGb(String(loaded.storageGb));
        setBatteryHealth(loaded.batteryHealth === null ? '' : String(loaded.batteryHealth));
        setImei(loaded.imei ?? '');
        setPriceLkr(String(loaded.priceLkr));
        setNewPriceLkr(loaded.newPriceLkr === null ? '' : String(loaded.newPriceLkr));
        setDescription(loaded.description);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setLoadError(err instanceof Error ? err.message : 'Failed to load listing');
      })
      .finally(() => {
        if (active) setLoadingListing(false);
      });
    return () => {
      active = false;
    };
  }, [token, isEdit, listingId]);

  if (authLoading) {
    return <p className="p-10 text-center text-sm text-ink-500">Loading...</p>;
  }

  if (!token) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <Store className="mx-auto h-12 w-12 text-brand-500" />
        <h1 className="mt-4 text-2xl font-bold text-ink-900">Sell your phone or laptop</h1>
        <p className="mt-2 text-sm text-ink-600">Sign in first. The same account can buy and sell.</p>
        <Link
          to="/auth"
          className="mt-6 inline-block rounded-xl bg-brand-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-brand-500"
        >
          Sign in to continue
        </Link>
      </div>
    );
  }

  if (isEdit && (loadingListing || (!listing && !loadError))) {
    return <p className="p-10 text-center text-sm text-ink-500">Loading...</p>;
  }

  if (loadError) {
    return (
      <div className="mx-auto max-w-xl px-4 py-10">
        <div role="alert" className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {loadError}
        </div>
      </div>
    );
  }

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    const payload: ListingPayload = {
      deviceType,
      title,
      brand,
      model,
      description,
      condition,
      storageGb: Number(storageGb),
      batteryHealth: batteryHealth.trim() === '' ? null : Number(batteryHealth),
      imei: deviceType === 'PHONE' ? imei : null,
      priceLkr: Number(priceLkr),
      newPriceLkr: newPriceLkr.trim() === '' ? null : Number(newPriceLkr),
    };
    try {
      if (isEdit) {
        await api.updateListing(token, listingId, payload);
        navigate('/sell/listings');
      } else {
        const created = await api.createListing(token, payload);
        navigate(`/sell/listings/${created.id}/edit`, { state: { created: true } });
      }
    } catch (err) {
      const details = err instanceof ApiError && err.fieldErrors && Object.values(err.fieldErrors).join('. ');
      setError(details || (err instanceof Error ? err.message : 'Unable to save listing'));
      setSubmitting(false);
    }
  };

  return (
    <div className="mx-auto max-w-xl space-y-6 px-4 py-10">
      {justCreated && (
        <div
          role="status"
          className="rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm font-medium text-emerald-800"
        >
          Your listing is live. Add photos so buyers can see it.
        </div>
      )}
      <section className="rounded-2xl border border-ink-200 bg-white p-8 shadow-sm">
        <h1 className="text-xl font-bold text-ink-900">{isEdit ? 'Edit listing' : 'New listing'}</h1>
        <p className="mt-4 rounded-xl border border-brand-200 bg-brand-50 px-4 py-3 text-xs font-medium text-brand-900">
          This is a demo. Use a made-up listing and IMEI.
        </p>
        {error && (
          <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
            {error}
          </div>
        )}
        <form onSubmit={handleSubmit} className="mt-6 space-y-4">
          <div>
            <label htmlFor="deviceType" className={labelClass}>
              Device type
            </label>
            <select
              id="deviceType"
              value={deviceType}
              onChange={(e) => setDeviceType(e.target.value as DeviceType)}
              className={fieldClass}
            >
              <option value="PHONE">Phone</option>
              <option value="LAPTOP">Laptop</option>
            </select>
          </div>
          <div>
            <label htmlFor="title" className={labelClass}>
              Title
            </label>
            <input
              id="title"
              required
              minLength={5}
              maxLength={120}
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              className={fieldClass}
            />
          </div>
          <div>
            <label htmlFor="brand" className={labelClass}>
              Brand
            </label>
            <input
              id="brand"
              required
              maxLength={60}
              value={brand}
              onChange={(e) => setBrand(e.target.value)}
              className={fieldClass}
            />
          </div>
          <div>
            <label htmlFor="model" className={labelClass}>
              Model
            </label>
            <input
              id="model"
              required
              maxLength={80}
              value={model}
              onChange={(e) => setModel(e.target.value)}
              className={fieldClass}
            />
          </div>
          <div>
            <label htmlFor="condition" className={labelClass}>
              Condition
            </label>
            <select
              id="condition"
              value={condition}
              onChange={(e) => setCondition(e.target.value as ItemCondition)}
              className={fieldClass}
            >
              {ITEM_CONDITIONS.map((c) => (
                <option key={c} value={c}>
                  {humanize(c)}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label htmlFor="storageGb" className={labelClass}>
              Storage (GB)
            </label>
            <input
              id="storageGb"
              type="number"
              required
              min={1}
              max={16384}
              value={storageGb}
              onChange={(e) => setStorageGb(e.target.value)}
              className={fieldClass}
            />
          </div>
          <div>
            <label htmlFor="batteryHealth" className={labelClass}>
              Battery health (%)
            </label>
            <input
              id="batteryHealth"
              type="number"
              min={1}
              max={100}
              value={batteryHealth}
              onChange={(e) => setBatteryHealth(e.target.value)}
              className={fieldClass}
            />
          </div>
          {deviceType === 'PHONE' && (
            <div>
              <label htmlFor="imei" className={labelClass}>
                IMEI
              </label>
              <input
                id="imei"
                required
                inputMode="numeric"
                pattern="[0-9]{15}"
                maxLength={15}
                value={imei}
                onChange={(e) => setImei(e.target.value)}
                className={fieldClass}
              />
              <p className="mt-1 text-xs text-ink-500">Dial *#06# to find it. Buyers never see the full number.</p>
            </div>
          )}
          <div>
            <label htmlFor="priceLkr" className={labelClass}>
              Price (LKR)
            </label>
            <input
              id="priceLkr"
              type="number"
              required
              min={1}
              max={50000000}
              step={0.01}
              value={priceLkr}
              onChange={(e) => setPriceLkr(e.target.value)}
              className={fieldClass}
            />
          </div>
          <div>
            <label htmlFor="newPriceLkr" className={labelClass}>
              Price when new (LKR), optional
            </label>
            <input
              id="newPriceLkr"
              type="number"
              min={1}
              max={50000000}
              step={0.01}
              value={newPriceLkr}
              onChange={(e) => setNewPriceLkr(e.target.value)}
              aria-describedby="newPriceLkr-help"
              className={fieldClass}
            />
            <p id="newPriceLkr-help" className="mt-1 text-xs text-ink-500">
              What the same item costs in a shop today. Buyers see how much they save, and that the figure is yours.
            </p>
          </div>
          <div>
            <label htmlFor="description" className={labelClass}>
              Description
            </label>
            <textarea
              id="description"
              required
              maxLength={4000}
              rows={4}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              className={fieldClass}
            />
          </div>
          <button
            type="submit"
            disabled={submitting}
            className="w-full rounded-xl bg-brand-600 py-2.5 text-sm font-semibold text-white shadow-sm hover:bg-brand-500 disabled:bg-brand-300"
          >
            {isEdit ? 'Save changes' : 'Publish listing'}
          </button>
        </form>
      </section>
      {isEdit && listing && (
        <section className="rounded-2xl border border-ink-200 bg-white p-8 shadow-sm">
          <PhotoManager token={token} listing={listing} onChange={setListing} />
        </section>
      )}
    </div>
  );
}
