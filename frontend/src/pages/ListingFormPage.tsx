import { useEffect, useState, type ChangeEvent, type FormEvent } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { ApiError, api } from '../api/client';
import { Field } from '../components/Field';
import { ListingPreview } from '../components/ListingPreview';
import { PhotoManager } from '../components/PhotoManager';
import { PhotoPicker } from '../components/PhotoPicker';
import { SignInToSell } from '../components/SignInToSell';
import { useAuth } from '../context/AuthContext';
import { useMyPhoto } from '../hooks/useMyPhoto';
import { usePickedPhotos, type PickedPhoto } from '../hooks/usePickedPhotos';
import { ITEM_CONDITIONS, type DeviceType, type ItemCondition, type ListingPayload, type MyListing } from '../types';
import { formatLkr, humanize, savingOf } from '../utils/format';
import { fieldClass, primaryButtonClass } from '../utils/styles';

const FORM_ID = 'listing-form';
const sectionClass = 'rounded-2xl border border-ink-200 bg-white p-5 sm:p-6';

const CONDITION_HINTS: Record<ItemCondition, string> = {
  LIKE_NEW: 'Everything works, and there are no marks you can see.',
  GOOD: 'Everything works, with light marks from normal use.',
  FAIR: 'It works, with clear scratches, dents or wear. Show them in a photo.',
  FOR_PARTS: 'Something important does not work. Say what in the description.',
};

/** Everything as typed. Numbers stay text until the form is sent, so an empty box stays empty. */
interface Draft {
  deviceType: DeviceType;
  title: string;
  brand: string;
  model: string;
  condition: ItemCondition;
  storageGb: string;
  batteryHealth: string;
  imei: string;
  priceLkr: string;
  newPriceLkr: string;
  description: string;
}

const EMPTY_DRAFT: Draft = {
  deviceType: 'PHONE',
  title: '',
  brand: '',
  model: '',
  condition: 'LIKE_NEW',
  storageGb: '',
  batteryHealth: '',
  imei: '',
  priceLkr: '',
  newPriceLkr: '',
  description: '',
};

function toDraft(listing: MyListing): Draft {
  return {
    deviceType: listing.deviceType,
    title: listing.title,
    brand: listing.brand,
    model: listing.model,
    condition: listing.condition,
    storageGb: String(listing.storageGb),
    batteryHealth: String(listing.batteryHealth ?? ''),
    imei: listing.imei ?? '',
    priceLkr: String(listing.priceLkr),
    newPriceLkr: String(listing.newPriceLkr ?? ''),
    description: listing.description,
  };
}

const numberOrNull = (text: string) => (text.trim() === '' ? null : Number(text));

function toPayload(draft: Draft): ListingPayload {
  return {
    ...draft,
    storageGb: Number(draft.storageGb),
    batteryHealth: numberOrNull(draft.batteryHealth),
    imei: draft.deviceType === 'PHONE' ? draft.imei : null,
    priceLkr: Number(draft.priceLkr),
    newPriceLkr: numberOrNull(draft.newPriceLkr),
  };
}

/** What the price when new will do, so that a seller finds a mistake before publishing. */
function savingHint({ condition, priceLkr, newPriceLkr }: Draft): string {
  const price = Number(priceLkr);
  const newPrice = Number(newPriceLkr);
  if (!price || !newPrice) {
    return 'What the same item costs in a shop today. Buyers see how much they save, and that the figure is yours.';
  }
  if (newPrice <= price) return 'This must be higher than your price. Leave it empty if you are not sure.';
  if (condition === 'FOR_PARTS') return 'Items sold for parts never show a saving.';
  const saving = savingOf({ condition, priceLkr: price, newPriceLkr: newPrice });
  return saving
    ? `Buyers will see "${saving.percent}% less than new", a saving of ${formatLkr(saving.amount)}.`
    : 'The saving is under 1%, so buyers will not see it.';
}

interface ArrivalState {
  created?: boolean;
  photoProblem?: string;
}

/** Starts afresh for each listing, so going back to "New listing" never shows the previous one's details. */
export function ListingFormPage() {
  const { id } = useParams<{ id?: string }>();
  return <ListingForm key={id ?? 'new'} id={id} />;
}

