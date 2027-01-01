/**
 * Lumen Admin — root router & provider tree.
 *
 * Layer order (outer → inner):
 *   1. ConfigProvider (antd) with zhCN locale
 *   2. AntApp (antd App context — exposes message/modal/notification via useApp)
 *   3. ErrorBoundary level="app" — top-level crash fallback (Result 500 + reload)
 *      Sits OUTSIDE AuthProvider so synchronous throws from auth bootstrap
 *      (or its useEffect outside the try/catch) are still caught.
 *   4. LocaleProvider (i18n hook — exposes locale/t/setLocale; persisted to
 *      localStorage key `lumen_locale`). Sits OUTSIDE AuthProvider so the
 *      `/login` page can also use `useLocale()`.
 *   5. AuthProvider (our auth context — exposes currentUser/perms/login/etc.)
 *   6. BrowserRouter
 *   7. Routes:
 *        /login                      → standalone Login page (no auth required)
 *        everything else under       → ProtectedRoute → BasicLayout → nested routes
 *        /403, *                     → NotFound page
 *
 * NOTE: Theme tokens + useThemeMode wiring landed in Slice 4.1. Slice 4.3
 * added the LocaleProvider + dictionaries. Slice 4.4 wires the
 * LocaleSwitcher into BasicLayout's header.
 */

import { ConfigProvider, App as AntApp } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { lazy, Suspense } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';

import BasicLayout from '@/layouts/BasicLayout';
import { AuthProvider } from '@/auth/AuthProvider';
import { ProtectedRoute } from '@/auth/ProtectedRoute';
import { ErrorBoundary } from '@/components/ErrorBoundary';
import { LoadingSkeleton } from '@/components/LoadingSkeleton';
import { LocaleProvider } from '@/locale';
import Login from '@/pages/Login';
import { darkTokens, lightTokens } from '@/theme/tokens';
import { useThemeMode } from '@/theme/useThemeMode';

