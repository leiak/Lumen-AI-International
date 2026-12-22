/**
 * 4.7 — 门户端委托单「自助编辑」页测试。
 *
 * 重点守住九件事:
 *   1. 进编辑页会把明细回填进表单 —— 不然客户看到的是一张空表, 改完把原来的货抹了。
 *   2. 提交调的是 update(id, payload) —— **不是** create。
 *   3. 后端说 editable=false 时不渲染编辑表单 —— 「能不能编辑」由后端说了算。
 *   4. **表单没暴露的字段也被提交** —— 后端是「删旧行 + 插新行」, 不带回就抹掉了。
 *   5. 详情加载失败 → **不渲染表单** —— 否则客户能在空表单上提交出破坏性的 PUT。
 *   6. 响应侧的 Integer 布尔字段 → 请求侧的 Boolean (1 → true / 0 → false / 非法值 → null)。
 *   7. 提交失败时显示**后端给的真实原因** (例如 409_102), 不是一句「更新失败」。
 *   8. 路由参数不是数字 → 回列表, 不拿 NaN 去请求后端。
 *   9. 危险品申报的回填不能丢 —— 回填坏了 = 客户编辑一次就把申报悄悄抹掉。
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

/**
 * 造一份详情 —— `editable` 由参数给 (后端算好的标志);
 * `stackable` 给响应侧 `CargoView.isStackable` 的 Integer 原值 (0/1/其它);
 * `dangerous` 给危险品申报 (响应侧 `CargoView.isDangerous` = 1 + unNo + dangerClass)。
 */
function makeDetail(
  editable: boolean,
  stackable: number | null = 1,
  dangerous = false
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
        // 响应侧是 Integer (0/1), 请求侧要 Boolean —— 但**不能指望后端兜底**:
        // Jackson 对「数字→布尔」走的是 `!=0` 的隐式强转 (实测 2 → true, **不抛异常**),
        // 类型不符只会被**静默**按 `!=0` 处理。所以前端必须自己转成真 Boolean / null。
        isStackable: stackable,
        // 4.7 Task 7 —— 危险品申报 (响应侧是 Integer 1 + 两个字符串)。
        ...(dangerous
          ? { isDangerous: 1, unNo: 'UN3480', dangerClass: '9' }
          : {}),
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
        // 响应侧 Integer → 请求侧 Boolean, 同上。
        isMandatory: 1,
      },
    ],
    allowedNextStates: ['CANCELLED'],
    editable,
  };
}

