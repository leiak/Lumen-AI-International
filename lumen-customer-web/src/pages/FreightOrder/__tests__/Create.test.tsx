/**
 * 4.6 — 门户端委托下单页测试。
 *
 * 重点守住四件事:
 *   1. 提交给后端的 payload **不含 customerId** —— 客户归属由后端从 JWT 注入。
 *   2. 服务项的 feeType / calcBasis 走**受控词表** (下拉), 不是自由输入 ——
 *      自由输入必然被后端 400_106 打回。
 *   3. **货物明细与服务项各至少一行** —— 后端 `OrderServiceImpl.requireCargo` /
 *      `requireServiceItems` 对空集合抛 400_101 / 400_102, 前端必须先挡住,
 *      不能把一个必被后端拒绝的 payload 发出去 (更不能只弹一句「下单失败」)。
 *   4. 提交失败时显示**后端给的真实原因** (例如 400_106 的枚举取值非法),
 *      而不是一句笼统的「下单失败, 请稍后重试」。
 *
 * <p><b>各用例的超时统一写成 90000</b> —— antd 的 Select 在 jsdom 下开关很慢,
 * 单条用例本机要 10~30s。这个数字**必须写在 `it()` 的第三个参数上**:
 * 配置文件与命令行 `--testTimeout` 都**盖不住**它 (实测 `--testTimeout=180000`
 * 覆盖不了 `it(name, fn, 30000)`)。留着 30000 时, 本机负载一高就随机超时,
 * 而且**每次失败的用例集合都不一样** —— 下一轮审查会把它当成回归重复查。
 */

import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter } from 'react-router-dom';
import FreightOrderCreate, {
  BUSINESS_TYPE_OPTIONS,
  TRADE_DIRECTION_OPTIONS,
  INCOTERMS_OPTIONS,
  SERVICE_TYPE_OPTIONS,
  FEE_TYPE_OPTIONS,
  CALC_BASIS_OPTIONS,
  FEE_CATEGORY_OPTIONS,
} from '../Create';
import { portalFreightOrderService } from '../../../services/portalFreightOrderService';
import type { FreightOrderRow } from '../../../types/freightOrder';

vi.mock('../../../services/portalFreightOrderService');
const mockCreate = vi.mocked(portalFreightOrderService.create);

/**
 * 按钮查找 —— 归一化掉所有空白。
 *
 * antd 的 `autoInsertSpaceInButton` 会给「两个汉字」的按钮文案中间插一个空格
 * (「提交」渲染成「提 交」), 所以这里不能直接用文案全等去比。
 */
function buttonByText(text: string): HTMLElement {
  const hit = screen
    .queryAllByRole('button')
    .find((b) => (b.textContent ?? '').replace(/\s+/g, '') === text);
  if (!hit) throw new Error(`找不到按钮: ${text}`);
  return hit;
}

/** 打开下拉并选中指定 label 的选项 —— antd Select 的 option 带 title=label。 */
async function pickOption(labelText: string, optionTitle: string) {
  const input = screen.getByLabelText(labelText) as HTMLInputElement;
  const select = input.closest('.ant-select');
  expect(select).not.toBeNull();
  fireEvent.mouseDown(select!.querySelector('.ant-select-selector') as HTMLElement);

  const dropdown = await waitFor(() => {
    const hit = Array.from(document.querySelectorAll('.ant-select-dropdown'))
      .filter((d) => !d.classList.contains('ant-select-dropdown-hidden'))
      .find((d) => d.querySelector(`.ant-select-item-option[title="${optionTitle}"]`));
    expect(hit).toBeTruthy();
    return hit!;
  });
  const opt = dropdown.querySelector(
    `.ant-select-item-option[title="${optionTitle}"]`
  ) as HTMLElement;
  fireEvent.click(opt);
}

/** 填满 4 个必填的受控下拉 —— 业务类型 / 贸易方向 / 贸易条款 / 服务类型。 */
async function fillRequiredSelects() {
  await pickOption('业务类型', '海运整箱 (OCEAN_FCL)');
  await pickOption('贸易方向', '出口 (EXPORT)');
  await pickOption('贸易条款', '装运港船上交货 (FOB)');
  await pickOption('服务类型', '门到门 (D2D)');
}