const Users = lazy(() => import('@/pages/Users'));
const Roles = lazy(() => import('@/pages/Roles'));
const Permissions = lazy(() => import('@/pages/Permissions'));
const Dict = lazy(() => import('@/pages/Dict'));
const NumberRule = lazy(() => import('@/pages/NumberRule'));
const Notification = lazy(() => import('@/pages/Notification'));
const NotificationMessages = lazy(() => import('@/pages/Notification/Messages/List'));
const NotificationUnsubscribes = lazy(() => import('@/pages/Notification/Unsubscribes/List'));
const AuditLog = lazy(() => import('@/pages/AuditLog'));
// WMS masterdata pages — Iteration 3.0a PR1 vertical slice.
const WmsWarehouse = lazy(() => import('@/pages/Wms/Warehouse'));
const WmsLocation = lazy(() => import('@/pages/Wms/Location'));
const WmsItem = lazy(() => import('@/pages/Wms/Item'));
const WmsCustomer = lazy(() => import('@/pages/Wms/Customer'));
// WMS inventory ledger — PR2-T2.3.
const WmsInventory = lazy(() => import('@/pages/Wms/Inventory'));
// WMS threshold config form — PR3-T3.3.
const WmsThresholdForm = lazy(() => import('@/pages/Wms/Threshold/Form'));
// WMS inbound notes — PR3-T3.5 (DRAFT → RECEIVING → PUTAWAY → DONE 流程).
const WmsInboundList = lazy(() => import('@/pages/Wms/Inbound/List'));
const WmsInboundDetail = lazy(() => import('@/pages/Wms/Inbound/Detail'));
// WMS outbound notes — PR4-T4.3 (DRAFT → PICKING/REVIEW → SHIPPED → DONE 流程 + 库存锁).
const WmsOutboundList = lazy(() => import('@/pages/Wms/Outbound/List'));
const WmsOutboundDetail = lazy(() => import('@/pages/Wms/Outbound/Detail'));
// WMS inventory adjust notes — PR5-T5.2 (DRAFT → (PENDING_APPROVAL →) APPROVED → DONE / REJECTED / CANCELLED).
const WmsAdjustList = lazy(() => import('@/pages/Wms/Adjust/List'));
const WmsAdjustDetail = lazy(() => import('@/pages/Wms/Adjust/Detail'));
// WMS in-house operations — Iteration 4.54（移库 / 盘点 / 波次拣货）.
const WmsPickWaveList = lazy(() => import('@/pages/Wms/Wave/List'));
const WmsMoveList = lazy(() => import('@/pages/Wms/Move/List'));
const WmsStockCountList = lazy(() => import('@/pages/Wms/StockCount/List'));
// Demand forecast — Iteration 4.55（预测批次 / 货量预测 / 偏差校准）.
const ForecastRunList = lazy(() => import('@/pages/Forecast/Runs/List'));
// Profit allocation — Iteration 4.56（成本归集 / 分润规则 / 利润快照）.
const ProfitCostItemList = lazy(() => import('@/pages/Profit/CostItems/List'));
const ProfitShareRuleList = lazy(() => import('@/pages/Profit/ShareRules/List'));
const ProfitSnapshotList = lazy(() => import('@/pages/Profit/Snapshots/List'));
const ProfitSettlementList = lazy(() => import('@/pages/Profit/Settlements/List'));
const ProfitSettlementDetail = lazy(() => import('@/pages/Profit/Settlements/Detail'));
// Dispatch masterdata — Iteration 4.1 PR3 (vehicle / driver / carrier).
const DispatchVehicleList = lazy(() => import('@/pages/Wms/Vehicle/List'));
const DispatchVehicleForm = lazy(() => import('@/pages/Wms/Vehicle/Form'));
const DispatchDriverList = lazy(() => import('@/pages/Wms/Driver/List'));
const DispatchDriverForm = lazy(() => import('@/pages/Wms/Driver/Form'));
const DispatchCarrierList = lazy(() => import('@/pages/Wms/Carrier/List'));
const DispatchCarrierForm = lazy(() => import('@/pages/Wms/Carrier/Form'));
// Dispatch order + exception — Iteration 4.1 PR4.
const DeliveryOrderList = lazy(() => import('@/pages/Dispatch/Order/List'));
const DeliveryOrderDetail = lazy(() => import('@/pages/Dispatch/Order/Detail'));
const DeliveryExceptionList = lazy(() => import('@/pages/Dispatch/Exception/List'));
const DeliveryExceptionDetail = lazy(() => import('@/pages/Dispatch/Exception/Detail'));
// Dispatch dashboard — Iteration 4.1 PR5.
const DispatchDashboard = lazy(() => import('@/pages/Dispatch/Dashboard'));
// 货运委托单 — Iteration 4.6 (列表 / 详情 / 建单表单)。
const OrderList = lazy(() => import('@/pages/Order/List'));
const OrderDetail = lazy(() => import('@/pages/Order/Detail'));
const OrderForm = lazy(() => import('@/pages/Order/Form'));
// Customer service (Iteration 4.2 PR2) — SLA config + business calendar + holidays.
const CsSlaConfigList = lazy(() => import('@/pages/Cs/SlaConfigs/List'));
const CsCalendarList = lazy(() => import('@/pages/Cs/Calendar/List'));
const CsHolidayList = lazy(() => import('@/pages/Cs/Holidays/List'));
// Customer service (Iteration 4.2 PR6) — SLA-perspective exception view.
const CsExceptionList = lazy(() => import('@/pages/Cs/Exceptions/List'));
// Customer service — Iteration 4.61 CRM 服务工单（列表 / 详情）.
const CsTicketList = lazy(() => import('@/pages/Cs/Tickets/List'));
const CsTicketDetail = lazy(() => import('@/pages/Cs/Tickets/Detail'));
// Finance (Iteration 4.3.1 PR4) — billing invoices (AR/AP) + billing rules.
const FinanceInvoiceList = lazy(() => import('@/pages/Finance/Invoices/List'));
const FinanceRuleList = lazy(() => import('@/pages/Finance/Rules/List'));
// Finance (Iteration 4.3.2 PR5) — exchange rates + tax rates + adjustments.
const FinanceRateList = lazy(() => import('@/pages/Finance/Rates/Manage'));
const FinanceTaxRateList = lazy(() => import('@/pages/Finance/TaxRates/Manage'));
const FinanceAdjustmentList = lazy(() => import('@/pages/Finance/Adjustments/List'));
// Finance (Iteration 4.4 PR3) — payments + monthly closing + reconciliation + reports.
const FinancePaymentList = lazy(() => import('@/pages/Finance/Payments/List'));
const FinanceClosingList = lazy(() => import('@/pages/Finance/Closing/List'));
const FinanceReconciliationList = lazy(() => import('@/pages/Finance/Reconciliation/List'));
const FinanceReportSummary = lazy(() => import('@/pages/Finance/Reports/Summary'));
// Finance (Iteration 4.45) — supplier payables.
const FinancePayableList = lazy(() => import('@/pages/Finance/Payables/List'));
// 采购供应域 — Iteration 4.21（对应 4.20 后端的 24 个端点）。
const ProcurementSupplierList = lazy(() => import('@/pages/Procurement/Supplier/List'));
const ProcurementContractList = lazy(() => import('@/pages/Procurement/Contract/List'));
const ProcurementRequestList = lazy(() => import('@/pages/Procurement/Request/List'));
const ProcurementRequestDetail = lazy(() => import('@/pages/Procurement/Request/Detail'));
const ProcurementOrderList = lazy(() => import('@/pages/Procurement/Order/List'));
const ProcurementOrderDetail = lazy(() => import('@/pages/Procurement/Order/Detail'));
// 采购质量扣款 — Iteration 4.50
const ProcurementQualityClaimList = lazy(() => import('@/pages/Procurement/QualityClaim/List'));
// 采购合同电子签与版本化 — Iteration 4.51
const ProcurementContractVersionList = lazy(() => import('@/pages/Procurement/ContractVersion/List'));
// 采购询比价与多轮报价 — Iteration 4.52
const ProcurementRfqList = lazy(() => import('@/pages/Procurement/Rfq/List'));
// 报价域 — Iteration 4.22（对应 4.13 后端的询价 8 端点 + 报价 8 端点）。
const QuotationInquiryList = lazy(() => import('@/pages/Quotation/Inquiry/List'));
const QuotationInquiryDetail = lazy(() => import('@/pages/Quotation/Inquiry/Detail'));
const QuotationQuotationList = lazy(() => import('@/pages/Quotation/Quotation/List'));
const QuotationQuotationDetail = lazy(() => import('@/pages/Quotation/Quotation/Detail'));
// 订舱域 — Iteration 4.22（对应 4.14 后端的订舱主单）。
const BookingList = lazy(() => import('@/pages/Booking/List'));
const BookingForm = lazy(() => import('@/pages/Booking/Form'));
const BookingDetail = lazy(() => import('@/pages/Booking/Detail'));
// 跟踪域 / 报关域 — Iteration 4.23（对应 4.16 跟踪事件 4 端点 + 4.17 报关 12 端点）。
const TrackingList = lazy(() => import('@/pages/Tracking/List'));
const TrackingTimeline = lazy(() => import('@/pages/Tracking/Timeline'));
const TrackingExceptionList = lazy(() => import('@/pages/Tracking/Exception/List'));
const TrackingExceptionDetail = lazy(() => import('@/pages/Tracking/Exception/Detail'));
const CustomsDeclarationList = lazy(() => import('@/pages/Customs/List'));
const CustomsDeclarationDetail = lazy(() => import('@/pages/Customs/Detail'));
// 多式联运 / 装卸 / 逆向 — Iteration 4.24（对应 4.18 V51 + 4.19 V52 + 4.20 V53）。
const SegmentList = lazy(() => import('@/pages/Segment/List'));
const SegmentDetail = lazy(() => import('@/pages/Segment/Detail'));
const HandlingList = lazy(() => import('@/pages/Handling/List'));
const HandlingDetail = lazy(() => import('@/pages/Handling/Detail'));
// 4.27 — 枢纽 / 装卸资源管理台。
const HandlingResourceConsole = lazy(() => import('@/pages/Handling/ResourceConsole'));
const ReverseList = lazy(() => import('@/pages/Reverse/List'));
const ReverseDetail = lazy(() => import('@/pages/Reverse/Detail'));
const NotFound = lazy(() => import('@/pages/NotFound'));

