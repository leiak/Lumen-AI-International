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

import { inquiryService } from '@/services/quotation/inquiry';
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
});
