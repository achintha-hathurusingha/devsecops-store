import { useEffect, useState, type FormEvent } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { PackageCheck, Search, Truck } from 'lucide-react';
import { api } from '../api/client';
import { useAuth } from '../context/AuthContext';
import type { Order, OrderStatus } from '../types';

const STATUS_STEPS: OrderStatus[] = ['PLACED', 'PAID', 'PROCESSING', 'SHIPPED', 'DELIVERED'];

export function OrdersPage() {
  const { user, token } = useAuth();
  const location = useLocation();
  const newOrderNumber = (location.state as { newOrderNumber?: string } | null)?.newOrderNumber;

  const [orders, setOrders] = useState<Order[]>([]);
  const [loading, setLoading] = useState(true);
  const [trackQuery, setTrackQuery] = useState(newOrderNumber || '');
  const [trackedOrder, setTrackedOrder] = useState<Order | null>(null);
  const [trackError, setTrackError] = useState<string | null>(null);

  useEffect(() => {
    if (!token) {
      setLoading(false);
      return;
    }
    api
      .listMyOrders(token)
      .then(setOrders)
      .catch(() => setOrders([]))
      .finally(() => setLoading(false));
  }, [token]);

  if (!user || !token) {
    return (
      <div className="mx-auto max-w-2xl px-4 py-16 text-center">
        <h1 className="text-2xl font-bold text-ink-900">Sign in to view your orders</h1>
        <Link
          to="/auth"
          className="mt-4 inline-block rounded-xl bg-brand-600 px-5 py-2.5 text-sm font-semibold text-white"
        >
          Sign in
        </Link>
      </div>
    );
  }

  const handleTrack = async (e: FormEvent) => {
    e.preventDefault();
    if (!trackQuery.trim()) return;
    setTrackError(null);
    try {
      const found = await api.trackOrder(token, trackQuery.trim());
      setTrackedOrder(found);
    } catch (err) {
      setTrackedOrder(null);
      setTrackError(err instanceof Error ? err.message : 'Order not found');
    }
  };

  return (
    <div className="mx-auto max-w-5xl px-4 py-8 sm:px-6 lg:px-8">
      <h1 className="text-2xl font-bold text-ink-900">Order History &amp; Tracking</h1>

      {newOrderNumber && (
        <div
          role="status"
          className="mt-4 flex items-center gap-2 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm font-medium text-emerald-800"
        >
          <PackageCheck className="h-5 w-5" />
          Order <span className="font-mono font-bold">{newOrderNumber}</span> confirmed!
        </div>
      )}

      {/* Tracking Lookup */}
      <section className="mt-6 rounded-2xl border border-ink-200 bg-white p-5 shadow-xs">
        <h2 className="flex items-center gap-2 text-sm font-bold text-ink-900">
          <Truck className="h-4 w-4 text-brand-600" />
          Track an Order
        </h2>
        <form onSubmit={handleTrack} className="mt-3 flex gap-2">
          <input
            type="text"
            value={trackQuery}
            onChange={(e) => setTrackQuery(e.target.value)}
            placeholder="Enter order number (e.g. ORD-1A2B3C4D)"
            className="flex-1 rounded-xl border border-ink-200 px-3.5 py-2 text-sm font-mono focus:border-brand-500 focus:outline-none"
          />
          <button
            type="submit"
            className="inline-flex items-center gap-1.5 rounded-xl bg-ink-900 px-4 py-2 text-sm font-semibold text-white hover:bg-ink-800"
          >
            <Search className="h-4 w-4" />
            Track
          </button>
        </form>

        {trackError && <p className="mt-2 text-sm text-rose-600">{trackError}</p>}

        {trackedOrder && (
          <div className="mt-4 rounded-xl bg-ink-50 p-4">
            <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
              <span className="font-mono font-bold text-ink-900">{trackedOrder.orderNumber}</span>
              <span className="text-xs text-ink-600">
                Tracking: <span className="font-mono">{trackedOrder.trackingNumber || 'Pending'}</span>
              </span>
            </div>
            <div className="mt-4 grid grid-cols-5 gap-2">
              {STATUS_STEPS.map((step, idx) => {
                const currentIdx = STATUS_STEPS.indexOf(trackedOrder.status);
                const reached = currentIdx >= idx;
                return (
                  <div key={step} className="text-center">
                    <div
                      className={`h-2 rounded-full ${reached ? 'bg-brand-600' : 'bg-ink-200'}`}
                    />
                    <span
                      className={`mt-1 block text-[10px] font-semibold ${
                        reached ? 'text-brand-700' : 'text-ink-400'
                      }`}
                    >
                      {step}
                    </span>
                  </div>
                );
              })}
            </div>
          </div>
        )}
      </section>

      {/* Order List */}
      <section className="mt-8 space-y-4">
        {loading ? (
          <div className="h-32 animate-pulse rounded-2xl bg-ink-200/70" />
        ) : orders.length === 0 ? (
          <div className="rounded-2xl border border-dashed border-ink-300 bg-white p-10 text-center text-sm text-ink-500">
            You have not placed any orders yet.
          </div>
        ) : (
          orders.map((order) => (
            <article
              key={order.id}
              className="rounded-2xl border border-ink-200 bg-white p-5 shadow-xs"
            >
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-ink-100 pb-3">
                <div>
                  <span className="font-mono text-sm font-bold text-ink-900">
                    {order.orderNumber}
                  </span>
                  <span className="ml-3 text-xs text-ink-500">
                    {new Date(order.createdAt).toLocaleString()}
                  </span>
                </div>
                <div className="flex items-center gap-3">
                  <span className="rounded-full bg-brand-50 px-3 py-1 text-xs font-semibold text-brand-700">
                    {order.status}
                  </span>
                  <span className="text-base font-bold text-ink-900">
                    ${order.totalAmount.toFixed(2)}
                  </span>
                </div>
              </div>

              <div className="mt-3 space-y-1.5 text-sm">
                {order.items.map((item) => (
                  <div key={`${order.id}-${item.productId}`} className="flex justify-between text-ink-700">
                    <span>
                      {item.productName} × {item.quantity}
                    </span>
                    <span className="font-medium">${item.lineTotal.toFixed(2)}</span>
                  </div>
                ))}
              </div>

              <div className="mt-3 flex flex-wrap justify-between gap-2 border-t border-ink-100 pt-3 text-xs text-ink-500">
                <span>Ship to: {order.shippingAddress}</span>
                <span>Tracking: {order.trackingNumber || 'Not assigned'}</span>
              </div>
            </article>
          ))
        )}
      </section>
    </div>
  );
}