/**
 * 加一行货物明细 —— 品名必填。
 *
 * 4.7 起**后端也强制**: `CargoRequest.cargoNameCn` 有 `@NotBlank`, DDL 里
 * `t_order_cargo.cargo_name_cn` 已 `NOT NULL` (V44) —— 所以前端这条
 * `required: true` **不再是单边加严**, 两边都有约束。
 *
 * ⚠️ 但**不是完全同口径**, 差在 trim 上: antd 的 `required` 走
 * `@rc-component/async-validator` 的 `isEmptyValue(value, 'string')` ——
 * **只把 `''` 当空, 不 trim**; 而后端 `@NotBlank` 是 **trim 后长度 > 0**。
 * 所以纯空格品名 `"  "` **前端放行、后端 400** (PARAM_INVALID) —— 由后端挡下,
 * 不会落库。前端补 `whitespace: true` 要同时动 admin-web 与 customer-web 两个
 * 表单, 不在本轮范围内。
 *
 * 品名那个 Form.Item 现在**有 label** (4.7 Task 7 的代码质量收尾给这一行的
 * 8 个控件统一补了恒显 label, 免得控件不在一条水平线上); 这里仍然用
 * `getByPlaceholderText` 找 —— placeholder 在整页里唯一。
 */
async function addCargoRow(cargoName = '锂电池') {
  fireEvent.click(buttonByText('添加货物明细'));
  const input = await waitFor(() => {
    const el = screen.getByPlaceholderText('品名') as HTMLInputElement;
    expect(el).toBeTruthy();
    return el;
  });
  fireEvent.change(input, { target: { value: cargoName } });
}

/**
 * 加一行服务项 —— 费用名称 / 费用类型 / 计费基准 都是必填
 * (后端 ServiceItemRequest 的 @NotBlank + 受控词表)。
 */
async function addServiceRow(feeName = '海运费') {
  fireEvent.click(buttonByText('添加服务项'));
  const nameInput = await waitFor(() => {
    const el = screen.getByLabelText('费用名称') as HTMLInputElement;
    expect(el).toBeTruthy();
    return el;
  });
  fireEvent.change(nameInput, { target: { value: feeName } });
  await pickOption('费用类型', '海运费 (OCEAN_FREIGHT)');
  await pickOption('计费基准', '按票 (PER_SHIPMENT)');
}

function renderCreate() {
  return render(
    <MemoryRouter initialEntries={['/freight-orders/new']}>
      <FreightOrderCreate />
    </MemoryRouter>
  );
}

