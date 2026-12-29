import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { History, Package, PlusCircle, ShieldAlert, Star } from 'lucide-react';
import { api } from '../api/client';
import { useAuth } from '../context/AuthContext';
import type { AdminAuditLog, Category, Order, OrderStatus, Product } from '../types';

// Mirrors OrderStatus.canTransitionTo in the backend, which enforces these rules.
const NEXT_STATUSES: Record<OrderStatus, OrderStatus[]> = {
  PLACED: ['PAID', 'CANCELLED'],
  PAID: ['PROCESSING', 'SHIPPED', 'CANCELLED'],
  PROCESSING: ['SHIPPED', 'CANCELLED'],
  SHIPPED: ['DELIVERED'],
  DELIVERED: [],
  CANCELLED: [],
};

export function AdminDashboardPage() {
  const { token, isAdmin } = useAuth();
  const [products, setProducts] = useState<Product[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [orders, setOrders] = useState<Order[]>([]);
  const [auditLogs, setAuditLogs] = useState<AdminAuditLog[]>([]);
  const [loading, setLoading] = useState(true);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  // Create product form state
  const [sku, setSku] = useState('');
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [price, setPrice] = useState('99.00');
  const [stockQuantity, setStockQuantity] = useState('10');
  const [imageUrl, setImageUrl] = useState('');
  const [categoryId, setCategoryId] = useState('1');
  const [featured, setFeatured] = useState(false);

  const loadAuditLogs = useCallback(async () => {
    if (!token || !isAdmin) return;
    const logs = await api.adminListAuditLogs(token, { page: 0, size: 10 });
    setAuditLogs(logs.items);
  }, [token, isAdmin]);

  const loadData = useCallback(async () => {
    if (!token || !isAdmin) return;
    setLoading(true);
    try {
      const [p, c, o, a] = await Promise.all([
        api.adminListProducts(token),
        api.listCategories(),
        api.adminListOrders(token),
        api.adminListAuditLogs(token, { page: 0, size: 10 }),
      ]);
      setProducts(p);
      setCategories(c);
      setOrders(o);
      setAuditLogs(a.items);
      if (c.length > 0) setCategoryId(String(c[0].id));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load admin data');
    } finally {
      setLoading(false);
    }
  }, [token, isAdmin]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  if (!isAdmin || !token) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <ShieldAlert className="mx-auto h-12 w-12 text-amber-500" />
        <h1 className="mt-4 text-2xl font-bold text-ink-900">Administrator Access Required</h1>
        <p className="mt-2 text-sm text-ink-600">
          Sign in with an administrator account to manage inventory and customer orders.
        </p>
      </div>
    );
  }

  const handleCreateProduct = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setMessage(null);
    try {
      await api.adminCreateProduct(token, {
        sku,
        name,
        description,
        price: Number(price),
        stockQuantity: Number(stockQuantity),
        imageUrl,
        active: true,
        categoryId: Number(categoryId),
        featured,
      });
      setSku('');
      setName('');
      setDescription('');
      setImageUrl('');
      setFeatured(false);
      setMessage('Product created and cache refreshed.');
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to create product');
    }
  };

  const handleStockAdjust = async (product: Product, nextStock: number) => {
    if (nextStock < 0) return;
    setError(null);
    try {
      const updated = await api.adminUpdateStock(token, product.id, nextStock);
      setProducts((prev) => prev.map((p) => (p.id === updated.id ? updated : p)));
      setMessage(`Updated stock for ${updated.sku} to ${updated.stockQuantity}.`);
      await loadAuditLogs();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to update stock');
    }
  };

  const handleToggleFeatured = async (product: Product) => {
    setError(null);
    try {
      const updated = await api.adminUpdateFeatured(token, product.id, !product.featured);
      setProducts((prev) => prev.map((p) => (p.id === updated.id ? updated : p)));
      setMessage(`Product ${updated.sku} ${updated.featured ? 'featured' : 'unfeatured'}.`);
      await loadAuditLogs();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to update featured status');
    }
  };

  const handleToggleActive = async (product: Product) => {
    setError(null);
    try {
      const updated = await api.adminUpdateProduct(token, product.id, {
        sku: product.sku,
        name: product.name,
        description: product.description,
        price: product.price,
        stockQuantity: product.stockQuantity,
        imageUrl: product.imageUrl ?? '',
        active: !product.active,
        categoryId: product.categoryId,
        featured: product.featured,
      });
      setProducts((prev) => prev.map((p) => (p.id === updated.id ? updated : p)));
      setMessage(`Product ${updated.sku} marked ${updated.active ? 'active' : 'inactive'}.`);
      await loadAuditLogs();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to update product status');
    }
  };

  const handleOrderStatusChange = async (order: Order, nextStatus: OrderStatus) => {
    setError(null);
    try {
      const updated = await api.adminUpdateOrderStatus(
        token,
        order.id,
        nextStatus,
        order.trackingNumber || undefined,
      );
      setOrders((prev) => prev.map((o) => (o.id === updated.id ? updated : o)));
      setMessage(`Order ${updated.orderNumber} marked as ${updated.status}.`);
      if (updated.status === 'CANCELLED') {
        // Cancelling returns stock, so the inventory table is out of date.
        setProducts(await api.adminListProducts(token));
      }
      await loadAuditLogs();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to update order status');
    }
  };

  const totalRevenue = orders
    .filter((o) => o.status !== 'CANCELLED')
    .reduce((acc, o) => acc + o.totalAmount, 0);
  const lowStockCount = products.filter((p) => p.lowStock ?? (p.stockQuantity > 0 && p.stockQuantity <= 5)).length;

  return (
    <div className="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-ink-900">Admin Operations Dashboard</h1>
          <p className="text-sm text-ink-500">Inventory control and order fulfillment</p>
        </div>
        <div className="flex flex-wrap gap-2">
          <Link
            to="/admin/ledger"
            className="rounded-xl border border-ink-200 bg-white px-4 py-2 text-sm font-semibold text-brand-700 hover:bg-brand-50"
          >
            Money
          </Link>
          <Link
            to="/admin/sellers"
            className="rounded-xl border border-ink-200 bg-white px-4 py-2 text-sm font-semibold text-brand-700 hover:bg-brand-50"
          >
            Seller applications
          </Link>
        </div>
      </div>

      {message && (
        <div role="status" className="mt-4 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-800">
          {message}
        </div>
      )}
      {error && (
        <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}

      {/* KPI Row */}
      <div className="mt-6 grid gap-4 sm:grid-cols-4">
        <div className="rounded-2xl border border-ink-200 bg-white p-5">
          <p className="text-xs font-semibold uppercase text-ink-500">Catalog SKUs</p>
          <p className="mt-1 text-2xl font-bold text-ink-900">{products.length}</p>
        </div>
        <div className="rounded-2xl border border-ink-200 bg-white p-5">
          <p className="text-xs font-semibold uppercase text-ink-500">Low Stock (&le; 5)</p>
          <p className="mt-1 text-2xl font-bold text-amber-600">{lowStockCount}</p>
        </div>
        <div className="rounded-2xl border border-ink-200 bg-white p-5">
          <p className="text-xs font-semibold uppercase text-ink-500">Total Orders</p>
          <p className="mt-1 text-2xl font-bold text-ink-900">{orders.length}</p>
        </div>
        <div className="rounded-2xl border border-ink-200 bg-white p-5">
          <p className="text-xs font-semibold uppercase text-ink-500">Gross Revenue</p>
          <p className="mt-1 text-2xl font-bold text-emerald-700">${totalRevenue.toFixed(2)}</p>
        </div>
      </div>

      {/* Add Product Form */}
      <section className="mt-8 rounded-2xl border border-ink-200 bg-white p-6">
        <h2 className="flex items-center gap-2 text-base font-bold text-ink-900">
          <PlusCircle className="h-4 w-4 text-brand-600" />
          Add New Product
        </h2>
        <form onSubmit={handleCreateProduct} className="mt-4 grid gap-3 sm:grid-cols-3">
          <input
            required
            placeholder="SKU (e.g. HW-RPI5-8G)"
            value={sku}
            onChange={(e) => setSku(e.target.value)}
            className="rounded-xl border border-ink-200 px-3 py-2 text-sm"
          />
          <input
            required
            placeholder="Product Name"
            value={name}
            onChange={(e) => setName(e.target.value)}
            className="rounded-xl border border-ink-200 px-3 py-2 text-sm"
          />
          <select
            value={categoryId}
            onChange={(e) => setCategoryId(e.target.value)}
            className="rounded-xl border border-ink-200 px-3 py-2 text-sm"
          >
            {categories.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </select>
          <input
            required
            type="number"
            min="0.01"
            step="0.01"
            placeholder="Price ($)"
            value={price}
            onChange={(e) => setPrice(e.target.value)}
            className="rounded-xl border border-ink-200 px-3 py-2 text-sm"
          />
          <input
            required
            type="number"
            min="0"
            placeholder="Initial Stock"
            value={stockQuantity}
            onChange={(e) => setStockQuantity(e.target.value)}
            className="rounded-xl border border-ink-200 px-3 py-2 text-sm"
          />
          <input
            placeholder="Image URL (optional)"
            value={imageUrl}
            onChange={(e) => setImageUrl(e.target.value)}
            className="rounded-xl border border-ink-200 px-3 py-2 text-sm"
          />
          <input
            required
            placeholder="Short product description"
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            className="rounded-xl border border-ink-200 px-3 py-2 text-sm sm:col-span-2"
          />
          <label className="flex items-center gap-2 rounded-xl border border-ink-200 px-3 py-2 text-sm text-ink-700">
            <input
              type="checkbox"
              checked={featured}
              onChange={(e) => setFeatured(e.target.checked)}
              className="h-4 w-4 rounded border-ink-300 text-amber-500 focus:ring-amber-400"
            />
            Featured product
          </label>
          <button
            type="submit"
            className="rounded-xl bg-brand-600 px-4 py-2 text-sm font-semibold text-white hover:bg-brand-500 sm:col-span-3"
          >
            Create Product
          </button>
        </form>
      </section>

      {/* Inventory Table */}
      <section className="mt-8 overflow-hidden rounded-2xl border border-ink-200 bg-white">
        <div className="border-b border-ink-200 px-6 py-4">
          <h2 className="flex items-center gap-2 text-base font-bold text-ink-900">
            <Package className="h-4 w-4 text-brand-600" />
            Inventory Management
          </h2>
        </div>
        {loading ? (
          <div className="p-6 text-sm text-ink-500">Loading inventory...</div>
        ) : (
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-ink-200 text-sm">
              <thead className="bg-ink-50 text-left text-xs font-semibold uppercase text-ink-500">
                <tr>
                  <th className="px-6 py-3">SKU</th>
                  <th className="px-6 py-3">Product</th>
                  <th className="px-6 py-3">Category</th>
                  <th className="px-6 py-3">Price</th>
                  <th className="px-6 py-3">Stock</th>
                  <th className="px-6 py-3">Featured</th>
                  <th className="px-6 py-3">Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-ink-100">
                {products.map((p) => (
                  <tr key={p.id}>
                    <td className="px-6 py-3 font-mono text-xs text-ink-600">{p.sku}</td>
                    <td className="px-6 py-3 font-medium text-ink-900">{p.name}</td>
                    <td className="px-6 py-3 text-ink-600">{p.categoryName}</td>
                    <td className="px-6 py-3 font-semibold">${p.price.toFixed(2)}</td>
                    <td className="px-6 py-3">
                      <div className="flex items-center gap-2">
                        <button
                          type="button"
                          onClick={() => void handleStockAdjust(p, p.stockQuantity - 5)}
                          className="rounded border border-ink-200 px-2 py-0.5 text-xs hover:bg-ink-100"
                        >
                          -5
                        </button>
                        <span className="min-w-8 text-center font-semibold">{p.stockQuantity}</span>
                        <button
                          type="button"
                          onClick={() => void handleStockAdjust(p, p.stockQuantity + 5)}
                          className="rounded border border-ink-200 px-2 py-0.5 text-xs hover:bg-ink-100"
                        >
                          +5
                        </button>
                      </div>
                    </td>
                    <td className="px-6 py-3">
                      <button
                        type="button"
                        aria-label={`Toggle featured status for ${p.sku}`}
                        onClick={() => void handleToggleFeatured(p)}
                        className={`inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-xs font-semibold transition ${
                          p.featured
                            ? 'bg-amber-100 text-amber-800 hover:bg-amber-200'
                            : 'bg-ink-100 text-ink-500 hover:bg-ink-200'
                        }`}
                      >
                        <Star className="h-3 w-3" />
                        {p.featured ? 'Featured' : 'Standard'}
                      </button>
                    </td>
                    <td className="px-6 py-3">
                      <button
                        type="button"
                        aria-label={`Toggle active status for ${p.sku}`}
                        onClick={() => void handleToggleActive(p)}
                        className={`rounded-full px-2.5 py-0.5 text-xs font-semibold transition ${
                          p.active
                            ? 'bg-emerald-50 text-emerald-700 hover:bg-emerald-100'
                            : 'bg-ink-100 text-ink-500 hover:bg-ink-200'
                        }`}
                      >
                        {p.active ? 'Active' : 'Inactive'}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {/* Orders Management */}
      <section className="mt-8 overflow-hidden rounded-2xl border border-ink-200 bg-white">
        <div className="border-b border-ink-200 px-6 py-4">
          <h2 className="text-base font-bold text-ink-900">Order Fulfillment</h2>
        </div>
        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-ink-200 text-sm">
            <thead className="bg-ink-50 text-left text-xs font-semibold uppercase text-ink-500">
              <tr>
                <th className="px-6 py-3">Order #</th>
                <th className="px-6 py-3">Customer</th>
                <th className="px-6 py-3">Total</th>
                <th className="px-6 py-3">Status</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-ink-100">
              {orders.map((o) => (
                <tr key={o.id}>
                  <td className="px-6 py-3 font-mono text-xs font-bold text-ink-900">{o.orderNumber}</td>
                  <td className="px-6 py-3 text-ink-600">{o.customerEmail}</td>
                  <td className="px-6 py-3 font-semibold">${o.totalAmount.toFixed(2)}</td>
                  <td className="px-6 py-3">
                    <select
                      aria-label={`Order status for ${o.orderNumber}`}
                      value={o.status}
                      disabled={NEXT_STATUSES[o.status].length === 0}
                      onChange={(e) => void handleOrderStatusChange(o, e.target.value as OrderStatus)}
                      className="rounded-lg border border-ink-200 px-2.5 py-1 text-xs font-semibold text-ink-800"
                    >
                      {[o.status, ...NEXT_STATUSES[o.status]].map((st) => (
                        <option key={st} value={st}>
                          {st}
                        </option>
                      ))}
                    </select>
                  </td>
                </tr>
              ))}
              {orders.length === 0 && (
                <tr>
                  <td colSpan={4} className="px-6 py-8 text-center text-ink-500">
                    No customer orders placed yet.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>

      {/* Admin Audit Log */}
      <section className="mt-8 overflow-hidden rounded-2xl border border-ink-200 bg-white">
        <div className="border-b border-ink-200 px-6 py-4">
          <h2 className="flex items-center gap-2 text-base font-bold text-ink-900">
            <History className="h-4 w-4 text-brand-600" />
            Recent Admin Audit Log
          </h2>
        </div>
        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-ink-200 text-sm">
            <thead className="bg-ink-50 text-left text-xs font-semibold uppercase text-ink-500">
              <tr>
                <th className="px-6 py-3">Actor</th>
                <th className="px-6 py-3">Action</th>
                <th className="px-6 py-3">Entity</th>
                <th className="px-6 py-3">Details</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-ink-100">
              {auditLogs.map((entry) => (
                <tr key={entry.id}>
                  <td className="px-6 py-3 text-ink-700">{entry.actorEmail}</td>
                  <td className="px-6 py-3 font-mono text-xs font-semibold text-brand-700">{entry.action}</td>
                  <td className="px-6 py-3 font-mono text-xs text-ink-600">
                    {entry.entityType} #{entry.entityId}
                  </td>
                  <td className="px-6 py-3 text-xs text-ink-600">{entry.details}</td>
                </tr>
              ))}
              {auditLogs.length === 0 && (
                <tr>
                  <td colSpan={4} className="px-6 py-8 text-center text-ink-500">
                    No admin audit events recorded yet.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
