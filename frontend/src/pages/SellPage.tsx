import { useEffect, useState, type FormEvent, type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { BadgeCheck, Clock } from 'lucide-react';
import { ApiError, api } from '../api/client';
import { Field } from '../components/Field';
import { SignInToSell } from '../components/SignInToSell';
import { useAuth } from '../context/AuthContext';
import { DISTRICTS, type District, type SellerProfile } from '../types';
import { humanize } from '../utils/format';
import { fieldClass, primaryButtonClass, secondaryButtonClass } from '../utils/styles';

export function SellPage() {
  const { token, loading: authLoading } = useAuth();
  const [profile, setProfile] = useState<SellerProfile | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);

  useEffect(() => {
    if (!token) return;
    let active = true;
    setLoading(true);
    setLoadError(null);
    api
      .getSellerProfile(token)
      .then((loaded) => {
        if (active) setProfile(loaded);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setProfile(null);
        // 404 only means this account has not applied yet.
        if (!(err instanceof ApiError && err.status === 404)) {
          setLoadError(err instanceof Error ? err.message : 'Failed to load your seller profile');
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [token]);

  if (!token) {
    return (
      <>
        <SignInToSell title="Sell your phone or laptop" />
        <div className="mx-auto max-w-xl px-4 pb-16">
          <HowSellingWorks />
        </div>
      </>
    );
  }

  if (authLoading || loading) {
    return <p className="p-10 text-center text-sm text-ink-500">Loading your seller profile...</p>;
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

  return (
    <div className="mx-auto grid max-w-6xl gap-8 px-4 py-6 sm:px-6 sm:py-10 lg:grid-cols-[minmax(0,5fr)_minmax(0,3fr)] lg:px-8">
      <div>
        {profile?.status === 'PENDING' && (
          <StatusCard
            icon={<Clock aria-hidden="true" className="h-7 w-7 text-amber-600" />}
            title="Your application is being reviewed"
            text="An administrator will check your details. You can create listings once you are approved."
            profile={profile}
          />
        )}
        {profile?.status === 'APPROVED' && (
          <StatusCard
            icon={<BadgeCheck aria-hidden="true" className="h-7 w-7 text-brand-600" />}
            title="You are an approved seller"
            text="You can now list phones and laptops for sale."
            profile={profile}
            action={
              <div className="mt-6 flex flex-wrap gap-3">
                <Link to="/sell/listings/new" className={primaryButtonClass}>
                  New listing
                </Link>
                <Link to="/sell/listings" className={`${secondaryButtonClass} py-2.5`}>
                  Manage my listings
                </Link>
              </div>
            }
          />
        )}
        {(!profile || profile.status === 'REJECTED') && (
          <ApplicationForm token={token} previous={profile} onSubmitted={setProfile} />
        )}
      </div>
      <HowSellingWorks />
    </div>
  );
}

const SELLING_STEPS = [
  { title: 'Apply once', text: 'Tell us who you are. An administrator approves every seller.' },
  { title: 'Show the item', text: 'Add up to five photos, the facts and your price. Include any damage.' },
  { title: 'Buyers find it', text: 'Your listing appears in search straight away. You can pause it at any time.' },
];

function HowSellingWorks() {
  return (
    <section aria-labelledby="how-selling-heading" className="border-t-2 border-ink-900 pt-4 lg:self-start">
      <h2 id="how-selling-heading" className="text-lg font-semibold text-ink-900">
        How selling works
      </h2>
      <ol className="mt-4 space-y-4">
        {SELLING_STEPS.map((step, index) => (
          <li key={step.title} className="flex gap-4">
            <span aria-hidden="true" className="text-2xl font-bold leading-none text-brand-600">
              {index + 1}
            </span>
            <div>
              <h3 className="font-semibold text-ink-900">{step.title}</h3>
              <p className="mt-0.5 text-ink-700">{step.text}</p>
            </div>
          </li>
        ))}
      </ol>
      <p className="mt-5 border-t border-ink-200 pt-4 text-sm text-ink-600">
        The site holds the buyer&apos;s payment until they accept the item, and keeps a 5% commission. This demo uses
        test money, and paying out to a bank is not built yet.
      </p>
    </section>
  );
}

interface StatusCardProps {
  icon: ReactNode;
  title: string;
  text: string;
  profile: SellerProfile;
  action?: ReactNode;
}

function StatusCard({ icon, title, text, profile, action }: Readonly<StatusCardProps>) {
  return (
    <section className="rounded-2xl border border-ink-200 bg-white p-5 sm:p-8">
      <div className="flex items-center gap-3">
        {icon}
        <h1 className="text-2xl font-bold tracking-tight text-ink-900">{title}</h1>
      </div>
      <p className="mt-2 text-ink-700">{text}</p>
      <dl className="mt-6 grid grid-cols-3 gap-x-3 gap-y-3 border-t border-dashed border-ink-300 pt-5">
        <dt className="text-ink-600">Display name</dt>
        <dd className="col-span-2 font-medium text-ink-900">{profile.displayName}</dd>
        <dt className="text-ink-600">District</dt>
        <dd className="col-span-2 text-ink-900">{humanize(profile.district)}</dd>
        <dt className="text-ink-600">Phone</dt>
        <dd className="col-span-2 text-ink-900">{profile.phone}</dd>
        <dt className="text-ink-600">Introduction</dt>
        <dd className="col-span-2 whitespace-pre-line break-words text-ink-900">{profile.bio}</dd>
      </dl>
      {action}
    </section>
  );
}

interface ApplicationFormProps {
  token: string;
  previous: SellerProfile | null;
  onSubmitted: (profile: SellerProfile) => void;
}

function ApplicationForm({ token, previous, onSubmitted }: Readonly<ApplicationFormProps>) {
  const [displayName, setDisplayName] = useState(previous?.displayName ?? '');
  const [district, setDistrict] = useState<District>(previous?.district ?? 'COLOMBO');
  const [phone, setPhone] = useState(previous?.phone ?? '');
  const [bio, setBio] = useState(previous?.bio ?? '');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      onSubmitted(await api.applyAsSeller(token, { displayName, district, phone, bio }));
    } catch (err) {
      const details = err instanceof ApiError && err.fieldErrors && Object.values(err.fieldErrors).join('. ');
      setError(details || (err instanceof Error ? err.message : 'Unable to send your application'));
      setSubmitting(false);
    }
  };

  return (
    <section className="rounded-2xl border border-ink-200 bg-white p-5 sm:p-8">
      <h1 className="text-2xl font-bold tracking-tight text-ink-900">
        {previous ? 'Update your application' : 'Apply to become a seller'}
      </h1>
      {previous?.rejectionReason && (
        <div className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-900">
          <p className="font-semibold">Your last application was not approved</p>
          <p className="mt-1 break-words">{previous.rejectionReason}</p>
        </div>
      )}
      <p className="mt-4 rounded-xl border border-brand-200 bg-brand-50 px-4 py-3 text-sm font-medium text-brand-900">
        This is a demo. Use made-up details, and never enter a real NIC, passport or bank account number.
      </p>
      {error && (
        <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}
      <form onSubmit={handleSubmit} className="mt-6 space-y-4">
        <Field id="displayName" label="Shop or display name">
          <input
            id="displayName"
            required
            minLength={3}
            maxLength={80}
            value={displayName}
            onChange={(e) => setDisplayName(e.target.value)}
            className={fieldClass}
          />
        </Field>
        <Field id="district" label="District">
          <select
            id="district"
            value={district}
            onChange={(e) => setDistrict(e.target.value as District)}
            className={fieldClass}
          >
            {DISTRICTS.map((d) => (
              <option key={d} value={d}>
                {humanize(d)}
              </option>
            ))}
          </select>
        </Field>
        <Field id="phone" label="Phone number (made-up)" hint="Only you and administrators can see this.">
          <input
            id="phone"
            type="tel"
            required
            pattern="0[0-9]{9}"
            title="10 digits starting with 0"
            placeholder="0700000000"
            value={phone}
            onChange={(e) => setPhone(e.target.value)}
            aria-describedby="phone-hint"
            className={fieldClass}
          />
        </Field>
        <Field id="bio" label="Introduce yourself to buyers">
          <textarea
            id="bio"
            required
            maxLength={500}
            rows={4}
            value={bio}
            onChange={(e) => setBio(e.target.value)}
            className={fieldClass}
          />
        </Field>
        <button type="submit" disabled={submitting} className={`w-full ${primaryButtonClass}`}>
          {submitting ? 'Sending...' : 'Send application'}
        </button>
      </form>
    </section>
  );
}
