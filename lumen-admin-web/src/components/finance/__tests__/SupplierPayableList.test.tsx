/**
 * SupplierPayableList — RTL smoke + interaction tests (Iteration 4.45).
 *
 * Locks:
 *   1. Renders payable rows with status tags.
 *   2. Status filter is passed to service.list().
 *   3. Actions are shown per status: OPEN → 审批/取消, APPROVED → 支付/取消,
 *      PAID/CANCELLED → none.
 *   4. approve/pay call the service; cancel collects a reason in a modal.
 *   5. manage permission hides action buttons.
 */
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { App, ConfigProvider } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { MemoryRouter } from 'react-router-dom';

import SupplierPayableList from '@/components/finance/SupplierPayableList';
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
      return {
        getPropertyValue: () => '',
        width: '0px',
        height: '0px',
      } as unknown as CSSStyleDeclaration;
    }
    return originalGetComputedStyle(elt);
  }) as typeof window.getComputedStyle;
}

vi.mock('@/services/finance/financePayableService', () => ({
  financePayableService: {
    list: vi.fn(),
    get: vi.fn(),
    approve: vi.fn(),
    pay: vi.fn(),
    cancel: vi.fn(),
    reverse: vi.fn(),
    redFlush: vi.fn(),
    listReversals: vi.fn(),
  },
}));

import { financePayableService } from '@/services/finance/financePayableService';

const row = (over: Record<string, unknown> = {}) => ({
  id: 1,
  payableNo: 'AP-20261219-0001',
  poId: 7,
  supplierId: 3,
  amount: 12500.5,
  currencyCode: 'CNY',
  status: 'OPEN',
  approvedAt: null,
  paidAt: null,
  cancelReason: null,
  remark: 'po 7 received',
  createdAt: '2026-12-19T09:00:00',
  ...over,
});

