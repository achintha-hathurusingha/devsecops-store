import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { Footer } from './components/Footer';
import { Navbar } from './components/Navbar';
import { AuthProvider } from './context/AuthContext';
import { CartProvider } from './context/CartContext';
import { AdminDashboardPage } from './pages/AdminDashboardPage';
import { AdminSellersPage } from './pages/AdminSellersPage';
import { AuthPage } from './pages/AuthPage';
import { CartCheckoutPage } from './pages/CartCheckoutPage';
import { HomePage } from './pages/HomePage';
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
          <div className="flex min-h-screen flex-col bg-ink-50">
            <Navbar />
            <main className="flex-1">
              <Routes>
                <Route path="/" element={<HomePage />} />
                <Route path="/gear" element={<StorefrontPage />} />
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
            <Footer />
          </div>
        </CartProvider>
      </AuthProvider>
    </BrowserRouter>
  );
}

export default App;
