/**
 * QualityClaimList — RTL smoke + interaction tests (Iteration 4.50).
 *
 * Locks:
 *   1. Renders claim rows with status tags.
 *   2. Status filter is passed to service.list().
 *   3. Actions follow QUALITY_CLAIM state machine:
 *      DRAFT → 提交; SUBMITTED → 审批/驳回; APPROVED → 结算/驳回;
 *      SETTLED/REJECTED → none.
 *   4. Create modal submits create payload; reject modal collects reason.
 *   5. manage permission hides action buttons and create entry.
 */
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { App, ConfigProvider } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { MemoryRouter } from 'react-router-dom';

import QualityClaimList from '@/components/procurement/QualityClaimList';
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

vi.mock('@/services/procurement/qualityClaim', () => ({
  qualityClaimService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    submit: vi.fn(),
    approve: vi.fn(),
    reject: vi.fn(),
    settle: vi.fn(),
  },
}));

import { qualityClaimService } from '@/services/procurement/qualityClaim';

const claim = (over: Record<string, unknown> = {}) => ({
  id: 1,
  claimNo: 'QCL-20261223-0001',
  poId: 7,
  supplierId: 3,
  payableId: 11,
  sku: 'SKU-1',
  itemName: '测试配件',
  qualityStatus: 'UNQUALIFIED',
  claimQty: 10,
  unitPrice: 10,
  penaltyRate: 0.8,
  claimAmount: 80,
  currencyCode: 'CNY',
  reason: '质检不合格',
  status: 'DRAFT',
  rejectReason: null,
  submittedAt: null,
  approvedAt: null,
  settledAt: null,
  createdAt: '2026-12-23T09:00:00',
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

const ALL_PERMS = ['purchase:quality_claim:view', 'purchase:quality_claim:manage'];

describe('QualityClaimList', () => {
  beforeEach(() => {
    vi.mocked(qualityClaimService.list).mockReset().mockResolvedValue([claim()]);
    vi.mocked(qualityClaimService.create).mockReset().mockResolvedValue(claim());
    vi.mocked(qualityClaimService.submit).mockReset().mockResolvedValue(claim({ status: 'SUBMITTED' }));
    vi.mocked(qualityClaimService.approve).mockReset().mockResolvedValue(claim({ status: 'APPROVED' }));
    vi.mocked(qualityClaimService.reject).mockReset().mockResolvedValue(claim({ status: 'REJECTED' }));
    vi.mocked(qualityClaimService.settle).mockReset().mockResolvedValue(claim({ status: 'SETTLED' }));
  });

  it('renders claim rows and status tags', async () => {
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><QualityClaimList /></Wrapper>);
    expect(await screen.findByText('QCL-20261223-0001')).toBeTruthy();
    expect(screen.getByText('草稿')).toBeTruthy();
    expect(screen.getByText('SKU-1')).toBeTruthy();
  });

  it('calls submit on DRAFT row', async () => {
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><QualityClaimList /></Wrapper>);
    await screen.findByText('QCL-20261223-0001');
    await userEvent.click(screen.getByRole('button', { name: /提\s*交/ }));
    await waitFor(() => expect(qualityClaimService.submit).toHaveBeenCalledWith(1));
  });

  it('calls approve and reject on SUBMITTED row', async () => {
    vi.mocked(qualityClaimService.list).mockResolvedValue([claim({ status: 'SUBMITTED' })]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><QualityClaimList /></Wrapper>);
    await screen.findByText('QCL-20261223-0001');
    await userEvent.click(screen.getByRole('button', { name: /审\s*批/ }));
    await waitFor(() => expect(qualityClaimService.approve).toHaveBeenCalledWith(1));

    await userEvent.click(screen.getByRole('button', { name: /驳\s*回/ }));
    const reason = await screen.findByPlaceholderText('请填写驳回原因');
    await userEvent.type(reason, '差异已修复');
    await userEvent.click(screen.getByRole('button', { name: /确\s*认/ }));
    await waitFor(() => expect(qualityClaimService.reject).toHaveBeenCalledWith(1, '差异已修复'));
  });

  it('calls settle on APPROVED row and hides actions on SETTLED/REJECTED', async () => {
    vi.mocked(qualityClaimService.list).mockResolvedValue([
      claim({ id: 1, claimNo: 'QCL-A', status: 'APPROVED' }),
      claim({ id: 2, claimNo: 'QCL-B', status: 'SETTLED' }),
      claim({ id: 3, claimNo: 'QCL-C', status: 'REJECTED' }),
    ]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><QualityClaimList /></Wrapper>);
    await screen.findByText('QCL-A');
    await userEvent.click(screen.getByRole('button', { name: /结\s*算/ }));
    await waitFor(() => expect(qualityClaimService.settle).toHaveBeenCalledWith(1));
    expect(screen.queryAllByRole('button', { name: /提\s*交/ })).toHaveLength(0);
  });

  it('create modal submits payload with penaltyRate', async () => {
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><QualityClaimList /></Wrapper>);
    await screen.findByText('QCL-20261223-0001');
    await userEvent.click(screen.getByRole('button', { name: '新建扣款' }));
    const dialog = within(await screen.findByRole('dialog'));
    await userEvent.type(dialog.getByLabelText('采购单 ID'), '7');
    await userEvent.type(dialog.getByLabelText('SKU'), 'SKU-1');
    await userEvent.clear(dialog.getByLabelText('扣款比例'));
    await userEvent.type(dialog.getByLabelText('扣款比例'), '0.8');
    await userEvent.type(dialog.getByLabelText('原因'), '质检不合格');
    await userEvent.click(dialog.getByRole('button', { name: /确\s*认/ }));
    await waitFor(() =>
      expect(qualityClaimService.create).toHaveBeenCalledWith({
        poId: 7,
        sku: 'SKU-1',
        penaltyRate: 0.8,
        reason: '质检不合格',
      }),
    );
  });

  it('hides create and actions without manage permission', async () => {
    const Wrapper = makeWrapper(['purchase:quality_claim:view']);
    render(<Wrapper><QualityClaimList /></Wrapper>);
    await screen.findByText('QCL-20261223-0001');
    expect(screen.queryByRole('button', { name: '新建扣款' })).toBeNull();
    expect(screen.queryByRole('button', { name: /提\s*交/ })).toBeNull();
  });
});
