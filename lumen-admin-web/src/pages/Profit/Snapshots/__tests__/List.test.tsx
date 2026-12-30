/**
 * pages/Profit/Snapshots/List — RTL 测试（Iteration 4.56）.
 *
 * 锁：列表渲染；新建核算（EQUAL / CUSTOM 动态权重）载荷；详情抽屉（分摊表/分润表）；
 * compute 仅 PENDING 且受权限；无写权限仅详情。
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
import ProfitSnapshotsPage from '@/pages/Profit/Snapshots/List';
import { renderPage } from '@/test/renderPage';

const snapRow = (over: Record<string, unknown> = {}) => ({
  id: 700,
  snapshotNo: 'PFT20261230-0001',
  orderId: 88,
  snapshotVersion: 1,
  basis: 'EQUAL',
  status: 'PENDING',
  revenueAmount: 1000,
  costAmount: 300,
  grossProfit: 700,
  grossMarginPct: 70,
  shareTotal: 120,
  retainedProfit: 580,
  currencyCode: 'CNY',
  fxRate: 1,
  basisDetail: null,
  failReason: null,
  computedAt: null,
  remark: '首版核算',
  ...over,
});

const allocRow = (over: Record<string, unknown> = {}) => ({
  id: 11,
  snapshotId: 700,
  segmentId: 901,
  segmentNoLabel: 'SEG-1',
  segmentMode: 'SEA',
  basisValue: 1,
  ratio: 0.5,
  revenueAllocated: 500,
  directCost: 100,
  sharedCost: 50,
  costAllocated: 150,
  grossProfit: 350,
  ...over,
});

const shareRow = (over: Record<string, unknown> = {}) => ({
  id: 21,
  snapshotId: 700,
  ruleId: 71,
  partnerType: 'SALES',
  partnerId: 77,
  shareBase: 650,
  shareRate: 0.1,
  shareAmount: 65,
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

describe('pages/Profit/Snapshots/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(profitService.listSnapshots).mockResolvedValue({
      records: [snapRow()],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    } as never);
  });

  it('renders snapshot rows with basis, status and amounts', async () => {
    renderPage(<ProfitSnapshotsPage />, ALL_PERMS);
    expect(await screen.findByText('PFT20261230-0001')).toBeInTheDocument();
    expect(screen.getByText('待核算')).toBeInTheDocument();
    expect(screen.getAllByText('按段均分').length).toBeGreaterThan(0);
    expect(screen.getByText('v1')).toBeInTheDocument();
    expect(screen.getByText('1000')).toBeInTheDocument();
    expect(screen.getByText('580')).toBeInTheDocument();
  }, 60000);

  it('creates an EQUAL snapshot from the modal', async () => {
    vi.mocked(profitService.createSnapshot).mockResolvedValue(snapRow() as never);
    renderPage(<ProfitSnapshotsPage />, ALL_PERMS);
    await screen.findByText('PFT20261230-0001');

    fireEvent.click(screen.getByRole('button', { name: /新建核算/ }));
    const dialog = within(await screen.findByRole('dialog'));
    fireEvent.change(dialog.getByLabelText('委托单ID'), { target: { value: '88' } });
    fireEvent.click(dialog.getByRole('button', { name: /保\s*存/ }));

    await waitFor(() => {
      expect(profitService.createSnapshot).toHaveBeenCalledWith({
        orderId: 88,
        basis: 'EQUAL',
      });
    });
  }, 60000);

  it('creates a CUSTOM snapshot with dynamic weights', async () => {
    vi.mocked(profitService.createSnapshot).mockResolvedValue(
      snapRow({ basis: 'CUSTOM', basisDetail: '901=3.0000,902=1.0000' }) as never,
    );
    renderPage(<ProfitSnapshotsPage />, ALL_PERMS);
    await screen.findByText('PFT20261230-0001');

    fireEvent.click(screen.getByRole('button', { name: /新建核算/ }));
    const modal = await screen.findByRole('dialog');
    const dialog = within(modal);
    fireEvent.change(dialog.getByLabelText('委托单ID'), { target: { value: '88' } });

    const basisItem = Array.from(modal.querySelectorAll('.ant-form-item')).find((el) =>
      el.textContent?.includes('分摊基线'),
    ) as HTMLElement;
    const selector = basisItem.querySelector('.ant-select-selector');
    expect(selector).not.toBeNull();
    fireEvent.mouseDown(selector as Element);
    fireEvent.click(await screen.findByTitle('自定义权重'));

    fireEvent.click(await dialog.findByRole('button', { name: /新增段权重/ }));
    fireEvent.change(dialog.getByPlaceholderText('段ID'), { target: { value: '901' } });
    fireEvent.change(dialog.getByPlaceholderText('权重'), { target: { value: '3' } });
    fireEvent.click(dialog.getByRole('button', { name: /保\s*存/ }));

    await waitFor(() => {
      expect(profitService.createSnapshot).toHaveBeenCalledWith({
        orderId: 88,
        basis: 'CUSTOM',
        shares: [{ segmentId: 901, weight: 3 }],
      });
    });
  }, 60000);

  it('opens detail drawer with allocation and share tables', async () => {
    vi.mocked(profitService.getSnapshot).mockResolvedValue({
      ...snapRow({ status: 'COMPLETED', computedAt: '2026-12-30 10:05:00' }),
      allocationItems: [allocRow()],
      shareItems: [shareRow()],
    } as never);
    renderPage(<ProfitSnapshotsPage />, ALL_PERMS);
    await screen.findByText('PFT20261230-0001');

    fireEvent.click(screen.getByRole('button', { name: /详\s*情/ }));
    await waitFor(() => expect(profitService.getSnapshot).toHaveBeenCalledWith(700));
    const drawer = within(await screen.findByRole('dialog'));
    await drawer.findByText('SEG-1');
    expect(drawer.getByText('SEA')).toBeInTheDocument();
    expect(drawer.getByText('350')).toBeInTheDocument();
    expect(drawer.getByText('SALES')).toBeInTheDocument();
    expect(drawer.getByText('650')).toBeInTheDocument();
    expect(drawer.getByText('65')).toBeInTheDocument();
    expect(drawer.getByText('段分摊明细')).toBeInTheDocument();
    expect(drawer.getByText('分润明细')).toBeInTheDocument();
  }, 60000);

  it('computes only PENDING snapshots and calls compute service', async () => {
    vi.mocked(profitService.listSnapshots).mockResolvedValue({
      records: [
        snapRow({ id: 701, snapshotNo: 'PFT20261230-0001', status: 'PENDING' }),
        snapRow({ id: 702, snapshotNo: 'PFT20261230-0002', status: 'COMPLETED' }),
      ],
      total: 2,
      pageNum: 1,
      pageSize: 20,
    } as never);
    vi.mocked(profitService.computeSnapshot).mockResolvedValue(
      snapRow({ id: 701, status: 'COMPLETED' }) as never,
    );
    renderPage(<ProfitSnapshotsPage />, ALL_PERMS);
    await screen.findByText('PFT20261230-0001');

    expect(screen.queryByRole('button', { name: /^新\s*建\s*核\s*算$/ })).not.toBeNull();
    const computeButtons = screen.getAllByRole('button', { name: /^核\s*算$/ });
    expect(computeButtons).toHaveLength(1);
    fireEvent.click(computeButtons[0]);
    await waitFor(() => expect(profitService.computeSnapshot).toHaveBeenCalledWith(701));
  }, 60000);

  it('shows only detail without write permissions', async () => {
    renderPage(<ProfitSnapshotsPage />, ['profit:snapshot:list', 'profit:snapshot:view']);
    await screen.findByText('PFT20261230-0001');

    expect(screen.queryByRole('button', { name: /新建核算/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /^核\s*算$/ })).toBeNull();
    expect(screen.getByRole('button', { name: /详\s*情/ })).toBeInTheDocument();
  }, 60000);
});
