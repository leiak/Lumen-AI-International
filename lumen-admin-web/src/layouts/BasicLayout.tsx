/**
 * Lumen Admin — BasicLayout (ProLayout shell + nested route outlet).
 *
 * Routes defined here MUST match the nested <Route> entries in App.tsx.
 *
 * Perm filtering: each menu item MAY declare a `perm` (e.g. "user:list").
 * If set, the item is hidden when the current user lacks that permission.
 * Items without `perm` are always visible (e.g. dashboard, settings).
 *
 * The `perm` strings here mirror the `@PreAuthorize("hasAuthority(...)")`
 * codes on the backend. Source of truth lives in the per-module controllers
 * (e.g. `lumen-rbac/.../UserController.java`) and the V2/V6/V14 seed rows
 * in `lumen-bootstrap/.../db/migration/`. Keep them in sync.
 *
 * Menu labels are pulled from i18n via `useLocale().t('menu.*')` so that
 * switching locale re-renders the sidebar with translated names.
 *
 * Top-level groups (rendered as ProLayout sections by `menu.type = 'group'`):
 *   RBAC    — system administration
 *   WMS     — warehouse management (Iteration 3.0a)
 *   Dispatch — delivery dispatch masterdata (Iteration 4.1 PR3)
 *   Orders   — freight entrustment orders (Iteration 4.6)
 *
 * Note: backend endpoints for dispatch masterdata remain at /api/v1/wms/*
 * (V19 schema lives alongside wms_* tables); only the FE route prefix is
 * /dispatch/* per spec §9.
 */

import { ProLayout } from '@ant-design/pro-components';
import type { MenuDataItem } from '@ant-design/pro-components';
import {AccountBookOutlined, CarOutlined, ContainerOutlined, CustomerServiceOutlined, DeploymentUnitOutlined, EnvironmentOutlined, FileProtectOutlined, FileTextOutlined,
  LineChartOutlined, RollbackOutlined, ShoppingCartOutlined, ToolOutlined,
} from '@ant-design/icons';
import { useMemo } from 'react';
import { Outlet, useLocation, useNavigate } from 'react-router-dom';

import { useAccess } from '@/hooks/useAccess';
import { LocaleSwitcher } from '@/components/LocaleSwitcher';
import { ThemeToggle } from '@/components/ThemeToggle';
import { useLocale } from '@/locale';

type MenuEntry = MenuDataItem & { perm?: string };

