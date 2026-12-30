/**
 * pages/Profit/ShareRules/List — RTL 测试（Iteration 4.56）.
 *
 * 锁：列表渲染（比例百分比/状态）；新建规则载荷；停用调用；无权限隐藏写操作。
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
import ProfitShareRulesPage from '@/pages/Profit/ShareRules/List';
import { renderPage } from '@/test/renderPage';

const ruleRow = (over: Record<string, unknown> = {}) => ({
  id: 701,
  ruleName: '承运商返点',
  partnerType: 'CARRIER',
  partnerId: 501,
  shareRate: 0.2,
  status: 'ACTIVE',
  remark: '年度协议',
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

describe('pages/Profit/ShareRules/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(profitService.listShareRules).mockResolvedValue({
      records: [ruleRow()],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    } as never);
  });

  it('renders rule rows with partner type, percent rate and status', async () => {
    renderPage(<ProfitShareRulesPage />, ALL_PERMS);
    expect(await screen.findByText('承运商返点')).toBeInTheDocument();
    expect(screen.getAllByText('承运商').length).toBeGreaterThan(0);
    expect(screen.getByText('20.00%')).toBeInTheDocument();
    expect(screen.getByText('生效')).toBeInTheDocument();
    expect(screen.getByText('年度协议')).toBeInTheDocument();
  }, 60000);

  it('creates a share rule from the modal', async () => {
    vi.mocked(profitService.createShareRule).mockResolvedValue(ruleRow() as never);
    renderPage(<ProfitShareRulesPage />, ALL_PERMS);
    await screen.findByText('承运商返点');

    fireEvent.click(screen.getByRole('button', { name: /新建规则/ }));
    const dialog = within(await screen.findByRole('dialog'));
    fireEvent.change(dialog.getByLabelText('规则名称'), { target: { value: '承运商返点' } });
    fireEvent.change(dialog.getByLabelText('合作方ID'), { target: { value: '501' } });
    fireEvent.change(dialog.getByLabelText('分润比例(0-1)'), { target: { value: '0.2' } });
    fireEvent.click(dialog.getByRole('button', { name: /保\s*存/ }));

    await waitFor(() => {
      expect(profitService.createShareRule).toHaveBeenCalledWith({
        ruleName: '承运商返点',
        partnerType: 'CARRIER',
        partnerId: 501,
        shareRate: 0.2,
      });
    });
  }, 60000);

  it('disables an ACTIVE rule', async () => {
    vi.mocked(profitService.disableShareRule).mockResolvedValue(
      ruleRow({ status: 'DISABLED' }) as never,
    );
    renderPage(<ProfitShareRulesPage />, ALL_PERMS);
    await screen.findByText('承运商返点');

    fireEvent.click(screen.getByRole('button', { name: /停\s*用/ }));
    await waitFor(() => expect(profitService.disableShareRule).toHaveBeenCalledWith(701));
  }, 60000);

  it('hides create/disable actions without write permissions', async () => {
    renderPage(<ProfitShareRulesPage />, ['profit:rule:list']);
    await screen.findByText('承运商返点');

    expect(screen.queryByRole('button', { name: /新建规则/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /停\s*用/ })).toBeNull();
  }, 60000);
});
