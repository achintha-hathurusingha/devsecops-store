import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import { ShoppingCart } from 'lucide-react';
import { BRAND } from '../brand';
import { useAuth } from '../context/AuthContext';
import { useCart } from '../context/CartContext';

const linkClass = ({ isActive }: { isActive: boolean }) =>
  `flex min-h-11 items-center border-b-2 px-1 text-base font-medium ${
    isActive ? 'border-brand-600 text-ink-900' : 'border-transparent text-ink-600 hover:text-ink-900'
  }`;

export function Navbar() {
  const { user, isAdmin, isModerator, logout } = useAuth();
  const { cart } = useCart();
  const navigate = useNavigate();
  const { pathname } = useLocation();
  // The cart and orders belong to the old gear shop only, so marketplace visitors never meet them.
  const showCart = cart.totalItems > 0 || pathname === '/gear' || pathname === '/cart' || pathname === '/orders';

  const handleLogout = () => {
    logout();
    navigate('/');
  };

  return (
    <header className="sticky top-0 z-30 border-b border-ink-200 bg-white">
      <div className="mx-auto flex max-w-7xl flex-wrap items-center gap-x-8 px-4 sm:flex-nowrap sm:px-6 lg:px-8">
        <Link to="/" aria-label={`${BRAND} home`} className="py-3 text-2xl font-bold tracking-tight text-ink-900">
          {BRAND}
        </Link>

        {/* On phones the links take their own row, so they can keep their words. */}
        <nav aria-label="Main" className="order-last -mx-4 flex w-screen gap-6 overflow-x-auto border-t border-ink-100 px-4 sm:order-none sm:mx-0 sm:w-auto sm:flex-1 sm:border-0 sm:px-0">
          <NavLink to="/listings" className={linkClass}>
            Browse
          </NavLink>
          <NavLink to="/sell" className={linkClass}>
            Sell
          </NavLink>
          {user && (
            <NavLink to="/deals" className={linkClass}>
              Deals
            </NavLink>
          )}
          {isModerator && (
            <NavLink to="/moderation" className={linkClass}>
              Disputes
            </NavLink>
          )}
          {isAdmin && (
            <NavLink to="/admin" className={linkClass}>
              Admin
            </NavLink>
          )}
          {user && showCart && (
            <NavLink to="/orders" className={linkClass}>
              Orders
            </NavLink>
          )}
          {showCart && (
            <NavLink to="/cart" className={linkClass} aria-label="Shopping cart">
              <ShoppingCart aria-hidden="true" className="mr-1.5 h-5 w-5" />
              Cart
              {cart.totalItems > 0 && (
                <span
                  data-testid="cart-badge"
                  className="ml-1.5 inline-flex h-5 min-w-5 items-center justify-center rounded-full bg-brand-600 px-1.5 text-xs font-semibold text-white"
                >
                  {cart.totalItems}
                </span>
              )}
            </NavLink>
          )}
        </nav>

        <div className="ml-auto flex items-center gap-3">
          {user ? (
            <>
              <span className="max-w-32 truncate text-sm font-medium text-ink-700 sm:max-w-48">{user.fullName}</span>
              <button
                type="button"
                onClick={handleLogout}
                className="min-h-10 rounded-xl border border-ink-300 px-3 text-sm font-semibold text-ink-800 hover:border-ink-900"
              >
                Sign out
              </button>
            </>
          ) : (
            <Link
              to="/auth"
              className="flex min-h-10 items-center rounded-xl bg-ink-900 px-4 text-sm font-semibold text-white hover:bg-ink-700"
            >
              Sign in
            </Link>
          )}
        </div>
      </div>
    </header>
  );
}
