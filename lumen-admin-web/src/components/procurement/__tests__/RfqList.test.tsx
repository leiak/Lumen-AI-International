/**
 * RfqList — RTL smoke + interaction tests (Iteration 4.52).
 *
 * Locks:
 *   1. Renders RFQ rows with status tags.
 *   2. DRAFT row → 发布 / 取消（原因弹窗）。
 *   3. OPEN row → 提交报价（按明细 SKU 填单价） / 截止本轮 / 详情撤回。
 *   4. CLOSED row → 下一轮 / 授标（compare 排名选定报价）。
 *   5. AWARDED row → 转采购订单；已转单展示 PO #id。
 *   6. 新建询价弹窗提交明细与受邀供应商。
 *   7. 无 manage 权限隐藏写操作，但详情可看。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { App, ConfigProvider } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { MemoryRouter } from 'react-router-dom';

import RfqList from '@/components/procurement/RfqList';
import { AuthContext } from '@/auth/AuthProvider';
import type { AuthContextValue } from '@/auth/types';

if (typeof window !== 'undefined' && !window.matchMedia) {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: vi.fn().mockImplementation((query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      dispatchEvent: vi.fn(),
    })),
  });
}

if (typeof window !== 'undefined') {
  const originalGetComputedStyle = window.getComputedStyle.bind(window);
  window.getComputedStyle = ((elt: Element, pseudoElt?: string | null) => {
    if (pseudoElt) {
      return { getPropertyValue: () => '', width: '0px', height: '0px' } as unknown as CSSStyleDeclaration;
    }
    return originalGetComputedStyle(elt);
  }) as typeof window.getComputedStyle;
}

vi.mock('@/services/procurement/rfq', () => ({
  rfqService: {
    list: vi.fn(),
    get: vi.fn(),
    quotes: vi.fn(),
    compare: vi.fn(),
    create: vi.fn(),
    open: vi.fn(),
    submitQuote: vi.fn(),
    withdrawQuote: vi.fn(),
    closeRound: vi.fn(),
    nextRound: vi.fn(),
    award: vi.fn(),
    cancel: vi.fn(),
    convertToPo: vi.fn(),
  },
}));

import { rfqService } from '@/services/procurement/rfq';

const rfqRow = (over: Record<string, unknown> = {}) => ({
  id: 500,
  rfqNo: 'RFQ-20261226-0001',
  title: '包装材料询价',
  prId: null,
  currencyCode: 'CNY',
  currentRound: 1,
  deadline: null,
  rfqStatus: 'DRAFT',
  awardedQuoteId: null,
  awardedSupplierId: null,
  awardedAmount: null,
  poId: null,
  cancelReason: null,
  remark: '备注',
  createdAt: '2026-12-26T09:00:00',
  items: [
    { id: 1, sku: 'SKU-A', itemName: '物料A', qty: 10, uom: 'EA' },
    { id: 2, sku: 'SKU-B', itemName: '物料B', qty: 5, uom: 'EA' },
  ],
  supplierIds: [9, 10],
  ...over,
});

const quoteRow = (over: Record<string, unknown> = {}) => ({
  id: 900,
  rfqId: 500,
  roundNo: 1,
  supplierId: 9,
  totalAmount: 20,
  currencyCode: 'CNY',
  leadDays: 7,
  validUntil: '2027-01-31',
  quoteStatus: 'SUBMITTED',
  revision: 1,
  remark: '首轮',
  submittedAt: '2026-12-26T10:00:00',
  items: [{ id: 1, sku: 'SKU-A', itemName: '物料A', qty: 10, unitPrice: 2, amount: 20, uom: 'EA' }],
  ...over,
});

function makeWrapper(perms: string[]) {
  const auth: AuthContextValue = {
    user: { id: 1, username: 'tester', perms, roles: [] },
    isLoading: false,
    login: vi.fn(),
    logout: vi.fn(),
    refresh: vi.fn(),
  } as unknown as AuthContextValue;
  return ({ children }: { children: React.ReactNode }) => (
    <AuthContext.Provider value={auth}>
      <ConfigProvider locale={zhCN}>
        <App>
          <MemoryRouter>{children}</MemoryRouter>
        </App>
      </ConfigProvider>
    </AuthContext.Provider>
  );
}

const ALL_PERMS = ['purchase:rfq:view', 'purchase:rfq:manage'];

describe('RfqList', () => {
  beforeEach(() => {
    vi.mocked(rfqService.list).mockReset().mockResolvedValue([rfqRow()]);
    vi.mocked(rfqService.quotes).mockReset().mockResolvedValue([quoteRow()]);
    vi.mocked(rfqService.compare).mockReset().mockResolvedValue({
      rfqId: 500,
      roundNo: 2,
      rows: [
        { rank: 1, quoteId: 902, supplierId: 10, totalAmount: 23, quoteStatus: 'SUBMITTED', revision: 1 },
        { rank: 2, quoteId: 901, supplierId: 9, totalAmount: 25, quoteStatus: 'SUBMITTED', revision: 2 },
      ],
    });
    vi.mocked(rfqService.create).mockReset().mockResolvedValue(rfqRow());
    vi.mocked(rfqService.open).mockReset().mockResolvedValue(rfqRow({ rfqStatus: 'OPEN' }));
    vi.mocked(rfqService.submitQuote).mockReset().mockResolvedValue(quoteRow());
    vi.mocked(rfqService.withdrawQuote).mockReset()
      .mockResolvedValue(quoteRow({ quoteStatus: 'WITHDRAWN' }));
    vi.mocked(rfqService.closeRound).mockReset().mockResolvedValue(rfqRow({ rfqStatus: 'CLOSED' }));
    vi.mocked(rfqService.nextRound).mockReset()
      .mockResolvedValue(rfqRow({ rfqStatus: 'OPEN', currentRound: 2 }));
    vi.mocked(rfqService.award).mockReset().mockResolvedValue(rfqRow({ rfqStatus: 'AWARDED' }));
    vi.mocked(rfqService.cancel).mockReset().mockResolvedValue(rfqRow({ rfqStatus: 'CANCELLED' }));
    vi.mocked(rfqService.convertToPo).mockReset()
      .mockResolvedValue(rfqRow({ rfqStatus: 'AWARDED', poId: 700 }));
  });

  it('renders rfq rows with status tags', async () => {
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><RfqList /></Wrapper>);
    expect(await screen.findByText('包装材料询价')).toBeTruthy();
    expect(screen.getByText('草稿')).toBeTruthy();
    expect(screen.getByText('RFQ-20261226-0001')).toBeTruthy();
  });

  it('DRAFT row: 发布 and 取消 with reason modal', async () => {
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><RfqList /></Wrapper>);
    await screen.findByText('包装材料询价');
    await userEvent.click(screen.getByRole('button', { name: /发\s*布/ }));
    await waitFor(() => expect(rfqService.open).toHaveBeenCalledWith(500));

    await userEvent.click(screen.getByRole('button', { name: /取\s*消/ }));
    const dialog = within(await screen.findByRole('dialog'));
    await userEvent.type(dialog.getByLabelText('取消原因'), '需求取消');
    await userEvent.click(dialog.getByRole('button', { name: /确\s*认/ }));
    await waitFor(() => expect(rfqService.cancel).toHaveBeenCalledWith(500, '需求取消'));
  });

  it('OPEN row: 提交报价 fills per-SKU prices + 截止本轮', async () => {
    vi.mocked(rfqService.list).mockResolvedValue([rfqRow({ rfqStatus: 'OPEN' })]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><RfqList /></Wrapper>);
    await screen.findByText('包装材料询价');
    expect(screen.getByText('报价中')).toBeTruthy();

    await userEvent.click(screen.getByRole('button', { name: /提交报价/ }));
    const dialog = within(await screen.findByRole('dialog'));
    const priceA = dialog.getByLabelText(/单价 · SKU-A/);
    const priceB = dialog.getByLabelText(/单价 · SKU-B/);
    await userEvent.type(priceA, '1.5');
    await userEvent.type(priceB, '2');
    await userEvent.click(dialog.getByRole('button', { name: /确\s*认/ }));
    await waitFor(() =>
      expect(rfqService.submitQuote).toHaveBeenCalledWith(500, {
        supplierId: 9,
        leadDays: 7,
        items: [
          { sku: 'SKU-A', unitPrice: 1.5 },
          { sku: 'SKU-B', unitPrice: 2 },
        ],
      }),
    );

    await userEvent.click(screen.getByRole('button', { name: /截止本轮/ }));
    await waitFor(() => expect(rfqService.closeRound).toHaveBeenCalledWith(500));
  });

  it('detail modal lists quotes and allows withdrawing a SUBMITTED quote', async () => {
    vi.mocked(rfqService.list).mockResolvedValue([rfqRow({ rfqStatus: 'OPEN' })]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><RfqList /></Wrapper>);
    await screen.findByText('包装材料询价');
    await userEvent.click(screen.getByRole('button', { name: '详情' }));
    const dialog = within(await screen.findByRole('dialog'));
    await waitFor(() => expect(rfqService.quotes).toHaveBeenCalledWith(500));
    expect(await dialog.findByText(/供应商 9/)).toBeTruthy();
    await userEvent.click(dialog.getByRole('button', { name: /撤\s*回/ }));
    await waitFor(() => expect(rfqService.withdrawQuote).toHaveBeenCalledWith(500, 900));
  });

  it('CLOSED row: 下一轮 and 授标 selecting compare winner', async () => {
    vi.mocked(rfqService.list).mockResolvedValue([rfqRow({ rfqStatus: 'CLOSED', currentRound: 2 })]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><RfqList /></Wrapper>);
    await screen.findByText('包装材料询价');
    await userEvent.click(screen.getByRole('button', { name: /下一轮/ }));
    await waitFor(() => expect(rfqService.nextRound).toHaveBeenCalledWith(500));

    await userEvent.click(screen.getByRole('button', { name: /授\s*标/ }));
    const dialog = within(await screen.findByRole('dialog'));
    await waitFor(() => expect(rfqService.compare).toHaveBeenCalledWith(500));
    expect(await dialog.findByText(/#1 · 供应商 10/)).toBeTruthy();
    await userEvent.click(dialog.getAllByRole('button', { name: /选\s*定/ })[0]);
    await waitFor(() => expect(rfqService.award).toHaveBeenCalledWith(500, 902));
  });

  it('AWARDED row: 转采购订单 then shows PO id', async () => {
    vi.mocked(rfqService.list).mockResolvedValue([rfqRow({ rfqStatus: 'AWARDED' })]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><RfqList /></Wrapper>);
    await screen.findByText('包装材料询价');
    await userEvent.click(screen.getByRole('button', { name: /转采购订单/ }));
    await waitFor(() => expect(rfqService.convertToPo).toHaveBeenCalledWith(500));
  });

  it('shows PO #id instead of convert button once converted', async () => {
    vi.mocked(rfqService.list).mockResolvedValue([rfqRow({ rfqStatus: 'AWARDED', poId: 700 })]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><RfqList /></Wrapper>);
    expect(await screen.findByText('PO #700')).toBeTruthy();
    expect(screen.queryByRole('button', { name: /转采购订单/ })).toBeNull();
  });

  it('create modal submits items and supplier ids', async () => {
    vi.mocked(rfqService.list).mockResolvedValue([]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><RfqList /></Wrapper>);
    await userEvent.click(await screen.findByRole('button', { name: /新建询价/ }));
    const dialog = within(await screen.findByRole('dialog'));
    await userEvent.type(dialog.getByLabelText('询价标题'), '包装材料询价');
    await userEvent.click(dialog.getByRole('button', { name: /添加明细/ }));
    await userEvent.type(await dialog.findByPlaceholderText('SKU'), 'SKU-A');
    await userEvent.type(dialog.getByPlaceholderText('数量'), '10');
    await userEvent.type(dialog.getByLabelText(/受邀供应商 ID/), '9,10');
    await userEvent.click(dialog.getByRole('button', { name: /确\s*认/ }));
    await waitFor(() =>
      expect(rfqService.create).toHaveBeenCalledWith(
        expect.objectContaining({
          title: '包装材料询价',
          currencyCode: 'CNY',
          items: [{ sku: 'SKU-A', qty: 10, uom: 'EA' }],
          supplierIds: [9, 10],
        }),
      ),
    );
  });

  it('hides write actions without manage permission but keeps detail', async () => {
    const Wrapper = makeWrapper(['purchase:rfq:view']);
    render(<Wrapper><RfqList /></Wrapper>);
    await screen.findByText('包装材料询价');
    expect(screen.queryByRole('button', { name: /新建询价/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /发\s*布/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /提交报价/ })).toBeNull();
    expect(screen.getByRole('button', { name: '详情' })).toBeTruthy();
  });
});
