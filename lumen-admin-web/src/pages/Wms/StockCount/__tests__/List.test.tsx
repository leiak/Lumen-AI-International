/**
 * pages/Wms/StockCount/List — RTL 测试（Iteration 4.54）.
 *
 * 锁：列表渲染 + 按状态显隐动作；新建弹窗载荷；详情录数/补录行；无写权限仅详情。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';

vi.mock('@/services/wms/stockCount', () => ({
  stockCountService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    start: vi.fn(),
    addLine: vi.fn(),
    updateLine: vi.fn(),
    submit: vi.fn(),
    adjust: vi.fn(),
    close: vi.fn(),
    cancel: vi.fn(),
  },
  STOCK_COUNT_PERMS: {
    list: 'wms:count:list',
    create: 'wms:count:create',
    update: 'wms:count:update',
    start: 'wms:count:start',
    submit: 'wms:count:submit',
    adjust: 'wms:count:adjust',
    close: 'wms:count:close',
    cancel: 'wms:count:cancel',
  },
  default: {},
}));

import { stockCountService } from '@/services/wms/stockCount';
import StockCountListPage from '@/pages/Wms/StockCount/List';
import { renderPage } from '@/test/renderPage';

const countRow = (over: Record<string, unknown> = {}) => ({
  id: 500,
  countNo: 'SC20261229-0001',
  warehouseId: 9,
  status: 'DRAFT',
  remark: '月度盘点',
  ...over,
});

const countLine = (over: Record<string, unknown> = {}) => ({
  id: 900,
  countId: 500,
  lineNo: 1,
  locationId: 31,
  itemId: 41,
  bookQty: 50,
  actualQty: null,
  diffQty: null,
  remark: '复盘',
  ...over,
});

const ALL_PERMS = [
  'wms:count:list',
  'wms:count:create',
  'wms:count:update',
  'wms:count:start',
  'wms:count:submit',
  'wms:count:adjust',
  'wms:count:close',
  'wms:count:cancel',
];

describe('pages/Wms/StockCount/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(stockCountService.list).mockResolvedValue({
      records: [countRow()],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });
  });

  it('renders count rows; DRAFT shows 开始/取消 but not 调整/关闭', async () => {
    renderPage(<StockCountListPage />, ALL_PERMS);
    expect(await screen.findByText('SC20261229-0001')).toBeInTheDocument();
    expect(screen.getByText('草稿')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /开\s*始/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /取\s*消/ })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /调\s*整/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /关\s*闭/ })).toBeNull();
  }, 180000);

  it('creates a stock count from the create drawer', async () => {
    vi.mocked(stockCountService.create).mockResolvedValue(countRow() as never);
    renderPage(<StockCountListPage />, ALL_PERMS);
    await screen.findByText('SC20261229-0001');

    fireEvent.click(screen.getByRole('button', { name: /新建盘点/ }));
    fireEvent.change(await screen.findByLabelText('仓库 ID'), { target: { value: '9' } });
    fireEvent.change(screen.getByLabelText('库位范围 ID'), { target: { value: '31' } });
    fireEvent.change(screen.getByLabelText('备注'), { target: { value: '月度盘点' } });
    fireEvent.click(screen.getByRole('button', { name: /保\s*存/ }));

    await waitFor(() => {
      expect(stockCountService.create).toHaveBeenCalledWith({
        warehouseId: 9,
        scopeLocationId: 31,
        remark: '月度盘点',
      });
    });
  }, 180000);

  it('COUNTING detail records actual qty and appends a surplus line', async () => {
    vi.mocked(stockCountService.list).mockResolvedValue({
      records: [countRow({ status: 'COUNTING' })],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });
    vi.mocked(stockCountService.get).mockResolvedValue({
      ...countRow({ status: 'COUNTING' }),
      lines: [countLine()],
    } as never);
    vi.mocked(stockCountService.updateLine).mockResolvedValue(countRow({ status: 'COUNTING' }) as never);
    vi.mocked(stockCountService.addLine).mockResolvedValue(countRow({ status: 'COUNTING' }) as never);

    renderPage(<StockCountListPage />, ALL_PERMS);
    await screen.findByText('SC20261229-0001');

    fireEvent.click(screen.getByRole('button', { name: /详\s*情/ }));
    await waitFor(() => expect(stockCountService.get).toHaveBeenCalledWith(500));
    const dialog = within(await screen.findByRole('dialog'));
    await dialog.findByText('复盘');

    const spin = dialog.getAllByRole('spinbutton');
    fireEvent.change(spin[0], { target: { value: '48' } });
    fireEvent.click(dialog.getAllByRole('button', { name: /保\s*存/ })[0]);
    await waitFor(() => {
      expect(stockCountService.updateLine).toHaveBeenCalledWith(500, 900, { actualQty: 48 });
    });

    fireEvent.change(dialog.getByLabelText('补录库位 ID'), { target: { value: '32' } });
    fireEvent.change(dialog.getByLabelText('补录货品 ID'), { target: { value: '42' } });
    fireEvent.change(dialog.getByLabelText('补录实盘数'), { target: { value: '3' } });
    fireEvent.change(dialog.getByLabelText('补录备注'), { target: { value: '盘盈' } });
    fireEvent.click(dialog.getByRole('button', { name: /补录行/ }));
    await waitFor(() => {
      expect(stockCountService.addLine).toHaveBeenCalledWith(500, {
        locationId: 32,
        itemId: 42,
        actualQty: 3,
        remark: '盘盈',
      });
    });
  }, 180000);

  it('SUBMITTED row adjusts / closes; submitting a COUNTING row calls submit', async () => {
    vi.mocked(stockCountService.list).mockResolvedValue({
      records: [countRow({ status: 'SUBMITTED' })],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });
    vi.mocked(stockCountService.adjust).mockResolvedValue(countRow({ status: 'ADJUSTED' }) as never);
    vi.mocked(stockCountService.close).mockResolvedValue(countRow({ status: 'CLOSED' }) as never);
    renderPage(<StockCountListPage />, ALL_PERMS);
    await screen.findByText('SC20261229-0001');

    fireEvent.click(screen.getByRole('button', { name: /调\s*整/ }));
    await waitFor(() => expect(stockCountService.adjust).toHaveBeenCalledWith(500));
    fireEvent.click(screen.getByRole('button', { name: /关\s*闭/ }));
    await waitFor(() => expect(stockCountService.close).toHaveBeenCalledWith(500));
    expect(screen.queryByRole('button', { name: /开\s*始/ })).toBeNull();

    vi.mocked(stockCountService.list).mockResolvedValue({
      records: [countRow({ id: 501, countNo: 'SC20261229-0002', status: 'COUNTING' })],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });
    vi.mocked(stockCountService.submit).mockResolvedValue(countRow({ status: 'SUBMITTED' }) as never);
    renderPage(<StockCountListPage />, ALL_PERMS);
    await screen.findByText('SC20261229-0002');
    const submits = screen.getAllByRole('button', { name: /提\s*交/ });
    fireEvent.click(submits[submits.length - 1]);
    await waitFor(() => expect(stockCountService.submit).toHaveBeenCalledWith(501));
  }, 180000);

  it('hides write actions without write permissions', async () => {
    renderPage(<StockCountListPage />, ['wms:count:list']);
    await screen.findByText('SC20261229-0001');
    expect(screen.queryByRole('button', { name: /新建盘点/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /开\s*始/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /取\s*消/ })).toBeNull();
    expect(screen.getByRole('button', { name: /详\s*情/ })).toBeInTheDocument();
  }, 180000);
});
