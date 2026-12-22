/**
 * 4.6 / 4.7 / 4.8 — 门户端货运委托单详情页测试。
 *
 * 重点守住五件事:
 *   1. 按钮显隐由后端返回的 `allowedNextStates` 决定, 前端不自己判断状态机。
 *   2. 取消原因不足 5 个字时**不发请求** (后端 `OrderConstants.REASON_MIN_LENGTH` = 5)。
 *   3. 4.7 起「编辑」按钮的显隐由后端返回的 `editable` 决定 (不是 `allowedNextStates`)。
 *   4. 4.8 —— 门户端的**来源闸**: 「我方代建 (ADMIN)」的单客户改不了, 详情页要显示
 *      「我方代建」的提示; 门户自建 (PORTAL) 但状态不允许的单**不显示**该提示
 *      (不可编辑的两类原因: 状态不允许 / 我方代建)。
 *   5. 4.7 Task 7 —— 货物明细表的**危险品列**: 非危险品渲染 `-`; 是危险品但
 *      UN 编号与类别都空时渲染兜底文案; `isDangerous` **只认 1**。
 *
 * 用例超时统一放宽到 30s —— antd Modal / Table 在 jsdom 下渲染很重, 本机高负载时
 * 单条要跑 2~3s, 会撞上 vitest 默认的 5s 超时。
 */

import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import FreightOrderDetailPage from '../Detail';
import { portalFreightOrderService } from '../../../services/portalFreightOrderService';
import type { FreightOrderCargo, FreightOrderDetail } from '../../../types/freightOrder';

vi.mock('../../../services/portalFreightOrderService');
const mockDetail = vi.mocked(portalFreightOrderService.detail);
const mockConfirm = vi.mocked(portalFreightOrderService.confirm);
const mockCancel = vi.mocked(portalFreightOrderService.cancel);

function makeDetail(
  allowedNextStates: string[],
  cargo: FreightOrderCargo[] = []
): FreightOrderDetail {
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
    orderStatus: 'PENDING_CONFIRM',
    settlementCurrency: 'USD',
    etd: '2026-12-01',
    eta: '2026-12-20',
    createdAt: '2026-11-01T08:00:00',
    cargo,
    serviceItems: [],
    allowedNextStates,
  };
}

function renderDetail() {
  return render(
    <MemoryRouter initialEntries={['/freight-orders/123']}>
      <Routes>
        <Route
          path="/freight-orders/:id"
          element={<FreightOrderDetailPage />}
        />
      </Routes>
    </MemoryRouter>
  );
}

/**
 * 按钮查找 —— 归一化掉所有空白。
 *
 * antd 的 `autoInsertSpaceInButton` 会给「两个汉字」的按钮文案中间插一个空格
 * (「编辑」渲染成「编 辑」), 所以**两个字的按钮不能用文案全等去比** ——
 * 与 `Create.test.tsx` / `List.test.tsx` 里的同名 helper 同口径。
 */
function buttonByText(text: string): HTMLElement | null {
  return (
    screen
      .queryAllByRole('button')
      .find((b) => (b.textContent ?? '').replace(/\s+/g, '') === text) ?? null
  );
}