describe('FreightOrder 下单页', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockCreate.mockResolvedValue({ id: 42 } as FreightOrderRow);
  });

  it('提交时 payload 不含 customerId (客户归属由后端从 JWT 注入)', async () => {
    renderCreate();
    await fillRequiredSelects();
    await addCargoRow();
    await addServiceRow();

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockCreate).toHaveBeenCalledTimes(1);
    });
    const payload = mockCreate.mock.calls[0][0];
    // 用 `Object.keys` 断言: 直接证明**这个键根本不存在**于 payload 的自有可枚举属性里
    // (`Object.keys` 会把值为 undefined 的键也算进去) —— `toHaveProperty` 内部用
    // `hasOwnProperty` 判存在性, 对 `{customerId: undefined}` 同样算「有」,
    // 所以两种写法**行为等价**, 都能挡住这种写法; 换成 `Object.keys` 只是让
    // 「这个键根本不存在」这个意图更直白, **没有**增加严谨度。
    expect(Object.keys(payload)).not.toContain('customerId');
    // 4 个必填受控下拉的取值确实传上去了。
    expect(payload.businessType).toBe('OCEAN_FCL');
    expect(payload.tradeDirection).toBe('EXPORT');
    expect(payload.incoterms).toBe('FOB');
    expect(payload.serviceType).toBe('D2D');
  }, 180000);

  it('提交失败时显示后端给的真实原因, 而不是一句「下单失败」', async () => {
    // 后端 400_106 (ENUM_VALUE_INVALID) —— 兜底文案「下单失败, 请稍后重试」
    // 对客户毫无用处, 得把后端真正说的原因显示出来。
    // 报文按后端 `OrderServiceImpl.requireEnum` 的真实格式:
    // `<field> 取值非法: <value> (合法取值: <a> / <b> / ...)`。
    mockCreate.mockRejectedValue({
      response: {
        data: {
          code: 400106,
          message:
            'feeType 取值非法: FREIGHT_X (合法取值: OCEAN_FREIGHT / AIR_FREIGHT / BAF / THC / DOC_FEE / CUSTOMS / DELIVERY / OTHER)',
        },
      },
    });

    renderCreate();
    await fillRequiredSelects();
    await addCargoRow();
    await addServiceRow();

    fireEvent.click(buttonByText('提交'));

    // 后端的话要原样显示 —— 客户才知道是自己填的哪一项不对。
    expect(
      await screen.findByText(
        'feeType 取值非法: FREIGHT_X (合法取值: OCEAN_FREIGHT / AIR_FREIGHT / BAF / THC / DOC_FEE / CUSTOMS / DELIVERY / OTHER)'
      )
    ).toBeInTheDocument();
  }, 180000);

  it('一行货物明细都不加就提交 → 不发请求, 并提示至少加一行货物明细', async () => {
    renderCreate();
    await fillRequiredSelects();

    fireEvent.click(buttonByText('提交'));

    // 后端 OrderServiceImpl.requireCargo 对空集合抛 400_101 (CARGO_EMPTY) ——
    // 前端必须自己挡住, 不能把必被拒绝的 payload 发出去。
    await waitFor(() => {
      expect(screen.getByText('请至少添加一行货物明细')).toBeInTheDocument();
    });
    expect(mockCreate).not.toHaveBeenCalled();
  }, 180000);

  it('加了货物明细但没加服务项就提交 → 不发请求, 并提示至少加一行服务项', async () => {
    renderCreate();
    await fillRequiredSelects();
    await addCargoRow();

    fireEvent.click(buttonByText('提交'));

    // 后端 requireServiceItems 对空集合抛 400_102 (SERVICE_ITEM_EMPTY)。
    await waitFor(() => {
      expect(screen.getByText('请至少添加一行服务项')).toBeInTheDocument();
    });
    expect(mockCreate).not.toHaveBeenCalled();
  }, 180000);

  it('货物明细与服务项各加一行后提交 → payload 里 cargo / serviceItems 都非空', async () => {
    renderCreate();
    await fillRequiredSelects();
    await addCargoRow('锂电池');
    await addServiceRow('海运费');

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockCreate).toHaveBeenCalledTimes(1);
    });
    const payload = mockCreate.mock.calls[0][0];
    expect(payload.cargo).toHaveLength(1);
    expect(payload.cargo[0].cargoNameCn).toBe('锂电池');
    expect(payload.serviceItems).toHaveLength(1);
    expect(payload.serviceItems[0].feeName).toBe('海运费');
  }, 180000);

  it('勾了危险品但没填 UN 编号 → 不发请求, 并提示「危险品必须填 UN 编号」', async () => {
    renderCreate();
    await fillRequiredSelects();
    await addCargoRow('锂电池');
    await addServiceRow('海运费');

    // antd 的 Switch 渲染成 role="switch" 的 button
    fireEvent.click(screen.getByRole('switch'));

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(screen.getByText('危险品必须填 UN 编号')).toBeInTheDocument();
    }, { timeout: 30000 });
    expect(mockCreate).not.toHaveBeenCalled();
  }, 180000);

  it('勾了危险品并填了 UN 编号与类别 → payload 带 isDangerous / unNo / dangerClass', async () => {
    renderCreate();
    await fillRequiredSelects();
    await addCargoRow('锂电池');
    await addServiceRow('海运费');

    fireEvent.click(screen.getByRole('switch'));

    const unNo = await waitFor(() => {
      const el = screen.getByPlaceholderText('UN1234') as HTMLInputElement;
      expect(el).toBeTruthy();
      return el;
    });
    fireEvent.change(unNo, { target: { value: 'UN3480' } });

    const dangerClass = screen.getByPlaceholderText('3 / 4.1 / 8') as HTMLInputElement;
    fireEvent.change(dangerClass, { target: { value: '9' } });

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockCreate).toHaveBeenCalledTimes(1);
    }, { timeout: 30000 });
    const payload = mockCreate.mock.calls[0][0];
    expect(payload.cargo).toHaveLength(1);
    // `isDangerous` 提交的是**真 boolean** (不是 1/0) —— 请求侧类型
    // `FreightOrderCargoInput.isDangerous` 就是 `boolean | null`。
    expect(payload.cargo[0].isDangerous).toBe(true);
    // `unNo` 原样提交 —— 前端**不补** `UN ` 前缀 (客户填什么就发什么;
    // 后端 `CargoRequest.unNo` 只有 `@Size(max = 16)`, 不校验格式)。
    expect(payload.cargo[0].unNo).toBe('UN3480');
    expect(payload.cargo[0].dangerClass).toBe('9');
  }, 180000);

  it('勾了危险品填了 UN 编号 → 又取消勾选 → payload 不带 UN 编号 / 类别', async () => {
    renderCreate();
    await fillRequiredSelects();
    await addCargoRow('锂电池');
    await addServiceRow('海运费');

    // 先勾上危险品, 把 UN 编号与类别都填上
    fireEvent.click(screen.getByRole('switch'));

    const unNo = await waitFor(() => {
      const el = screen.getByPlaceholderText('UN1234') as HTMLInputElement;
      expect(el).toBeTruthy();
      return el;
    });
    fireEvent.change(unNo, { target: { value: 'UN3480' } });

    const dangerClass = screen.getByPlaceholderText('3 / 4.1 / 8') as HTMLInputElement;
    fireEvent.change(dangerClass, { target: { value: '9' } });

    // **再取消勾选** —— 取消勾选**不会**自动清空那两个输入框, 它们的值还在表单里
    fireEvent.click(screen.getByRole('switch'));

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockCreate).toHaveBeenCalledTimes(1);
    }, { timeout: 30000 });
    const payload = mockCreate.mock.calls[0][0];
    expect(payload.cargo).toHaveLength(1);
    expect(payload.cargo[0].isDangerous).toBe(false);
    // **不能把 UN 编号 / 类别一起发出去** —— 后端 `OrderServiceImpl.replaceChildren`
    // 是无条件 `row.setUnNo(r.unNo())`, 原样发过去就落库成
    // 「`is_dangerous = 0` 但 `un_no = 'UN3480'`」的自相矛盾的行。
    expect(payload.cargo[0].unNo).toBeNull();
    expect(payload.cargo[0].dangerClass).toBeNull();
  }, 180000);

  it('服务项的 feeType / calcBasis 取自受控词表并随 payload 提交', async () => {
    renderCreate();
    await fillRequiredSelects();
    await addCargoRow();
    await addServiceRow();

    fireEvent.click(buttonByText('提交'));

    await waitFor(() => {
      expect(mockCreate).toHaveBeenCalledTimes(1);
    });
    const payload = mockCreate.mock.calls[0][0];
    expect(payload.serviceItems).toHaveLength(1);
    expect(payload.serviceItems[0].feeType).toBe('OCEAN_FREIGHT');
    expect(payload.serviceItems[0].calcBasis).toBe('PER_SHIPMENT');
    expect(payload.serviceItems[0].feeName).toBe('海运费');
  }, 180000);

  it('受控下拉的取值与后端 OrderConstants 的受控词表全集一致', () => {
    // 业务类型 —— OrderConstants.BUSINESS_TYPES
    expect(BUSINESS_TYPE_OPTIONS.map((o) => o.value)).toEqual([
      'OCEAN_FCL',
      'OCEAN_LCL',
      'AIR',
      'RAIL',
      'TRUCK',
      'EXPRESS',
      'MULTIMODAL',
      'WAREHOUSE',
    ]);
    // 贸易方向 —— OrderConstants.TRADE_DIRECTIONS
    expect(TRADE_DIRECTION_OPTIONS.map((o) => o.value)).toEqual([
      'EXPORT',
      'IMPORT',
      'TRANSIT',
      'TRANSIT_OVERLAND',
    ]);
    // 贸易条款 —— OrderConstants.INCOTERMS
    expect(INCOTERMS_OPTIONS.map((o) => o.value)).toEqual([
      'EXW',
      'FCA',
      'FOB',
      'CFR',
      'CIF',
      'CPT',
      'CIP',
      'DAP',
      'DPU',
      'DDP',
    ]);
    // 服务类型 —— OrderConstants.SERVICE_TYPES
    expect(SERVICE_TYPE_OPTIONS.map((o) => o.value)).toEqual([
      'D2D',
      'P2P',
      'D2P',
      'P2D',
    ]);
    // 费用类型 —— OrderConstants.FEE_TYPES
    expect(FEE_TYPE_OPTIONS.map((o) => o.value)).toEqual([
      'OCEAN_FREIGHT',
      'AIR_FREIGHT',
      'BAF',
      'THC',
      'DOC_FEE',
      'CUSTOMS',
      'DELIVERY',
      'OTHER',
    ]);
    // 计费基准 —— OrderConstants.CALC_BASES
    expect(CALC_BASIS_OPTIONS.map((o) => o.value)).toEqual([
      'PER_SHIPMENT',
      'PER_CONTAINER',
      'PER_BOX',
      'PER_KG',
      'PER_CBM',
      'PER_CARGO',
    ]);
    // 费用大类 —— OrderConstants.FEE_CATEGORIES
    expect(FEE_CATEGORY_OPTIONS.map((o) => o.value)).toEqual([
      'FREIGHT',
      'SURCHARGE',
      'CUSTOMS',
      'DELIVERY',
      'WAREHOUSE',
      'OTHER',
    ]);
  });

  it('下拉的标签一律写成「中文 (CODE)」—— 标签里都带上了自己的 CODE', () => {
    // 与 admin-web 的 `orderService.test.ts`「四个下拉的标签里都带上了自己的 CODE」同口径:
    // CODE 就是提交给后端的那个值, 用户在界面上能直接看到自己选的是什么码。
    for (const options of [
      BUSINESS_TYPE_OPTIONS,
      TRADE_DIRECTION_OPTIONS,
      INCOTERMS_OPTIONS,
      SERVICE_TYPE_OPTIONS,
      FEE_TYPE_OPTIONS,
      CALC_BASIS_OPTIONS,
      FEE_CATEGORY_OPTIONS,
    ]) {
      for (const o of options) {
        expect(o.label).toContain(o.value);
      }
    }
  });
});
