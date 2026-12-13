/**
 * pages/Procurement/Contract/List — RTL 测试（Iteration 4.21, T3）.
 *
 * 锁三件事：
 *   1. 列表渲染合同行（合同号 + 金额 + 状态 Tag）；
 *   2. 「生效」把目标 id 传给 activate()；
 *   3. 「作废」需要二次确认（Modal.confirm），确认后才调 voidContract()。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { screen, waitFor, fireEvent } from '@testing-library/react';

vi.mock('@/services/procurement/contract', () => ({
  purchaseContractService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    activate: vi.fn(),
    expire: vi.fn(),
    voidContract: vi.fn(),
  },
  default: {},
}));

import { purchaseContractService } from '@/services/procurement/contract';
import ContractListPage from '@/pages/Procurement/Contract/List';
import { renderPage } from '@/pages/Procurement/__tests__/harness';

const draftRow = {
  id: 6,
  contractNo: 'PC-2026-0006',
  supplierId: 3,
  contractAmount: 250000,
  currencyCode: 'CNY',
  validFrom: '2026-01-01',
  validTo: '2026-12-31',
  status: 'DRAFT',
};

describe('pages/Procurement/Contract/List', () => {
  beforeEach(() => {
    vi.mocked(purchaseContractService.list).mockReset();
    vi.mocked(purchaseContractService.activate).mockReset();
    vi.mocked(purchaseContractService.voidContract).mockReset();
  });

  it('渲染出合同号 / 金额 / 草稿状态', async () => {
    vi.mocked(purchaseContractService.list).mockResolvedValue([draftRow]);

    renderPage(<ContractListPage />, ['purchase:view', 'purchase:contract']);

    await waitFor(() => {
      expect(screen.getByText('PC-2026-0006')).toBeInTheDocument();
    });
    expect(screen.getByText('250000.00')).toBeInTheDocument();
    expect(screen.getByText('草稿')).toBeInTheDocument();
  }, 30000);

  it('点「生效」调 activate(id)', async () => {
    vi.mocked(purchaseContractService.list).mockResolvedValue([draftRow]);
    vi.mocked(purchaseContractService.activate).mockResolvedValue({ ...draftRow, status: 'ACTIVE' });

    renderPage(<ContractListPage />, ['purchase:view', 'purchase:contract']);

    fireEvent.click(await screen.findByText(/^生\s*效$/));

    await waitFor(() => {
      expect(purchaseContractService.activate).toHaveBeenCalledWith(6);
    });
  }, 30000);

  it('「作废」走二次确认，确认后才调 voidContract(id)', async () => {
    vi.mocked(purchaseContractService.list).mockResolvedValue([draftRow]);
    vi.mocked(purchaseContractService.voidContract).mockResolvedValue({ ...draftRow, status: 'VOID' });

    renderPage(<ContractListPage />, ['purchase:view', 'purchase:contract']);

    fireEvent.click(await screen.findByText(/^作\s*废$/));

    // 未确认前不应发请求
    expect(purchaseContractService.voidContract).not.toHaveBeenCalled();

    const okBtn = await screen.findByRole('button', { name: /确\s*定/ });
    fireEvent.click(okBtn);

    await waitFor(() => {
      expect(purchaseContractService.voidContract).toHaveBeenCalledWith(6);
    });
  }, 30000);

  it('ACTIVE 合同只显示「到期/作废」，不显示「生效」', async () => {
    vi.mocked(purchaseContractService.list).mockResolvedValue([{ ...draftRow, status: 'ACTIVE' }]);

    renderPage(<ContractListPage />, ['purchase:view', 'purchase:contract']);

    await screen.findByText('生效中');
    expect(screen.queryByText(/^生\s*效$/)).toBeNull();
    expect(screen.getByText(/^到\s*期$/)).toBeInTheDocument();
  }, 30000);
});