function ListingForm({ id }: Readonly<{ id?: string }>) {
  const isEdit = Boolean(id);
  const listingId = Number(id);
  const arrival = useLocation().state as ArrivalState | null;
  const navigate = useNavigate();
  const { token, loading: authLoading } = useAuth();

  const [listing, setListing] = useState<MyListing | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [draft, setDraft] = useState<Draft>(EMPTY_DRAFT);
  const picked = usePickedPhotos();
  const savedCover = useMyPhoto(token ?? '', listingId, listing?.photoIds[0]);

  /** What is being sent right now, shown on the button. Null when nothing is. */
  const [progress, setProgress] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!token || !isEdit) return;
    let active = true;
    setLoadError(null);
    api
      .getMyListing(token, listingId)
      .then((loaded) => {
        if (!active) return;
        setListing(loaded);
        setDraft(toDraft(loaded));
      })
      .catch((err: unknown) => {
        if (active) setLoadError(err instanceof Error ? err.message : 'Failed to load listing');
      });
    return () => {
      active = false;
    };
  }, [token, isEdit, listingId]);

  if (authLoading) {
    return <p className="p-10 text-center text-sm text-ink-500">Loading...</p>;
  }
  if (!token) {
    return <SignInToSell title="Sell your phone or laptop" />;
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
  if (isEdit && !listing) {
    return <p className="p-10 text-center text-sm text-ink-500">Loading...</p>;
  }

  const change =
    (name: keyof Draft) => (e: ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) => {
      const { value } = e.target;
      setDraft((current) => ({ ...current, [name]: value }));
    };

  const publish = async () => {
    setProgress('Publishing...');
    const created = await api.createListing(token, toPayload(draft));
    const photoProblem = await uploadAll(token, created.id, picked.photos, setProgress);
    if (picked.photos.length > 0 && !photoProblem) {
      navigate('/sell/listings', { state: { published: created.title } });
    } else {
      navigate(`/sell/listings/${created.id}/edit`, { state: { created: true, photoProblem } satisfies ArrivalState });
    }
  };

  const saveChanges = async () => {
    setProgress('Saving...');
    await api.updateListing(token, listingId, toPayload(draft));
    navigate('/sell/listings');
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    try {
      await (isEdit ? saveChanges() : publish());
    } catch (err) {
      const details = err instanceof ApiError && err.fieldErrors && Object.values(err.fieldErrors).join('. ');
      setError(details || (err instanceof Error ? err.message : 'Unable to save listing'));
      setProgress(null);
    }
  };

  const sending = progress !== null;

  return (
    <div className="mx-auto max-w-6xl px-4 py-6 sm:px-6 sm:py-8 lg:px-8">
      <Link to="/sell/listings" className="inline-block py-2 font-semibold text-brand-700 underline underline-offset-4">
        Back to my listings
      </Link>
      <h1 className="mt-1 text-2xl font-bold tracking-tight text-ink-900 sm:text-3xl">
        {isEdit ? 'Edit listing' : 'New listing'}
      </h1>
      <p className="mt-2 text-ink-700">This is a demo. Use a made-up listing and IMEI.</p>
      {isEdit && arrival?.created && <ArrivalNotice problem={arrival.photoProblem} />}

      <div className="mt-6 grid gap-6 lg:grid-cols-[minmax(0,5fr)_minmax(0,3fr)] lg:gap-8">
        <div className="space-y-6">
          <section className={sectionClass}>
            {listing ? (
              <PhotoManager token={token} listing={listing} onChange={setListing} />
            ) : (
              <PhotoPicker picked={picked} disabled={sending} />
            )}
          </section>

          <form id={FORM_ID} onSubmit={handleSubmit} className="space-y-6">
            <section aria-labelledby="item-heading" className={sectionClass}>
              <h2 id="item-heading" className="text-lg font-semibold text-ink-900">
                The item
              </h2>
              <fieldset className="mt-4">
                <legend className="mb-1 text-sm font-semibold text-ink-800">Device type</legend>
                <div className="grid grid-cols-2 gap-3">
                  {(['PHONE', 'LAPTOP'] as const).map((type) => (
                    <label
                      key={type}
                      className="flex cursor-pointer items-center gap-2.5 rounded-xl border border-ink-300 px-3.5 py-2.5 text-ink-900 has-checked:border-brand-600 has-checked:bg-brand-50 has-checked:font-semibold"
                    >
                      <input
                        type="radio"
                        name="deviceType"
                        value={type}
                        checked={draft.deviceType === type}
                        onChange={change('deviceType')}
                        className="h-4 w-4 accent-brand-600"
                      />
                      {humanize(type)}
                    </label>
                  ))}
                </div>
              </fieldset>
              <div className="mt-4 grid gap-4 sm:grid-cols-2">
                <div className="sm:col-span-2">
                  <Field id="title" label="Title" hint="For example: iPhone 13, blue, with box">
                    <input
                      id="title"
                      required
                      minLength={5}
                      maxLength={120}
                      value={draft.title}
                      onChange={change('title')}
                      aria-describedby="title-hint"
                      className={fieldClass}
                    />
                  </Field>
                </div>
                <Field id="brand" label="Brand">
                  <input
                    id="brand"
                    required
                    maxLength={60}
                    value={draft.brand}
                    onChange={change('brand')}
                    className={fieldClass}
                  />
                </Field>
                <Field id="model" label="Model">
                  <input
                    id="model"
                    required
                    maxLength={80}
                    value={draft.model}
                    onChange={change('model')}
                    className={fieldClass}
                  />
                </Field>
                <Field id="storageGb" label="Storage (GB)">
                  <input
                    id="storageGb"
                    type="number"
                    required
                    min={1}
                    max={16384}
                    value={draft.storageGb}
                    onChange={change('storageGb')}
                    className={fieldClass}
                  />
                </Field>
                <Field id="batteryHealth" label="Battery health (%), optional">
                  <input
                    id="batteryHealth"
                    type="number"
                    min={1}
                    max={100}
                    value={draft.batteryHealth}
                    onChange={change('batteryHealth')}
                    className={fieldClass}
                  />
                </Field>
                {draft.deviceType === 'PHONE' && (
                  <div className="sm:col-span-2">
                    <Field id="imei" label="IMEI" hint="Dial *#06# to find it. Buyers never see the full number.">
                      <input
                        id="imei"
                        required
                        inputMode="numeric"
                        pattern="[0-9]{15}"
                        title="15 digits"
                        maxLength={15}
                        value={draft.imei}
                        onChange={change('imei')}
                        aria-describedby="imei-hint"
                        className={fieldClass}
                      />
                    </Field>
                  </div>
                )}
              </div>
            </section>

            <section aria-labelledby="condition-heading" className={sectionClass}>
              <h2 id="condition-heading" className="text-lg font-semibold text-ink-900">
                Its condition
              </h2>
              <div className="mt-4 space-y-4">
                <Field id="condition" label="Condition" hint={CONDITION_HINTS[draft.condition]}>
                  <select
                    id="condition"
                    value={draft.condition}
                    onChange={change('condition')}
                    aria-describedby="condition-hint"
                    className={fieldClass}
                  >
                    {ITEM_CONDITIONS.map((c) => (
                      <option key={c} value={c}>
                        {humanize(c)}
                      </option>
                    ))}
                  </select>
                </Field>
                <Field
                  id="description"
                  label="Description"
                  hint="Include scratches, repairs and missing parts. Buyers compare this with what arrives."
                >
                  <textarea
                    id="description"
                    required
                    maxLength={4000}
                    rows={5}
                    value={draft.description}
                    onChange={change('description')}
                    aria-describedby="description-hint"
                    className={fieldClass}
                  />
                </Field>
              </div>
            </section>

            <section aria-labelledby="price-heading" className={sectionClass}>
              <h2 id="price-heading" className="text-lg font-semibold text-ink-900">
                Your price
              </h2>
              <div className="mt-4 space-y-4">
                <Field id="priceLkr" label="Price (LKR)">
                  <input
                    id="priceLkr"
                    type="number"
                    required
                    min={1}
                    max={50000000}
                    step={0.01}
                    value={draft.priceLkr}
                    onChange={change('priceLkr')}
                    className={fieldClass}
                  />
                </Field>
                <Field id="newPriceLkr" label="Price when new (LKR), optional" hint={savingHint(draft)}>
                  <input
                    id="newPriceLkr"
                    type="number"
                    min={1}
                    max={50000000}
                    step={0.01}
                    value={draft.newPriceLkr}
                    onChange={change('newPriceLkr')}
                    aria-describedby="newPriceLkr-hint"
                    className={fieldClass}
                  />
                </Field>
              </div>
            </section>
          </form>
        </div>

        {/* After the form on phones, so sellers see the result just before they publish. */}
        <aside aria-labelledby="preview-heading" className="lg:sticky lg:top-20 lg:self-start">
          <h2 id="preview-heading" className="mb-3 text-lg font-semibold text-ink-900">
            What buyers will see
          </h2>
          <ListingPreview {...draft} coverUrl={listing ? savedCover.src : (picked.photos[0]?.url ?? null)} />
          {error && (
            <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
              {error}
            </div>
          )}
          <button
            type="submit"
            form={FORM_ID}
            disabled={sending || picked.preparing}
            className={`mt-4 w-full ${primaryButtonClass}`}
          >
            {progress ?? (isEdit ? 'Save changes' : 'Publish listing')}
          </button>
          {isEdit && <p className="mt-2 text-sm text-ink-600">Photos are saved as soon as you add or delete them.</p>}
        </aside>
      </div>
    </div>
  );
}

