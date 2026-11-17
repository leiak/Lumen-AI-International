/**
 * 4.7 — 门户端委托单「自助编辑」页测试。
 *
 * 重点守住四件事:
 *   1. 进编辑页会把明细回填进表单 —— 不然客户看到的是一张空表, 改完把原来的货抹了。
 *   2. 提交调的是 update(id, payload) —— **不是** create。
 *   3. 后端说 editable=false 时不渲染编辑表单 —— 「能不能编辑」由后端说了算。
 *   4. **表单没暴露的字段也被提交** —— 后端是「删旧行 + 插新行」, 不带回就抹掉了。
 *
 * <p><b>超时统一 90000</b> —— antd 的 Select / Form 在 jsdom 下很慢, 理由同
 * `Create.test.tsx` 的文件头注释 (那个数字**必须**写在 `it()` 的第三个参数上)。
 */

import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import FreightOrderEdit from '../Edit';
import { portalFreightOrderService } from '../../../services/portalFreightOrderService';
import type { FreightOrderDetail } from '../../../types/freightOrder';

vi.mock('../../../services/portalFreightOrderService');
const mockDetail = vi.mocked(portalFreightOrderService.detail);
const mockUpdate = vi.mocked(portalFreightOrderService.update);

/** 造一份详情 —— `editable` 由参数给 (后端算好的标志)。 */
function makeDetail(editable: boolean): FreightOrderDetail {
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
    orderStatus: 'DRAFT',
    settlementCurrency: 'USD',
    etd: '2026-12-01',
    eta: '2026-12-20',
    createdAt: '2026-11-01T08:00:00',
    cargo: [
      {
        id: 11,
        cargoNameCn: '陶瓷杯',
        pkgQty: 100,
        weightKg: 250,
        volumeCbm: 1.5,
        hsCode: '6912',
        // 表单**没有暴露**的字段 —— 后端 replaceChildren 是「删旧行 + 插新行」,
        // 不带回就会在编辑时被抹掉。这条字段就是用来守这个的。
        cargoValue: 50000,
      },
    ],
    serviceItems: [
      {
        id: 22,
        feeType: 'OCEAN_FREIGHT',
        feeName: '海运费',
        calcBasis: 'PER_SHIPMENT',
        qty: 1,
        unitPrice: 1000,
        amount: 1000,
        currencyCode: 'CNY',
      },
    ],
    allowedNextStates: ['CANCELLED'],
    editable,
  };
}

function renderEdit() {
  return render(
    <MemoryRouter initialEntries={['/freight-orders/123/edit']}>
      <Routes>
        <Route path="/freight-orders/:id/edit" element={<FreightOrderEdit />} />
      </Routes>
    </MemoryRouter>
  );
}

/** 按钮查找 —— 归一化掉 antd 自动插入的空格 (同 Create.test.tsx 的做法)。 */
function buttonByText(text: string): HTMLElement {
  const hit = screen
    .queryAllByRole('button')
    .find((b) => (b.textContent ?? '').replace(/\s+/g, '') === text);
  if (!hit) throw new Error(`找不到按钮: ${text}`);
  return hit;
}

describe('FreightOrder 编辑页', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('进入编辑页会把明细回填进表单', async () => {
    mockDetail.mockResolvedValue(makeDetail(true));

    renderEdit();

    await waitFor(() => {
      expect(screen.getByDisplayValue('陶瓷杯')).toBeInTheDocument();
    });
    // 起运地 / 目的地 / 费用名称也都回填了
    expect(screen.getByDisplayValue('上海')).toBeInTheDocument();
    expect(screen.getByDisplayValue('洛杉矶')).toBeInTheDocument();
    expect(screen.getByDisplayValue('海运费')).toBeInTheDocument();
  }, 90000);

  it('提交调 update(id, payload), 且明细行不带 id', async () => {
    mockDetail.mockResolvedValue(makeDetail(true));
    mockUpdate.mockResolvedValue(makeDetail(true));

    renderEdit();
    await waitFor(() => {
      expect(screen.getByDisplayValue('陶瓷杯')).toBeInTheDocument();
    });

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockUpdate).toHaveBeenCalled();
    });
    const [id, payload] = mockUpdate.mock.calls[0];
    expect(id).toBe(123);
    expect(payload.businessType).toBe('OCEAN_FCL');
    expect(payload.cargo).toHaveLength(1);
    // 明细行的 id 不能提交 —— 请求侧没有 id 这个字段
    expect('id' in payload.cargo[0]).toBe(false);
    expect(payload.cargo[0].cargoNameCn).toBe('陶瓷杯');
  }, 90000);

  it('编辑提交时保留表单没暴露的字段 —— 不能把管理端填的货物信息悄悄抹掉', async () => {
    mockDetail.mockResolvedValue(makeDetail(true));
    mockUpdate.mockResolvedValue(makeDetail(true));

    renderEdit();
    await waitFor(() => {
      expect(screen.getByDisplayValue('陶瓷杯')).toBeInTheDocument();
    });

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockUpdate).toHaveBeenCalled();
    });
    const payload = mockUpdate.mock.calls[0][1];
    // 后端 replaceChildren 是「删旧行 + 插新行」—— 没提交的字段 = 被抹掉。
    // 表单没暴露 cargoValue, 但它必须被整行带回去。
    expect(payload.cargo[0].cargoValue).toBe(50000);
    // id 仍然不能提交 (请求侧没这个字段)
    expect('id' in payload.cargo[0]).toBe(false);
  }, 90000);

  it('后端说 editable=false 时不渲染编辑表单', async () => {
    mockDetail.mockResolvedValue(makeDetail(false));

    renderEdit();

    await waitFor(() => {
      expect(mockDetail).toHaveBeenCalled();
    });
    // 表单没渲染出来 —— 品名输入框不存在
    expect(screen.queryByDisplayValue('陶瓷杯')).toBeNull();
  }, 90000);
});
