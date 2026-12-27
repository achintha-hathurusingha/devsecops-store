import { useRef, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { CheckCircle2, Minus, Plus, ShoppingCart, Trash2 } from 'lucide-react';
import { api } from '../api/client';
import { useAuth } from '../context/AuthContext';
import { useCart } from '../context/CartContext';

function generateIdempotencyKey(): string {
  if (typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  // Browsers offer randomUUID only over HTTPS or on localhost. getRandomValues also works over HTTP.
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  return `chk-${Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')}`;
}

export function CartCheckoutPage() {
  const { user, token } = useAuth();
  const { cart, updateQuantity, removeItem, refreshCart } = useCart();
  const navigate = useNavigate();

  const [shippingAddress, setShippingAddress] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const idempotencyRef = useRef<{ fingerprint: string; key: string } | null>(null);

  if (!user || !token) {
    return (
      <div className="mx-auto max-w-2xl px-4 py-16 text-center">
        <ShoppingCart className="mx-auto h-12 w-12 text-slate-300" />
        <h1 className="mt-4 text-2xl font-bold text-slate-900">Sign in to view your cart</h1>
        <p className="mt-2 text-sm text-slate-600">
          Your shopping cart is persisted securely per account.
        </p>
        <Link
          to="/auth"
          className="mt-6 inline-block rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500"
        >
          Sign in
        </Link>
      </div>
    );
  }

  const handleCheckout = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    const trimmedAddress = shippingAddress.trim();
    const fingerprint = `${trimmedAddress}|${cart.cartSignature ?? ''}`;
    if (!idempotencyRef.current || idempotencyRef.current.fingerprint !== fingerprint) {
      idempotencyRef.current = { fingerprint, key: generateIdempotencyKey() };
    }
    try {
      const order = await api.checkout(token, trimmedAddress, {
        idempotencyKey: idempotencyRef.current.key,
        cartSignature: cart.cartSignature,
      });
      idempotencyRef.current = null;
      await refreshCart();
      navigate('/orders', { state: { newOrderNumber: order.orderNumber } });
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Checkout failed');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="mx-auto max-w-6xl px-4 py-8 sm:px-6 lg:px-8">
      <h1 className="text-2xl font-bold text-slate-900">Shopping Cart &amp; Checkout</h1>

      {error && (
        <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}

      {cart.items.length === 0 ? (
        <div className="mt-8 rounded-2xl border border-dashed border-slate-300 bg-white p-12 text-center">
          <p className="text-base font-semibold text-slate-700">Your cart is empty.</p>
          <Link
            to="/"
            className="mt-4 inline-block rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500"
          >
            Browse products
          </Link>
        </div>
      ) : (
        <div className="mt-6 grid gap-8 lg:grid-cols-3">
          <div className="space-y-3 lg:col-span-2">
            {cart.items.map((item) => (
              <div
                key={item.id}
                className="flex flex-col justify-between gap-4 rounded-2xl border border-slate-200 bg-white p-4 sm:flex-row sm:items-center"
              >
                <div className="flex items-center gap-4">
                  {item.imageUrl ? (
                    <img
                      src={item.imageUrl}
                      alt={item.productName}
                      className="h-16 w-16 rounded-xl object-cover"
                    />
                  ) : (
                    <div className="flex h-16 w-16 items-center justify-center rounded-xl bg-slate-100 text-xs text-slate-400">
                      {item.sku}
                    </div>
                  )}
                  <div>
                    <h2 className="font-semibold text-slate-900">{item.productName}</h2>
                    <p className="text-xs text-slate-500">
                      {item.sku} · ${item.unitPrice.toFixed(2)} each
                    </p>
                  </div>
                </div>

                <div className="flex items-center justify-between gap-4 sm:justify-end">
                  <div className="flex items-center rounded-lg border border-slate-200">
                    <button
                      type="button"
                      aria-label={`Decrease quantity for ${item.productName}`}
                      disabled={item.quantity <= 1}
                      onClick={() => void updateQuantity(item.id, item.quantity - 1)}
                      className="p-2 text-slate-600 hover:bg-slate-100 disabled:opacity-40"
                    >
                      <Minus className="h-3.5 w-3.5" />
                    </button>
                    <span className="min-w-8 text-center text-sm font-semibold">{item.quantity}</span>
                    <button
                      type="button"
                      aria-label={`Increase quantity for ${item.productName}`}
                      disabled={item.quantity >= item.availableStock}
                      onClick={() => void updateQuantity(item.id, item.quantity + 1)}
                      className="p-2 text-slate-600 hover:bg-slate-100 disabled:opacity-40"
                    >
                      <Plus className="h-3.5 w-3.5" />
                    </button>
                  </div>

                  <span className="min-w-20 text-right font-bold text-slate-900">
                    ${item.lineTotal.toFixed(2)}
                  </span>

                  <button
                    type="button"
                    aria-label={`Remove ${item.productName}`}
                    onClick={() => void removeItem(item.id)}
                    className="rounded-lg p-2 text-slate-400 hover:bg-rose-50 hover:text-rose-600"
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                </div>
              </div>
            ))}
          </div>

          <form
            onSubmit={handleCheckout}
            className="h-fit rounded-2xl border border-slate-200 bg-white p-6 shadow-xs"
          >
            <h2 className="text-lg font-bold text-slate-900">Order Summary</h2>
            <div className="mt-4 space-y-2 border-b border-slate-100 pb-4 text-sm">
              <div className="flex justify-between text-slate-600">
                <span>Items ({cart.totalItems})</span>
                <span>${cart.subtotal.toFixed(2)}</span>
              </div>
              <div className="flex justify-between text-slate-600">
                <span>Simulated Shipping</span>
                <span className="text-emerald-700">Free</span>
              </div>
              <div className="flex justify-between pt-2 text-base font-bold text-slate-900">
                <span>Total</span>
                <span>${cart.subtotal.toFixed(2)}</span>
              </div>
            </div>

            <div className="mt-4">
              <label htmlFor="shippingAddress" className="mb-1 block text-xs font-semibold text-slate-700">
                Shipping Address
              </label>
              <textarea
                id="shippingAddress"
                required
                minLength={5}
                rows={3}
                value={shippingAddress}
                onChange={(e) => setShippingAddress(e.target.value)}
                placeholder="42 Cloud Native Blvd, Colombo 07"
                className="w-full rounded-xl border border-slate-200 p-3 text-sm focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-100"
              />
            </div>

            <button
              type="submit"
              disabled={submitting}
              className="mt-5 inline-flex w-full items-center justify-center gap-2 rounded-xl bg-indigo-600 py-3 text-sm font-semibold text-white shadow-sm hover:bg-indigo-500 disabled:bg-indigo-300"
            >
              <CheckCircle2 className="h-4 w-4" />
              {submitting ? 'Processing checkout...' : 'Complete Simulated Checkout'}
            </button>
          </form>
        </div>
      )}
    </div>
  );
}
