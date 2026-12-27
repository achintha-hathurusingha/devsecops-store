import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { Navbar } from './components/Navbar';
import { AuthProvider } from './context/AuthContext';
import { CartProvider } from './context/CartContext';
import { AdminDashboardPage } from './pages/AdminDashboardPage';
import { AdminSellersPage } from './pages/AdminSellersPage';
import { AuthPage } from './pages/AuthPage';
import { CartCheckoutPage } from './pages/CartCheckoutPage';
import { ListingDetailsPage } from './pages/ListingDetailsPage';
import { ListingFormPage } from './pages/ListingFormPage';
import { ListingsPage } from './pages/ListingsPage';
import { MyListingsPage } from './pages/MyListingsPage';
import { OrdersPage } from './pages/OrdersPage';
import { SellPage } from './pages/SellPage';
import { StorefrontPage } from './pages/StorefrontPage';

export function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <CartProvider>
          <div className="min-h-screen bg-slate-50">
            <Navbar />
            <main>
              <Routes>
                <Route path="/" element={<StorefrontPage />} />
                <Route path="/auth" element={<AuthPage />} />
                <Route path="/cart" element={<CartCheckoutPage />} />
                <Route path="/orders" element={<OrdersPage />} />
                <Route path="/listings" element={<ListingsPage />} />
                <Route path="/listings/:id" element={<ListingDetailsPage />} />
                <Route path="/sell" element={<SellPage />} />
                <Route path="/sell/listings" element={<MyListingsPage />} />
                <Route path="/sell/listings/new" element={<ListingFormPage />} />
                <Route path="/sell/listings/:id/edit" element={<ListingFormPage />} />
                <Route path="/admin" element={<AdminDashboardPage />} />
                <Route path="/admin/sellers" element={<AdminSellersPage />} />
              </Routes>
            </main>
          </div>
        </CartProvider>
      </AuthProvider>
    </BrowserRouter>
  );
}

export default App;
