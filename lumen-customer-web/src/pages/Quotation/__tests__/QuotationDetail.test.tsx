/**
 * 4.60 — 客户门户报价详情页测试（自动已读 / 接受 / 拒绝）.
 */

import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalQuotationService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalQuotationService')>();
  return {
    ...actual,
    portalQuotationService: {
      getQuotation: vi.fn(),
      markViewed: vi.fn(),
      accept: vi.fn(),
      reject: vi.fn(),
    },
  };
});

import { portalQuotationService } from '../../../services/portalQuotationService';
import QuotationDetail from '../QuotationDetail';

const SENT = {
  id: 5,
  quotationNo: 'QT-2027-0001',
  quotationStatus: 'SENT',
  currencyCode: 'USD',
  subtotalAmount: 1300,
  discountAmount: 50,
  totalAmount: 1250,
  validUntil: '2027-01-10T00:00:00',
  inquiryId: 7,
  items: [
    {
      id: 1,
      feeType: 'OCEAN',
      feeName: '海运费',
      calcBasis: 'PER_CONTAINER',
      qty: 1,
      unitPrice: 1000,
      amount: 1000,
      currencyCode: 'USD',
      rateSource: 'BASE_RATE',
    },
  ],
};

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/quotations/5']}>
      <Routes>
        <Route path="/quotations/:id" element={<QuotationDetail />} />
        <Route path="/quotations" element={<div>quotation list</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Quotation/QuotationDetail', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(portalQuotationService.getQuotation).mockResolvedValue(SENT);
    vi.mocked(portalQuotationService.markViewed).mockResolvedValue({
      ...SENT,
      quotationStatus: 'VIEWED',
    });
    vi.mocked(portalQuotationService.accept).mockResolvedValue({
      ...SENT,
      quotationStatus: 'ACCEPTED',
    });
    vi.mocked(portalQuotationService.reject).mockResolvedValue({
      ...SENT,
      quotationStatus: 'REJECTED',
    });
  });

  it(
    'SENT 自动标记已读并展示详情与费用明细',
    async () => {
      renderPage();

      expect(await screen.findByText('QT-2027-0001')).toBeInTheDocument();
      expect(portalQuotationService.markViewed).toHaveBeenCalledWith(5);
      expect(await screen.findByText('已查看')).toBeInTheDocument();
      expect(screen.getByText('海运费')).toBeInTheDocument();
      expect(screen.getByText('1250')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: '接受报价' })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: '拒绝报价' })).toBeInTheDocument();
    },
    60000,
  );

  it(
    '接受报价调用 accept 并重新加载为已接受，动作按钮消失',
    async () => {
      vi.mocked(portalQuotationService.accept).mockImplementation(async () => {
        vi.mocked(portalQuotationService.getQuotation).mockResolvedValue({
          ...SENT,
          quotationStatus: 'ACCEPTED',
        });
        return { ...SENT, quotationStatus: 'ACCEPTED' };
      });
      renderPage();
      await screen.findByText('QT-2027-0001');
      expect(await screen.findByText('已查看')).toBeInTheDocument();

      fireEvent.click(screen.getByRole('button', { name: '接受报价' }));

      await waitFor(() => expect(portalQuotationService.accept).toHaveBeenCalledWith(5));
      expect(await screen.findByText('已接受')).toBeInTheDocument();
      await waitFor(() =>
        expect(screen.queryByRole('button', { name: '接受报价' })).not.toBeInTheDocument(),
      );
    },
    60000,
  );

  it(
    '拒绝报价弹窗必填原因，确定后调用 reject',
    async () => {
      renderPage();
      await screen.findByText('QT-2027-0001');

      fireEvent.click(screen.getByRole('button', { name: '拒绝报价' }));
      fireEvent.change(await screen.findByPlaceholderText('请填写拒绝原因'), {
        target: { value: '价格过高' },
      });
      fireEvent.click(screen.getByRole('button', { name: '确定拒绝' }));

      await waitFor(() =>
        expect(portalQuotationService.reject).toHaveBeenCalledWith(5, '价格过高'),
      );
    },
    60000,
  );
});
