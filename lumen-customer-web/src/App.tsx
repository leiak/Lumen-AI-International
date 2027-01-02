import { Routes, Route, Navigate } from 'react-router-dom';
import { useAuthStore } from './store/authStore';
import PortalLayout from './layouts/PortalLayout';
import PublicLayout from './layouts/PublicLayout';
import Login from './pages/Login';
import SelectCustomer from './pages/SelectCustomer';
import TrackList from './pages/Track/TrackList';
import TrackDetail from './pages/Track/TrackDetail';
import OrderList from './pages/Order/OrderList';
import CreateOrder from './pages/Order/CreateOrder';
import OrderDetail from './pages/Order/OrderDetail';
import FreightOrderList from './pages/FreightOrder/List';
import FreightOrderDetail from './pages/FreightOrder/Detail';
import FreightOrderCreate from './pages/FreightOrder/Create';
import FreightOrderEdit from './pages/FreightOrder/Edit';
import Profile from './pages/Profile';
import NotFound from './pages/NotFound';
import ReconList from './pages/Billing/ReconList';
import ReconDetail from './pages/Billing/ReconDetail';
import InvoiceList from './pages/Billing/InvoiceList';
import PaymentList from './pages/Billing/PaymentList';
import AdjustmentList from './pages/Billing/AdjustmentList';
import SegmentList from './pages/Intermodal/SegmentList';
import SegmentDetail from './pages/Intermodal/SegmentDetail';
import TaskList from './pages/Handling/TaskList';
import TaskDetail from './pages/Handling/TaskDetail';
import RequestList from './pages/Reverse/RequestList';
import RequestDetail from './pages/Reverse/RequestDetail';
import NotificationList from './pages/Notifications/NotificationList';
import QuotationList from './pages/Quotation/QuotationList';
import QuotationDetail from './pages/Quotation/QuotationDetail';
import BookingList from './pages/Booking/BookingList';
import BookingDetail from './pages/Booking/BookingDetail';
import TicketList from './pages/Tickets/TicketList';
import TicketDetail from './pages/Tickets/TicketDetail';

export default function App() {
  return (
    <Routes>
      <Route element={<PublicLayout />}>
        <Route path="/login" element={<Login />} />
      </Route>
      <Route element={<PortalLayout />}>
        {/*
          侧边栏菜单的选中态**不**靠这里的 route handle —— 见 PortalLayout 的
          selectMenuKey(): react-router 的 useMatches() 只在 data router 下可用,
          本项目挂的是普通 <BrowserRouter>, 调它会抛异常。
          菜单 ↔ 路由的对应关系由 PortalLayout 的 MENU 表统一维护。
        */}
        <Route path="/select-customer" element={<RequireAuth><SelectCustomer /></RequireAuth>} />
        <Route path="/track" element={<RequireAuth><TrackList /></RequireAuth>} />
        <Route path="/notifications" element={<RequireAuth><NotificationList /></RequireAuth>} />
        <Route path="/track/:doId" element={<RequireAuth><TrackDetail /></RequireAuth>} />
        <Route path="/orders" element={<RequireAuth><OrderList /></RequireAuth>} />
        <Route path="/orders/new" element={<RequireAuth><CreateOrder /></RequireAuth>} />
        <Route path="/orders/:doId" element={<RequireAuth><OrderDetail /></RequireAuth>} />
        {/* 委托单走 /freight-orders 前缀 —— 不与城配单的 /orders 撞车。 */}
        <Route path="/freight-orders" element={<RequireAuth><FreightOrderList /></RequireAuth>} />
        <Route path="/freight-orders/new" element={<RequireAuth><FreightOrderCreate /></RequireAuth>} />
        <Route path="/freight-orders/:id" element={<RequireAuth><FreightOrderDetail /></RequireAuth>} />
        <Route path="/freight-orders/:id/edit" element={<RequireAuth><FreightOrderEdit /></RequireAuth>} />
        <Route path="/profile" element={<RequireAuth><Profile /></RequireAuth>} />
        <Route path="/reconciliation" element={<RequireAuth><ReconList /></RequireAuth>} />
        <Route path="/reconciliation/:id" element={<RequireAuth><ReconDetail /></RequireAuth>} />
        <Route path="/invoices" element={<RequireAuth><InvoiceList /></RequireAuth>} />
        <Route path="/payments" element={<RequireAuth><PaymentList /></RequireAuth>} />
        <Route path="/adjustments" element={<RequireAuth><AdjustmentList /></RequireAuth>} />
        {/* 4.25 — 客户侧三域只读页 */}
        <Route path="/segments" element={<RequireAuth><SegmentList /></RequireAuth>} />
        <Route path="/segments/:id" element={<RequireAuth><SegmentDetail /></RequireAuth>} />
        <Route path="/handling" element={<RequireAuth><TaskList /></RequireAuth>} />
        <Route path="/handling/:id" element={<RequireAuth><TaskDetail /></RequireAuth>} />
        <Route path="/returns" element={<RequireAuth><RequestList /></RequireAuth>} />
        <Route path="/returns/:id" element={<RequireAuth><RequestDetail /></RequireAuth>} />
        {/* 4.60 — 门户询价/报价 与 订舱/单证只读页 */}
        <Route path="/quotations" element={<RequireAuth><QuotationList /></RequireAuth>} />
        <Route path="/quotations/:id" element={<RequireAuth><QuotationDetail /></RequireAuth>} />
        <Route path="/bookings" element={<RequireAuth><BookingList /></RequireAuth>} />
        <Route path="/bookings/:id" element={<RequireAuth><BookingDetail /></RequireAuth>} />
        {/* 4.64 — 门户工单自助（建单/进度/评价/补充说明） */}
        <Route path="/tickets" element={<RequireAuth><TicketList /></RequireAuth>} />
        <Route path="/tickets/:id" element={<RequireAuth><TicketDetail /></RequireAuth>} />
        <Route path="/" element={<Navigate to="/track" />} />
        <Route path="*" element={<NotFound />} />
      </Route>
    </Routes>
  );
}

function RequireAuth({ children }: { children: React.ReactNode }) {
  const token = useAuthStore(s => s.token);
  if (!token) return <Navigate to="/login" replace />;
  return <>{children}</>;
}