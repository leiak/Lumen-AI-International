/**
 * 4.26 — 客户货运委托单详情 → 运输段 / 转运任务 深链测试。
 *
 * 守住三件事:
 *   1. 详情页渲染「查看运输段」「查看转运任务」两个只读导航入口。
 *   2. 点击分别导航到 `/segments?orderId=<id>` 与 `/handling?orderId=<id>`,
 *      orderId 就是当前委托单主键 (与段/任务后端 byOrder 口径一致)。
 *   3. **无状态守卫** —— 即使 CANCELLED 单也渲染入口 (只读导航, 与状态机无关)。
 */

import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import FreightOrderDetailPage from '../Detail';
import { portalFreightOrderService } from '../../../services/portalFreightOrderService';
import type { FreightOrderDetail } from '../../../types/freightOrder';

vi.mock('../../../services/portalFreightOrderService');
const mockDetail = vi.mocked(portalFreightOrderService.detail);

const navigateMock = vi.fn();
vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual<typeof import('react-router-dom')>('react-router-dom');
  return { ...actual, useNavigate: () => navigateMock };
});

function makeDetail(orderStatus: string): FreightOrderDetail {
  return {
    id: 123,
    orderNo: 'FO-2026-0001',
    customerId: 7,
    businessType: 'OCEAN_FCL',
    tradeDirection: 'EXPORT',
    incoterms: 'FOB',
    serviceType: 'D2D',
    originAddress: '上海',
    destAddress: '洛杉矶',
    totalQty: 10,
    totalWeightKg: 1200,
    totalVolumeCbm: 3.5,
    orderStatus,
    settlementCurrency: 'USD',
    etd: '2026-12-01',
    eta: '2026-12-20',
    cargo: [],
    serviceItems: [],
    allowedNextStates: [],
  };
}

function renderDetail() {
  return render(
    <MemoryRouter initialEntries={['/freight-orders/123']}>
      <Routes>
        <Route path="/freight-orders/:id" element={<FreightOrderDetailPage />} />
        <Route path="/segments" element={<div>段页占位</div>} />
        <Route path="/handling" element={<div>任务页占位</div>} />
      </Routes>
    </MemoryRouter>
  );
}

function buttonByText(text: string): HTMLElement | null {
  return (
    screen
      .queryAllByRole('button')
      .find((b) => (b.textContent ?? '').replace(/\s+/g, '') === text) ?? null
  );
}

describe('FreightOrder 详情深链', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('渲染「查看运输段」「查看转运任务」两个入口', async () => {
    mockDetail.mockResolvedValue(makeDetail('CONFIRMED'));

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(buttonByText('查看运输段')).not.toBeNull();
    expect(buttonByText('查看转运任务')).not.toBeNull();
  }, 180000);

  it('点「查看运输段」导航到 /segments?orderId=123', async () => {
    mockDetail.mockResolvedValue(makeDetail('CONFIRMED'));

    renderDetail();
    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });

    fireEvent.click(buttonByText('查看运输段')!);

    expect(navigateMock).toHaveBeenCalledWith('/segments?orderId=123');
  }, 180000);

  it('点「查看转运任务」导航到 /handling?orderId=123', async () => {
    mockDetail.mockResolvedValue(makeDetail('CONFIRMED'));

    renderDetail();
    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });

    fireEvent.click(buttonByText('查看转运任务')!);

    expect(navigateMock).toHaveBeenCalledWith('/handling?orderId=123');
  }, 180000);

  it('CANCELLED 单同样渲染两个入口（只读导航无状态守卫）', async () => {
    mockDetail.mockResolvedValue(makeDetail('CANCELLED'));

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(buttonByText('查看运输段')).not.toBeNull();
    expect(buttonByText('查看转运任务')).not.toBeNull();
  }, 180000);
});
