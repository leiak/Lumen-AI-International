/**
 * pages/Quotation/Inquiry/List — RTL 测试（Iteration 4.22, T3）.
 *
 * 锁三件事：
 *   1. 列表渲染出后端返回的询价行（编号 + 状态中文 + 起运/目的港）；
 *   2. 「新建询价」抽屉把主表 + 货物明细行一起交给 create()；
 *   3. 没有 `inquiry:create` 时不渲染新建入口。
 *
 * 环境事实（4.21 已踩）：antd 给两字中文按钮自动插空格 → 按钮名用正则；
 * ProTable 窄容器下操作列进隐藏容器 → 表格内动作用 getByText。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, fireEvent } from '@testing-library/react';

vi.mock('@/services/quotation/inquiry', () => ({
  inquiryService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    assign: vi.fn(),
    accept: vi.fn(),
    forward: vi.fn(),
    withdraw: vi.fn(),
  },
  default: {},
}));

import { inquiryService } from '@/services/quotation/inquiry';
import InquiryListPage from '@/pages/Quotation/Inquiry/List';
import { renderPage } from '@/test/renderPage';

const pendingRow = {
  id: 5,
  inquiryNo: 'INQ-2026-0001',
  inquiryStatus: 'PENDING_ASSIGN',
  customerId: 7,
  originPort: 'SHA',
  destPort: 'LAX',
  etd: '2026-12-25',
  urgentFlag: true,
  slaDueAt: '2026-12-13T18:00:00',
};

describe('pages/Quotation/Inquiry/List', () => {
  beforeEach(() => {
    vi.mocked(inquiryService.list).mockReset();
    vi.mocked(inquiryService.create).mockReset();
  });

  it(
    '渲染出 inquiryNo / 状态中文 / 起运-目的港',
    async () => {
      vi.mocked(inquiryService.list).mockResolvedValue([pendingRow]);

      renderPage(<InquiryListPage />, ['inquiry:view', 'inquiry:create']);

      await waitFor(() => {
        expect(screen.getByText('INQ-2026-0001')).toBeInTheDocument();
      });
      // 状态枚举 PENDING_ASSIGN → 中文「待分配」，不能透出英文
      expect(screen.getByText('待分配')).toBeInTheDocument();
      expect(screen.getByText('SHA → LAX')).toBeInTheDocument();
    },
    30000,
  );

  it(
    '新建询价抽屉把主表 + 货物明细交给 create()',
    async () => {
      vi.mocked(inquiryService.list).mockResolvedValue([]);
      vi.mocked(inquiryService.create).mockResolvedValue({
        id: 9,
        inquiryNo: 'INQ-2026-0009',
        inquiryStatus: 'PENDING_ASSIGN',
      });

      renderPage(<InquiryListPage />, ['inquiry:view', 'inquiry:create']);

      fireEvent.click(await screen.findByText('新建询价'));

      fireEvent.change(await screen.findByLabelText('起运港'), { target: { value: 'SHA' } });
      fireEvent.change(screen.getByLabelText('目的港'), { target: { value: 'LAX' } });
      fireEvent.change(screen.getByLabelText('客户'), { target: { value: '7' } });
      fireEvent.change(screen.getByLabelText('品名'), { target: { value: '服装' } });
      fireEvent.click(await screen.findByText(/保\s*存/));

      await waitFor(() => {
        expect(inquiryService.create).toHaveBeenCalledTimes(1);
      });
      const payload = vi.mocked(inquiryService.create).mock.calls[0][0];
      expect(payload.customerId).toBe(7);
      expect(payload.originPort).toBe('SHA');
      expect(payload.destPort).toBe('LAX');
      expect(payload.cargo?.[0]?.cargoNameCn).toBe('服装');
    },
    60000,
  );

  it(
    '没有 inquiry:create 权限时不渲染新建入口',
    async () => {
      vi.mocked(inquiryService.list).mockResolvedValue([pendingRow]);

      renderPage(<InquiryListPage />, ['inquiry:view']);

      await screen.findByText('INQ-2026-0001');
      expect(screen.queryByText('新建询价')).toBeNull();
    },
    30000,
  );
});
