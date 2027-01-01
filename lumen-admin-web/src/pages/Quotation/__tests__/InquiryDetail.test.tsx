/**
 * pages/Quotation/Inquiry/Detail — RTL 测试（Iteration 4.22, T3）.
 *
 * 锁三件事：
 *   1. 详情渲染编号 / 状态 / 货物明细（品名 + 重量）；
 *   2. PENDING_ASSIGN 状态点「指派」把 (id, salesId) 交给 assign()；
 *   3. ASSIGNED 状态点「转派」调 forward(id)。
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

vi.mock('@/services/quotation/quotation', () => ({
  quotationService: {
    compute: vi.fn(),
  },
  default: {},
}));

import { inquiryService } from '@/services/quotation/inquiry';
import { quotationService } from '@/services/quotation/quotation';
import InquiryDetailPage from '@/pages/Quotation/Inquiry/Detail';
import { renderPage } from '@/test/renderPage';

const base = {
  id: 5,
  inquiryNo: 'INQ-2026-0001',
  customerId: 7,
  originPort: 'SHA',
  destPort: 'LAX',
  etd: '2026-12-25',
  cargoReadyDate: '2026-12-20',
  slaDueAt: '2026-12-13T18:00:00',
  cargo: [{ id: 1, cargoNameCn: '服装', pkgType: 'CTN', qty: 10, weightKg: 200 }],
};

const renderDetail = (perms: string[]) =>
  renderPage(<InquiryDetailPage />, perms, {
    initialEntries: ['/quotation/inquiries/5'],
    routePath: '/quotation/inquiries/:id',
  });

describe('pages/Quotation/Inquiry/Detail', () => {
  beforeEach(() => {
    vi.mocked(inquiryService.get).mockReset();
    vi.mocked(inquiryService.assign).mockReset();
    vi.mocked(inquiryService.forward).mockReset();
    vi.mocked(quotationService.compute).mockReset();
  });

  it(
    '渲染编号 / 状态 / 货物明细',
    async () => {
      vi.mocked(inquiryService.get).mockResolvedValue({ ...base, inquiryStatus: 'PENDING_ASSIGN' });

      renderDetail(['inquiry:view']);

      await waitFor(() => {
        expect(screen.getByText('INQ-2026-0001')).toBeInTheDocument();
      });
      expect(screen.getByText('待分配')).toBeInTheDocument();
      expect(screen.getByText('服装')).toBeInTheDocument();
      expect(screen.getByText('200')).toBeInTheDocument();
    },
    30000,
  );

  it(
    'PENDING_ASSIGN 点「指派」把 (id, salesId) 交给 assign()',
    async () => {
      vi.mocked(inquiryService.get).mockResolvedValue({ ...base, inquiryStatus: 'PENDING_ASSIGN' });
      vi.mocked(inquiryService.assign).mockResolvedValue(undefined);

      renderDetail(['inquiry:view', 'inquiry:assign']);

      fireEvent.click(await screen.findByText(/指\s*派/));
      fireEvent.change(await screen.findByLabelText('销售 ID'), { target: { value: '15' } });
      // 弹窗确认按钮文案是「确定」
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(inquiryService.assign).toHaveBeenCalledWith(5, 15);
      });
    },
    60000,
  );

  it(
    'ASSIGNED 点「转派」调 forward(id)',
    async () => {
      vi.mocked(inquiryService.get).mockResolvedValue({ ...base, inquiryStatus: 'ASSIGNED', assignedSalesId: 15 });
      vi.mocked(inquiryService.forward).mockResolvedValue(undefined);

      renderDetail(['inquiry:view', 'inquiry:forward']);

      fireEvent.click(await screen.findByText(/转\s*派/));

      await waitFor(() => {
        expect(inquiryService.forward).toHaveBeenCalledWith(5);
      });
    },
    60000,
  );

  it(
    '4.62 试算报价：填折扣并开始试算，调 compute 并展示费用行与汇总',
    async () => {
      vi.mocked(inquiryService.get).mockResolvedValue({ ...base, inquiryStatus: 'QUOTED' });
      vi.mocked(quotationService.compute).mockResolvedValue({
        lines: [
          {
            feeType: 'OCEAN_FREIGHT',
            feeName: '海运费',
            feeCategory: 'BASE',
            calcBasis: 'TICKET',
            qty: 1,
            unitPrice: 12800,
            amount: 12800,
            costAmount: 9600,
            currencyCode: 'USD',
            rateSource: 'PUBLIC',
          },
        ],
        subtotalAmount: 12800,
        discountAmount: 800,
        totalAmount: 12000,
        costTotal: 9600,
        grossProfit: 2400,
        grossMarginPct: 0.2,
        rateSource: 'PUBLIC',
        needsApproval: false,
      });

      renderDetail(['inquiry:view', 'inquiry:compute']);

      fireEvent.click(await screen.findByText(/试\s*算\s*报\s*价/));
      expect(await screen.findByText('报价试算')).toBeInTheDocument();

      fireEvent.change(screen.getByLabelText('折扣金额'), { target: { value: '800' } });
      fireEvent.click(screen.getByText(/开\s*始\s*试\s*算/));

      await waitFor(() => {
        expect(quotationService.compute).toHaveBeenCalledWith(
          expect.objectContaining({ inquiryId: 5, currencyCode: 'CNY', discountAmount: 800 }),
        );
      });
      expect(await screen.findByText('12000.00')).toBeInTheDocument();
      expect(screen.getAllByText('海运费').length).toBeGreaterThanOrEqual(1);
      expect(screen.getByText('无需审批')).toBeInTheDocument();
    },
    60000,
  );
});
