import { useEffect, useState, type FormEvent, type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { BadgeCheck, Clock, Store } from 'lucide-react';
import { ApiError, api } from '../api/client';
import { useAuth } from '../context/AuthContext';
import { DISTRICTS, type District, type SellerProfile } from '../types';
import { humanize } from '../utils/format';

const fieldClass =
  'w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-100';
const labelClass = 'mb-1 block text-xs font-semibold text-slate-700';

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
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <Store className="mx-auto h-12 w-12 text-indigo-500" />
        <h1 className="mt-4 text-2xl font-bold text-slate-900">Sell your phone or laptop</h1>
        <p className="mt-2 text-sm text-slate-600">Sign in first. The same account can buy and sell.</p>
        <Link
          to="/auth"
          className="mt-6 inline-block rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500"
        >
          Sign in to continue
        </Link>
      </div>
    );
  }

  if (authLoading || loading) {
    return <p className="p-10 text-center text-sm text-slate-500">Loading your seller profile...</p>;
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
    <div className="mx-auto max-w-xl px-4 py-10">
      {profile?.status === 'PENDING' && (
        <StatusCard
          icon={<Clock className="h-6 w-6 text-amber-500" />}
          title="Your application is being reviewed"
          text="An administrator will check your details. You can create listings once you are approved."
          profile={profile}
        />
      )}
      {profile?.status === 'APPROVED' && (
        <StatusCard
          icon={<BadgeCheck className="h-6 w-6 text-emerald-600" />}
          title="You are an approved seller"
          text="You can now list phones and laptops for sale."
          profile={profile}
          action={
            <Link
              to="/sell/listings"
              className="mt-6 inline-block rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500"
            >
              Manage my listings
            </Link>
          }
        />
      )}
      {(!profile || profile.status === 'REJECTED') && (
        <ApplicationForm token={token} previous={profile} onSubmitted={setProfile} />
      )}
    </div>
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
    <section className="rounded-2xl border border-slate-200 bg-white p-8 shadow-sm">
      <div className="flex items-center gap-3">
        {icon}
        <h1 className="text-xl font-bold text-slate-900">{title}</h1>
      </div>
      <p className="mt-2 text-sm text-slate-600">{text}</p>
      <dl className="mt-6 grid grid-cols-3 gap-y-3 text-sm">
        <dt className="text-slate-500">Display name</dt>
        <dd className="col-span-2 font-medium text-slate-900">{profile.displayName}</dd>
        <dt className="text-slate-500">District</dt>
        <dd className="col-span-2 text-slate-900">{humanize(profile.district)}</dd>
        <dt className="text-slate-500">Phone</dt>
        <dd className="col-span-2 text-slate-900">{profile.phone}</dd>
        <dt className="text-slate-500">Introduction</dt>
        <dd className="col-span-2 whitespace-pre-line break-words text-slate-900">{profile.bio}</dd>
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
    <section className="rounded-2xl border border-slate-200 bg-white p-8 shadow-sm">
      <h1 className="text-xl font-bold text-slate-900">
        {previous ? 'Update your application' : 'Apply to become a seller'}
      </h1>
      {previous?.rejectionReason && (
        <div className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-900">
          <p className="font-semibold">Your last application was not approved</p>
          <p className="mt-1 break-words">{previous.rejectionReason}</p>
        </div>
      )}
      <p className="mt-4 rounded-xl border border-indigo-200 bg-indigo-50 px-4 py-3 text-xs font-medium text-indigo-900">
        This is a demo. Use made-up details, and never enter a real NIC, passport or bank account number.
      </p>
      {error && (
        <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}
      <form onSubmit={handleSubmit} className="mt-6 space-y-4">
        <div>
          <label htmlFor="displayName" className={labelClass}>
            Shop or display name
          </label>
          <input
            id="displayName"
            required
            minLength={3}
            maxLength={80}
            value={displayName}
            onChange={(e) => setDisplayName(e.target.value)}
            className={fieldClass}
          />
        </div>
        <div>
          <label htmlFor="district" className={labelClass}>
            District
          </label>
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
        </div>
        <div>
          <label htmlFor="phone" className={labelClass}>
            Phone number (made-up)
          </label>
          <input
            id="phone"
            type="tel"
            required
            pattern="0[0-9]{9}"
            title="10 digits starting with 0"
            placeholder="0700000000"
            value={phone}
            onChange={(e) => setPhone(e.target.value)}
            className={fieldClass}
          />
          <p className="mt-1 text-xs text-slate-500">Only you and administrators can see this.</p>
        </div>
        <div>
          <label htmlFor="bio" className={labelClass}>
            Introduce yourself to buyers
          </label>
          <textarea
            id="bio"
            required
            maxLength={500}
            rows={4}
            value={bio}
            onChange={(e) => setBio(e.target.value)}
            className={fieldClass}
          />
        </div>
        <button
          type="submit"
          disabled={submitting}
          className="w-full rounded-xl bg-indigo-600 py-2.5 text-sm font-semibold text-white shadow-sm hover:bg-indigo-500 disabled:bg-indigo-300"
        >
          {submitting ? 'Sending...' : 'Send application'}
        </button>
      </form>
    </section>
  );
}
