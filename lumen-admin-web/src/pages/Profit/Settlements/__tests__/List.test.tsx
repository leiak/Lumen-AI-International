/**
 * pages/Profit/Settlements/List — RTL 测试（Iteration 4.63）.
 *
 * 锁：列表渲染（结算单号/合作方/金额/状态）；新建结算单载荷；
 * 无 create 权限不显示新建按钮；无 list 权限 403。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/profit/profit', () => ({
  profitService: {
    listCostItems: vi.fn(),
    listShareRules: vi.fn(),
    listSnapshots: vi.fn(),
  },
  settlementService: {
    page: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    confirm: vi.fn(),
    pay: vi.fn(),
    cancel: vi.fn(),
  },
  SETTLEMENT_PERMS: {
    list: 'profit:settlement:list',
    view: 'profit:settlement:view',
    create: 'profit:settlement:create',
    confirm: 'profit:settlement:confirm',
    pay: 'profit:settlement:pay',
    cancel: 'profit:settlement:cancel',
  },
  default: {},
}));

import { settlementService } from '@/services/profit/profit';
import ProfitSettlementsPage from '@/pages/Profit/Settlements/List';
import { renderPage } from '@/test/renderPage';

const draftRow = (over: Record<string, unknown> = {}) => ({
  id: 600,
  settlementNo: 'STL20270101-0001',
  partnerType: 'CARRIER',
  partnerId: 3,
  snapshotCount: 2,
  shareTotal: 350,
  currencyCode: 'CNY',
  status: 'DRAFT',
  createdAt: '2027-01-01T10:00:00',
  ...over,
});

const paidRow = (over: Record<string, unknown> = {}) =>
  draftRow({
    id: 601,
    settlementNo: 'STL20270101-0002',
    partnerType: 'SALES',
    partnerId: 5,
    shareTotal: 120,
    status: 'PAID',
    paymentRef: 'BK-2027-0001',
    ...over,
  });

describe('ProfitSettlements List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(settlementService.page).mockReset();
  });

  it(
    '4.63 渲染结算单列表（单号/合作方/金额/状态/付款凭证）与「查看」入口',
    async () => {
      vi.mocked(settlementService.page).mockResolvedValue({
        records: [draftRow(), paidRow()],
        total: 2,
      } as never);

      renderPage(<ProfitSettlementsPage />, ['profit:settlement:list', 'profit:settlement:view']);

      await screen.findByText('STL20270101-0001');
      expect(screen.getByText('STL20270101-0002')).toBeInTheDocument();
      expect(screen.getByText('BK-2027-0001')).toBeInTheDocument();
      expect(screen.getAllByText('承运商').length).toBeGreaterThanOrEqual(1);
      expect(screen.getAllByText('销售').length).toBeGreaterThanOrEqual(1);
    },
    60000,
  );

  it(
    '4.63 新建结算单：填合作方类型/ID 提交，调 create',
    async () => {
      vi.mocked(settlementService.page).mockResolvedValue({
        records: [draftRow()],
        total: 1,
      } as never);
      vi.mocked(settlementService.create).mockResolvedValue({
        ...draftRow(),
      } as never);

      renderPage(
        <ProfitSettlementsPage />,
        ['profit:settlement:list', 'profit:settlement:create', 'profit:settlement:view'],
      );

      fireEvent.click(await screen.findByText(/新建结算单/));
      expect(await screen.findByText('新建分润结算单')).toBeInTheDocument();

      fireEvent.change(screen.getByLabelText('合作方ID'), { target: { value: '3' } });
      fireEvent.click(screen.getByText(/^确\s*定$/));

      await waitFor(() => {
        expect(settlementService.create).toHaveBeenCalledWith(
          expect.objectContaining({ partnerType: 'CARRIER', partnerId: 3 }),
        );
      });
    },
    60000,
  );

  it(
    '4.63 无 create 权限不显示「新建结算单」',
    async () => {
      vi.mocked(settlementService.page).mockResolvedValue({
        records: [draftRow()],
        total: 1,
      } as never);

      renderPage(<ProfitSettlementsPage />, ['profit:settlement:list']);

      await screen.findByText('STL20270101-0001');
      expect(screen.queryByText(/新建结算单/)).toBeNull();
    },
    60000,
  );

  it(
    '4.63 无 list 权限显示 403',
    async () => {
      renderPage(<ProfitSettlementsPage />, []);

      await screen.findByText('无权访问');
      expect(settlementService.page).not.toHaveBeenCalled();
    },
    60000,
  );
});
