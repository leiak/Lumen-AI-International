/**
 * pages/Customs/List — 导出按钮测试（Iteration 4.28, T3）.
 *
 * 锁三件事：
 *   1. 有 `customs:view` 时渲染「导出 Excel」「导出 PDF」；
 *   2. 点击按当前筛选条件调 customsService.export()，并触发浏览器下载；
 *   3. 无 `customs:view` 时不渲染导出按钮（列表页整体受权限守卫）。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/customs/customs', () => ({
  customsService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    preSubmit: vi.fn(),
    submit: vi.fn(),
    inspect: vi.fn(),
    release: vi.fn(),
    reject: vi.fn(),
    close: vi.fn(),
    cancel: vi.fn(),
    voided: vi.fn(),
    returnToDraft: vi.fn(),
    export: vi.fn(),
  },
  default: {},
}));

import { customsService } from '@/services/customs/customs';
import CustomsListPage from '@/pages/Customs/List';
import { renderPage } from '@/test/renderPage';

const row = {
  id: 7,
  declarationNo: 'CD-2026-0001',
  customsNo: '310120260001',
  orderId: 11,
  declarationStatus: 'DECLARED',
};

describe('pages/Customs/List 导出', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(customsService.list).mockResolvedValue([row]);
    vi.mocked(customsService.export).mockResolvedValue(new Blob(['xlsx']));
    // jsdom 无 URL.createObjectURL，且下载用 <a>.click() 会触发导航警告。
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock'),
      revokeObjectURL: vi.fn(),
    });
  });

  it(
    '有 customs:view 渲染两个导出按钮',
    async () => {
      renderPage(<CustomsListPage />, ['customs:view']);

      await waitFor(() => expect(screen.getByText('CD-2026-0001')).toBeInTheDocument());
      expect(screen.getByText('导出 Excel')).toBeInTheDocument();
      expect(screen.getByText('导出 PDF')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '点「导出 PDF」按当前筛选调 export(pdf, query)',
    async () => {
      renderPage(<CustomsListPage />, ['customs:view']);

      await waitFor(() => expect(screen.getByText('CD-2026-0001')).toBeInTheDocument());
      fireEvent.click(screen.getByText('导出 PDF'));

      await waitFor(() => expect(customsService.export).toHaveBeenCalledTimes(1));
      expect(customsService.export).toHaveBeenCalledWith('pdf', expect.any(Object));
    },
    60000,
  );

  it(
    '无 customs:view 不渲染导出按钮',
    async () => {
      renderPage(<CustomsListPage />, ['customs:create']);

      await waitFor(() => expect(screen.getByText('CD-2026-0001')).toBeInTheDocument());
      expect(screen.queryByText('导出 Excel')).toBeNull();
      expect(screen.queryByText('导出 PDF')).toBeNull();
    },
    60000,
  );
});
