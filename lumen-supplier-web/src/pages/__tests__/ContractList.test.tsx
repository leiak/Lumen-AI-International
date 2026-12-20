import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen } from '@testing-library/react';

vi.mock('../../services/supplierService', () => ({
  supplierPortalService: {
    listContracts: vi.fn(),
    listOrders: vi.fn(),
    listPayables: vi.fn(),
  },
}));

import { supplierPortalService } from '../../services/supplierService';
import ContractList from '../ContractList';

const mocked = vi.mocked(supplierPortalService);

/** 4.48 列表页契约：只读渲染、无写操作按钮. */
describe('ContractList (4.48)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mocked.listContracts.mockResolvedValue([
      {
        id: 1, contractNo: 'CT-001', supplierId: 7, contractAmount: 1000,
        currencyCode: 'CNY', validFrom: '2026-01-01', validTo: '2026-12-31',
        terms: '账期30天', status: 'ACTIVE',
      },
    ]);
  });

  it('渲染后端返回的合同行与状态码', async () => {
    render(<ContractList />);
    expect(await screen.findByText('CT-001')).toBeTruthy();
    expect(screen.getByText('ACTIVE')).toBeTruthy();
    expect(mocked.listContracts).toHaveBeenCalled();
  });

  it('不渲染任何写操作按钮（审批/支付/确认/取消）', async () => {
    render(<ContractList />);
    await screen.findByText('CT-001');
    expect(screen.queryByText('审批')).toBeNull();
    expect(screen.queryByText('支付')).toBeNull();
    expect(screen.queryByText('确认')).toBeNull();
    expect(screen.queryByText('取消')).toBeNull();
  });
});
