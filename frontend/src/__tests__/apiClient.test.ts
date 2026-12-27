import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';

function mockFetch(status: number, body: unknown, ok = status >= 200 && status < 300) {
  return vi.spyOn(globalThis, 'fetch').mockResolvedValue({
    ok,
    status,
    json: async () => {
      if (body instanceof Error) throw body;
      return body;
    },
  } as Response);
}

describe('api client', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('sends auth, catalog, cart, order, and admin requests with Bearer token and headers', async () => {
    const fetchSpy = mockFetch(200, {});

    await api.register({ fullName: 'Ada', email: 'ada@test.local', password: 'Password123!' });
    await api.login({ email: 'ada@test.local', password: 'Password123!' });
    await api.me('tok-1');
    await api.listCategories();
    await api.listProducts();
    await api.listProducts({
      category: 'cloud-hardware',
      q: 'node',
      minPrice: '10',
      maxPrice: '500',
      featured: true,
      inStock: true,
      sort: 'price_asc',
    });
    await api.searchProducts({
      category: 'cloud-hardware',
      q: 'node',
      featured: true,
      inStock: true,
      sort: 'price_desc',
      page: 1,
      size: 8,
    });
    await api.getProduct(1);
    await api.getCart('tok-1');
    await api.addCartItem('tok-1', 1, 2);
    await api.updateCartItem('tok-1', 9, 3);
    await api.removeCartItem('tok-1', 9);
    await api.checkout('tok-1', '123 Cloud Lane');
    await api.checkout('tok-1', '123 Cloud Lane', {
      idempotencyKey: 'idem-123',
      cartSignature: 'sig-abc',
    });
    await api.listMyOrders('tok-1');
    await api.trackOrder('tok-1', 'ORD-123');
    await api.adminListProducts('tok-1');
    await api.adminCreateProduct('tok-1', {
      sku: 'HW-1',
      name: 'Node',
      description: 'Desc',
      price: 100,
      stockQuantity: 5,
      imageUrl: '',
      active: true,
      categoryId: 1,
      featured: true,
    });
    await api.adminUpdateProduct('tok-1', 1, {
      sku: 'HW-1',
      name: 'Node 2',
      description: 'Desc',
      price: 120,
      stockQuantity: 8,
      imageUrl: '',
      active: false,
      categoryId: 1,
      featured: false,
    });
    await api.adminUpdateStock('tok-1', 1, 20);
    await api.adminUpdateFeatured('tok-1', 1, true);
    await api.adminListOrders('tok-1');
    await api.adminUpdateOrderStatus('tok-1', 7, 'SHIPPED', 'TRK-99');
    await api.adminUpdateOrderStatus('tok-1', 7, 'DELIVERED');
    await api.adminListAuditLogs('tok-1', { page: 0, size: 10, action: 'PRODUCT_CREATED' });
    await api.adminListAuditLogs('tok-1');

    expect(fetchSpy).toHaveBeenCalledTimes(26);
    const [, meInit] = fetchSpy.mock.calls[2];
    expect((meInit?.headers as Headers).get('Authorization')).toBe('Bearer tok-1');
    expect(fetchSpy.mock.calls[5][0]).toBe(
      '/api/v1/products?category=cloud-hardware&q=node&minPrice=10&maxPrice=500&featured=true&inStock=true&sort=price_asc',
    );
    expect(fetchSpy.mock.calls[6][0]).toBe(
      '/api/v1/products/search?category=cloud-hardware&q=node&featured=true&inStock=true&sort=price_desc&page=1&size=8',
    );
    const [, idemCheckoutInit] = fetchSpy.mock.calls[13];
    expect((idemCheckoutInit?.headers as Headers).get('Idempotency-Key')).toBe('idem-123');
    expect(JSON.parse(idemCheckoutInit?.body as string)).toEqual({
      shippingAddress: '123 Cloud Lane',
      cartSignature: 'sig-abc',
    });
    expect(fetchSpy.mock.calls[15][0]).toBe('/api/v1/orders/track/ORD-123');
    expect(fetchSpy.mock.calls[20][0]).toBe('/api/v1/admin/products/1/featured');
    expect(fetchSpy.mock.calls[24][0]).toBe(
      '/api/v1/admin/audit-logs?page=0&size=10&action=PRODUCT_CREATED',
    );
    expect(fetchSpy.mock.calls[25][0]).toBe('/api/v1/admin/audit-logs');
  });

  it('returns undefined on 204 No Content (clearCart)', async () => {
    mockFetch(204, null, true);
    const res = await api.clearCart('tok-1');
    expect(res).toBeUndefined();
  });

  it('throws ApiError with fieldErrors for JSON error responses and fallback for non-JSON', async () => {
    mockFetch(400, { message: 'Validation failed', fieldErrors: { email: 'Invalid email' } }, false);
    await expect(api.login({ email: 'bad', password: 'x' })).rejects.toMatchObject({
      name: 'ApiError',
      status: 400,
      message: 'Validation failed',
      fieldErrors: { email: 'Invalid email' },
    });

    mockFetch(502, new SyntaxError('Unexpected token'), false);
    await expect(api.listCategories()).rejects.toThrowError(
      new ApiError(502, 'Request failed with status 502'),
    );
  });

  it('uploads a listing photo as FormData without Content-Type and with Authorization', async () => {
    const updated = { id: 5, photoIds: [9] };
    const fetchSpy = mockFetch(200, updated);
    const photo = new Blob(['jpeg-bytes'], { type: 'image/jpeg' });

    const res = await api.uploadListingPhoto('tok-1', 5, photo);

    expect(res).toEqual(updated);
    const [url, init] = fetchSpy.mock.calls[0];
    expect(url).toBe('/api/v1/seller/listings/5/photos');
    expect(init?.method).toBe('POST');
    expect(init?.body).toBeInstanceOf(FormData);
    expect((init?.body as FormData).get('file')).toBeTruthy();
    const headers = init?.headers as Headers;
    expect(headers.get('Authorization')).toBe('Bearer tok-1');
    expect(headers.has('Content-Type')).toBe(false);
  });

  it('downloads a seller listing photo as a Blob with Authorization', async () => {
    const blob = new Blob(['photo-bytes'], { type: 'image/jpeg' });
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValue({
      ok: true,
      status: 200,
      blob: async () => blob,
    } as Response);

    const res = await api.getMyListingPhoto('tok-1', 5, 9);

    expect(res).toBe(blob);
    const [url, init] = fetchSpy.mock.calls[0];
    expect(url).toBe('/api/v1/seller/listings/5/photos/9');
    expect((init?.headers as Headers).get('Authorization')).toBe('Bearer tok-1');
  });
});
