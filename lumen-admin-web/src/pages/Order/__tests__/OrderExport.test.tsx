/**
 * pages/Order/List — 导出按钮测试（Iteration 4.29, T3）.
 *
 * 锁三件事：
 *   1. 有 `order:view` 渲染「导出 Excel」「导出 PDF」；
 *   2. 点击按当前筛选调 orderService.export() 并触发下载；
 *   3. 无 `order:view` 不渲染导出按钮。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/order/orderService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/services/order/orderService')>();
  return {
    ...actual,
    orderService: {
      page: vi.fn(),
      get: vi.fn(),
      create: vi.fn(),
      update: vi.fn(),
      export: vi.fn(),
    },
  };
});

import { orderService } from '@/services/order/orderService';
import OrderList from '@/pages/Order/List';
import { renderPage } from '@/test/renderPage';

const row = {
  id: 1,
  orderNo: 'DO-2026-0001',
  orderStatus: 'CONFIRMED',
  businessType: 'OCEAN_FCL',
  customerId: 7,
};

describe('pages/Order/List 导出', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(orderService.page).mockResolvedValue({
      records: [row], total: 1, pageNum: 1, pageSize: 20,
    } as never);
    vi.mocked(orderService.export).mockResolvedValue(new Blob(['xlsx']));
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock'),
      revokeObjectURL: vi.fn(),
    });
  });

  it(
    '有 order:view 渲染两个导出按钮',
    async () => {
      renderPage(<OrderList />, ['order:view']);

      await waitFor(() => expect(screen.getByText('DO-2026-0001')).toBeInTheDocument());
      expect(screen.getByText('导出 Excel')).toBeInTheDocument();
      expect(screen.getByText('导出 PDF')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '点「导出 PDF」按当前筛选调 export(pdf, query)',
    async () => {
      renderPage(<OrderList />, ['order:view']);

      await waitFor(() => expect(screen.getByText('DO-2026-0001')).toBeInTheDocument());
      fireEvent.click(screen.getByText('导出 PDF'));

      await waitFor(() => expect(orderService.export).toHaveBeenCalledTimes(1));
      expect(orderService.export).toHaveBeenCalledWith('pdf', expect.any(Object));
    },
    60000,
  );

  it(
    '无 order:view 不渲染导出按钮',
    async () => {
      renderPage(<OrderList />, ['order:create']);

      await waitFor(() => expect(screen.getByText('DO-2026-0001')).toBeInTheDocument());
      expect(screen.queryByText('导出 Excel')).toBeNull();
      expect(screen.queryByText('导出 PDF')).toBeNull();
    },
    60000,
  );
});
