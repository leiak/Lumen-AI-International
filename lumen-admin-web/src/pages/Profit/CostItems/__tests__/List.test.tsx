/**
 * pages/Profit/CostItems/List — RTL 测试（Iteration 4.56）.
 *
 * 锁：列表渲染（类型/公共池/金额）；新建成本项弹窗载荷；无写权限隐藏新建。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';

vi.mock('@/services/profit/profit', () => ({
  profitService: {
    listCostItems: vi.fn(),
    createCostItem: vi.fn(),
    listShareRules: vi.fn(),
    createShareRule: vi.fn(),
    disableShareRule: vi.fn(),
    listSnapshots: vi.fn(),
    getSnapshot: vi.fn(),
    createSnapshot: vi.fn(),
    computeSnapshot: vi.fn(),
  },
  PROFIT_PERMS: {
    costList: 'profit:cost:list',
    costCreate: 'profit:cost:create',
    ruleList: 'profit:rule:list',
    ruleCreate: 'profit:rule:create',
    ruleDisable: 'profit:rule:disable',
    snapshotList: 'profit:snapshot:list',
    snapshotView: 'profit:snapshot:view',
    snapshotCreate: 'profit:snapshot:create',
    snapshotCompute: 'profit:snapshot:compute',
  },
  default: {},
}));

import { profitService } from '@/services/profit/profit';
import ProfitCostItemsPage from '@/pages/Profit/CostItems/List';
import { renderPage } from '@/test/renderPage';

const costRow = (over: Record<string, unknown> = {}) => ({
  id: 601,
  costNo: 'CST20261230-0001',
  orderId: 88,
  segmentId: 901,
  costType: 'FREIGHT',
  amount: 100,
  currencyCode: 'CNY',
  exchangeRate: 1,
  baseAmount: 100,
  remark: '段1 运费',
  createdAt: '2026-12-30 10:00:00',
  ...over,
});

const ALL_PERMS = [
  'profit:cost:list',
  'profit:cost:create',
  'profit:rule:list',
  'profit:rule:create',
  'profit:rule:disable',
  'profit:snapshot:list',
  'profit:snapshot:view',
  'profit:snapshot:create',
  'profit:snapshot:compute',
];

describe('pages/Profit/CostItems/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(profitService.listCostItems).mockResolvedValue({
      records: [
        costRow(),
        costRow({
          id: 602,
          costNo: 'CST20261230-0002',
          segmentId: null,
          costType: 'TRUCKING',
          amount: 300,
          baseAmount: 300,
          remark: '公共拖车',
        }),
      ],
      total: 2,
      pageNum: 1,
      pageSize: 20,
    } as never);
  });

  it('renders cost rows with type, pool marker and amounts', async () => {
    renderPage(<ProfitCostItemsPage />, ALL_PERMS);
    expect(await screen.findByText('CST20261230-0001')).toBeInTheDocument();
    expect(screen.getByText('CST20261230-0002')).toBeInTheDocument();
    expect(screen.getAllByText('运费').length).toBeGreaterThan(0);
    expect(screen.getByText('拖车费')).toBeInTheDocument();
    expect(screen.getByText('公共池')).toBeInTheDocument();
    expect(screen.getByText('100 CNY')).toBeInTheDocument();
    expect(screen.getByText('段1 运费')).toBeInTheDocument();
  }, 60000);

  it('creates a cost item from the modal with parsed numbers and defaults', async () => {
    vi.mocked(profitService.createCostItem).mockResolvedValue(costRow() as never);
    renderPage(<ProfitCostItemsPage />, ALL_PERMS);
    await screen.findByText('CST20261230-0001');

    fireEvent.click(screen.getByRole('button', { name: /新建成本项/ }));
    const dialog = within(await screen.findByRole('dialog'));
    fireEvent.change(dialog.getByLabelText('委托单ID'), { target: { value: '88' } });
    fireEvent.change(dialog.getByLabelText('关联段ID'), { target: { value: '901' } });
    fireEvent.change(dialog.getByLabelText('金额'), { target: { value: '100' } });
    fireEvent.change(dialog.getByLabelText('备注'), { target: { value: '拖车费' } });
    fireEvent.click(dialog.getByRole('button', { name: /保\s*存/ }));

    await waitFor(() => {
      expect(profitService.createCostItem).toHaveBeenCalledWith({
        orderId: 88,
        segmentId: 901,
        costType: 'FREIGHT',
        amount: 100,
        currencyCode: 'CNY',
        exchangeRate: 1,
        remark: '拖车费',
      });
    });
  }, 60000);

  it('hides create button without write permission', async () => {
    renderPage(<ProfitCostItemsPage />, ['profit:cost:list']);
    await screen.findByText('CST20261230-0001');

    expect(screen.queryByRole('button', { name: /新建成本项/ })).toBeNull();
  }, 60000);
});