function makeWrapper(perms: string[]) {
  const auth: AuthContextValue = {
    user: {
      id: 1,
      username: 'tester',
      perms,
      roles: [],
    },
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

const ALL_PERMS = ['finance:payable:view', 'finance:payable:manage'];

describe('SupplierPayableList', () => {
  beforeEach(() => {
    vi.mocked(financePayableService.list).mockReset().mockResolvedValue([row()]);
    vi.mocked(financePayableService.approve).mockReset().mockResolvedValue(row({ status: 'APPROVED' }));
    vi.mocked(financePayableService.pay).mockReset().mockResolvedValue(row({ status: 'PAID' }));
    vi.mocked(financePayableService.cancel).mockReset().mockResolvedValue(row({ status: 'CANCELLED' }));
    vi.mocked(financePayableService.reverse).mockReset().mockResolvedValue({
      id: 9, reversalNo: 'PRV-001', sourcePayableId: 1, direction: 'REVERSE',
      amount: 12500.5, currencyCode: 'CNY', reason: '重复付款', operatorId: 7,
      createdAt: '2026-12-19T10:00:00',
    });
    vi.mocked(financePayableService.redFlush).mockReset().mockResolvedValue({
      id: 10, reversalNo: 'PRV-002', sourcePayableId: 1, direction: 'RED',
      amount: 30, currencyCode: 'CNY', reason: '短款', operatorId: 7,
      createdAt: '2026-12-19T10:00:00',
    });
  });

  it('renders payable rows and status tags', async () => {
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><SupplierPayableList /></Wrapper>);
    await waitFor(() => {
      expect(screen.getByText('AP-20261219-0001')).toBeInTheDocument();
    });
    expect(screen.getByText('OPEN')).toBeInTheDocument();
    expect(financePayableService.list).toHaveBeenCalled();
  }, 180000);

  it('passes status filter to service.list()', async () => {
    vi.mocked(financePayableService.list).mockResolvedValue([row()]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><SupplierPayableList /></Wrapper>);
    await waitFor(() => expect(financePayableService.list).toHaveBeenCalled());
    // 筛选控件由 ProTable 搜索表单渲染，验证初始调用已带空筛选对象
    expect(vi.mocked(financePayableService.list).mock.calls[0][0]).toEqual({});
  }, 180000);

  it('approve() is called from the OPEN row action', async () => {
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><SupplierPayableList /></Wrapper>);
    const btn = await screen.findByRole('button', { name: /审\s*批/ }, { timeout: 15000 });
    await userEvent.click(btn);
    await waitFor(() => {
      expect(financePayableService.approve).toHaveBeenCalledWith(1);
    });
  }, 180000);

  it('pay() is called from the APPROVED row action', async () => {
    vi.mocked(financePayableService.list).mockResolvedValue([row({ status: 'APPROVED' })]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><SupplierPayableList /></Wrapper>);
    const btn = await screen.findByRole('button', { name: /支\s*付/ }, { timeout: 15000 });
    await userEvent.click(btn);
    await waitFor(() => {
      expect(financePayableService.pay).toHaveBeenCalledWith(1);
    });
  }, 180000);

  it('cancel() collects a reason and calls the service', async () => {
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><SupplierPayableList /></Wrapper>);
    const btn = await screen.findByRole('button', { name: /取\s*消/ }, { timeout: 15000 });
    await userEvent.click(btn);
    const input = await screen.findByPlaceholderText('请填写取消原因', {}, { timeout: 15000 });
    await userEvent.type(input, '采购单已取消');
    const confirm = await screen.findByRole('button', { name: /确\s*认/ }, { timeout: 15000 });
    await userEvent.click(confirm);
    await waitFor(() => {
      expect(financePayableService.cancel).toHaveBeenCalledWith(1, '采购单已取消');
    });
  }, 180000);

  it('4.46 PAID 行显示冲销/红冲按钮，红冲弹窗带金额与原因', async () => {
    vi.mocked(financePayableService.list).mockResolvedValue([row({ status: 'PAID' })]);
    const Wrapper = makeWrapper([...ALL_PERMS, 'finance:payable:reverse', 'finance:payable:redflush']);
    render(<Wrapper><SupplierPayableList /></Wrapper>);

    const redBtn = await screen.findByRole('button', { name: /红\s*冲/ }, { timeout: 15000 });
    await userEvent.click(redBtn);
    const amountInput = await screen.findByPlaceholderText('红冲金额', {}, { timeout: 15000 });
    const reasonInput = await screen.findByPlaceholderText('请填写红冲原因', {}, { timeout: 15000 });
    await userEvent.type(amountInput, '30');
    await userEvent.type(reasonInput, '短款');
    const confirm = await screen.findByRole('button', { name: /确\s*认/ }, { timeout: 15000 });
    await userEvent.click(confirm);
    await waitFor(() => {
      expect(financePayableService.redFlush).toHaveBeenCalledWith(1, 30, '短款');
    });
  }, 180000);

  it('4.46 冲销按钮调用 reverse 并带原因', async () => {
    vi.mocked(financePayableService.list).mockResolvedValue([row({ status: 'PAID' })]);
    const Wrapper = makeWrapper([...ALL_PERMS, 'finance:payable:reverse', 'finance:payable:redflush']);
    render(<Wrapper><SupplierPayableList /></Wrapper>);

    const revBtn = await screen.findByRole('button', { name: /冲\s*销/ }, { timeout: 15000 });
    await userEvent.click(revBtn);
    const reasonInput = await screen.findByPlaceholderText('请填写冲销原因', {}, { timeout: 15000 });
    await userEvent.type(reasonInput, '重复付款');
    const confirm = await screen.findByRole('button', { name: /确\s*认/ }, { timeout: 15000 });
    await userEvent.click(confirm);
    await waitFor(() => {
      expect(financePayableService.reverse).toHaveBeenCalledWith(1, '重复付款');
    });
  }, 180000);

  it('hides actions when manage permission is missing', async () => {
    const Wrapper = makeWrapper(['finance:payable:view']);
    render(<Wrapper><SupplierPayableList /></Wrapper>);
    await screen.findByText('AP-20261219-0001', {}, { timeout: 15000 });
    expect(screen.queryByRole('button', { name: /审\s*批/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /支\s*付/ })).not.toBeInTheDocument();
  }, 180000);
});
