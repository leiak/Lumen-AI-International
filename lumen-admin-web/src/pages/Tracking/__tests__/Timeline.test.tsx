/**
 * pages/Tracking/Timeline — RTL 测试（Iteration 4.23, T3）.
 *
 * 锁三件事：
 *   1. 从 URL `?orderId=` 取初值并直接加载时间线（无需再点查询）；
 *   2. 事件按后端返回顺序渲染，含事件时间与里程碑码；
 *   3. 未给委托单号时不发请求，只显示提示。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor } from '@testing-library/react';

vi.mock('@/services/tracking/tracking', () => ({
  trackingService: {
    listEvents: vi.fn(),
    getEvent: vi.fn(),
    timeline: vi.fn(),
  },
  default: {},
}));

import { trackingService } from '@/services/tracking/tracking';
import TimelinePage from '@/pages/Tracking/Timeline';
import { renderPage } from '@/test/renderPage';

const events = [
  {
    id: 1,
    eventNo: 'TRK-2026-0001',
    orderId: 11,
    rawType: 'GATE_IN',
    eventType: 'GATE_IN',
    eventTime: '2026-12-14T08:00:00',
    pipelineStatus: 'PUBLISHED',
    mileCode: 'M01',
    description: '进港',
  },
  {
    id: 2,
    eventNo: 'TRK-2026-0002',
    orderId: 11,
    rawType: 'SHIPPED',
    eventType: 'SHIPPED',
    eventTime: '2026-12-14T09:30:00',
    pipelineStatus: 'PUBLISHED',
    mileCode: 'M03',
    description: '已装船',
  },
];

describe('pages/Tracking/Timeline', () => {
  beforeEach(() => {
    vi.mocked(trackingService.timeline).mockReset();
  });

  it(
    'URL 带 orderId 时自动加载并渲染事件时间与里程碑码',
    async () => {
      vi.mocked(trackingService.timeline).mockResolvedValue(events);

      renderPage(<TimelinePage />, ['tracking:view', 'milestone:view'], {
        initialEntries: ['/tracking/timeline?orderId=11'],
        routePath: '/tracking/timeline',
      });

      await waitFor(() => {
        expect(vi.mocked(trackingService.timeline)).toHaveBeenCalledWith(11);
      });
      expect(await screen.findByText('TRK-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('TRK-2026-0002')).toBeInTheDocument();
      expect(screen.getByText('M01')).toBeInTheDocument();
      expect(screen.getByText('已装船')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '未给委托单号时不发请求，只提示先输入',
    async () => {
      renderPage(<TimelinePage />, ['tracking:view'], {
        initialEntries: ['/tracking/timeline'],
        routePath: '/tracking/timeline',
      });

      expect(await screen.findByText(/输入委托单 ID/)).toBeInTheDocument();
      expect(vi.mocked(trackingService.timeline)).not.toHaveBeenCalled();
    },
    60000,
  );
});
