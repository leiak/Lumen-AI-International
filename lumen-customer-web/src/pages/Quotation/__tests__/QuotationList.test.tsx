/**
 * 4.60 — 客户门户「我的报价」列表页测试.
 */

import { render, screen, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalQuotationService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalQuotationService')>();
  return {
    ...actual,
    portalQuotationService: {
      listInquiries: vi.fn(),
      listQuotations: vi.fn(),
    },
  };
});

import { portalQuotationService } from '../../../services/portalQuotationService';
import QuotationList from '../QuotationList';

const QUOTATIONS = [
  {
    id: 5,
    quotationNo: 'QT-2027-0001',
    quotationStatus: 'SENT',
    totalAmount: 1250,
    currencyCode: 'USD',
    validUntil: '2027-01-10T00:00:00',
  },
];
const INQUIRIES = [
  {
    id: 7,
    inquiryNo: 'INQ-2027-0001',
    inquiryStatus: 'QUOTED',
    originPort: 'SHA',
    destPort: 'LAX',
    etd: '2027-01-20',
    cargoReadyDate: '2027-01-15',
    urgentFlag: true,
  },
];

function renderPage(path = '/quotations') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/quotations" element={<QuotationList />} />
        <Route path="/quotations/:id" element={<div>quotation detail</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Quotation/QuotationList', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(portalQuotationService.listQuotations).mockResolvedValue(QUOTATIONS);
    vi.mocked(portalQuotationService.listInquiries).mockResolvedValue(INQUIRIES);
  });

  it(
    '渲染我的报价与我的询价两张表',
    async () => {
      renderPage();

      expect(await screen.findByText('QT-2027-0001')).toBeInTheDocument();
      expect(screen.getByText('已发送')).toBeInTheDocument();
      expect(screen.getByText('INQ-2027-0001')).toBeInTheDocument();
      expect(screen.getByText('已报价')).toBeInTheDocument();
      expect(screen.getByText('SHA')).toBeInTheDocument();
      expect(screen.getByText('加急')).toBeInTheDocument();
      expect(portalQuotationService.listQuotations).toHaveBeenCalledTimes(1);
      expect(portalQuotationService.listInquiries).toHaveBeenCalledTimes(1);
    },
    60000,
  );

  it(
    '点「详情」跳 /quotations/:id',
    async () => {
      renderPage();

      await screen.findByText('QT-2027-0001');
      fireEvent.click(screen.getByRole('button', { name: '详情' }));
      expect(await screen.findByText('quotation detail')).toBeInTheDocument();
    },
    60000,
  );

  it(
    '加载失败时显示错误提示',
    async () => {
      vi.mocked(portalQuotationService.listQuotations).mockRejectedValue(new Error('网络异常'));
      renderPage();

      expect(await screen.findByText('网络异常')).toBeInTheDocument();
    },
    60000,
  );
});
