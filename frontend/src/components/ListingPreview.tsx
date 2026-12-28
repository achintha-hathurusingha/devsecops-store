import type { DeviceType, ItemCondition } from '../types';
import { formatLkr, humanize, savingOf } from '../utils/format';
import { CardFace, CoverImage, NoPhoto } from './ListingCard';

interface ListingPreviewProps {
  deviceType: DeviceType;
  coverUrl: string | null;
  title: string;
  condition: ItemCondition;
  storageGb: string;
  batteryHealth: string;
  priceLkr: string;
  newPriceLkr: string;
}

/** The card buyers will see, drawn from what the seller has typed so far. */
export function ListingPreview(props: Readonly<ListingPreviewProps>) {
  const { deviceType, coverUrl, title, condition, storageGb, batteryHealth } = props;
  const price = Number(props.priceLkr);

  return (
    <div className="flex flex-col overflow-hidden rounded-2xl border border-ink-200 bg-white">
      <CardFace
        cover={coverUrl ? <CoverImage src={coverUrl} /> : <NoPhoto deviceType={deviceType} />}
        // Without a price, any price when new would look like a 100% saving.
        saving={price > 0 ? savingOf({ condition, priceLkr: price, newPriceLkr: Number(props.newPriceLkr) }) : null}
        price={price > 0 ? formatLkr(price) : 'Your price'}
        title={title.trim() || 'Your title'}
        titleAs="p"
        condition={humanize(condition)}
        battery={batteryHealth ? `${batteryHealth}%` : 'Not stated'}
        storage={storageGb ? `${storageGb} GB` : 'To add'}
        seller="Approved seller, your district"
      />
    </div>
  );
}