const pageFallback = <LoadingSkeleton type="page" />;

function App() {
  const [themeMode] = useThemeMode();
  return (
    <ConfigProvider
      locale={zhCN}
      theme={themeMode === 'dark' ? darkTokens : lightTokens}
    >
      <AntApp>
        <ErrorBoundary level="app">
          <LocaleProvider>
            <AuthProvider>
              <BrowserRouter>
                <Routes>
                  <Route path="/login" element={<Login />} />

                  <Route
                    element={
                      <ProtectedRoute>
                        <BasicLayout />
                      </ProtectedRoute>
                    }
                  >
                    <Route path="/" element={<Navigate to="/users" replace />} />
                    <Route
                      path="/users"
                      element={<Suspense fallback={pageFallback}><Users /></Suspense>}
                    />
                    <Route
                      path="/roles"
                      element={<Suspense fallback={pageFallback}><Roles /></Suspense>}
                    />
                    <Route
                      path="/permissions"
                      element={<Suspense fallback={pageFallback}><Permissions /></Suspense>}
                    />
                    <Route
                      path="/dicts"
                      element={<Suspense fallback={pageFallback}><Dict /></Suspense>}
                    />
                    <Route
                      path="/number-rules"
                      element={<Suspense fallback={pageFallback}><NumberRule /></Suspense>}
                    />
                    <Route
                      path="/notifications"
                      element={<Suspense fallback={pageFallback}><Notification /></Suspense>}
                    />
                    <Route
                      path="/notification/messages"
                      element={<Suspense fallback={pageFallback}><NotificationMessages /></Suspense>}
                    />
                    <Route
                      path="/notification/unsubscribes"
                      element={<Suspense fallback={pageFallback}><NotificationUnsubscribes /></Suspense>}
                    />
                    <Route
                      path="/audit-logs"
                      element={<Suspense fallback={pageFallback}><AuditLog /></Suspense>}
                    />
                    <Route
                      path="/wms/warehouses"
                      element={<Suspense fallback={pageFallback}><WmsWarehouse /></Suspense>}
                    />
                    <Route
                      path="/wms/locations"
                      element={<Suspense fallback={pageFallback}><WmsLocation /></Suspense>}
                    />
                    <Route
                      path="/wms/items"
                      element={<Suspense fallback={pageFallback}><WmsItem /></Suspense>}
                    />
                    <Route
                      path="/wms/customers"
                      element={<Suspense fallback={pageFallback}><WmsCustomer /></Suspense>}
                    />
                    <Route
                      path="/wms/inventories"
                      element={<Suspense fallback={pageFallback}><WmsInventory /></Suspense>}
                    />
                    <Route
                      path="/wms/settings/threshold"
                      element={<Suspense fallback={pageFallback}><WmsThresholdForm /></Suspense>}
                    />
                    <Route
                      path="/wms/inbound-notes"
                      element={<Suspense fallback={pageFallback}><WmsInboundList /></Suspense>}
                    />
                    <Route
                      path="/wms/inbound-notes/new"
                      element={<Suspense fallback={pageFallback}><WmsInboundDetail /></Suspense>}
                    />
                    <Route
                      path="/wms/inbound-notes/:id"
                      element={<Suspense fallback={pageFallback}><WmsInboundDetail /></Suspense>}
                    />
                    <Route
                      path="/wms/outbound-notes"
                      element={<Suspense fallback={pageFallback}><WmsOutboundList /></Suspense>}
                    />
                    <Route
                      path="/wms/outbound-notes/new"
                      element={<Suspense fallback={pageFallback}><WmsOutboundDetail /></Suspense>}
                    />
                    <Route
                      path="/wms/outbound-notes/:id"
                      element={<Suspense fallback={pageFallback}><WmsOutboundDetail /></Suspense>}
                    />
                    <Route
                      path="/wms/inventory-adjusts"
                      element={<Suspense fallback={pageFallback}><WmsAdjustList /></Suspense>}
                    />
                    <Route
                      path="/wms/inventory-adjusts/new"
                      element={<Suspense fallback={pageFallback}><WmsAdjustDetail /></Suspense>}
                    />
                    <Route
                      path="/wms/inventory-adjusts/:id"
                      element={<Suspense fallback={pageFallback}><WmsAdjustDetail /></Suspense>}
                    />
                    <Route
                      path="/wms/pick-waves"
                      element={<Suspense fallback={pageFallback}><WmsPickWaveList /></Suspense>}
                    />
                    <Route
                      path="/wms/move-orders"
                      element={<Suspense fallback={pageFallback}><WmsMoveList /></Suspense>}
                    />
                    <Route
                      path="/wms/stock-counts"
                      element={<Suspense fallback={pageFallback}><WmsStockCountList /></Suspense>}
                    />
                    <Route
                      path="/dispatch/vehicles"
                      element={<Suspense fallback={pageFallback}><DispatchVehicleList /></Suspense>}
                    />
                    <Route
                      path="/dispatch/vehicles/new"
                      element={<Suspense fallback={pageFallback}><DispatchVehicleForm /></Suspense>}
                    />
                    <Route
                      path="/dispatch/vehicles/:id/edit"
                      element={<Suspense fallback={pageFallback}><DispatchVehicleForm /></Suspense>}
                    />
                    <Route
                      path="/dispatch/drivers"
                      element={<Suspense fallback={pageFallback}><DispatchDriverList /></Suspense>}
                    />
                    <Route
                      path="/dispatch/drivers/new"
                      element={<Suspense fallback={pageFallback}><DispatchDriverForm /></Suspense>}
                    />
                    <Route
                      path="/dispatch/drivers/:id/edit"
                      element={<Suspense fallback={pageFallback}><DispatchDriverForm /></Suspense>}
                    />
                    <Route
                      path="/dispatch/carriers"
                      element={<Suspense fallback={pageFallback}><DispatchCarrierList /></Suspense>}
                    />
                    <Route
                      path="/dispatch/carriers/new"
                      element={<Suspense fallback={pageFallback}><DispatchCarrierForm /></Suspense>}
                    />
                    <Route
                      path="/dispatch/carriers/:id/edit"
                      element={<Suspense fallback={pageFallback}><DispatchCarrierForm /></Suspense>}
                    />
                    {/* Delivery orders + exceptions — Iteration 4.1 PR4 */}
                    <Route
                      path="/dispatch/orders"
                      element={<Suspense fallback={pageFallback}><DeliveryOrderList /></Suspense>}
                    />
                    <Route
                      path="/dispatch/orders/new"
                      element={<Suspense fallback={pageFallback}><DeliveryOrderDetail /></Suspense>}
                    />
                    <Route
                      path="/dispatch/orders/:id"
                      element={<Suspense fallback={pageFallback}><DeliveryOrderDetail /></Suspense>}
                    />
                    <Route
                      path="/dispatch/exceptions"
                      element={<Suspense fallback={pageFallback}><DeliveryExceptionList /></Suspense>}
                    />
                    <Route
                      path="/dispatch/exceptions/:id"
                      element={<Suspense fallback={pageFallback}><DeliveryExceptionDetail /></Suspense>}
                    />
                    {/* Dispatch dashboard — Iteration 4.1 PR5 */}
                    <Route
                      path="/dispatch/dashboard"
                      element={<Suspense fallback={pageFallback}><DispatchDashboard /></Suspense>}
                    />
                    {/* 货运委托单 — Iteration 4.6 (FE route prefix /orders, 后端 /api/v1/orders) */}
                    <Route
                      path="/orders"
                      element={<Suspense fallback={pageFallback}><OrderList /></Suspense>}
                    />
                    <Route
                      path="/orders/new"
                      element={<Suspense fallback={pageFallback}><OrderForm /></Suspense>}
                    />
                    <Route
                      path="/orders/:id"
                      element={<Suspense fallback={pageFallback}><OrderDetail /></Suspense>}
                    />
                    <Route
                      path="/orders/:id/edit"
                      element={<Suspense fallback={pageFallback}><OrderForm /></Suspense>}
                    />
                    {/* Customer service — Iteration 4.2 PR2 (config pages) */}
                    <Route
                      path="/cs/sla-configs"
                      element={<Suspense fallback={pageFallback}><CsSlaConfigList /></Suspense>}
                    />
                    <Route
                      path="/cs/calendar"
                      element={<Suspense fallback={pageFallback}><CsCalendarList /></Suspense>}
                    />
                    <Route
                      path="/cs/holidays"
                      element={<Suspense fallback={pageFallback}><CsHolidayList /></Suspense>}
                    />
                    {/* Customer service — Iteration 4.2 PR6 SLA-perspective exception view */}
                    <Route
                      path="/cs/exceptions"
                      element={<Suspense fallback={pageFallback}><CsExceptionList /></Suspense>}
                    />
                    {/* Customer service — Iteration 4.61 CRM 服务工单 */}
                    <Route
                      path="/cs/tickets"
                      element={<Suspense fallback={pageFallback}><CsTicketList /></Suspense>}
                    />
                    <Route
                      path="/cs/tickets/:id"
                      element={<Suspense fallback={pageFallback}><CsTicketDetail /></Suspense>}
                    />
                    {/* Finance — Iteration 4.3.1 PR4 (invoices + billing rules) */}
                    <Route
                      path="/finance/invoices"
                      element={<Suspense fallback={pageFallback}><FinanceInvoiceList /></Suspense>}
                    />
                    <Route
                      path="/finance/rules"
                      element={<Suspense fallback={pageFallback}><FinanceRuleList /></Suspense>}
                    />
                    {/* Finance — Iteration 4.3.2 PR5 (rates + tax rates + adjustments) */}
                    <Route
                      path="/finance/rates"
                      element={<Suspense fallback={pageFallback}><FinanceRateList /></Suspense>}
                    />
                    <Route
                      path="/finance/tax-rates"
                      element={<Suspense fallback={pageFallback}><FinanceTaxRateList /></Suspense>}
                    />
                    <Route
                      path="/finance/adjustments"
                      element={<Suspense fallback={pageFallback}><FinanceAdjustmentList /></Suspense>}
                    />
                    {/* Finance — Iteration 4.4 PR3 (payments / closing / reconciliation / reports) */}
                    <Route
                      path="/finance/payments"
                      element={<Suspense fallback={pageFallback}><FinancePaymentList /></Suspense>}
                    />
                    <Route
                      path="/finance/closing"
                      element={<Suspense fallback={pageFallback}><FinanceClosingList /></Suspense>}
                    />
                    <Route
                      path="/finance/reconciliation"
                      element={<Suspense fallback={pageFallback}><FinanceReconciliationList /></Suspense>}
                    />
                    <Route
                      path="/finance/reports"
                      element={<Suspense fallback={pageFallback}><FinanceReportSummary /></Suspense>}
                    />
                    {/* Finance — Iteration 4.45 (supplier payables) */}
                    <Route
                      path="/finance/payables"
                      element={<Suspense fallback={pageFallback}><FinancePayableList /></Suspense>}
                    />
                    {/* 采购供应域 — Iteration 4.21 */}
                    <Route
                      path="/procurement/suppliers"
                      element={<Suspense fallback={pageFallback}><ProcurementSupplierList /></Suspense>}
                    />
                    <Route
                      path="/procurement/contracts"
                      element={<Suspense fallback={pageFallback}><ProcurementContractList /></Suspense>}
                    />
                    <Route
                      path="/procurement/requests"
                      element={<Suspense fallback={pageFallback}><ProcurementRequestList /></Suspense>}
                    />
                    <Route
                      path="/procurement/requests/:id"
                      element={<Suspense fallback={pageFallback}><ProcurementRequestDetail /></Suspense>}
                    />
                    <Route
                      path="/procurement/orders"
                      element={<Suspense fallback={pageFallback}><ProcurementOrderList /></Suspense>}
                    />
                    {/* 采购质量扣款 — Iteration 4.50 */}
                    <Route
                      path="/procurement/quality-claims"
                      element={<Suspense fallback={pageFallback}><ProcurementQualityClaimList /></Suspense>}
                    />
                    {/* 采购合同电子签与版本化 — Iteration 4.51 */}
                    <Route
                      path="/procurement/contract-versions"
                      element={<Suspense fallback={pageFallback}><ProcurementContractVersionList /></Suspense>}
                    />
                    {/* 采购询比价与多轮报价 — Iteration 4.52 */}
                    <Route
                      path="/procurement/rfqs"
                      element={<Suspense fallback={pageFallback}><ProcurementRfqList /></Suspense>}
                    />
                    <Route
                      path="/procurement/orders/:id"
                      element={<Suspense fallback={pageFallback}><ProcurementOrderDetail /></Suspense>}
                    />
                    {/* 报价域 — Iteration 4.22（询价 + 报价，对应 4.13 后端） */}
                    <Route
                      path="/quotation/inquiries"
                      element={<Suspense fallback={pageFallback}><QuotationInquiryList /></Suspense>}
                    />
                    <Route
                      path="/quotation/inquiries/:id"
                      element={<Suspense fallback={pageFallback}><QuotationInquiryDetail /></Suspense>}
                    />
                    <Route
                      path="/quotation/quotations"
                      element={<Suspense fallback={pageFallback}><QuotationQuotationList /></Suspense>}
                    />
                    <Route
                      path="/quotation/quotations/:id"
                      element={<Suspense fallback={pageFallback}><QuotationQuotationDetail /></Suspense>}
                    />
                    {/* 订舱域 — Iteration 4.22（对应 4.14 后端） */}
                    <Route
                      path="/booking/bookings"
                      element={<Suspense fallback={pageFallback}><BookingList /></Suspense>}
                    />
                    <Route
                      path="/booking/bookings/new"
                      element={<Suspense fallback={pageFallback}><BookingForm /></Suspense>}
                    />
                    <Route
                      path="/booking/bookings/:id"
                      element={<Suspense fallback={pageFallback}><BookingDetail /></Suspense>}
                    />
                    {/* 跟踪域 — Iteration 4.23（对应 4.16 后端：事件管道 + 异常状态机） */}
                    <Route
                      path="/tracking/events"
                      element={<Suspense fallback={pageFallback}><TrackingList /></Suspense>}
                    />
                    <Route
                      path="/tracking/timeline"
                      element={<Suspense fallback={pageFallback}><TrackingTimeline /></Suspense>}
                    />
                    <Route
                      path="/tracking/exceptions"
                      element={<Suspense fallback={pageFallback}><TrackingExceptionList /></Suspense>}
                    />
                    <Route
                      path="/tracking/exceptions/:id"
                      element={<Suspense fallback={pageFallback}><TrackingExceptionDetail /></Suspense>}
                    />
                    {/* 报关域 — Iteration 4.23（对应 4.17 后端：14 条转移的 CUSTOMS 状态机） */}
                    <Route
                      path="/customs/declarations"
                      element={<Suspense fallback={pageFallback}><CustomsDeclarationList /></Suspense>}
                    />
                    <Route
                      path="/customs/declarations/:id"
                      element={<Suspense fallback={pageFallback}><CustomsDeclarationDetail /></Suspense>}
                    />
                    {/* 多式联运 / 装卸 / 逆向 — Iteration 4.24 */}
                    <Route
                      path="/segment/segments"
                      element={<Suspense fallback={pageFallback}><SegmentList /></Suspense>}
                    />
                    <Route
                      path="/segment/segments/:id"
                      element={<Suspense fallback={pageFallback}><SegmentDetail /></Suspense>}
                    />
                    <Route
                      path="/handling/tasks"
                      element={<Suspense fallback={pageFallback}><HandlingList /></Suspense>}
                    />
                    <Route
                      path="/handling/tasks/:id"
                      element={<Suspense fallback={pageFallback}><HandlingDetail /></Suspense>}
                    />
                    <Route
                      path="/handling/resources"
                      element={<Suspense fallback={pageFallback}><HandlingResourceConsole /></Suspense>}
                    />
                    <Route
                      path="/reverse/requests"
                      element={<Suspense fallback={pageFallback}><ReverseList /></Suspense>}
                    />
                    <Route
                      path="/reverse/requests/:id"
                      element={<Suspense fallback={pageFallback}><ReverseDetail /></Suspense>}
                    />
                    <Route
                      path="/forecast/runs"
                      element={<Suspense fallback={pageFallback}><ForecastRunList /></Suspense>}
                    />
                    <Route
                      path="/profit/cost-items"
                      element={<Suspense fallback={pageFallback}><ProfitCostItemList /></Suspense>}
                    />
                    <Route
                      path="/profit/share-rules"
                      element={<Suspense fallback={pageFallback}><ProfitShareRuleList /></Suspense>}
                    />
                    <Route
                      path="/profit/snapshots"
                      element={<Suspense fallback={pageFallback}><ProfitSnapshotList /></Suspense>}
                    />
                    <Route
                      path="/profit/settlements"
                      element={<Suspense fallback={pageFallback}><ProfitSettlementList /></Suspense>}
                    />
                    <Route
                      path="/profit/settlements/:id"
                      element={<Suspense fallback={pageFallback}><ProfitSettlementDetail /></Suspense>}
                    />
                  </Route>

                  <Route path="/403" element={<Suspense fallback={pageFallback}><NotFound /></Suspense>} />
                  <Route path="*" element={<Suspense fallback={pageFallback}><NotFound /></Suspense>} />
                </Routes>
              </BrowserRouter>
            </AuthProvider>
          </LocaleProvider>
        </ErrorBoundary>
      </AntApp>
    </ConfigProvider>
  );
}

export default App;