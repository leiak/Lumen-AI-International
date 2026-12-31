/**
 * pages/Wms/Wave/List — RTL 测试（Iteration 4.54）.
 *
 * 锁：列表渲染 + 状态标签；新建波次弹窗权限与载荷；详情抽屉任务拣货；取消仅 PENDING 且受权限控制。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';

vi.mock('@/services/wms/wave', () => ({
  pickWaveService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    pickTask: vi.fn(),
    cancel: vi.fn(),
  },
  WAVE_PERMS: {
    list: 'wms:wave:list',
    create: 'wms:wave:create',
    pick: 'wms:wave:pick',
    cancel: 'wms:wave:cancel',
  },
  default: {},
}));

import { pickWaveService } from '@/services/wms/wave';
import WaveListPage from '@/pages/Wms/Wave/List';
import { renderPage } from '@/test/renderPage';

const waveRow = (over: Record<string, unknown> = {}) => ({
  id: 500,
  waveNo: 'WV20261229-0001',
  warehouseId: 9,
  status: 'PENDING',
  taskCount: 2,
  remark: '早班波次',
  ...over,
});

const taskRow = (over: Record<string, unknown> = {}) => ({
  id: 1001,
  waveId: 500,
  outboundNoteId: 11,
  outboundLineId: 21,
  warehouseId: 9,
  locationId: 31,
  itemId: 41,
  qty: 10,
  pickedQty: 0,
  status: 'PENDING',
  seqNo: 1,
  ...over,
});

const ALL_PERMS = ['wms:wave:list', 'wms:wave:create', 'wms:wave:pick', 'wms:wave:cancel'];

describe('pages/Wms/Wave/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(pickWaveService.list).mockResolvedValue({
      records: [waveRow()],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });
    vi.mocked(pickWaveService.get).mockResolvedValue({ ...waveRow(), tasks: [taskRow()] } as never);
  });

  it('renders wave rows with wave number and status tag', async () => {
    renderPage(<WaveListPage />, ALL_PERMS);
    expect(await screen.findByText('WV20261229-0001')).toBeInTheDocument();
    expect(screen.getByText('待拣货')).toBeInTheDocument();
    expect(screen.getByText('早班波次')).toBeInTheDocument();
  }, 180000);

  it('creates a wave from the create drawer with parsed note ids', async () => {
    vi.mocked(pickWaveService.create).mockResolvedValue(waveRow() as never);
    renderPage(<WaveListPage />, ALL_PERMS);
    await screen.findByText('WV20261229-0001');

    fireEvent.click(screen.getByRole('button', { name: /新建波次/ }));
    fireEvent.change(await screen.findByLabelText('仓库 ID'), { target: { value: '9' } });
    fireEvent.change(screen.getByLabelText('出库单 ID 列表'), { target: { value: '11, 12' } });
    fireEvent.change(screen.getByLabelText('备注'), { target: { value: '早班波次' } });
    fireEvent.click(screen.getByRole('button', { name: /保\s*存/ }));

    await waitFor(() => {
      expect(pickWaveService.create).toHaveBeenCalledWith({
        warehouseId: 9,
        noteIds: [11, 12],
        remark: '早班波次',
      });
    });
  }, 180000);

  it('opens detail drawer with tasks and picks the remaining qty', async () => {
    vi.mocked(pickWaveService.pickTask).mockResolvedValue({ ...waveRow(), tasks: [taskRow()] } as never);
    renderPage(<WaveListPage />, ALL_PERMS);
    await screen.findByText('WV20261229-0001');

    fireEvent.click(screen.getByRole('button', { name: /详\s*情/ }));
    await waitFor(() => expect(pickWaveService.get).toHaveBeenCalledWith(500));
    const dialog = within(await screen.findByRole('dialog'));
    await dialog.findByText('出库单 11');

    fireEvent.click(dialog.getByRole('button', { name: /拣\s*货/ }));
    await waitFor(() => {
      expect(pickWaveService.pickTask).toHaveBeenCalledWith(500, 1001, { qty: 10 });
    });
  }, 180000);

  it('cancels a PENDING wave; COMPLETED rows hide cancel', async () => {
    vi.mocked(pickWaveService.list).mockResolvedValue({
      records: [waveRow({ id: 501, waveNo: 'WV20261229-0002', status: 'COMPLETED' })],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });
    renderPage(<WaveListPage />, ALL_PERMS);
    await screen.findByText('WV20261229-0002');
    expect(screen.queryByRole('button', { name: /取\s*消/ })).toBeNull();

    vi.mocked(pickWaveService.list).mockResolvedValue({
      records: [waveRow()],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });
    vi.mocked(pickWaveService.cancel).mockResolvedValue(waveRow({ status: 'CANCELLED' }) as never);
    renderPage(<WaveListPage />, ALL_PERMS);
    await waitFor(() => expect(screen.getAllByText('WV20261229-0001').length).toBeGreaterThan(0));
    const cancels = screen.getAllByRole('button', { name: /取\s*消/ });
    fireEvent.click(cancels[cancels.length - 1]);
    await waitFor(() => expect(pickWaveService.cancel).toHaveBeenCalledWith(500));
  }, 180000);

  it('hides write actions without write permissions', async () => {
    renderPage(<WaveListPage />, ['wms:wave:list']);
    await screen.findByText('WV20261229-0001');
    expect(screen.queryByRole('button', { name: /新建波次/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /取\s*消/ })).toBeNull();
    expect(screen.getByRole('button', { name: /详\s*情/ })).toBeInTheDocument();
  }, 180000);
});
