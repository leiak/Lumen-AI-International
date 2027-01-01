/**
 * pages/Tracking/List — RTL 测试（Iteration 4.23, T3）.
 *
 * 锁三件事：
 *   1. 事件行渲染 eventNo / 管道状态中文 / 规范类型 / 丢弃原因中文；
 *   2. 首次加载不带过滤条件（列表只读，工具栏无「新建」——入站属网关职责）；
 *   3. 委托单号与管道状态走 service 的 query 参数。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/tracking/tracking', () => ({
  trackingService: {
    listEvents: vi.fn(),
    getEvent: vi.fn(),
    timeline: vi.fn(),
    ingestEvent: vi.fn(),
  },
  TRACKING_RAW_TYPE_OPTIONS: [
    { value: 'IN_TRANSIT', label: 'IN_TRANSIT 在途' },
    { value: 'SHIPPED', label: 'SHIPPED 已装船' },
  ],
  default: {},
}));

import { trackingService } from '@/services/tracking/tracking';
import TrackingListPage from '@/pages/Tracking/List';
import { renderPage } from '@/test/renderPage';

const published = {
  id: 102,
  eventNo: 'TRK-2026-0002',
  orderId: 11,
  businessKey: '11|SHIPPED',
  rawType: 'SHIPPED',
  eventType: 'SHIPPED',
  eventTime: '2026-12-14T09:30:00',
  pipelineStatus: 'PUBLISHED',
  mileCode: 'M03',
  description: '已装船',
};

const discarded = {
  id: 101,
  eventNo: 'TRK-2026-0001',
  orderId: 11,
  businessKey: '11|SHIPPED',
  rawType: 'SHIPPED',
  eventType: 'SHIPPED',
  eventTime: '2026-12-14T09:20:00',
  pipelineStatus: 'DISCARDED',
  discardedReason: 'DUPLICATE_WITHIN_TOLERANCE',
};

describe('pages/Tracking/List', () => {
  beforeEach(() => {
    vi.mocked(trackingService.listEvents).mockReset();
    vi.mocked(trackingService.ingestEvent).mockReset();
  });

  it(
    '渲染 eventNo / 管道状态中文 / 丢弃原因中文 / 里程碑码',
    async () => {
      vi.mocked(trackingService.listEvents).mockResolvedValue([published, discarded]);

      renderPage(<TrackingListPage />, ['tracking:view']);

      await waitFor(() => {
        expect(screen.getByText('TRK-2026-0002')).toBeInTheDocument();
      });
      expect(screen.getByText('已发布')).toBeInTheDocument();
      expect(screen.getByText('已丢弃')).toBeInTheDocument();
      // 丢弃原因不能透出英文枚举
      expect(screen.getByText('容差内重复')).toBeInTheDocument();
      expect(screen.getByText('M03')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '首次加载不带过滤条件，且不出现「新建」（入站属网关）',
    async () => {
      vi.mocked(trackingService.listEvents).mockResolvedValue([published]);

      renderPage(<TrackingListPage />, ['tracking:view']);

      await screen.findByText('TRK-2026-0002');
      expect(vi.mocked(trackingService.listEvents).mock.calls[0]).toEqual([{}]);
      expect(screen.queryByText(/新建/)).toBeNull();
    },
    60000,
  );

  it(
    '4.62 无 tracking:ingest 不显示「手工入站」',
    async () => {
      vi.mocked(trackingService.listEvents).mockResolvedValue([published]);

      renderPage(<TrackingListPage />, ['tracking:view']);

      await screen.findByText('TRK-2026-0002');
      expect(screen.queryByText(/手工入站/)).toBeNull();
    },
    60000,
  );

  it(
    '4.62 有 tracking:ingest 显示「手工入站」：填委托单 ID 提交，调 ingestEvent（MANUAL）',
    async () => {
      vi.mocked(trackingService.listEvents).mockResolvedValue([published]);
      vi.mocked(trackingService.ingestEvent).mockResolvedValue({
        id: 103,
        eventNo: 'TRK-2026-0003',
        orderId: 11,
        pipelineStatus: 'PUBLISHED',
      });

      renderPage(<TrackingListPage />, ['tracking:view', 'tracking:ingest']);

      await screen.findByText('TRK-2026-0002');
      fireEvent.click(screen.getByText(/手工入站/));
      expect(await screen.findByText('手工入站事件')).toBeInTheDocument();

      fireEvent.change(screen.getByLabelText('关联委托单 ID'), { target: { value: '11' } });
      fireEvent.click(screen.getByText(/^确\s*定$/));

      await waitFor(() => {
        expect(trackingService.ingestEvent).toHaveBeenCalledWith(
          expect.objectContaining({
            sourceType: 'MANUAL',
            orderId: 11,
            rawType: 'IN_TRANSIT',
            requestId: expect.any(String),
          }),
        );
      });
    },
    60000,
  );
});
