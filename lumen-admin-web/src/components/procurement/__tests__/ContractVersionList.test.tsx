/**
 * ContractVersionList — RTL smoke + interaction tests (Iteration 4.51).
 *
 * Locks:
 *   1. Renders version rows with status tags.
 *   2. Actions follow CONTRACT_VERSION state machine:
 *      DRAFT → 发起签署/作废; SIGNING → 登记签署/作废;
 *      SIGNED → 生效/作废; ACTIVE → 发起变更; SUPERSEDED/VOID → none.
 *   3. Sign modal loads digest and submits expectedDigest + role/name/ref.
 *   4. Init / amend modals submit payloads.
 *   5. sign permission hides actions and create entries.
 */
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { App, ConfigProvider } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { MemoryRouter } from 'react-router-dom';

import ContractVersionList from '@/components/procurement/ContractVersionList';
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

vi.mock('@/services/procurement/contractVersion', () => ({
  contractVersionService: {
    list: vi.fn(),
    get: vi.fn(),
    signatures: vi.fn(),
    digest: vi.fn(),
    init: vi.fn(),
    amend: vi.fn(),
    submit: vi.fn(),
    sign: vi.fn(),
    activate: vi.fn(),
    voidVersion: vi.fn(),
  },
}));

import { contractVersionService } from '@/services/procurement/contractVersion';

const version = (over: Record<string, unknown> = {}) => ({
  id: 100,
  contractId: 10,
  versionNo: 1,
  contractAmount: 100,
  currencyCode: 'CNY',
  validFrom: '2026-01-01',
  validTo: '2026-12-31',
  terms: '条款A',
  changeReason: null,
  status: 'DRAFT',
  signingDigest: 'd'.repeat(64),
  signatureCount: 0,
  signedAt: null,
  activatedAt: null,
  createdAt: '2026-12-23T09:00:00',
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

const ALL_PERMS = ['purchase:contract_version:view', 'purchase:contract_version:sign'];

describe('ContractVersionList', () => {
  beforeEach(() => {
    vi.mocked(contractVersionService.list).mockReset().mockResolvedValue([version()]);
    vi.mocked(contractVersionService.digest).mockReset()
      .mockResolvedValue({ contractVersionId: 100, digest: 'd'.repeat(64) });
    vi.mocked(contractVersionService.init).mockReset().mockResolvedValue(version());
    vi.mocked(contractVersionService.amend).mockReset().mockResolvedValue(version({ versionNo: 2 }));
    vi.mocked(contractVersionService.submit).mockReset().mockResolvedValue(version({ status: 'SIGNING' }));
    vi.mocked(contractVersionService.sign).mockReset().mockResolvedValue(version({ status: 'SIGNED' }));
    vi.mocked(contractVersionService.activate).mockReset().mockResolvedValue(version({ status: 'ACTIVE' }));
    vi.mocked(contractVersionService.voidVersion).mockReset().mockResolvedValue(version({ status: 'VOID' }));
  });

  it('renders version rows and status tags', async () => {
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><ContractVersionList /></Wrapper>);
    expect(await screen.findByText('条款A')).toBeTruthy();
    expect(screen.getByText('草稿')).toBeTruthy();
  });

  it('calls submit and void on DRAFT row', async () => {
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><ContractVersionList /></Wrapper>);
    await screen.findByText('条款A');
    await userEvent.click(screen.getByRole('button', { name: /发\s*起\s*签\s*署/ }));
    await waitFor(() => expect(contractVersionService.submit).toHaveBeenCalledWith(100));
    await userEvent.click(screen.getByRole('button', { name: /作\s*废/ }));
    await waitFor(() => expect(contractVersionService.voidVersion).toHaveBeenCalledWith(100));
  });

  it('sign modal loads digest and submits expectedDigest with role', async () => {
    vi.mocked(contractVersionService.list).mockResolvedValue([version({ status: 'SIGNING' })]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><ContractVersionList /></Wrapper>);
    await screen.findByText('条款A');
    await userEvent.click(screen.getByRole('button', { name: /登\s*记\s*签\s*署/ }));
    const dialog = within(await screen.findByRole('dialog'));
    await waitFor(() => expect(contractVersionService.digest).toHaveBeenCalledWith(100));
    expect(dialog.getByText('d'.repeat(64))).toBeTruthy();
    await userEvent.type(dialog.getByLabelText('签署人'), '采购甲');
    await userEvent.type(dialog.getByLabelText('签署流水'), 'ESIGN-1');
    await userEvent.click(dialog.getByRole('button', { name: /确\s*认/ }));
    await waitFor(() =>
      expect(contractVersionService.sign).toHaveBeenCalledWith(100, {
        signerRole: 'BUYER',
        signerName: '采购甲',
        signatureRef: 'ESIGN-1',
        expectedDigest: 'd'.repeat(64),
      }),
    );
  });

  it('calls activate on SIGNED row and hides actions on terminal statuses', async () => {
    vi.mocked(contractVersionService.list)
      .mockResolvedValueOnce([version({ id: 1, terms: '条款-已签', status: 'SIGNED' })])
      .mockResolvedValue([
        version({ id: 1, terms: '条款-已签', status: 'ACTIVE' }),
        version({ id: 2, terms: '条款-已替代', status: 'SUPERSEDED' }),
        version({ id: 3, terms: '条款-作废', status: 'VOID' }),
      ]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><ContractVersionList /></Wrapper>);
    await screen.findByText('条款-已签');
    await userEvent.click(screen.getByRole('button', { name: /生\s*效/ }));
    await waitFor(() => expect(contractVersionService.activate).toHaveBeenCalledWith(1));
    await waitFor(() => expect(screen.queryByRole('button', { name: /作\s*废/ })).toBeNull());
  });

  it('amend modal on ACTIVE row submits payload', async () => {
    vi.mocked(contractVersionService.list).mockResolvedValue([version({ status: 'ACTIVE' })]);
    const Wrapper = makeWrapper(ALL_PERMS);
    render(<Wrapper><ContractVersionList /></Wrapper>);
    await screen.findByText('条款A');
    await userEvent.click(screen.getByRole('button', { name: /发\s*起\s*变\s*更/ }));
    const dialog = within(await screen.findByRole('dialog'));
    await userEvent.clear(dialog.getByLabelText('合同金额'));
    await userEvent.type(dialog.getByLabelText('合同金额'), '120');
    await userEvent.type(dialog.getByLabelText('变更原因'), '调价');
    await userEvent.click(dialog.getByRole('button', { name: /确\s*认/ }));
    await waitFor(() =>
      expect(contractVersionService.amend).toHaveBeenCalledWith(
        10,
        expect.objectContaining({ contractAmount: 120, changeReason: '调价' }),
      ),
    );
  });

  it('hides create and actions without sign permission', async () => {
    const Wrapper = makeWrapper(['purchase:contract_version:view']);
    render(<Wrapper><ContractVersionList /></Wrapper>);
    await screen.findByText('条款A');
    expect(screen.queryByRole('button', { name: '新建合同版本' })).toBeNull();
    expect(screen.queryByRole('button', { name: /发\s*起\s*签\s*署/ })).toBeNull();
  });
});
