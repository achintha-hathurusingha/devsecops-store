import type {
  AdminAuditLog,
  ApiErrorBody,
  AuthResponse,
  CartResponse,
  Category,
  DealAction,
  DealActionBody,
  DealDetails,
  DealSummary,
  ListingPayload,
  ListingSearchParams,
  MyListing,
  Order,
  OrderStatus,
  PagedResponse,
  Product,
  ProductSortOption,
  ProductUpsertPayload,
  PublicListing,
  SellerApplicationPayload,
  SellerProfile,
  SellerReview,
  SellerStatus,
  StartDealPayload,
  TrialBalance,
  UserProfile,
} from '../types';

const API_BASE = (import.meta.env.VITE_API_BASE_URL as string | undefined) ?? '';

export class ApiError extends Error {
  status: number;
  fieldErrors?: Record<string, string>;

  constructor(status: number, message: string, fieldErrors?: Record<string, string>) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

export interface ProductQueryParams {
  category?: string;
  q?: string;
  minPrice?: string;
  maxPrice?: string;
  featured?: boolean;
  inStock?: boolean;
  sort?: ProductSortOption;
  page?: number;
  size?: number;
}

function buildProductQueryString(params?: ProductQueryParams, includePaging = false): string {
  const qs = new URLSearchParams();
  if (params?.category) qs.set('category', params.category);
  if (params?.q) qs.set('q', params.q);
  if (params?.minPrice) qs.set('minPrice', params.minPrice);
  if (params?.maxPrice) qs.set('maxPrice', params.maxPrice);
  if (params?.featured !== undefined) qs.set('featured', String(params.featured));
  if (params?.inStock !== undefined) qs.set('inStock', String(params.inStock));
  if (params?.sort) qs.set('sort', params.sort);
  if (includePaging) {
    if (params?.page !== undefined) qs.set('page', String(params.page));
    if (params?.size !== undefined) qs.set('size', String(params.size));
  }
  return qs.toString() ? `?${qs.toString()}` : '';
}

async function send(path: string, options: RequestInit = {}, token?: string | null): Promise<Response> {
  const headers = new Headers(options.headers);
  // The browser sets the type itself for uploads, because it includes a generated boundary.
  if (options.body && !(options.body instanceof FormData) && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }

  const response = await fetch(`${API_BASE}${path}`, { ...options, headers });

  if (!response.ok) {
    let body: Partial<ApiErrorBody> = {};
    try {
      body = (await response.json()) as Partial<ApiErrorBody>;
    } catch {
      // non-JSON error
    }
    throw new ApiError(
      response.status,
      body.message || `Request failed with status ${response.status}`,
      body.fieldErrors,
    );
  }
  return response;
}

async function request<T>(path: string, options: RequestInit = {}, token?: string | null): Promise<T> {
  const response = await send(path, options, token);
  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

/** Public address of a photo, for use in an img tag. */
export function listingPhotoUrl(listingId: number, photoId: number): string {
  return `${API_BASE}/api/v1/listings/${listingId}/photos/${photoId}`;
}

const MODERATION_DEALS = '/api/v1/moderation/deals';

const dealPath = (asModerator: boolean, dealId: number) =>
  `${asModerator ? MODERATION_DEALS : '/api/v1/deals'}/${dealId}`;

/** Such as REPORT_PROBLEM, which is sent to /report-problem. Only moderators can release or refund. */
function dealActionPath(dealId: number, action: DealAction): string {
  const asModerator = action === 'RELEASE' || action === 'REFUND';
  return `${dealPath(asModerator, dealId)}/${action.toLowerCase().replaceAll('_', '-')}`;
}

export const api = {
  // Auth
  register: (payload: { fullName: string; email: string; password: string }) =>
    request<AuthResponse>('/api/v1/auth/register', { method: 'POST', body: JSON.stringify(payload) }),
  login: (payload: { email: string; password: string }) =>
    request<AuthResponse>('/api/v1/auth/login', { method: 'POST', body: JSON.stringify(payload) }),
  me: (token: string) => request<UserProfile>('/api/v1/auth/me', {}, token),

  // Catalog
  listCategories: () => request<Category[]>('/api/v1/categories'),
  listProducts: (params?: ProductQueryParams) =>
    request<Product[]>(`/api/v1/products${buildProductQueryString(params, false)}`),
  searchProducts: (params?: ProductQueryParams) =>
    request<PagedResponse<Product>>(`/api/v1/products/search${buildProductQueryString(params, true)}`),
  getProduct: (id: number) => request<Product>(`/api/v1/products/${id}`),

  // Cart
  getCart: (token: string) => request<CartResponse>('/api/v1/cart', {}, token),
  addCartItem: (token: string, productId: number, quantity: number) =>
    request<CartResponse>(
      '/api/v1/cart/items',
      { method: 'POST', body: JSON.stringify({ productId, quantity }) },
      token,
    ),
  updateCartItem: (token: string, itemId: number, quantity: number) =>
    request<CartResponse>(
      `/api/v1/cart/items/${itemId}`,
      { method: 'PATCH', body: JSON.stringify({ quantity }) },
      token,
    ),
  removeCartItem: (token: string, itemId: number) =>
    request<CartResponse>(`/api/v1/cart/items/${itemId}`, { method: 'DELETE' }, token),
  clearCart: (token: string) => request<void>('/api/v1/cart', { method: 'DELETE' }, token),

  // Orders
  checkout: (
    token: string,
    shippingAddress: string,
    options?: { idempotencyKey?: string; cartSignature?: string },
  ) => {
    const headers: Record<string, string> = {};
    if (options?.idempotencyKey) {
      headers['Idempotency-Key'] = options.idempotencyKey;
    }
    const payload: { shippingAddress: string; cartSignature?: string } = { shippingAddress };
    if (options?.cartSignature) {
      payload.cartSignature = options.cartSignature;
    }
    return request<Order>(
      '/api/v1/orders/checkout',
      { method: 'POST', headers, body: JSON.stringify(payload) },
      token,
    );
  },
  listMyOrders: (token: string) => request<Order[]>('/api/v1/orders', {}, token),
  trackOrder: (token: string, orderNumber: string) =>
    request<Order>(`/api/v1/orders/track/${encodeURIComponent(orderNumber)}`, {}, token),

  // Marketplace
  searchListings: (params: ListingSearchParams) => {
    const qs = new URLSearchParams();
    for (const [name, value] of Object.entries(params)) {
      if (value !== undefined && value !== '') qs.set(name, String(value));
    }
    return request<PagedResponse<PublicListing>>(`/api/v1/listings?${qs.toString()}`);
  },
  getListing: (id: number) => request<PublicListing>(`/api/v1/listings/${id}`),

  // Seller
  getSellerProfile: (token: string) => request<SellerProfile>('/api/v1/seller/profile', {}, token),
  applyAsSeller: (token: string, payload: SellerApplicationPayload) =>
    request<SellerProfile>('/api/v1/seller/profile', { method: 'POST', body: JSON.stringify(payload) }, token),

  // The seller's own listings
  listMyListings: (token: string, page: number, size: number) =>
    request<PagedResponse<MyListing>>(`/api/v1/seller/listings?page=${page}&size=${size}`, {}, token),
  getMyListing: (token: string, id: number) =>
    request<MyListing>(`/api/v1/seller/listings/${id}`, {}, token),
  createListing: (token: string, payload: ListingPayload) =>
    request<MyListing>('/api/v1/seller/listings', { method: 'POST', body: JSON.stringify(payload) }, token),
  updateListing: (token: string, id: number, payload: ListingPayload) =>
    request<MyListing>(`/api/v1/seller/listings/${id}`, { method: 'PUT', body: JSON.stringify(payload) }, token),
  pauseListing: (token: string, id: number) =>
    request<MyListing>(`/api/v1/seller/listings/${id}/pause`, { method: 'POST' }, token),
  resumeListing: (token: string, id: number) =>
    request<MyListing>(`/api/v1/seller/listings/${id}/resume`, { method: 'POST' }, token),

  uploadListingPhoto: (token: string, listingId: number, photo: Blob) => {
    const body = new FormData();
    body.set('file', photo, 'photo.jpg');
    return request<MyListing>(`/api/v1/seller/listings/${listingId}/photos`, { method: 'POST', body }, token);
  },
  deleteListingPhoto: (token: string, listingId: number, photoId: number) =>
    request<MyListing>(`/api/v1/seller/listings/${listingId}/photos/${photoId}`, { method: 'DELETE' }, token),
  /** The owner's view, which also works while the listing is paused. */
  getMyListingPhoto: async (token: string, listingId: number, photoId: number): Promise<Blob> =>
    (await send(`/api/v1/seller/listings/${listingId}/photos/${photoId}`, {}, token)).blob(),

  // Deals
  startDeal: (token: string, payload: StartDealPayload, idempotencyKey: string) =>
    request<DealDetails>(
      '/api/v1/deals',
      { method: 'POST', body: JSON.stringify(payload), headers: { 'Idempotency-Key': idempotencyKey } },
      token,
    ),
  listDeals: (token: string, role: 'BUYER' | 'SELLER', page: number, size: number) =>
    request<PagedResponse<DealSummary>>(`/api/v1/deals?role=${role}&page=${page}&size=${size}`, {}, token),
  getDeal: (token: string, dealId: number, asModerator: boolean) =>
    request<DealDetails>(dealPath(asModerator, dealId), {}, token),
  getDealPhoto: async (token: string, dealId: number, photoId: number, asModerator: boolean): Promise<Blob> =>
    (await send(`${dealPath(asModerator, dealId)}/photos/${photoId}`, {}, token)).blob(),
  actOnDeal: (token: string, dealId: number, action: DealAction, body?: DealActionBody) =>
    request<DealDetails>(
      dealActionPath(dealId, action),
      { method: 'POST', body: body && JSON.stringify(body) },
      token,
    ),
  getSellerBalance: (token: string) => request<{ owedLkr: number }>('/api/v1/seller/balance', {}, token),
  listDisputes: (token: string, page: number, size: number) =>
    request<PagedResponse<DealSummary>>(`${MODERATION_DEALS}?page=${page}&size=${size}`, {}, token),
  adminGetLedger: (token: string) => request<TrialBalance>('/api/v1/admin/ledger', {}, token),

  // Admin
  adminListSellers: (token: string, params: { status?: SellerStatus; page: number; size: number }) => {
    const qs = new URLSearchParams({ page: String(params.page), size: String(params.size) });
    if (params.status) qs.set('status', params.status);
    return request<PagedResponse<SellerReview>>(`/api/v1/admin/sellers?${qs.toString()}`, {}, token);
  },
  adminApproveSeller: (token: string, id: number) =>
    request<SellerReview>(`/api/v1/admin/sellers/${id}/approve`, { method: 'POST' }, token),
  adminRejectSeller: (token: string, id: number, reason: string) =>
    request<SellerReview>(
      `/api/v1/admin/sellers/${id}/reject`,
      { method: 'POST', body: JSON.stringify({ reason }) },
      token,
    ),
  adminListProducts: (token: string) => request<Product[]>('/api/v1/admin/products', {}, token),
  adminCreateProduct: (token: string, payload: ProductUpsertPayload) =>
    request<Product>(
      '/api/v1/admin/products',
      { method: 'POST', body: JSON.stringify(payload) },
      token,
    ),
  adminUpdateProduct: (token: string, id: number, payload: ProductUpsertPayload) =>
    request<Product>(
      `/api/v1/admin/products/${id}`,
      { method: 'PUT', body: JSON.stringify(payload) },
      token,
    ),
  adminUpdateStock: (token: string, id: number, stockQuantity: number) =>
    request<Product>(
      `/api/v1/admin/products/${id}/stock`,
      { method: 'PATCH', body: JSON.stringify({ stockQuantity }) },
      token,
    ),
  adminUpdateFeatured: (token: string, id: number, featured: boolean) =>
    request<Product>(
      `/api/v1/admin/products/${id}/featured`,
      { method: 'PATCH', body: JSON.stringify({ featured }) },
      token,
    ),
  adminListOrders: (token: string) => request<Order[]>('/api/v1/admin/orders', {}, token),
  adminUpdateOrderStatus: (token: string, id: number, status: OrderStatus, trackingNumber?: string) =>
    request<Order>(
      `/api/v1/admin/orders/${id}/status`,
      { method: 'PATCH', body: JSON.stringify({ status, trackingNumber: trackingNumber || null }) },
      token,
    ),
  adminListAuditLogs: (token: string, params?: { page?: number; size?: number; action?: string }) => {
    const qs = new URLSearchParams();
    if (params?.page !== undefined) qs.set('page', String(params.page));
    if (params?.size !== undefined) qs.set('size', String(params.size));
    if (params?.action) qs.set('action', params.action);
    const suffix = qs.toString() ? `?${qs.toString()}` : '';
    return request<PagedResponse<AdminAuditLog>>(`/api/v1/admin/audit-logs${suffix}`, {}, token);
  },
};
