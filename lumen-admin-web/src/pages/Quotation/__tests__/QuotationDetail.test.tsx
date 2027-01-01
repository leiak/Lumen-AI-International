/**
 * pages/Quotation/Quotation/Detail — RTL 测试（Iteration 4.22, T4）.
 *
 * 锁四件事：
 *   1. 详情渲染编号 / 双轨状态 / 金额 / 费用行；
 *   2. DRAFT 点「提交」调 submit；
 *   3. PENDING_APPROVAL 点「驳回」把原因交给 reject()；
 *   4. APPROVED 点「发送」调 send（锁价锁汇率）。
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
    compute: vi.fn(),
    updateItems: vi.fn(),
  },
  default: {},
}));

import { quotationService } from '@/services/quotation/quotation';
import QuotationDetailPage from '@/pages/Quotation/Quotation/Detail';
import { renderPage } from '@/test/renderPage';

const base = {
  id: 8,
  quotationNo: 'QT-2026-0001',
  inquiryId: 5,
  customerId: 7,
  approvalStatus: 'DRAFT',
  subtotalAmount: 12800,
  discountAmount: 800,
  totalAmount: 12000,
  costTotal: 9600,
  grossProfit: 2400,
  grossMarginPct: 20,
  currencyCode: 'USD',
  validUntil: '2026-12-20T23:59:59',
  items: [
    {
      id: 1,
      feeType: 'OCEAN_FREIGHT',
      feeName: '海运费',
      calcBasis: 'PER_CONTAINER',
      qty: 1,
      unitPrice: 12800,
      amount: 12800,
      costAmount: 9600,
      currencyCode: 'USD',
    },
  ],
};

const renderDetail = (perms: string[]) =>
  renderPage(<QuotationDetailPage />, perms, {
    initialEntries: ['/quotation/quotations/8'],
    routePath: '/quotation/quotations/:id',
  });

describe('pages/Quotation/Quotation/Detail', () => {
  beforeEach(() => {
    vi.mocked(quotationService.get).mockReset();
    vi.mocked(quotationService.submit).mockReset();
    vi.mocked(quotationService.reject).mockReset();
    vi.mocked(quotationService.send).mockReset();
    vi.mocked(quotationService.updateItems).mockReset();
  });

  it(
    '渲染编号 / 状态 / 金额 / 费用行',
    async () => {
      vi.mocked(quotationService.get).mockResolvedValue({ ...base, quotationStatus: 'DRAFT' });

      renderDetail(['quotation:view']);

      await waitFor(() => {
        expect(screen.getByText('QT-2026-0001')).toBeInTheDocument();
      });
      expect(screen.getAllByText('草稿').length).toBeGreaterThanOrEqual(1);
      expect(screen.getByText('12000.00')).toBeInTheDocument();
      expect(screen.getByText('海运费')).toBeInTheDocument();
      expect(screen.getByText('20.00%')).toBeInTheDocument();
    },
    30000,
  );

  it(
    'DRAFT 点「提交」调 submit(id)',
    async () => {
      vi.mocked(quotationService.get).mockResolvedValue({ ...base, quotationStatus: 'DRAFT' });
      vi.mocked(quotationService.submit).mockResolvedValue({
        ...base,
        quotationStatus: 'PENDING_APPROVAL',
        approvalStatus: 'PENDING_APPROVAL',
      });

      renderDetail(['quotation:view', 'quotation:submit']);

      fireEvent.click(await screen.findByText(/^提\s*交$/));

      await waitFor(() => {
        expect(quotationService.submit).toHaveBeenCalledWith(8);
      });
    },
    60000,
  );

  it(
    'PENDING_APPROVAL 点「驳回」把原因交给 reject()',
    async () => {
      vi.mocked(quotationService.get).mockResolvedValue({
        ...base,
        quotationStatus: 'PENDING_APPROVAL',
        approvalStatus: 'PENDING_APPROVAL',
      });
      vi.mocked(quotationService.reject).mockResolvedValue({
        ...base,
        quotationStatus: 'APPROVAL_REJECTED',
        approvalStatus: 'APPROVAL_REJECTED',
      });

      renderDetail(['quotation:view', 'quotation:reject']);

      fireEvent.click(await screen.findByText(/驳\s*回/));
      fireEvent.change(await screen.findByLabelText('驳回原因'), {
        target: { value: '毛利率低于红线' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(quotationService.reject).toHaveBeenCalledWith(8, '毛利率低于红线');
      });
    },
    60000,
  );

  it(
    'APPROVED 点「发送」调 send(id)',
    async () => {
      vi.mocked(quotationService.get).mockResolvedValue({
        ...base,
        quotationStatus: 'APPROVED',
        approvalStatus: 'APPROVED',
      });
      vi.mocked(quotationService.send).mockResolvedValue({
        ...base,
        quotationStatus: 'SENT',
        priceLockedAt: '2026-12-13T10:00:00',
      });

      renderDetail(['quotation:view', 'quotation:send']);

      fireEvent.click(await screen.findByText(/^发\s*送$/));

      await waitFor(() => {
        expect(quotationService.send).toHaveBeenCalledWith(8);
      });
    },
    60000,
  );

  it(
    '4.62 DRAFT 点「编辑费用行」改折扣并保存，调 updateItems(id, payload)',
    async () => {
      vi.mocked(quotationService.get).mockResolvedValue({ ...base, quotationStatus: 'DRAFT' });
      vi.mocked(quotationService.updateItems).mockResolvedValue({
        ...base,
        quotationStatus: 'DRAFT',
        discountAmount: 500,
      });

      renderDetail(['quotation:view', 'quotation:create']);

      fireEvent.click(await screen.findByText(/编辑费用行/));
      expect(await screen.findByText('费用行编辑')).toBeInTheDocument();

      fireEvent.change(screen.getByLabelText('折扣金额'), { target: { value: '500' } });
      fireEvent.click(screen.getByText(/保\s*存\s*费\s*用\s*行/));

      await waitFor(() => {
        expect(quotationService.updateItems).toHaveBeenCalledWith(
          8,
          expect.objectContaining({
            discountAmount: 500,
            items: expect.arrayContaining([
              expect.objectContaining({
                feeType: 'OCEAN_FREIGHT',
                feeName: '海运费',
                qty: 1,
                unitPrice: 12800,
              }),
            ]),
          }),
        );
      });
    },
    60000,
  );
});