describe('FreightOrder 详情页', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('allowedNextStates 含 CONFIRMED 时渲染「确认委托」按钮', async () => {
    mockDetail.mockResolvedValue(makeDetail(['CONFIRMED']));

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(screen.getByRole('button', { name: '确认委托' })).toBeInTheDocument();
    // allowedNextStates 只有 CONFIRMED —— 不该出现取消按钮。
    expect(screen.queryByRole('button', { name: '取消委托' })).toBeNull();
  }, 180000);

  it('allowedNextStates 不含 CONFIRMED 时不渲染「确认委托」按钮', async () => {
    mockDetail.mockResolvedValue(makeDetail(['CANCELLED']));

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(screen.queryByRole('button', { name: '确认委托' })).toBeNull();
    expect(screen.getByRole('button', { name: '取消委托' })).toBeInTheDocument();
  }, 180000);

  it('allowedNextStates 含 CANCELLED 时渲染「取消委托」按钮', async () => {
    mockDetail.mockResolvedValue(makeDetail(['CANCELLED']));

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(screen.getByRole('button', { name: '取消委托' })).toBeInTheDocument();
  }, 180000);

  it('点「确认委托」调用 confirm 端点, 并带上当前委托单 id', async () => {
    mockDetail.mockResolvedValue(makeDetail(['CONFIRMED']));
    mockConfirm.mockResolvedValue(makeDetail(['CONFIRMED']));

    renderDetail();
    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: '确认委托' }));

    await waitFor(() => {
      expect(mockConfirm).toHaveBeenCalledWith(123);
    });
  }, 180000);

  it('取消原因不足 5 个字时不发取消请求, 并给出错误提示', async () => {
    mockDetail.mockResolvedValue(makeDetail(['CANCELLED']));

    renderDetail();
    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: '取消委托' }));

    const modal = await waitFor(() => {
      const el = document.querySelector('.ant-modal');
      expect(el).toBeTruthy();
      return el as HTMLElement;
    });
    const textarea = modal.querySelector('textarea') as HTMLTextAreaElement;
    expect(textarea).toBeTruthy();
    fireEvent.change(textarea, { target: { value: '不要了' } });

    const okBtn = modal.querySelector('.ant-modal-footer .ant-btn-primary');
    expect(okBtn).toBeTruthy();
    fireEvent.click(okBtn as HTMLElement);

    await waitFor(() => {
      expect(screen.getByText('取消原因至少 5 个字')).toBeInTheDocument();
    });
    expect(mockCancel).not.toHaveBeenCalled();
  }, 180000);

  /**
   * 4.7 / 4.8 — 「编辑」按钮的显隐由**后端返回的 `editable`** 决定, 不是前端自己判状态。
   *
   * <p>管理端口径是 DRAFT / PENDING_CONFIRM 两态可编辑, 门户端是「DRAFT **且门户自建**」
   * 两个条件 (来源闸 + 状态闸) 才可编辑; 前端**不自己判状态机** —— 自己判就等于在前端
   * 复制一份状态口径, 漏改就会出现「亮着编辑按钮、点下去 409」。
   */
  it('editable=true 时渲染「编辑」按钮', async () => {
    mockDetail.mockResolvedValue({ ...makeDetail(['CANCELLED']), editable: true });

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(buttonByText('编辑')).not.toBeNull();
  }, 180000);

  it('editable 缺省 (老后端没给这个字段) 时不渲染「编辑」按钮', async () => {
    mockDetail.mockResolvedValue(makeDetail(['CANCELLED']));

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(buttonByText('编辑')).toBeNull();
  }, 180000);

  /**
   * 4.8 — 「我方代建」的单: **不渲染编辑按钮** + **渲染提示文案**。
   *
   * <p>客户自助编辑会把我方填的供应商与成本额永久抹掉 (后端明细是「删旧行 + 插新行」,
   * 客户送不回成本字段) ⇒ 后端把这类单的 `editable` 下成 false, 前端据此隐藏按钮,
   * 并告诉客户「为什么改不了、该找谁」。
   */
  it('editable=false 且 createdChannel=ADMIN 时: 不渲染编辑按钮 + 渲染「我方代建」提示', async () => {
    mockDetail.mockResolvedValue({
      ...makeDetail(['CANCELLED']),
      editable: false,
      createdChannel: 'ADMIN',
    });

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(buttonByText('编辑')).toBeNull();
    expect(screen.getByText('本委托单由我方代建，如需修改请联系客服')).toBeInTheDocument();
  }, 180000);

  /**
   * 门户自建的单 (或老后端没给 createdChannel) ⇒ **不渲染**提示 ——
   * 提示只对「我方代建」这一种情况有意义。
   */
  it('editable=false 且 createdChannel 缺省 → 不渲染「我方代建」提示', async () => {
    mockDetail.mockResolvedValue({ ...makeDetail(['CANCELLED']), editable: false });

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(screen.queryByText('本委托单由我方代建，如需修改请联系客服')).toBeNull();
  }, 180000);

  /**
   * 4.8 — 门户自建但**状态不允许** (editable=false 且 createdChannel=PORTAL) ⇒
   * **不渲染**提示。
   *
   * <p>这条锁的是「不可编辑」的**「状态不允许」那一类原因** —— 后端 4.8 把门户端的
   * 可编辑口径收窄成「DRAFT **且门户自建**」两个条件 (来源闸 + 状态闸), 所以门户自建
   * 但状态不对的单同样 editable=false。提示只对「我方代建」有意义 ⇒ 状态不允许的单
   * 不该被说成「我方代建」。
   */
  it('editable=false 且 createdChannel=PORTAL → 不渲染「我方代建」提示', async () => {
    mockDetail.mockResolvedValue({
      ...makeDetail(['CANCELLED']),
      editable: false,
      createdChannel: 'PORTAL',
    });

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(screen.queryByText('本委托单由我方代建，如需修改请联系客服')).toBeNull();
  }, 180000);

  /**
   * 4.7 Task 7 —— 货物明细表的**危险品列**。
   *
   * <p>`isDangerous` 是响应侧的 Integer (0/1) —— 详情页**只认 1** (与
   * `FreightOrderForm.tsx` 的 `toBool`、管理端口径同源)。非法值 (例如 2)
   * **不**当成「是危险品」。
   */
  it('货物明细里不是危险品行 → 危险品列渲染 "-"', async () => {
    mockDetail.mockResolvedValue(
      makeDetail(['CANCELLED'], [
        {
          id: 1,
          cargoNameCn: '陶瓷杯',
          isDangerous: 0,
          unNo: null,
          dangerClass: null,
        },
      ])
    );

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(screen.getByText('-')).toBeInTheDocument();
    expect(screen.queryByText('已申报危险品')).toBeNull();
  }, 180000);

  it('货物明细里是危险品但 UN 编号与类别都空 → 渲染兜底文案「已申报危险品」', async () => {
    mockDetail.mockResolvedValue(
      makeDetail(['CANCELLED'], [
        {
          id: 1,
          cargoNameCn: '陶瓷杯',
          isDangerous: 1,
          unNo: null,
          dangerClass: null,
        },
      ])
    );

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(screen.getByText('已申报危险品')).toBeInTheDocument();
  }, 180000);

  it('货物明细里是危险品且填了 UN 编号与类别 → 原样展示, 不补 "UN " 前缀', async () => {
    mockDetail.mockResolvedValue(
      makeDetail(['CANCELLED'], [
        {
          id: 1,
          cargoNameCn: '陶瓷杯',
          isDangerous: 1,
          unNo: 'UN3480',
          dangerClass: '9',
        },
      ])
    );

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    // 原样展示 —— 补前缀会渲染成 `UN UN3480`
    expect(screen.getByText('UN3480 · 9')).toBeInTheDocument();
  }, 180000);

  it('危险品列只认 1 —— isDangerous 是非法值 2 时不当成「是危险品」', async () => {
    mockDetail.mockResolvedValue(
      makeDetail(['CANCELLED'], [
        {
          id: 1,
          cargoNameCn: '陶瓷杯',
          isDangerous: 2,
          unNo: 'UN3480',
          dangerClass: '9',
        },
      ])
    );

    renderDetail();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    // 2 不是 1 → 不是危险品 → 渲染 '-', 不能把 UN 编号露出来
    expect(screen.getByText('-')).toBeInTheDocument();
    expect(screen.queryByText('UN3480 · 9')).toBeNull();
  }, 180000);
});
