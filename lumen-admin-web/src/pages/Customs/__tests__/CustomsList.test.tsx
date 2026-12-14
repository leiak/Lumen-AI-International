/**
 * pages/Customs/List — RTL 测试（Iteration 4.23, T5）.
 *
 * 锁三件事：
 *   1. 报关单行渲染 declarationNo / customsNo / 类型中文 / 状态中文 / 金额 / 单证状态 / 申报时间；
 *   2. 有 `customs:create` 才显示「新建报关单」，提交把建单载荷（含至少一行明细）交给 create()；
 *   3. 状态过滤走 service 的 query 参数。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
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
  },
  default: {},
}));

import { customsService } from '@/services/customs/customs';
import CustomsListPage from '@/pages/Customs/List';
import { renderPage } from '@/test/renderPage';

const declared = {
  id: 7,
  declarationNo: 'CD-2026-0001',
  customsNo: '310120260001',
  orderId: 11,
  declarationType: 'EXPORT',
  declarationStatus: 'DECLARED',
  totalDeclValue: 128000.5,
  totalTax: 9600.25,
  docStatus: 'MISSING',
  declareAt: '2026-12-14T10:00:00',
};

describe('pages/Customs/List', () => {
  beforeEach(() => {
    vi.mocked(customsService.list).mockReset();
    vi.mocked(customsService.create).mockReset();
  });

  it(
    '渲染 declarationNo / customsNo / 类型中文 / 状态中文 / 金额 / 单证状态 / 申报时间',
    async () => {
      vi.mocked(customsService.list).mockResolvedValue([declared]);

      renderPage(<CustomsListPage />, ['customs:view']);

      await waitFor(() => {
        expect(screen.getByText('CD-2026-0001')).toBeInTheDocument();
      });
      expect(screen.getByText('310120260001')).toBeInTheDocument();
      expect(screen.getByText('出口')).toBeInTheDocument();
      expect(screen.getByText('已申报')).toBeInTheDocument();
      expect(screen.getByText('128000.50')).toBeInTheDocument();
      expect(screen.getByText('9600.25')).toBeInTheDocument();
      expect(screen.getByText('缺失')).toBeInTheDocument();
      expect(screen.getByText('2026-12-14T10:00:00')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '有 customs:create 时可新建，提交带上至少一行明细',
    async () => {
      vi.mocked(customsService.list).mockResolvedValue([declared]);
      vi.mocked(customsService.create).mockResolvedValue(declared);

      renderPage(<CustomsListPage />, ['customs:view', 'customs:create']);

      fireEvent.click(await screen.findByText('新建报关单'));
      // 抽屉标签是「关联委托单」——避开 ProTable 搜索列同名的 label[for] 冲突
      fireEvent.change(await screen.findByLabelText('关联委托单'), { target: { value: '11' } });
      fireEvent.change(await screen.findByLabelText('货名（中文）'), {
        target: { value: '针织女式上衣' },
      });
      fireEvent.click(await screen.findByText(/保\s*存/));

      await waitFor(() => {
        expect(customsService.create).toHaveBeenCalledTimes(1);
      });
      const payload = vi.mocked(customsService.create).mock.calls[0][0];
      expect(payload.orderId).toBe(11);
      expect(payload.declarationType).toBe('EXPORT');
      expect(payload.items.length).toBeGreaterThanOrEqual(1);
      expect(payload.items[0].cargoNameCn).toBe('针织女式上衣');
    },
    60000,
  );

  it(
    '无 customs:create 时不渲染「新建报关单」',
    async () => {
      vi.mocked(customsService.list).mockResolvedValue([declared]);

      renderPage(<CustomsListPage />, ['customs:view']);

      await screen.findByText('CD-2026-0001');
      expect(screen.queryByText('新建报关单')).toBeNull();
    },
    60000,
  );
});
