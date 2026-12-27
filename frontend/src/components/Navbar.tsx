import { Link, NavLink, useNavigate } from 'react-router-dom';
import { LogOut, Package, Shield, ShoppingCart, Smartphone, Tag, Terminal, User } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useCart } from '../context/CartContext';

export function Navbar() {
  const { user, isAdmin, logout } = useAuth();
  const { cart } = useCart();
  const navigate = useNavigate();

  const handleLogout = () => {
    logout();
    navigate('/');
  };

  const navLinkClass = ({ isActive }: { isActive: boolean }) =>
    `inline-flex items-center gap-1.5 rounded-lg px-2 py-2 text-sm font-medium transition sm:px-3 ${
      isActive ? 'bg-indigo-50 text-indigo-700' : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
    }`;

  return (
    <header className="sticky top-0 z-30 border-b border-slate-200 bg-white/90 backdrop-blur">
      <div className="mx-auto flex max-w-7xl items-center justify-between px-4 py-3 sm:px-6 lg:px-8">
        <Link to="/" aria-label="DevOps Store home" className="flex items-center gap-2.5 text-slate-900">
          <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-indigo-600 text-white shadow-sm">
            <Terminal className="h-5 w-5" />
          </span>
          <div className="hidden leading-tight sm:block">
            <span className="block text-base font-bold tracking-tight">DevOps Store</span>
            <span className="block text-[11px] font-medium text-slate-500">Cloud &amp; Lab Gear</span>
          </div>
        </Link>

        <nav className="flex items-center gap-1 sm:gap-2">
          <NavLink to="/" end className={navLinkClass}>
            Storefront
          </NavLink>

          <NavLink to="/listings" className={navLinkClass} aria-label="Used devices">
            <Smartphone className="h-4 w-4" />
            <span className="hidden sm:inline">Used devices</span>
          </NavLink>

          {user && (
            <NavLink to="/orders" className={navLinkClass}>
              <Package className="h-4 w-4" />
              <span className="hidden sm:inline">Orders</span>
            </NavLink>
          )}

          {user && (
            <NavLink to="/sell" className={navLinkClass} aria-label="Sell">
              <Tag className="h-4 w-4" />
              <span className="hidden sm:inline">Sell</span>
            </NavLink>
          )}

          {isAdmin && (
            <NavLink to="/admin" className={navLinkClass}>
              <Shield className="h-4 w-4" />
              <span className="hidden sm:inline">Admin</span>
            </NavLink>
          )}

          <NavLink to="/cart" className={navLinkClass} aria-label="Shopping cart">
            <ShoppingCart className="h-4 w-4" />
            <span className="hidden sm:inline">Cart</span>
            {cart.totalItems > 0 && (
              <span
                data-testid="cart-badge"
                className="ml-0.5 inline-flex h-5 min-w-5 items-center justify-center rounded-full bg-indigo-600 px-1.5 text-xs font-semibold text-white"
              >
                {cart.totalItems}
              </span>
            )}
          </NavLink>

          {user ? (
            <div className="ml-1 flex items-center gap-2 border-l border-slate-200 pl-2 sm:ml-2 sm:pl-3">
              <span className="hidden items-center gap-1.5 text-sm text-slate-700 md:inline-flex">
                <User className="h-4 w-4 text-slate-400" />
                <span className="font-medium">{user.fullName}</span>
                {isAdmin && (
                  <span className="rounded bg-amber-100 px-1.5 py-0.5 text-[10px] font-semibold uppercase text-amber-800">
                    Admin
                  </span>
                )}
              </span>
              <button
                type="button"
                aria-label="Sign out"
                onClick={handleLogout}
                className="inline-flex items-center gap-1 rounded-lg border border-slate-200 px-2.5 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-100"
              >
                <LogOut className="h-3.5 w-3.5" />
                <span className="hidden sm:inline">Sign out</span>
              </button>
            </div>
          ) : (
            <Link
              to="/auth"
              className="ml-2 rounded-lg bg-indigo-600 px-3.5 py-2 text-sm font-semibold text-white shadow-sm hover:bg-indigo-500"
            >
              Sign in
            </Link>
          )}
        </nav>
      </div>
    </header>
  );
}
