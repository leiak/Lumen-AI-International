/**
 * pages/Quotation/*List — 导出按钮测试（Iteration 4.30, T3）.
 *
 * 锁三件事：
 *   1. 有 inquiry:view / quotation:view 渲染「导出 Excel」「导出 PDF」；
 *   2. 点击按当前筛选调对应 service.export()；
 *   3. 无 view 权限不渲染导出按钮。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/quotation/inquiry', () => ({
  inquiryService: {
    list: vi.fn(),
    create: vi.fn(),
    export: vi.fn(),
  },
  default: {},
}));

vi.mock('@/services/quotation/quotation', () => ({
  quotationService: {
    list: vi.fn(),
    createDraft: vi.fn(),
    export: vi.fn(),
  },
  default: {},
}));

import { inquiryService } from '@/services/quotation/inquiry';
import { quotationService } from '@/services/quotation/quotation';
import InquiryListPage from '@/pages/Quotation/Inquiry/List';
import QuotationListPage from '@/pages/Quotation/Quotation/List';
import { renderPage } from '@/test/renderPage';

const inquiryRow = {
  id: 5,
  inquiryNo: 'INQ-2026-0001',
  inquiryStatus: 'PENDING_ASSIGN',
  customerId: 7,
};

const quotationRow = {
  id: 8,
  quotationNo: 'QT-2026-0001',
  quotationStatus: 'DRAFT',
  customerId: 7,
};

describe('pages/Quotation/Inquiry/List 导出', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(inquiryService.list).mockResolvedValue([inquiryRow] as never);
    vi.mocked(inquiryService.export).mockResolvedValue(new Blob(['xlsx']));
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock'),
      revokeObjectURL: vi.fn(),
    });
  });

  it(
    '有 inquiry:view 渲染导出按钮，点 PDF 调 export(pdf, query)',
    async () => {
      renderPage(<InquiryListPage />, ['inquiry:view']);

      await waitFor(() => expect(screen.getByText('INQ-2026-0001')).toBeInTheDocument());
      expect(screen.getByText('导出 Excel')).toBeInTheDocument();
      fireEvent.click(screen.getByText('导出 PDF'));

      await waitFor(() => expect(inquiryService.export).toHaveBeenCalledTimes(1));
      expect(inquiryService.export).toHaveBeenCalledWith('pdf', expect.any(Object));
    },
    60000,
  );

  it(
    '无 inquiry:view 不渲染导出按钮',
    async () => {
      renderPage(<InquiryListPage />, ['inquiry:create']);

      await waitFor(() => expect(screen.getByText('INQ-2026-0001')).toBeInTheDocument());
      expect(screen.queryByText('导出 Excel')).toBeNull();
      expect(screen.queryByText('导出 PDF')).toBeNull();
    },
    60000,
  );
});

describe('pages/Quotation/Quotation/List 导出', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(quotationService.list).mockResolvedValue([quotationRow] as never);
    vi.mocked(quotationService.export).mockResolvedValue(new Blob(['pdf']));
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:mock'),
      revokeObjectURL: vi.fn(),
    });
  });

  it(
    '有 quotation:view 渲染导出按钮，点 Excel 调 export(xlsx, query)',
    async () => {
      renderPage(<QuotationListPage />, ['quotation:view']);

      await waitFor(() => expect(screen.getByText('QT-2026-0001')).toBeInTheDocument());
      fireEvent.click(screen.getByText('导出 Excel'));

      await waitFor(() => expect(quotationService.export).toHaveBeenCalledTimes(1));
      expect(quotationService.export).toHaveBeenCalledWith('xlsx', expect.any(Object));
    },
    60000,
  );

  it(
    '无 quotation:view 不渲染导出按钮',
    async () => {
      renderPage(<QuotationListPage />, ['quotation:create']);

      await waitFor(() => expect(screen.getByText('QT-2026-0001')).toBeInTheDocument());
      expect(screen.queryByText('导出 Excel')).toBeNull();
      expect(screen.queryByText('导出 PDF')).toBeNull();
    },
    60000,
  );
});
