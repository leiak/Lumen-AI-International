/**
 * pages/Quotation/Quotation/List — RTL 测试（Iteration 4.22, T4）.
 *
 * 锁三件事：
 *   1. 列表渲染 quotationNo / 双轨状态 / 毛利；
 *   2. 从询价详情跳进来（`?inquiryId=5`）时抽屉自动打开并带上 inquiryId，提交走 createDraft；
 *   3. 没有 `quotation:create` 时不渲染新建入口。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, fireEvent } from '@testing-library/react';

vi.mock('@/services/quotation/quotation', () => ({
  quotationService: {
    list: vi.fn(),
    get: vi.fn(),
    createDraft: vi.fn(),
    submit: vi.fn(),
    approve: vi.fn(),
    reject: vi.fn(),
    send: vi.fn(),
    withdraw: vi.fn(),
  },
  default: {},
}));

import { quotationService } from '@/services/quotation/quotation';
import QuotationListPage from '@/pages/Quotation/Quotation/List';
import { renderPage } from '@/test/renderPage';

const draftRow = {
  id: 8,
  quotationNo: 'QT-2026-0001',
  inquiryId: 5,
  customerId: 7,
  quotationStatus: 'DRAFT',
  approvalStatus: 'DRAFT',
  totalAmount: 12000,
  currencyCode: 'USD',
  grossProfit: 2400,
  grossMarginPct: 20,
  validUntil: '2026-12-20T23:59:59',
};

describe('pages/Quotation/Quotation/List', () => {
  beforeEach(() => {
    vi.mocked(quotationService.list).mockReset();
    vi.mocked(quotationService.createDraft).mockReset();
  });

  it(
    '渲染 quotationNo / 状态中文 / 毛利率',
    async () => {
      vi.mocked(quotationService.list).mockResolvedValue([draftRow]);

      renderPage(<QuotationListPage />, ['quotation:view', 'quotation:create']);

      await waitFor(() => {
        expect(screen.getByText('QT-2026-0001')).toBeInTheDocument();
      });
      // DRAFT → 「草稿」，审批轨与状态轨同列展示
      expect(screen.getAllByText('草稿').length).toBeGreaterThanOrEqual(1);
      expect(screen.getByText('20.00%')).toBeInTheDocument();
    },
    30000,
  );

  it(
    '带 ?inquiryId=5 进入时抽屉自动打开，提交把 inquiryId 交给 createDraft',
    async () => {
      vi.mocked(quotationService.list).mockResolvedValue([]);
      vi.mocked(quotationService.createDraft).mockResolvedValue({
        id: 9,
        quotationNo: 'QT-2026-0009',
        quotationStatus: 'DRAFT',
      });

      renderPage(<QuotationListPage />, ['quotation:view', 'quotation:create'], {
        initialEntries: ['/quotation/quotations?inquiryId=5'],
      });

      // 抽屉已打开：能看到「标题」输入框
      const titleInput = await screen.findByLabelText('标题');
      fireEvent.change(titleInput, { target: { value: '上海-洛杉矶 40HC' } });
      fireEvent.click(await screen.findByText(/保\s*存/));

      await waitFor(() => {
        expect(quotationService.createDraft).toHaveBeenCalledTimes(1);
      });
      const payload = vi.mocked(quotationService.createDraft).mock.calls[0][0];
      expect(payload.inquiryId).toBe(5);
      expect(payload.title).toBe('上海-洛杉矶 40HC');
      expect(payload.currencyCode).toBe('CNY');
    },
    60000,
  );

  it(
    '没有 quotation:create 权限时不渲染新建入口',
    async () => {
      vi.mocked(quotationService.list).mockResolvedValue([draftRow]);

      renderPage(<QuotationListPage />, ['quotation:view']);

      await screen.findByText('QT-2026-0001');
      expect(screen.queryByText('新建报价')).toBeNull();
    },
    30000,
  );
});
