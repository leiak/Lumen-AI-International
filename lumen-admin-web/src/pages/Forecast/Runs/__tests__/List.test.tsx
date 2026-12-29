/**
 * pages/Forecast/Runs/List — RTL 测试（Iteration 4.55）.
 *
 * 锁：列表渲染 + 状态标签；新建预测弹窗载荷；详情抽屉（区间/预警 Tag）；
 * 执行仅 PENDING 且受权限、校准仅 COMPLETED 且受权限；无写权限隐藏写操作。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor, within } from '@testing-library/react';

vi.mock('@/services/forecast/forecast', () => ({
  forecastRunService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    execute: vi.fn(),
    recalibrate: vi.fn(),
  },
  FORECAST_PERMS: {
    list: 'forecast:run:list',
    view: 'forecast:run:view',
    create: 'forecast:run:create',
    execute: 'forecast:run:execute',
    recalibrate: 'forecast:run:recalibrate',
  },
  default: {},
}));

import { forecastRunService } from '@/services/forecast/forecast';
import ForecastRunListPage from '@/pages/Forecast/Runs/List';
import { renderPage } from '@/test/renderPage';

const runRow = (over: Record<string, unknown> = {}) => ({
  id: 700,
  runNo: 'FC20261229-0001',
  forecastType: 'VOLUME',
  dimensionType: 'GLOBAL',
  dimensionKey: null,
  granularity: 'MONTH',
  lookbackPeriods: 3,
  horizonPeriods: 2,
  confidencePct: 90,
  alertThreshold: 150,
  asOfDate: '2027-01-15',
  status: 'PENDING',
  remark: '月度预测',
  ...over,
});

const itemRow = (over: Record<string, unknown> = {}) => ({
  id: 9001,
  runId: 700,
  periodIndex: 1,
  periodStart: '2027-01-01',
  periodEnd: '2027-01-31',
  forecastQty: 200,
  lowerBound: 65.6863,
  upperBound: 334.3137,
  actualQty: null,
  absError: null,
  alertFlag: false,
  ...over,
});

const ALL_PERMS = [
  'forecast:run:list',
  'forecast:run:view',
  'forecast:run:create',
  'forecast:run:execute',
  'forecast:run:recalibrate',
];

describe('pages/Forecast/Runs/List', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(forecastRunService.list).mockResolvedValue({
      records: [runRow()],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    } as never);
  });

  it('renders forecast run rows with dimension, status and threshold', async () => {
    renderPage(<ForecastRunListPage />, ALL_PERMS);
    expect(await screen.findByText('FC20261229-0001')).toBeInTheDocument();
    expect(screen.getByText('待执行')).toBeInTheDocument();
    expect(screen.getAllByText('全量').length).toBeGreaterThan(0);
    expect(screen.getByText('月度预测')).toBeInTheDocument();
  }, 60000);

  it('creates a run from the modal with defaults and parsed threshold/date', async () => {
    vi.mocked(forecastRunService.create).mockResolvedValue(runRow() as never);
    renderPage(<ForecastRunListPage />, ALL_PERMS);
    await screen.findByText('FC20261229-0001');

    fireEvent.click(screen.getByRole('button', { name: /新建预测/ }));
    fireEvent.change(await screen.findByLabelText('预警阈值(kg)'), {
      target: { value: '150' },
    });
    fireEvent.change(screen.getByLabelText('基准日'), {
      target: { value: '2027-01-15' },
    });
    fireEvent.click(screen.getByRole('button', { name: /保\s*存/ }));

    await waitFor(() => {
      expect(forecastRunService.create).toHaveBeenCalledWith({
        dimensionType: 'GLOBAL',
        granularity: 'MONTH',
        lookbackPeriods: 3,
        horizonPeriods: 3,
        confidencePct: 90,
        alertThreshold: 150,
        asOfDate: '2027-01-15',
      });
    });
  }, 60000);

  it('opens detail drawer with forecast items, interval and alert tag', async () => {
    vi.mocked(forecastRunService.get).mockResolvedValue({
      ...runRow({ status: 'COMPLETED' }),
      items: [
        itemRow(),
        itemRow({
          id: 9002,
          periodIndex: 2,
          periodStart: '2027-02-01',
          periodEnd: '2027-02-28',
          forecastQty: 234.3137,
          lowerBound: 120.5,
          upperBound: 400.25,
          alertFlag: true,
        }),
      ],
    } as never);
    renderPage(<ForecastRunListPage />, ALL_PERMS);
    await screen.findByText('FC20261229-0001');

    fireEvent.click(screen.getByRole('button', { name: /详\s*情/ }));
    await waitFor(() => expect(forecastRunService.get).toHaveBeenCalledWith(700));
    const dialog = within(await screen.findByRole('dialog'));
    await dialog.findByText('2027-01-01 ~ 2027-01-31');
    expect(dialog.getByText('65.6863 ~ 334.3137')).toBeInTheDocument();
    expect(dialog.getByText('预警')).toBeInTheDocument();
  }, 60000);

  it('executes a PENDING run', async () => {
    vi.mocked(forecastRunService.execute).mockResolvedValue(
      runRow({ status: 'COMPLETED' }) as never,
    );
    renderPage(<ForecastRunListPage />, ALL_PERMS);
    await screen.findByText('FC20261229-0001');

    expect(screen.queryByRole('button', { name: /校\s*准/ })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: /执\s*行/ }));
    await waitFor(() => expect(forecastRunService.execute).toHaveBeenCalledWith(700));
  }, 60000);

  it('recalibrates a COMPLETED run and hides execute', async () => {
    vi.mocked(forecastRunService.list).mockResolvedValue({
      records: [runRow({ id: 701, runNo: 'FC20261229-0002', status: 'COMPLETED' })],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    } as never);
    vi.mocked(forecastRunService.recalibrate).mockResolvedValue(
      runRow({ id: 701, runNo: 'FC20261229-0002', status: 'RECALIBRATED' }) as never,
    );
    renderPage(<ForecastRunListPage />, ALL_PERMS);
    await screen.findByText('FC20261229-0002');

    expect(screen.queryByRole('button', { name: /执\s*行/ })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: /校\s*准/ }));
    await waitFor(() => expect(forecastRunService.recalibrate).toHaveBeenCalledWith(701));
  }, 60000);

  it('hides write actions without write permissions', async () => {
    renderPage(<ForecastRunListPage />, ['forecast:run:list']);
    await screen.findByText('FC20261229-0001');

    expect(screen.queryByRole('button', { name: /新建预测/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /执\s*行/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /校\s*准/ })).toBeNull();
    expect(screen.getByRole('button', { name: /详\s*情/ })).toBeInTheDocument();
  }, 60000);
});