/**
 * Sends the photos in order, because the first one becomes the cover. Stops at the first failure and returns
 * what to tell the seller. The listing is already live by then, so this must not look like a failed publish.
 */
async function uploadAll(
  token: string,
  listingId: number,
  photos: PickedPhoto[],
  onProgress: (text: string) => void,
): Promise<string | undefined> {
  for (const [index, photo] of photos.entries()) {
    onProgress(`Adding photo ${index + 1} of ${photos.length}...`);
    try {
      await api.uploadListingPhoto(token, listingId, photo.blob);
    } catch (err) {
      const reason = err instanceof Error ? err.message : 'The upload failed';
      const added = index === 0 ? 'no photos were' : `only ${index} of ${photos.length} photos were`;
      return `Your listing is live, but ${added} added. ${reason.replace(/\.$/, '')}. Add the rest below.`;
    }
  }
  return undefined;
}

function ArrivalNotice({ problem }: Readonly<{ problem?: string }>) {
  if (problem) {
    return (
      <div role="alert" className="mt-4 rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 font-medium text-amber-900">
        {problem}
      </div>
    );
  }
  return (
    <div role="status" className="mt-4 rounded-xl border border-brand-200 bg-brand-50 px-4 py-3 font-medium text-brand-900">
      Your listing is live. Add photos so buyers can see it.
    </div>
  );
}
