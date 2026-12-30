/**
 * pages/Wms/Move/List — RTL 测试（Iteration 4.54）.
 *
 * 锁：列表渲染；新建弹窗含动态行载荷；DRAFT 行执行/取消/删除与 DONE 行隐藏；无写权限仅详情。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react';

vi.mock('@/services/wms/move', () => ({
  moveOrderService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    update: vi.fn(),
    remove: vi.fn(),
    execute: vi.fn(),
    cancel: vi.fn(),
  },
  MOVE_PERMS: {
    list: 'wms:move:list',
    create: 'wms:move:create',
    update: 'wms:move:update',
    execute: 'wms:move:execute',
    cancel: 'wms:move:cancel',
  },
  default: {},
}));

import { moveOrderService } from '@/services/wms/move';
import MoveListPage from '@/pages/Wms/Move/List';
import { renderPage } from '@/test/renderPage';

const moveRow = (over: Record<string, unknown> = {}) => ({
  id: 500,
  moveNo: 'MV20261229-0001',
  warehouseId: 9,
  status: 'DRAFT',
  reason: '库内移位',
  remark: '早班',
  ...over,
});

const lineRow = (over: Record<string, unknown> = {}) => ({
  id: 700,
  moveId: 500,
  lineNo: 1,
  itemId: 41,
  fromLocationId: 31,
  toLocationId: 32,
  qty: 30,
  ...over,
});

const ALL_PERMS = [
  'wms:move:list',
  'wms:move:create',
  'wms:move:update',
  'wms:move:execute',
  'wms:move:cancel',
];

describe('pages/Wms/Move/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(moveOrderService.list).mockResolvedValue({
      records: [moveRow()],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });
    vi.mocked(moveOrderService.get).mockResolvedValue({ ...moveRow(), lines: [lineRow()] } as never);
  });

  it('renders move rows with status tag', async () => {
    renderPage(<MoveListPage />, ALL_PERMS);
    expect(await screen.findByText('MV20261229-0001')).toBeInTheDocument();
    expect(screen.getByText('草稿')).toBeInTheDocument();
    expect(screen.getByText('库内移位')).toBeInTheDocument();
  }, 180000);

  it('creates a move with dynamic lines from the drawer', async () => {
    vi.mocked(moveOrderService.create).mockResolvedValue(moveRow() as never);
    renderPage(<MoveListPage />, ALL_PERMS);
    await screen.findByText('MV20261229-0001');

    fireEvent.click(screen.getByRole('button', { name: /新建移库/ }));
    fireEvent.change(await screen.findByLabelText('仓库 ID'), { target: { value: '9' } });
    fireEvent.change(screen.getByLabelText('移库原因'), { target: { value: '库内移位' } });
    fireEvent.change(screen.getByLabelText('备注'), { target: { value: '早班' } });
    fireEvent.change(screen.getByLabelText('货品 ID'), { target: { value: '41' } });
    fireEvent.change(screen.getByLabelText('源库位 ID'), { target: { value: '31' } });
    fireEvent.change(screen.getByLabelText('目标库位 ID'), { target: { value: '32' } });
    fireEvent.change(screen.getByLabelText('数量'), { target: { value: '30' } });
    fireEvent.click(screen.getByRole('button', { name: /保\s*存/ }));

    await waitFor(() => {
      expect(moveOrderService.create).toHaveBeenCalledWith({
        warehouseId: 9,
        reason: '库内移位',
        remark: '早班',
        lines: [{ itemId: 41, fromLocationId: 31, toLocationId: 32, qty: 30 }],
      });
    });
  }, 180000);

  it('DRAFT row executes / cancels / removes; DONE row only shows detail', async () => {
    vi.mocked(moveOrderService.execute).mockResolvedValue(moveRow({ status: 'DONE' }) as never);
    vi.mocked(moveOrderService.cancel).mockResolvedValue(moveRow({ status: 'CANCELLED' }) as never);
    vi.mocked(moveOrderService.remove).mockResolvedValue(undefined as never);
    renderPage(<MoveListPage />, ALL_PERMS);
    await screen.findByText('MV20261229-0001');

    fireEvent.click(screen.getByRole('button', { name: /执\s*行/ }));
    await waitFor(() => expect(moveOrderService.execute).toHaveBeenCalledWith(500));
    fireEvent.click(screen.getByRole('button', { name: /取\s*消/ }));
    await waitFor(() => expect(moveOrderService.cancel).toHaveBeenCalledWith(500));
    fireEvent.click(screen.getByRole('button', { name: /删\s*除/ }));
    await waitFor(() => expect(moveOrderService.remove).toHaveBeenCalledWith(500));

    cleanup();
    vi.mocked(moveOrderService.list).mockResolvedValue({
      records: [moveRow({ id: 501, moveNo: 'MV20261229-0002', status: 'DONE' })],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });
    renderPage(<MoveListPage />, ALL_PERMS);
    await screen.findByText('MV20261229-0002');
    expect(screen.queryByRole('button', { name: /执\s*行/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /删\s*除/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /编\s*辑/ })).toBeNull();
  }, 180000);

  it('detail drawer loads lines; list-only permission hides write actions', async () => {
    renderPage(<MoveListPage />, ['wms:move:list']);
    await screen.findByText('MV20261229-0001');
    expect(screen.queryByRole('button', { name: /新建移库/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /执\s*行/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /取\s*消/ })).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: /详\s*情/ }));
    await waitFor(() => expect(moveOrderService.get).toHaveBeenCalledWith(500));
    const dialog = within(await screen.findByRole('dialog'));
    expect(await dialog.findByText('MV20261229-0001')).toBeInTheDocument();
  }, 180000);
});
