export type Role = 'CUSTOMER' | 'ADMIN';

export interface UserProfile {
  id: number;
  email: string;
  fullName: string;
  role: Role;
}

export interface AuthResponse {
  token: string;
  user: UserProfile;
}

export interface Category {
  id: number;
  name: string;
  slug: string;
  description: string | null;
}

export type ProductSortOption = 'featured' | 'price_asc' | 'price_desc' | 'name_asc' | 'newest';

export interface Product {
  id: number;
  sku: string;
  name: string;
  description: string;
  price: number;
  stockQuantity: number;
  imageUrl: string | null;
  active: boolean;
  featured?: boolean;
  lowStock?: boolean;
  categoryId: number;
  categoryName: string;
  categorySlug: string;
}

export interface ProductUpsertPayload {
  sku: string;
  name: string;
  description: string;
  price: number;
  stockQuantity: number;
  imageUrl: string;
  active: boolean;
  categoryId: number;
  featured?: boolean;
}

export interface PagedResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
  sort: string;
}

export interface CartItem {
  id: number;
  productId: number;
  sku: string;
  productName: string;
  imageUrl: string | null;
  unitPrice: number;
  quantity: number;
  availableStock: number;
  lineTotal: number;
}

export interface CartResponse {
  items: CartItem[];
  totalItems: number;
  subtotal: number;
  cartSignature?: string;
}

export type OrderStatus = 'PLACED' | 'PAID' | 'PROCESSING' | 'SHIPPED' | 'DELIVERED' | 'CANCELLED';

export interface OrderItem {
  productId: number;
  productName: string;
  unitPrice: number;
  quantity: number;
  lineTotal: number;
}

export interface Order {
  id: number;
  orderNumber: string;
  customerEmail: string;
  status: OrderStatus;
  totalAmount: number;
  shippingAddress: string;
  trackingNumber: string | null;
  createdAt: string;
  updatedAt: string;
  items: OrderItem[];
}

export interface AdminAuditLog {
  id: number;
  actorEmail: string;
  action: string;
  entityType: string;
  entityId: number;
  correlationId: string | null;
  details: string;
  createdAt: string;
}

export interface ApiErrorBody {
  timestamp: string;
  status: number;
  error: string;
  message: string;
  path: string;
  correlationId?: string;
  fieldErrors?: Record<string, string>;
}

export const DISTRICTS = [
  'AMPARA',
  'ANURADHAPURA',
  'BADULLA',
  'BATTICALOA',
  'COLOMBO',
  'GALLE',
  'GAMPAHA',
  'HAMBANTOTA',
  'JAFFNA',
  'KALUTARA',
  'KANDY',
  'KEGALLE',
  'KILINOCHCHI',
  'KURUNEGALA',
  'MANNAR',
  'MATALE',
  'MATARA',
  'MONARAGALA',
  'MULLAITIVU',
  'NUWARA_ELIYA',
  'POLONNARUWA',
  'PUTTALAM',
  'RATNAPURA',
  'TRINCOMALEE',
  'VAVUNIYA',
] as const;

export type District = (typeof DISTRICTS)[number];

export type SellerStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

export interface SellerApplicationPayload {
  displayName: string;
  district: District;
  phone: string;
  bio: string;
}

export interface SellerProfile extends SellerApplicationPayload {
  id: number;
  status: SellerStatus;
  rejectionReason: string | null;
  submittedAt: string;
  decidedAt: string | null;
}

export interface SellerReview {
  applicantName: string;
  applicantEmail: string;
  profile: SellerProfile;
}

export type DeviceType = 'PHONE' | 'LAPTOP';

export const ITEM_CONDITIONS = ['LIKE_NEW', 'GOOD', 'FAIR', 'FOR_PARTS'] as const;

export type ItemCondition = (typeof ITEM_CONDITIONS)[number];

export const MAX_LISTING_PHOTOS = 5;

export type ListingStatus = 'ACTIVE' | 'PAUSED';

export interface ListingPayload {
  deviceType: DeviceType;
  title: string;
  brand: string;
  model: string;
  description: string;
  condition: ItemCondition;
  storageGb: number;
  batteryHealth: number | null;
  /** Phones only. Laptops must send null. */
  imei: string | null;
  priceLkr: number;
  /** What the seller says the same item costs new. Null when not given. */
  newPriceLkr: number | null;
}

/** A listing as its owner sees it, including the full IMEI. */
export interface MyListing extends ListingPayload {
  id: number;
  status: ListingStatus;
  /** In display order. The first photo is the cover. */
  photoIds: number[];
  createdAt: string;
  updatedAt: string;
}

/** A listing as buyers see it. It never contains any part of the IMEI. */
export interface PublicListing extends Omit<ListingPayload, 'imei'> {
  id: number;
  sellerName: string;
  sellerDistrict: District;
  photoIds: number[];
  createdAt: string;
}

export type ListingSortOption = 'newest' | 'price_asc' | 'price_desc';

export interface ListingSearchParams {
  q?: string;
  deviceType?: DeviceType;
  condition?: ItemCondition;
  district?: District;
  minPrice?: string;
  maxPrice?: string;
  minStorage?: string;
  sort: ListingSortOption;
  page: number;
  size: number;
}
