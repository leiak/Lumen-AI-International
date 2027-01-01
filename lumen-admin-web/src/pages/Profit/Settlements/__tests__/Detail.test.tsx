/**
 * pages/Profit/Settlements/Detail — RTL 测试（Iteration 4.63）.
 *
 * 锁：详情渲染（头部 + 明细行）；DRAFT「确认对账」；CONFIRMED「登记付款」paymentRef；
 * 「取消结算」reason；无 view 权限 403。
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
import ProfitSettlementDetailPage from '@/pages/Profit/Settlements/Detail';
import { renderPage } from '@/test/renderPage';

const line = (over: Record<string, unknown> = {}) => ({
  id: 1,
  shareItemId: 11,
  snapshotId: 1,
  orderId: 11,
  snapshotNo: 'PFT20270101-0001',
  ruleId: 7,
  partnerType: 'CARRIER',
  partnerId: 3,
  shareBase: 1000,
  shareRate: 0.1,
  shareAmount: 150,
  currencyCode: 'CNY',
  ...over,
});

const draft = {
  id: 600,
  settlementNo: 'STL20270101-0001',
  partnerType: 'CARRIER',
  partnerId: 3,
  snapshotCount: 1,
  shareTotal: 350,
  currencyCode: 'CNY',
  status: 'DRAFT',
  lines: [line()],
};

const renderDetail = (perms: string[]) =>
  renderPage(<ProfitSettlementDetailPage />, perms, {
    initialEntries: ['/profit/settlements/600'],
    routePath: '/profit/settlements/:id',
  });

describe('ProfitSettlements Detail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(settlementService.get).mockReset();
    vi.mocked(settlementService.confirm).mockReset();
    vi.mocked(settlementService.pay).mockReset();
    vi.mocked(settlementService.cancel).mockReset();
  });

  it(
    '4.63 渲染详情：头部字段与明细行（快照单号/金额）',
    async () => {
      vi.mocked(settlementService.get).mockResolvedValue(draft as never);

      renderDetail(['profit:settlement:view']);

      await screen.findByText('STL20270101-0001');
      expect(screen.getByText('PFT20270101-0001')).toBeInTheDocument();
      expect(screen.getByText('350.00 CNY')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '4.63 DRAFT「确认对账」→ confirm(600)',
    async () => {
      vi.mocked(settlementService.get).mockResolvedValue(draft as never);
      vi.mocked(settlementService.confirm).mockResolvedValue({
        ...draft,
        status: 'CONFIRMED',
      } as never);

      renderDetail(['profit:settlement:view', 'profit:settlement:confirm']);

      fireEvent.click(await screen.findByText(/确认对账/));
      await waitFor(() => {
        expect(settlementService.confirm).toHaveBeenCalledWith(600);
      });
    },
    60000,
  );

  it(
    '4.63 CONFIRMED「登记付款」填凭证号 → pay(600, BK-1)',
    async () => {
      vi.mocked(settlementService.get).mockResolvedValue({
        ...draft,
        status: 'CONFIRMED',
      } as never);
      vi.mocked(settlementService.pay).mockResolvedValue({
        ...draft,
        status: 'PAID',
        paymentRef: 'BK-1',
      } as never);

      renderDetail(['profit:settlement:view', 'profit:settlement:pay']);

      fireEvent.click((await screen.findAllByText(/登记付款/))[0]);
      expect(await screen.findByLabelText('付款凭证号')).toBeInTheDocument();
      fireEvent.change(screen.getByLabelText('付款凭证号'), { target: { value: 'BK-1' } });
      fireEvent.click(screen.getByText(/^确\s*定$/));

      await waitFor(() => {
        expect(settlementService.pay).toHaveBeenCalledWith(600, 'BK-1');
      });
    },
    60000,
  );

  it(
    '4.63 DRAFT「取消结算」填原因 → cancel(600, 金额有误)',
    async () => {
      vi.mocked(settlementService.get).mockResolvedValue(draft as never);
      vi.mocked(settlementService.cancel).mockResolvedValue({
        ...draft,
        status: 'CANCELLED',
        cancelReason: '金额有误',
      } as never);

      renderDetail(['profit:settlement:view', 'profit:settlement:cancel']);

      fireEvent.click(await screen.findByText(/取消结算/));
      expect(await screen.findByText('取消分润结算')).toBeInTheDocument();
      fireEvent.change(screen.getByLabelText('取消原因'), { target: { value: '金额有误' } });
      fireEvent.click(screen.getByText(/^确\s*定$/));

      await waitFor(() => {
        expect(settlementService.cancel).toHaveBeenCalledWith(600, '金额有误');
      });
    },
    60000,
  );

  it(
    '4.63 无 view 权限显示 403',
    async () => {
      renderDetail([]);

      await screen.findByText('无权访问');
      expect(settlementService.get).not.toHaveBeenCalled();
    },
    60000,
  );
});