function renderEdit(path = '/freight-orders/123/edit') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/freight-orders/:id/edit" element={<FreightOrderEdit />} />
        {/* 列表页占位 —— 非数字 id 时页面会跳回这里。 */}
        <Route path="/freight-orders" element={<div>委托单列表</div>} />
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
  }, 180000);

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
  }, 180000);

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
  }, 180000);

  it('后端说 editable=false 时不渲染编辑表单', async () => {
    mockDetail.mockResolvedValue(makeDetail(false));

    renderEdit();

    await waitFor(() => {
      expect(mockDetail).toHaveBeenCalled();
    });
    // 表单没渲染出来 —— 品名输入框不存在
    expect(screen.queryByDisplayValue('陶瓷杯')).toBeNull();
  }, 180000);

  it('详情加载失败 → 只显示错误, 不渲染表单 —— 不能让人在空表单上提交出破坏性的 PUT', async () => {
    mockDetail.mockRejectedValue(new Error('boom'));

    renderEdit();

    // 错误提示出现了
    await waitFor(() => {
      expect(screen.getByText('委托单详情加载失败')).toBeInTheDocument();
    });
    // 表单**根本不挂载** —— 提交按钮不存在 (antd 会把「提交」渲染成「提 交」,
    // 所以按 /提\s*交/ 匹配)。别用 queryByText('品名') —— 那只是 placeholder,
    // 空表单里一样在, 断言是空的。
    expect(screen.queryByRole('button', { name: /提\s*交/ })).toBeNull();
    // 卡片标题也不在 (标题是 zhCN.freightOrder.editTitle)
    expect(screen.queryByText('编辑委托单')).toBeNull();
    // 最关键: 没提交过任何东西
    expect(mockUpdate).not.toHaveBeenCalled();

    // 失败态里必须有一个**真能点**的「返回列表」入口 —— 文案说「请返回列表重试」,
    // 界面上就得真有这个按钮 (不能只让客户按浏览器后退键)。
    fireEvent.click(buttonByText('返回列表'));
    // 点完确实跳到了列表页 (renderEdit 配了 /freight-orders 占位路由)
    expect(await screen.findByText('委托单列表')).toBeInTheDocument();
  }, 180000);

  it('路由参数不是数字 → 回列表, 不能拿 NaN 去请求后端', async () => {
    mockDetail.mockResolvedValue(makeDetail(true));

    renderEdit('/freight-orders/abc/edit');

    await waitFor(() => {
      expect(screen.getByText('委托单列表')).toBeInTheDocument();
    });
    // NaN 一次都不该发出去 (后端会收到 /customer/freight-order/NaN)
    expect(mockDetail).not.toHaveBeenCalled();
    expect(mockUpdate).not.toHaveBeenCalled();
  }, 180000);

  it('响应侧的 Integer 布尔字段提交时转成 Boolean (1 → true)', async () => {
    mockDetail.mockResolvedValue(makeDetail(true, 1));
    mockUpdate.mockResolvedValue(makeDetail(true, 1));

    renderEdit();
    await waitFor(() => {
      expect(screen.getByDisplayValue('陶瓷杯')).toBeInTheDocument();
    });

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockUpdate).toHaveBeenCalled();
    });
    const payload = mockUpdate.mock.calls[0][1];
    // 后端 CargoRequest.isStackable 是 Boolean —— 把响应侧的 Integer 原样提交过去,
    // 发出去的 JSON 里是数字, 与后端契约不符 (而且 Jackson 对「数字→布尔」的
    // 转换并不是我们以为的 0/1 语义)。
    expect(payload.cargo[0].isStackable).toBe(true);
    expect(payload.serviceItems[0].isMandatory).toBe(true);
  }, 180000);

  it('响应侧的 Integer 布尔字段提交时转成 Boolean (0 → false)', async () => {
    mockDetail.mockResolvedValue(makeDetail(true, 0));
    mockUpdate.mockResolvedValue(makeDetail(true, 0));

    renderEdit();
    await waitFor(() => {
      expect(screen.getByDisplayValue('陶瓷杯')).toBeInTheDocument();
    });

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockUpdate).toHaveBeenCalled();
    });
    const payload = mockUpdate.mock.calls[0][1];
    expect(payload.cargo[0].isStackable).toBe(false);
  }, 180000);

  it('响应侧出现非法的布尔值 2 → 提交 null, 不能悄悄当成 true', async () => {
    mockDetail.mockResolvedValue(makeDetail(true, 2));
    mockUpdate.mockResolvedValue(makeDetail(true, 2));

    renderEdit();
    await waitFor(() => {
      expect(screen.getByDisplayValue('陶瓷杯')).toBeInTheDocument();
    });

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockUpdate).toHaveBeenCalled();
    });
    const payload = mockUpdate.mock.calls[0][1];
    // 2 不是 0 也不是 1 → 视为「未知」, 交 null。前端不能替客户猜一个 true/false
    // (猜错就是替客户改了货)。后端 replaceChildren 写库时会把 null 归一成 1
    // (`OrderServiceImpl`: `r.isStackable() == null ? 1 : ...`)。
    expect(payload.cargo[0].isStackable).toBeNull();
  }, 180000);

  /**
   * 4.7 Task 7 —— **危险品申报的回填路径**。
   *
   * <p>编辑回填是本轮新代码里**最容易静默丢数据**的一环: 回填坏了 = 客户编辑
   * 一次就把危险品申报**悄悄抹掉** (而且界面上看不出来 —— 开关回到默认的关)。
   * 所以这里给它一条回归守卫。
   */
  it('回填含危险品的委托单 → 开关是开的、UN 编号有值, 提交后 payload 仍带 isDangerous / unNo', async () => {
    mockDetail.mockResolvedValue(makeDetail(true, 1, true));
    mockUpdate.mockResolvedValue(makeDetail(true, 1, true));

    renderEdit();
    await waitFor(() => {
      expect(screen.getByDisplayValue('陶瓷杯')).toBeInTheDocument();
    });

    // 危险品开关是**开**的 (响应侧 isDangerous = 1 → 请求侧 boolean true)
    const sw = screen.getByRole('switch');
    expect(sw.getAttribute('aria-checked')).toBe('true');
    // UN 编号框回填了值
    expect(screen.getByDisplayValue('UN3480')).toBeInTheDocument();

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockUpdate).toHaveBeenCalled();
    });
    const payload = mockUpdate.mock.calls[0][1];
    // 提交后**仍然带**危险品申报 —— 没被回填路径吃掉
    expect(payload.cargo[0].isDangerous).toBe(true);
    expect(payload.cargo[0].unNo).toBe('UN3480');
    expect(payload.cargo[0].dangerClass).toBe('9');
  }, 180000);

  it('提交失败时显示后端给的真实原因, 而不是一句「更新失败」', async () => {
    mockDetail.mockResolvedValue(makeDetail(true));
    // 409_102 (ORDER_NOT_EDITABLE) —— 客户填表期间销售把单 submit 了。
    mockUpdate.mockRejectedValue({
      response: {
        data: { code: 409102, message: '当前状态 DRAFT 不可自助编辑' },
      },
    });

    renderEdit();
    await waitFor(() => {
      expect(screen.getByDisplayValue('陶瓷杯')).toBeInTheDocument();
    });

    fireEvent.click(buttonByText('提交'));

    // 后端的话要原样显示 —— 客户才知道该刷新还是该联系销售。
    expect(await screen.findByText('当前状态 DRAFT 不可自助编辑')).toBeInTheDocument();
  }, 180000);
});
