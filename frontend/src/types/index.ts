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
