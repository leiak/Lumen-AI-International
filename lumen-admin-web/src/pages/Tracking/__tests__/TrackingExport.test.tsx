/**
 * pages/Tracking/* — 导出按钮测试（Iteration 4.34, T2）.
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/tracking/tracking', () => ({
  trackingService: {
    listEvents: vi.fn(),
    exportEvents: vi.fn(),
  },
  // 4.62：Tracking/List 手工入站弹窗引用该常量
  TRACKING_RAW_TYPE_OPTIONS: [],
  default: {},
}));

vi.mock('@/services/tracking/exception', () => ({
  exceptionService: {
    list: vi.fn(),
    create: vi.fn(),
    export: vi.fn(),
  },
  default: {},
}));

import { trackingService } from '@/services/tracking/tracking';
import { exceptionService } from '@/services/tracking/exception';
import TrackingListPage from '@/pages/Tracking/List';
import TrackingExceptionListPage from '@/pages/Tracking/Exception/List';
import { renderPage } from '@/test/renderPage';

const eventRow = {
  id: 1,
  eventNo: 'EVT-2026-0001',
  orderId: 11,
  pipelineStatus: 'PUBLISHED',
  eventTime: '2026-12-17T09:30:00',
};

const exceptionRow = {
  id: 2,
  exceptionNo: 'EXC-2026-0001',
  orderId: 11,
  exceptionType: 'DELAY',
  severity: 'HIGH',
  status: 'PROCESSING',
};

describe('pages/Tracking 导出', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(trackingService.listEvents).mockResolvedValue([eventRow] as never);
    vi.mocked(trackingService.exportEvents).mockResolvedValue(new Blob(['xlsx']));
    vi.mocked(exceptionService.list).mockResolvedValue([exceptionRow] as never);
    vi.mocked(exceptionService.export).mockResolvedValue(new Blob(['xlsx']));
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock'),
      revokeObjectURL: vi.fn(),
    });
  });

  it(
    'Tracking/List: 有 tracking:view 渲染导出按钮，点 PDF 调 exportEvents(pdf, query)',
    async () => {
      renderPage(<TrackingListPage />, ['tracking:view']);

      await waitFor(() => expect(screen.getByText('EVT-2026-0001')).toBeInTheDocument());
      fireEvent.click(screen.getByText('导出 PDF'));

      await waitFor(() => expect(trackingService.exportEvents).toHaveBeenCalledTimes(1));
      expect(trackingService.exportEvents).toHaveBeenCalledWith('pdf', expect.any(Object));
    },
    60000,
  );

  it(
    'Tracking/List: 无 tracking:view 不渲染导出按钮',
    async () => {
      renderPage(<TrackingListPage />, ['tracking:ingest']);

      await waitFor(() => expect(screen.getByText('EVT-2026-0001')).toBeInTheDocument());
      expect(screen.queryByText('导出 Excel')).toBeNull();
      expect(screen.queryByText('导出 PDF')).toBeNull();
    },
    60000,
  );

  it(
    'Exception/List: 有 exception:view 渲染导出按钮，点 Excel 调 export(xlsx, query)',
    async () => {
      renderPage(<TrackingExceptionListPage />, ['exception:view']);

      await waitFor(() => expect(screen.getByText('EXC-2026-0001')).toBeInTheDocument());
      expect(screen.getByText('导出 PDF')).toBeInTheDocument();
      fireEvent.click(screen.getByText('导出 Excel'));

      await waitFor(() => expect(exceptionService.export).toHaveBeenCalledTimes(1));
      expect(exceptionService.export).toHaveBeenCalledWith('xlsx', expect.any(Object));
    },
    60000,
  );

  it(
    'Exception/List: 无 exception:view 不渲染导出按钮',
    async () => {
      renderPage(<TrackingExceptionListPage />, ['exception:assign']);

      await waitFor(() => expect(screen.getByText('EXC-2026-0001')).toBeInTheDocument());
      expect(screen.queryByText('导出 Excel')).toBeNull();
      expect(screen.queryByText('导出 PDF')).toBeNull();
    },
    60000,
  );
});