export default function BasicLayout() {
  const nav = useNavigate();
  const location = useLocation();
  const access = useAccess();
  const { t } = useLocale();

  const menuRoute = useMemo<{ path: string; routes: MenuEntry[] }>(
    () => ({
      path: '/',
      routes: [
        // ---------------------------------------------------------------
        // RBAC / platform administration
        // ---------------------------------------------------------------
        { path: '/users', name: t('menu.users'), perm: 'user:list' },
        { path: '/roles', name: t('menu.roles'), perm: 'role:list' },
        { path: '/permissions', name: t('menu.permissions'), perm: 'permission:list' },
        { path: '/dicts', name: t('menu.dicts'), perm: 'dict:list' },
        { path: '/number-rules', name: t('menu.numberRules'), perm: 'number-rule:list' },
        { path: '/notifications', name: t('menu.notifications'), perm: 'notification_template:list' },
        { path: '/notification/messages', name: t('menu.notificationMessages'), perm: 'notification:message:list' },
        { path: '/notification/unsubscribes', name: t('menu.notificationUnsubscribes'), perm: 'notification:unsubscribe:list' },
        { path: '/audit-logs', name: t('menu.auditLogs'), perm: 'audit:list' },
        // ---------------------------------------------------------------
        // WMS (Iteration 3.0a vertical slice)
        // ---------------------------------------------------------------
        // WMS masterdata (PR1).
        { path: '/wms/warehouses', name: t('menu.wms.warehouses'), perm: 'wms:warehouse:list' },
        { path: '/wms/locations', name: t('menu.wms.locations'), perm: 'wms:location:list' },
        { path: '/wms/items', name: t('menu.wms.items'), perm: 'wms:item:list' },
        { path: '/wms/customers', name: t('menu.wms.customers'), perm: 'wms:customer:list' },
        // WMS inventory ledger (PR2-T2.3).
        { path: '/wms/inventories', name: t('menu.wms.inventories'), perm: 'wms:inventory:list' },
        // WMS threshold config (PR3-T3.3).
        { path: '/wms/settings/threshold', name: t('menu.wms.threshold'), perm: 'wms:threshold:get' },
        // WMS inbound notes (PR3-T3.5).
        { path: '/wms/inbound-notes', name: t('menu.wms.inbound'), perm: 'wms:inbound:list' },
        // WMS outbound notes (PR4-T4.3).
        { path: '/wms/outbound-notes', name: t('menu.wms.outbound'), perm: 'wms:outbound:list' },
        // WMS inventory adjust notes (PR5-T5.2).
        { path: '/wms/inventory-adjusts', name: t('menu.wms.adjust'), perm: 'wms:adjust:list' },
        // WMS in-house operations (Iteration 4.54).
        { path: '/wms/pick-waves', name: t('menu.wms.wave'), perm: 'wms:wave:list' },
        { path: '/wms/move-orders', name: t('menu.wms.move'), perm: 'wms:move:list' },
        { path: '/wms/stock-counts', name: t('menu.wms.stockCount'), perm: 'wms:count:list' },
        // ---------------------------------------------------------------
        // 货运委托单 (Iteration 4.6)
        //   FE route prefix 是 /orders/*; 后端 API 在 /api/v1/orders
        //   (lumen-order 模块)。perm code 与 V42 seed 的 sys_permission
        //   里那 10 个 order:* 逐字一致。
        // ---------------------------------------------------------------
        {
          path: '/orders',
          name: t('menu.orders'),
          icon: <FileTextOutlined />,
          // ProLayout's MenuDataItem types `routes` as `undefined`; nested
          // children MUST be expressed via the `children` field.
          children: [
            { path: '/orders', name: t('menu.orders.list'), perm: 'order:view' },
          ],
        },
        // ---------------------------------------------------------------
        // Dispatch masterdata (Iteration 4.1 PR3)
        //   Spec §9 mandates /dispatch/* route prefix (separate from WMS).
        //   Backend APIs stay at /api/v1/wms/{vehicles,drivers,carriers}
        //   (existing wms_* controller convention) — only FE routes move.
        // ---------------------------------------------------------------
        {
          path: '/dispatch',
          name: t('menu.dispatch'),
          icon: <CarOutlined />,
          // ProLayout's MenuDataItem types `routes` as `undefined`; nested
          // children MUST be expressed via the `children` field.
          children: [
            { path: '/dispatch/vehicles',  name: t('menu.dispatch.vehicles'),  perm: 'dispatch:vehicle:list' },
            { path: '/dispatch/drivers',   name: t('menu.dispatch.drivers'),   perm: 'dispatch:driver:list' },
            { path: '/dispatch/carriers',  name: t('menu.dispatch.carriers'),  perm: 'dispatch:carrier:list' },
            { path: '/dispatch/orders',    name: t('menu.dispatch.orders'),    perm: 'dispatch:order:list' },
            { path: '/dispatch/exceptions', name: t('menu.dispatch.exceptions'), perm: 'dispatch:exception:list' },
            // Iteration 4.1 PR5 — vehicle utilization dashboard
            { path: '/dispatch/dashboard', name: t('menu.dispatch.dashboard'),  perm: 'dispatch:dashboard:view' },
          ],
        },
        // ---------------------------------------------------------------
        // 采购供应 (Iteration 4.21) — 对应 4.20 后端 24 个端点
        //   FE 路由前缀 /procurement/*; 后端 API 在 /api/v1/procurement/*
        //   perm 与 V54 的 7 个 purchase:* 逐字一致。
        // ---------------------------------------------------------------
        {
          path: '/procurement',
          name: t('menu.procurement'),
          icon: <ShoppingCartOutlined />,
          children: [
            { path: '/procurement/suppliers', name: t('menu.procurement.suppliers'), perm: 'purchase:view' },
            { path: '/procurement/contracts', name: t('menu.procurement.contracts'), perm: 'purchase:view' },
            { path: '/procurement/requests', name: t('menu.procurement.requests'), perm: 'purchase:view' },
            { path: '/procurement/orders', name: t('menu.procurement.orders'), perm: 'purchase:view' },
            { path: '/procurement/quality-claims', name: t('menu.procurement.qualityClaims'), perm: 'purchase:quality_claim:view' },
            { path: '/procurement/contract-versions', name: t('menu.procurement.contractVersions'), perm: 'purchase:contract_version:view' },
            { path: '/procurement/rfqs', name: t('menu.procurement.rfqs'), perm: 'purchase:rfq:view' },
          ],
        },
        // ---------------------------------------------------------------
        // 报价管理 / 订舱管理 (Iteration 4.22) — 对应 4.13 询价报价与 4.14 订舱
        //   FE 路由前缀 /quotation/* 与 /booking/*;
        //   后端 API 在 /api/v1/inquiries、/api/v1/quotations、/api/v1/bookings。
        //   perm 与 V46 / V48 seed 的 inquiry:* / quotation:* / booking:* 逐字一致。
        // ---------------------------------------------------------------
        {
          path: '/quotation',
          name: t('menu.quotation'),
          icon: <FileTextOutlined />,
          children: [
            { path: '/quotation/inquiries', name: t('menu.quotation.inquiries'), perm: 'inquiry:view' },
            { path: '/quotation/quotations', name: t('menu.quotation.quotations'), perm: 'quotation:view' },
          ],
        },
        {
          path: '/booking',
          name: t('menu.booking'),
          icon: <ContainerOutlined />,
          children: [
            { path: '/booking/bookings', name: t('menu.booking.bookings'), perm: 'booking:view' },
          ],
        },
        // ---------------------------------------------------------------
        // 跟踪管理 / 报关管理 (Iteration 4.23) — 对应 4.16 跟踪事件与 4.17 报关
        //   FE 路由前缀 /tracking/* 与 /customs/*;
        //   后端 API 在 /api/v1/tracking/events、/api/v1/exceptions、/api/v1/customs/declarations。
        //   perm 与 V49 / V50 seed 的 tracking:* / exception:* / customs:* 逐字一致。
        // ---------------------------------------------------------------
        {
          path: '/tracking',
          name: t('menu.tracking'),
          icon: <EnvironmentOutlined />,
          children: [
            { path: '/tracking/events', name: t('menu.tracking.events'), perm: 'tracking:view' },
            { path: '/tracking/timeline', name: t('menu.tracking.timeline'), perm: 'tracking:view' },
            { path: '/tracking/exceptions', name: t('menu.tracking.exceptions'), perm: 'exception:view' },
          ],
        },
        {
          path: '/customs',
          name: t('menu.customs'),
          icon: <FileProtectOutlined />,
          children: [
            { path: '/customs/declarations', name: t('menu.customs.declarations'), perm: 'customs:view' },
          ],
        },
        // ---------------------------------------------------------------
        // 多式联运 / 装卸 / 逆向 (Iteration 4.24) — 对应 4.18 V51 / 4.19 V52 / 4.20 V53
        //   FE 路由前缀 /segment/* /handling/* /reverse/*；
        //   后端 API 在 /api/v1/segments、/api/v1/handling、/api/v1/reverse。
        //   perm 与 V51/V52/V53 seed 的 segment:* / handling:* / reverse:* 逐字一致。
        // ---------------------------------------------------------------
        {
          path: '/segment',
          name: t('menu.segment'),
          icon: <DeploymentUnitOutlined />,
          children: [
            { path: '/segment/segments', name: t('menu.segment.segments'), perm: 'segment:view' },
          ],
        },
        {
          path: '/handling',
          name: t('menu.handling'),
          icon: <ToolOutlined />,
          children: [
            { path: '/handling/tasks', name: t('menu.handling.tasks'), perm: 'handling:view' },
            { path: '/handling/resources', name: t('menu.handling.resources'), perm: 'handling:view' },
          ],
        },
        {
          path: '/reverse',
          name: t('menu.reverse'),
          icon: <RollbackOutlined />,
          children: [
            { path: '/reverse/requests', name: t('menu.reverse.requests'), perm: 'reverse:view' },
          ],
        },
        // ---------------------------------------------------------------
        // Demand forecast (Iteration 4.55) — forecast runs + volume forecast.
        // ---------------------------------------------------------------
        {
          path: '/forecast',
          name: t('menu.forecast'),
          icon: <LineChartOutlined />,
          children: [
            { path: '/forecast/runs', name: t('menu.forecast.runs'), perm: 'forecast:run:list' },
          ],
        },
        // ---------------------------------------------------------------
        // Profit allocation (Iteration 4.56) — cost items / share rules / snapshots.
        // ---------------------------------------------------------------
        {
          path: '/profit',
          name: t('menu.profit'),
          icon: <AccountBookOutlined />,
          children: [
            {
              path: '/profit/cost-items',
              name: t('menu.profit.costItems'),
              perm: 'profit:cost:list',
            },
            {
              path: '/profit/share-rules',
              name: t('menu.profit.shareRules'),
              perm: 'profit:rule:list',
            },
            {
              path: '/profit/snapshots',
              name: t('menu.profit.snapshots'),
              perm: 'profit:snapshot:list',
            },
            {
              path: '/profit/settlements',
              name: t('menu.profit.settlements'),
              perm: 'profit:settlement:list',
            },
          ],
        },
        // ---------------------------------------------------------------
        // Customer service (Iteration 4.2 PR2) — SLA + business calendar + holidays.
        //   Backend APIs live at /api/v1/cs/* (new namespace). Perms land
        //   in PR5 V25 migration; until then menu items are visible but
        //   @PreAuthorize calls will return 403 for users without the codes.
        // ---------------------------------------------------------------
        {
          path: '/cs',
          name: t('menu.cs'),
          icon: <CustomerServiceOutlined />,
          children: [
            { path: '/cs/sla-configs', name: t('menu.cs.slaConfigs'), perm: 'cs:sla:config' },
            { path: '/cs/calendar',    name: t('menu.cs.calendar'),    perm: 'cs:calendar:config' },
            { path: '/cs/holidays',    name: t('menu.cs.holidays'),    perm: 'cs:holiday:config' },
            // Iteration 4.2 PR6 — SLA-perspective exception view
            { path: '/cs/exceptions',  name: t('menu.cs.exceptions'),  perm: 'cs:exception:view' },
            // Iteration 4.61 — CRM 服务工单
            { path: '/cs/tickets',     name: t('menu.cs.tickets'),     perm: 'cs:ticket:list' },
          ],
        },
        // ---------------------------------------------------------------
        // Finance (Iteration 4.3.1 PR4) — receivables/payables + billing rules.
        //   Iteration 4.3.2 PR5 adds 调账单 (adjustments, 2-step approval),
        //   汇率管理 (rates, refresh + manual entry), 税率管理 (tax rates,
        //   effective periods). Backend APIs live at /api/v1/finance/*
        //   (new namespace). FE route prefix is /finance/*.
        // ---------------------------------------------------------------
        {
          path: '/finance',
          name: t('menu.finance'),
          icon: <FileTextOutlined />,
          children: [
            { path: '/finance/invoices',      name: t('menu.finance.invoices'),      perm: 'finance:invoice:view' },
            { path: '/finance/adjustments',   name: t('menu.finance.adjustments'),   perm: 'finance:adjustment:view' },
            { path: '/finance/rules',         name: t('menu.finance.rules'),         perm: 'finance:rule:view' },
            { path: '/finance/rates',         name: t('menu.finance.rates'),         perm: 'finance:rate:view' },
            { path: '/finance/tax-rates',     name: t('menu.finance.taxRates'),      perm: 'finance:taxrate:view' },
            // Iteration 4.4 PR3 — payments + monthly closing + reconciliation + reports
            { path: '/finance/payments',      name: t('menu.finance.payments'),      perm: 'finance:payment:view' },
            { path: '/finance/closing',       name: t('menu.finance.closing'),       perm: 'finance:closing:view' },
            { path: '/finance/reconciliation', name: t('menu.finance.reconciliation'), perm: 'finance:reconciliation:view' },
            { path: '/finance/reports',       name: t('menu.finance.reports'),       perm: 'finance:report:view' },
            // Iteration 4.45 — supplier payables
            { path: '/finance/payables',      name: t('menu.finance.payables'),      perm: 'finance:payable:view' },
          ],
        },
      ],
    }),
    [t],
  );

  const visibleRoutes = useMemo(
    () => menuRoute.routes.filter((r) => !r.perm || access.perms.includes(r.perm)),
    [access.perms, menuRoute],
  );

  return (
    <ProLayout
      title="Lumen Admin"
      layout="mix"
      location={location}
      route={{ path: menuRoute.path, routes: visibleRoutes }}
      menu={{ type: 'group' }}
      onMenuHeaderClick={() => nav('/')}
      actionsRender={() => [
        <LocaleSwitcher key="locale-switcher" />,
        <ThemeToggle key="theme-toggle" />,
      ]}
    >
      <Outlet />
    </ProLayout>
  );
}
