import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { Laptop, Smartphone } from 'lucide-react';
import { listingPhotoUrl } from '../api/client';
import type { DeviceType, PublicListing } from '../types';
import { formatLkr, humanize, savingOf, type Saving } from '../utils/format';

interface ListingCardProps {
  listing: PublicListing;
  /** Bigger type, for the one listing beside the home page headline. */
  large?: boolean;
}

/** A listing in search results and on the home page, linked to its own page. */
export function ListingCard({ listing, large = false }: Readonly<ListingCardProps>) {
  const coverId = listing.photoIds[0];

  return (
    <Link
      to={`/listings/${listing.id}`}
      className="group flex flex-col overflow-hidden rounded-2xl border border-ink-200 bg-white transition-colors hover:border-ink-900"
    >
      <CardFace
        cover={
          coverId === undefined ? (
            <NoPhoto deviceType={listing.deviceType} />
          ) : (
            <CoverImage src={listingPhotoUrl(listing.id, coverId)} eager={large} />
          )
        }
        saving={savingOf(listing)}
        price={formatLkr(listing.priceLkr)}
        title={listing.title}
        // The large card follows the page title directly, and the others sit under a section heading.
        titleAs={large ? 'h2' : 'h3'}
        condition={humanize(listing.condition)}
        battery={listing.batteryHealth === null ? 'Not stated' : `${listing.batteryHealth}%`}
        storage={`${listing.storageGb} GB`}
        seller={`Approved seller, ${humanize(listing.sellerDistrict)}`}
        large={large}
      />
    </Link>
  );
}

interface CardFaceProps {
  cover: ReactNode;
  saving: Saving | null;
  price: string;
  title: string;
  titleAs: 'h2' | 'h3' | 'p';
  condition: string;
  battery: string;
  storage: string;
  seller: string;
  large?: boolean;
}

/**
 * Photo first, then price and saving, then the facts a careful buyer looks for. Sellers see the same face
 * while they fill in the form, so what they preview is what buyers get.
 */
export function CardFace(props: Readonly<CardFaceProps>) {
  const { saving, titleAs: Title, large = false } = props;
  return (
    <>
      <div className={`relative overflow-hidden bg-ink-100 ${large ? 'aspect-[4/3] lg:aspect-[16/10]' : 'aspect-[4/3]'}`}>
        {props.cover}
        {saving && (
          <span className="absolute bottom-0 left-0 rounded-tr-2xl bg-saving px-3 py-1.5 text-sm font-bold text-ink-900">
            {saving.percent}% less than new
          </span>
        )}
      </div>
      <div className="p-4">
        <p className={`font-bold tracking-tight text-ink-900 ${large ? 'text-2xl sm:text-3xl' : 'text-xl'}`}>
          {props.price}
        </p>
        <Title className={`mt-0.5 break-words text-ink-800 ${large ? 'text-lg' : 'text-base'}`}>{props.title}</Title>
        <dl className="mt-3 grid grid-cols-3 gap-2 border-t border-dashed border-ink-300 pt-3 text-sm">
          <Fact label="Condition" value={props.condition} />
          <Fact label="Battery" value={props.battery} />
          <Fact label="Storage" value={props.storage} />
        </dl>
        <p className="mt-3 text-sm text-ink-500">
          {props.seller}
          {saving && '. Saving uses the seller\'s new price.'}
        </p>
      </div>
    </>
  );
}

export function CoverImage({ src, eager = false }: Readonly<{ src: string; eager?: boolean }>) {
  return (
    <img
      src={src}
      alt=""
      loading={eager ? 'eager' : 'lazy'}
      className="absolute inset-0 h-full w-full object-cover transition-transform duration-300 group-hover:scale-[1.03]"
    />
  );
}

function Fact({ label, value }: Readonly<{ label: string; value: string }>) {
  return (
    <div>
      <dt className="text-xs text-ink-500">{label}</dt>
      <dd className="font-semibold text-ink-900">{value}</dd>
    </div>
  );
}

export function NoPhoto({ deviceType }: Readonly<{ deviceType: DeviceType }>) {
  const Icon = deviceType === 'PHONE' ? Smartphone : Laptop;
  return (
    <div className="absolute inset-0 flex flex-col items-center justify-center gap-2 text-ink-500">
      <Icon aria-hidden="true" strokeWidth={1.25} className="h-14 w-14" />
      <span className="text-sm">No photo yet</span>
    </div>
  );
}
