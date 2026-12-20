import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom';
import { useAuthStore } from './store/authStore';
import PortalLayout from './layouts/PortalLayout';
import Login from './pages/Login';
import SelectSupplier from './pages/SelectSupplier';
import ContractList from './pages/ContractList';
import OrderList from './pages/OrderList';
import PayableList from './pages/PayableList';

function RequireAuth({ children }: { children: React.ReactNode }) {
  const token = useAuthStore((s) => s.token);
  if (!token) return <Navigate to="/login" replace />;
  return <>{children}</>;
}

export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/login" element={<Login />} />
        <Route path="/select-supplier" element={<SelectSupplier />} />
        <Route element={<RequireAuth><PortalLayout /></RequireAuth>}>
          <Route path="/contracts" element={<ContractList />} />
          <Route path="/orders" element={<OrderList />} />
          <Route path="/payables" element={<PayableList />} />
        </Route>
        <Route path="/" element={<Navigate to="/contracts" replace />} />
        <Route path="*" element={<Navigate to="/contracts" replace />} />
      </Routes>
    </BrowserRouter>
  );
}
