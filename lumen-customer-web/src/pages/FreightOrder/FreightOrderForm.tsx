/**
 * 4.7 — 门户端委托单表单页 (新建 / 编辑共用)。
 *
 * <p>**为什么是共用一个组件而不是两个页面** —— 4.7 之前只有「新建」; 4.7 加了「编辑」,
 * 两页的字段完全一样 (门户端两边都没有 customerId)。复制一份必然漂移:
 * 改了新建忘了改编辑, 客户在编辑页少一个字段, 后端按缺字段处理 → 400。
 * 所以这里是**一个组件两个模式**: `mode="create"` 提交调 create, `mode="edit"` 提交调 update,
 * 字段只有一份。
 *
 * <p>**编辑能不能做由后端说了算** —— `detail.editable` 是后端算好的 (门户端是
 * 「DRAFT **且门户自建**」两个条件才为 true: 状态闸 + 来源闸), 前端**不自己判状态**。
 * 点进编辑页发现不可编辑 → 直接回详情页。
 *
 * <p>**货物明细与服务项各至少一行** —— 后端 `OrderServiceImpl.requireCargo` /
 * `requireServiceItems` 对空集合抛 CARGO_EMPTY (400_101) / SERVICE_ITEM_EMPTY
 * (400_102), 前端在两个 `Form.List` 上各挂一条 rules 先挡住, 并把原因就地显示
 * 在对应卡片下面 (而不是发出去再收一句「下单失败」)。
 *
 * <p>**详情加载失败 → 不渲染表单** —— 这是**破坏性 bug 的闸门**: 明细加载失败后如果
 * 照样渲染一张空表单, 客户填完提交就会发一次 PUT, 后端 `replaceChildren`
 * (先删旧行 + 插新行) 把原来的 `cargoValue` / `model` / 尺寸三列**永久抹掉**。
 * 所以加载失败时只渲染错误提示 (Alert), 表单**根本不挂载** —— 填了也提交不了。
 *
 * <p><b>清不掉的字段 (后端语义, 不是前端漏做)</b> —— **单头**的列走 MyBatis-Plus
 * 默认的 `updateStrategy = NOT_NULL`: 请求里传 null 的可空列**不进 UPDATE 语句**,
 * 库里原值保留。所以客户把「备注 / 唛头 / 货物描述」这几个单头字段清空后提交,
 * 后端**不会**真的清空它。前端没法绕开 (除非改成「传一个哨兵值」的约定, 那是后端改动)。
 * (明细行不一样 —— 那是「删旧行 + 插新行」, 明细行里清空**能**清掉。)
 *
 * <p>提交成功后: 新建 → 回新单的详情页; 编辑 → 回原单的详情页。
 */

import React, { useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  DatePicker,
  Form,
  Input,
  InputNumber,
  Select,
  Space,
  Spin,
  Switch,
  message,
} from 'antd';
import type { Dayjs } from 'dayjs';
import dayjs from 'dayjs';
import { useNavigate } from 'react-router-dom';
import { portalFreightOrderService } from '../../services/portalFreightOrderService';
import type {
  FreightOrderCargo,
  FreightOrderCargoInput,
  FreightOrderServiceItem,
  FreightOrderServiceItemInput,
  FreightOrderUpdateRequest,
} from '../../types/freightOrder';
import { zhCN } from '../../locale/zh-CN';

const { TextArea } = Input;

/**
 * 下拉选项 —— value 是后端受控词表里的 ASCII 码, label 是「中文 (CODE)」。
 *
 * <p>标签一律写成「中文 (CODE)」—— CODE 就是提交给后端的那个值, 中英文都看得懂。
 * 与管理端 `lumen-admin-web/src/services/order/orderService.ts` 的同名选项
 * **逐条一致** —— 两个前端服务同一套业务词表, 文案不能各写各的。
 */
export interface FreightOrderOption {
  value: string;
  label: string;
}

/**
 * 业务类型 —— 取值与后端 `OrderConstants.BUSINESS_TYPES`
 * (lumen-parent/lumen-order/src/main/java/com/lumen/order/OrderConstants.java)
 * **逐个一致**, 一个不多一个不少。
 *
 * 本实现按后端词表**全集 8 个**实现 (计划书亦已是全集) —— 后端支持的
 * EXPRESS (快递) / MULTIMODAL (多式联运) / WAREHOUSE (仓储) 都能在下单页选到,
 * 客户不必提工单让客服代下单。
 */
export const BUSINESS_TYPE_OPTIONS: FreightOrderOption[] = [
  { value: 'OCEAN_FCL', label: '海运整箱 (OCEAN_FCL)' },
  { value: 'OCEAN_LCL', label: '海运拼箱 (OCEAN_LCL)' },
  { value: 'AIR', label: '空运 (AIR)' },
  { value: 'RAIL', label: '铁路 (RAIL)' },
  { value: 'TRUCK', label: '陆运 (TRUCK)' },
  { value: 'EXPRESS', label: '快递 (EXPRESS)' },
  { value: 'MULTIMODAL', label: '多式联运 (MULTIMODAL)' },
  { value: 'WAREHOUSE', label: '仓储 (WAREHOUSE)' },
];

/**
 * 贸易方向 —— 取值与后端 `OrderConstants.TRADE_DIRECTIONS` 逐个一致 (4 个)。
 *
 * 本实现按后端词表**全集 4 个**实现 (计划书亦已是全集)。
 */
export const TRADE_DIRECTION_OPTIONS: FreightOrderOption[] = [
  { value: 'EXPORT', label: '出口 (EXPORT)' },
  { value: 'IMPORT', label: '进口 (IMPORT)' },
  { value: 'TRANSIT', label: '过境 (TRANSIT)' },
  { value: 'TRANSIT_OVERLAND', label: '过境陆运 (TRANSIT_OVERLAND)' },
];

/**
 * 贸易条款 —— 取值与后端 `OrderConstants.INCOTERMS` 逐个一致 (10 个)。
 *
 * 本实现按后端词表**全集 10 个**实现 (计划书亦已是全集)。
 */
export const INCOTERMS_OPTIONS: FreightOrderOption[] = [
  { value: 'EXW', label: '工厂交货 (EXW)' },
  { value: 'FCA', label: '货交承运人 (FCA)' },
  { value: 'FOB', label: '装运港船上交货 (FOB)' },
  { value: 'CFR', label: '成本加运费 (CFR)' },
  { value: 'CIF', label: '成本、保险费加运费 (CIF)' },
  { value: 'CPT', label: '运费付至 (CPT)' },
  { value: 'CIP', label: '运费和保险费付至 (CIP)' },
  { value: 'DAP', label: '目的地交货 (DAP)' },
  { value: 'DPU', label: '目的地卸货交货 (DPU)' },
  { value: 'DDP', label: '完税后交货 (DDP)' },
];

/**
 * 服务类型 —— 取值与后端 `OrderConstants.SERVICE_TYPES` 一致 (4 个, 计划里已经是全集)。
 *
 * DDP 是贸易条款 (Incoterm), 不在 SERVICE_TYPES 里 —— 放在这里后端必然
 * 400_106 (受控词表校验失败)。
 */
export const SERVICE_TYPE_OPTIONS: FreightOrderOption[] = [
  { value: 'D2D', label: '门到门 (D2D)' },
  { value: 'P2P', label: '港到港 (P2P)' },
  { value: 'D2P', label: '门到港 (D2P)' },
  { value: 'P2D', label: '港到门 (P2D)' },
];

/** 费用类型 —— 取值与后端 `OrderConstants.FEE_TYPES` 一致。 */
export const FEE_TYPE_OPTIONS: FreightOrderOption[] = [
  { value: 'OCEAN_FREIGHT', label: '海运费 (OCEAN_FREIGHT)' },
  { value: 'AIR_FREIGHT', label: '空运费 (AIR_FREIGHT)' },
  { value: 'BAF', label: '燃油附加费 (BAF)' },
  { value: 'THC', label: '港口操作费 (THC)' },
  { value: 'DOC_FEE', label: '单证费 (DOC_FEE)' },
  { value: 'CUSTOMS', label: '清关费 (CUSTOMS)' },
  { value: 'DELIVERY', label: '派送费 (DELIVERY)' },
  { value: 'OTHER', label: '其他 (OTHER)' },
];

/** 计费基准 —— 取值与后端 `OrderConstants.CALC_BASES` 一致。 */
export const CALC_BASIS_OPTIONS: FreightOrderOption[] = [
  { value: 'PER_SHIPMENT', label: '按票 (PER_SHIPMENT)' },
  { value: 'PER_CONTAINER', label: '按箱 (PER_CONTAINER)' },
  { value: 'PER_BOX', label: '按件 (PER_BOX)' },
  { value: 'PER_KG', label: '按公斤 (PER_KG)' },
  { value: 'PER_CBM', label: '按方 (PER_CBM)' },
  { value: 'PER_CARGO', label: '按货物 (PER_CARGO)' },
];

/** 费用大类 —— 取值与后端 `OrderConstants.FEE_CATEGORIES` 一致。 */
export const FEE_CATEGORY_OPTIONS: FreightOrderOption[] = [
  { value: 'FREIGHT', label: '运费 (FREIGHT)' },
  { value: 'SURCHARGE', label: '附加费 (SURCHARGE)' },
  { value: 'CUSTOMS', label: '清关 (CUSTOMS)' },
  { value: 'DELIVERY', label: '派送 (DELIVERY)' },
  { value: 'WAREHOUSE', label: '仓储 (WAREHOUSE)' },
  { value: 'OTHER', label: '其他 (OTHER)' },
];

interface FormValues {
  businessType: string;
  tradeDirection: string;
  incoterms: string;
  serviceType: string;
  originAddress?: string;
  destAddress?: string;
  cargoReadyDate?: Dayjs;
  etd?: Dayjs;
  eta?: Dayjs;
  containerQty?: number;
  containerTypeCode?: string;
  marksAndNos?: string;
  cargoDescription?: string;
  settlementCurrency?: string;
  remark?: string;
  cargo?: Array<Partial<FreightOrderCargoInput>>;
  serviceItems?: Array<Partial<FreightOrderServiceItemInput>>;
}

/**
 * 响应侧货物行 → 请求侧货物行。
 *
 * <p><b>为什么要整行带过去, 而不是只带表单暴露的那几项</b> ——
 * 后端编辑是「**删旧行 + 插新行**」 (`OrderServiceImpl.replaceChildren`:
 * `cargoMapper.delete(...)` 之后按请求重建), 所以**表单没暴露的字段不会被保留**,
 * 提交就等于被抹掉。
 *
 * <p>而**管理端建的委托单客户也能在门户里编辑** —— 门户列表按 customerId 过滤,
 * 不区分是谁建的。于是客户打开一张管理端填了 `cargoValue` / `model` / 尺寸三列 /
 * `cargoNameEn` 的委托单, 提交一次编辑, 那些字段就全被清空了。
 * 同型问题还有 `isStackable`: 表单不暴露它 → 提交 null → 后端
 * `replaceChildren` 写 `r.isStackable() == null ? 1 : ...` → **被默默改成 1**。
 *
 * <p>所以这里**整行回传**, 表单暴露的字段覆盖在上面, 没暴露的原样带走。
 *
 * <p><b>布尔字段要从 Integer 转 Boolean</b> —— 响应侧是 `Integer` (0/1),
 * 请求侧要 `Boolean`。**不能指望后端兜底**: Jackson 对「数字→布尔」走的是
 * `!=0` 的隐式强转 (实测 2 → true, **不抛异常**), 类型不符只会被**静默**按
 * `!=0` 处理 —— 所以前端必须自己转成真 `Boolean` / `null`。
 */
function cargoToInput(c: FreightOrderCargo): FreightOrderCargoInput {
  const { id: _id, ...rest } = c;
  void _id;
  return {
    ...rest,
    isStackable: toBool(c.isStackable),
    isDangerous: toBool(c.isDangerous),
  };
}

/**
 * 服务项行 —— 货物行同款「整行带走」, `isMandatory` 从 Integer 转 Boolean。
 *
 * <p><b>`source` 要显式丢掉</b> —— 后端 `ServiceItemRequest` 里没有 `source`
 * (它由后端写入时硬编码成 `OrderConstants.SRC_MANUAL`)。
 *
 * <p><b>但内部成本字段带不回来</b> —— `supplierId` (我方供应商) / `costAmount`
 * (我方成本额) **不在整行回传的范围里**: 读出侧已被后端 `withoutInternalCost()`
 * 裁掉 (客户读不到), 写入侧又被 `stripInternalCost` 强制置 null (客户写不进去)。
 * 所以**管理端建的**委托单 (管理端填过内部成本的那些) 被客户自助编辑一次后,
 * 我方的供应商与成本额就**永久丢失** —— 这是后端 Task 5a 登记的已知风险
 * (「管理端建的委托单客户也能编辑」), 前端**没法**绕开:
 * 客户手上根本没有这两个值, 回传不了。
 * (门户自己建的委托单这两个字段本来就是 null —— 不存在「丢失」。)
 */
function serviceItemToInput(s: FreightOrderServiceItem): FreightOrderServiceItemInput {
  const { id: _id, source: _source, ...rest } = s;
  void _id;
  void _source;
  return {
    ...rest,
    isMandatory: toBool(s.isMandatory),
  };
}

/**
 * 提交前的货物行归一化 —— **不是危险品就把 UN 编号 / 类别一并清掉**。
 *
 * <p>**为什么**: 危险品开关被取消勾选后, 表单里 `unNo` / `dangerClass` 的值
 * **还在** (取消勾选不会自动清空那两个输入框 —— 它们此时只是「不再必填」),
 * 原样提交就会落库成 `is_dangerous = 0` 但 `un_no = 'UN3480'` 的
 * **自相矛盾的行**: 后端 `OrderServiceImpl.replaceChildren` 是**无条件**
 * `row.setUnNo(r.unNo())` / `row.setDangerClass(r.dangerClass())`。
 *
 * <p><b>影响确实轻</b> —— 两个界面上都看不见这种行 (门户对假值渲染 `'-'`,
 * 管理端根本不显示 `unNo`), 单头 `t_order.is_dangerous` 由明细派生也仍然正确。
 * 但它是**本轮新引入的组合**: 本轮之前门户没有这个开关, `unNo` 与
 * `isDangerous` 永远一致, 不可能出现这种行。
 *
 * <p><b>清掉就真的清掉了 —— 不存在「null 被忽略、老库残留 UN 编号」的坑</b>:
 * 货物明细是**删旧行 + 插新行** (`OrderServiceImpl.replaceChildren` 里只有
 * `cargoMapper.delete(...)` 与 `cargoMapper.insert(row)`; 全仓 `cargoMapper.`
 * 只有 delete / insert / selectCount / selectList, **没有任何 `updateById`** ——
 * 复核于 2026-11-18, delete 在 768 行、insert 在 796 行) → 传 null 就是插一行
 * null 进去, 与 MyBatis-Plus 默认的 `updateStrategy = NOT_NULL` **无关**
 * (那条规则只管**单头**列的 UPDATE, 明细行根本不走 UPDATE)。
 *
 * <p><b>前端替用户决定「没勾就不算危险品」</b> —— 与后端**单头聚合**的口径
 * 一致 (`t_order.is_dangerous` 只看 `isDangerous`: `summary.anyDangerous()`;
 * **明细行本身后端并不强制**「不是危险品就必须没有 UN 编号」—— 它只是无条件
 * `setUnNo(r.unNo())` 落库)。清掉它们不是「丢数据」, 是把行**恢复成自洽**。
 */
function normalizeCargoInput(
  c: Partial<FreightOrderCargoInput>
): Partial<FreightOrderCargoInput> {
  if (c.isDangerous === true) return c;
  return { ...c, unNo: null, dangerClass: null };
}

/**
 * Integer (0/1) → Boolean | null。
 *
 * <p>只有 0 / 1 认; 别的值一律当「未知」(null) —— 别把 2 悄悄当成 true。
 *
 * <p><b>为什么必须前端自己转, 不能指望后端兜底</b> —— Jackson 对「数字→布尔」
 * 走的是 `!=0` 的隐式强转 (实测: 1 → true, 0 → false, 2 → true, -1 → true,
 * null → null), 类型不符**不抛异常**, 只会**静默**按 `!=0` 处理。所以前端
 * 必须自己转: 只认 0/1, 其余值交 null (把 2 猜成 true 就是替客户做主)。
 */
function toBool(v: number | null | undefined): boolean | null {
  if (v == null) return null;
  if (v === 1) return true;
  if (v === 0) return false;
  return null;
}

/**
 * 表单属性 —— **判别联合**, 让「编辑模式必须带 orderId」由**编译器**守住。
 *
 * <p>写成 `mode: 'create' | 'edit'; orderId?: number` 的话, `mode="edit"` 不传 id
 * 也能编过 → 运行时 `detail(undefined)` → URL 变成 `/customer/freight-order/undefined`。
 * 判别联合下 `orderId?: never` 让 create 模式**不能**带 id, edit 模式**必须**带 id。
 */
export type FreightOrderFormProps =
  | { mode: 'create'; orderId?: never }
  | { mode: 'edit'; orderId: number };

const FreightOrderForm: React.FC<FreightOrderFormProps> = (props) => {
  const navigate = useNavigate();
  const [form] = Form.useForm<FormValues>();
  const [loading, setLoading] = useState(props.mode === 'edit');
  const [submitting, setSubmitting] = useState(false);
  /**
   * 详情加载失败 —— **只渲染错误提示, 不渲染表单**。
   *
   * <p>为什么这么严: 明细没加载出来却渲染一张空表单, 客户填完提交就会发 PUT,
   * 后端 `replaceChildren` 把原来的货物字段**永久抹掉**。宁可不给表单。
   */
  const [loadFailed, setLoadFailed] = useState(false);
  const editing = props.mode === 'edit';

  /**
   * 实时监听货物明细行 —— 决定该行的 UN 编号 / 类别是否必填。
   *
   * <p>⚠️ **别用闭包里的旧 values** —— 校验器触发时拿到的可能是上一轮的表单值
   * (antd 的 `validateFields` 与规则闭包之间存在时序差), 所以这里用
   * `Form.useWatch` 订阅**当前**表单值, 而不是从 `onValuesChange` 里存一份 state。
   *
   * <p>⚠️ **这个 hook 必须排在下面两个提前 `return` 之前** (`loadFailed` /
   * `loading`) —— 否则 hook 数量会随加载状态变化, 违反 hook 顺序规则。
   */
  const cargoRows = Form.useWatch('cargo', form) as
    | Array<{ isDangerous?: boolean }>
    | undefined;
  const isDangerousRow = (index: number): boolean =>
    cargoRows?.[index]?.isDangerous === true;

  /**
   * 编辑模式: 拉明细回填。
   *
   * <p>**能不能编辑由后端说了算** —— `detail.editable` (门户端是「DRAFT **且门户自建**」
   * 两个条件才为 true: 状态闸 + 来源闸)。
   * 不可编辑就直接回详情页, 不让客户在编辑页里白填一遍。
   */
  useEffect(() => {
    if (props.mode !== 'edit') return;
    const currentId = props.orderId;
    let alive = true;
    /** 已经跳走了 (不可编辑 → 回详情页) —— 这种情况下**不**把 loading 放下来,
     *  免得客户在跳走之前看见一张空表单。 */
    let redirected = false;
    (async () => {
      try {
        const d = await portalFreightOrderService.detail(currentId);
        if (!alive) return;
        if (d.editable !== true) {
          redirected = true;
          navigate(`/freight-orders/${currentId}`);
          return;
        }
        form.setFieldsValue({
          businessType: d.businessType ?? undefined,
          tradeDirection: d.tradeDirection ?? undefined,
          incoterms: d.incoterms ?? undefined,
          serviceType: d.serviceType ?? undefined,
          originAddress: d.originAddress ?? undefined,
          destAddress: d.destAddress ?? undefined,
          cargoReadyDate: d.cargoReadyDate ? dayjs(d.cargoReadyDate) : undefined,
          etd: d.etd ? dayjs(d.etd) : undefined,
          eta: d.eta ? dayjs(d.eta) : undefined,
          containerQty: d.containerQty ?? undefined,
          containerTypeCode: d.containerTypeCode ?? undefined,
          marksAndNos: d.marksAndNos ?? undefined,
          cargoDescription: d.cargoDescription ?? undefined,
          settlementCurrency: d.settlementCurrency ?? undefined,
          remark: d.remark ?? undefined,
          // 明细行**整行**回填 —— 不是只回填表单暴露的那几项 (见 cargoToInput 的注释:
          // 后端编辑是「删旧行 + 插新行」, 没暴露的字段不带走就会被抹掉)。
          cargo: (d.cargo ?? []).map(cargoToInput),
          serviceItems: (d.serviceItems ?? []).map(serviceItemToInput),
        });
      } catch {
        // **不弹 toast**: 错误态由下面的 Alert 显示 (组件卸载后弹 toast 会弹在别的页面上,
        // 所以这里也用 alive 守着)。表单**不渲染** —— 客户填了也提交不了。
        if (alive) setLoadFailed(true);
      } finally {
        if (alive && !redirected) setLoading(false);
      }
    })();
    return () => {
      alive = false;
    };
  }, [props.mode, props.orderId, form, navigate]);

  const onSubmit = async () => {
    let values: FormValues;
    try {
      values = await form.validateFields();
    } catch {
      return;
    }
    const payload: FreightOrderUpdateRequest = {
      businessType: values.businessType,
      tradeDirection: values.tradeDirection,
      incoterms: values.incoterms,
      serviceType: values.serviceType,
      originAddress: values.originAddress ?? null,
      destAddress: values.destAddress ?? null,
      cargoReadyDate: values.cargoReadyDate
        ? values.cargoReadyDate.format('YYYY-MM-DD')
        : null,
      etd: values.etd ? values.etd.format('YYYY-MM-DD') : null,
      eta: values.eta ? values.eta.format('YYYY-MM-DD') : null,
      containerQty: values.containerQty ?? null,
      containerTypeCode: values.containerTypeCode ?? null,
      marksAndNos: values.marksAndNos ?? null,
      cargoDescription: values.cargoDescription ?? null,
      settlementCurrency: values.settlementCurrency ?? null,
      remark: values.remark ?? null,
      // **整行提交** —— 表单暴露的字段是用户在页面上改过的, 没暴露的字段是
      // 回填时带过来的原值, 一并提交 (后端 replaceChildren 是「删旧行 + 插新行」,
      // 不提交 = 被抹掉)。请求侧类型里压根没有 id, 所以不用剔。
      //
      // 归一化: 不是危险品就把 UN 编号 / 类别一并清掉 (见 normalizeCargoInput)。
      cargo: (values.cargo ?? []).map(normalizeCargoInput),
      serviceItems: values.serviceItems ?? [],
    };
    setSubmitting(true);
    try {
      if (props.mode === 'edit') {
        await portalFreightOrderService.update(props.orderId, payload);
        message.success('委托单已更新');
        // 先撤掉 loading 再导航 —— 导航后组件就卸载了, 之后再 setState 就是
        // 「卸载后 setState」(React 18 不告警, 但与本文件 effect 用 alive 守卫的口径不一致)。
        setSubmitting(false);
        navigate(`/freight-orders/${props.orderId}`);
      } else {
        const created = await portalFreightOrderService.create(payload);
        message.success('委托单已提交');
        setSubmitting(false);
        navigate(`/freight-orders/${created.id}`);
      }
    } catch (e) {
      // **后端的真实原因要显示出来** —— http.ts 的响应拦截器只处理 401, 其余错误
      // 原样 reject, 所以 `err.response.data` 就是后端的 `R` 体, 里面的 `message`
      // 是可展示文案 (例如 409_102「当前状态 DRAFT 不可自助编辑」、
      // 409_103「委托单已被他人修改, 请刷新后重试」、400_106「枚举取值非法」)。
      // 编辑路径最典型的失败就是 409 —— 客户填表的这段时间里销售把单 submit 了
      // (DRAFT → PENDING_CONFIRM), 门户端随即不可编辑。
      // 网络断了 / 500 那种没有 body 的情况 `msg` 是 undefined → 走兜底文案。
      const msg = (e as { response?: { data?: { message?: string } } })?.response?.data
        ?.message;
      message.error(
        msg ||
          (props.mode === 'edit' ? '更新失败, 请稍后重试' : '下单失败, 请稍后重试')
      );
      setSubmitting(false);
    }
  };

  if (loadFailed) {
    return (
      <Card>
        <Alert
          type="error"
          message="委托单详情加载失败"
          description="请返回列表重试"
          // 文案说「请返回列表重试」, 界面上就得**真有**这个入口 ——
          // 只留一句文案而不给按钮, 客户只能靠浏览器后退键, 那不叫「返回列表」。
          // `replace: true` —— 与 `Edit.tsx` 里那条兜底跳转 (`<Navigate replace>`)
          // 同一口径: 客户点完「返回列表」再按浏览器后退, 不该回到这条**加载失败**
          // 的编辑 URL 上再失败一次。
          action={
            <Button
              size="small"
              onClick={() => navigate('/freight-orders', { replace: true })}
            >
              返回列表
            </Button>
          }
        />
      </Card>
    );
  }

  if (loading) {
    return <Spin />;
  }

  return (
    <Card title={editing ? zhCN.freightOrder.editTitle : zhCN.freightOrder.createTitle}>
      <Form<FormValues> form={form} layout="vertical">
        <Form.Item
          name="businessType"
          label={zhCN.freightOrder.column.businessType}
          rules={[{ required: true }]}
        >
          <Select options={BUSINESS_TYPE_OPTIONS} />
        </Form.Item>
        <Form.Item
          name="tradeDirection"
          label={zhCN.freightOrder.column.tradeDirection}
          rules={[{ required: true }]}
        >
          <Select options={TRADE_DIRECTION_OPTIONS} />
        </Form.Item>
        <Form.Item
          name="incoterms"
          label={zhCN.freightOrder.column.incoterms}
          rules={[{ required: true }]}
        >
          <Select options={INCOTERMS_OPTIONS} />
        </Form.Item>
        <Form.Item
          name="serviceType"
          label={zhCN.freightOrder.column.serviceType}
          rules={[{ required: true }]}
        >
          <Select options={SERVICE_TYPE_OPTIONS} />
        </Form.Item>
        <Form.Item name="originAddress" label={zhCN.freightOrder.column.origin}>
          <Input maxLength={255} />
        </Form.Item>
        <Form.Item name="destAddress" label={zhCN.freightOrder.column.destination}>
          <Input maxLength={255} />
        </Form.Item>
        <Form.Item name="cargoReadyDate" label={zhCN.freightOrder.column.cargoReadyDate}>
          <DatePicker />
        </Form.Item>
        <Form.Item name="etd" label={zhCN.freightOrder.column.etd}>
          <DatePicker />
        </Form.Item>
        <Form.Item name="eta" label={zhCN.freightOrder.column.eta}>
          <DatePicker />
        </Form.Item>
        <Form.Item name="containerQty" label={zhCN.freightOrder.column.containerQty}>
          <InputNumber min={0} />
        </Form.Item>
        <Form.Item name="containerTypeCode" label={zhCN.freightOrder.column.containerType}>
          <Input maxLength={16} />
        </Form.Item>
        <Form.Item name="marksAndNos" label={zhCN.freightOrder.column.marks}>
          <Input maxLength={500} />
        </Form.Item>
        <Form.Item name="cargoDescription" label={zhCN.freightOrder.column.description}>
          <TextArea rows={2} maxLength={500} />
        </Form.Item>
        <Form.Item name="settlementCurrency" label={zhCN.freightOrder.column.currency}>
          {/* CHAR(3) —— maxLength 跟着列宽走 */}
          <Input maxLength={3} placeholder="CNY" />
        </Form.Item>
        <Form.Item name="remark" label={zhCN.freightOrder.column.remark}>
          {/* 清空这个框**提交后不会真的清空** (后端 updateStrategy=NOT_NULL,
              传 null 的可空列不进 UPDATE 语句) —— 后端语义, 不是漏做, 见文件头注释。 */}
          <TextArea rows={3} maxLength={1000} />
        </Form.Item>

        <Form.List
          name="cargo"
          // 至少一行 —— 后端 `OrderServiceImpl.requireCargo` 对空集合抛
          // CARGO_EMPTY (400_101), 前端先挡住, 别把必被拒的 payload 发出去。
          rules={[
            {
              validator: async (_, value) => {
                if (!value || value.length === 0) {
                  throw new Error('请至少添加一行货物明细');
                }
              },
            },
          ]}
        >
          {(fields, { add, remove }, meta) => (
            <Card size="small" title={zhCN.freightOrder.cargoTitle} style={{ marginBottom: 16 }}>
              {fields.map(({ key, name, ...restField }) => (
                /*
                 * **为什么这一行 8 个字段全都恒显 label** —— 要让 9 个控件的
                 * **顶部**对齐 (这一行的控件必须齐平, 不然一排框参差不齐)。
                 *
                 * 机制 (antd 静态源码, `CargoRowLayout.test.tsx` 把这些前提
                 * 锁成了守卫测试 —— 靠人工/肉眼确认会过期):
                 *   - `layout="vertical"` → `ant-form-item-vertical` →
                 *     `.ant-form-item-vertical .ant-form-item-row
                 *     { flex-direction: column }` → **label 在上、control 在下**;
                 *   - `.ant-form-item-label { white-space: nowrap; overflow: hidden }`
                 *     → label 块**永远单行** (文案再长也不换行、不增高), 且
                 *     `verticalLabelPadding` 对所有项一致 → 9 个 label 块**等高**;
                 *   - `<Space align="start">` → `ant-space-align-start` →
                 *     `align-items: flex-start` → 9 个 flex 子项**顶部**对齐。
                 * ⇒ label 块等高 + 顶部对齐 ⇒ 9 个控件的顶部**精确**落在同一条
                 * 线上。
                 *
                 * (注: `> label { height: labelHeight }` (labelHeight =
                 * `controlHeight` = 32px) 是**横向**布局的规则, vertical 下被
                 * 覆盖成 `height: auto` —— 但 `nowrap` 单行已经保证等高。)
                 *
                 * 反过来: **一半有 label、一半只有 placeholder 时, 没有 label 的
                 * 那个控件顶部会偏高** (它顶到了 label 行那一层), 控件就错位了 ——
                 * 所以不能一半有 label 一半没有。
                 *
                 * ⚠️ **别用「给 Switch 包一层 32px 高的 div 把它撑齐」的办法修** ——
                 * rc-field-form 的 `getControlled` 是把 `value` / `checked` /
                 * `onChange` 克隆到 `Form.Item` 的**第一个子元素**上; 子元素一旦
                 * 换成 `<div>`, `checked` 就落到 div 上, `<Switch>` 变成**不受控**
                 * → 点开关表单值不变 (极难 debug)。
                 *
                 * 顺带说明: antd 的 `Switch` 高 ≈ 22px (`fontSize × lineHeight`),
                 * `Input` 高 = `controlHeight` = 32px —— 开关**顶部**与输入框顶部
                 * 齐平、**底部**短 10px (中心差 5px), 这是 antd 的常态, 不修。
                 */
                <Space key={key} wrap align="start">
                  <Form.Item
                    {...restField}
                    name={[name, 'cargoNameCn']}
                    label={zhCN.freightOrder.cargo.cargoName}
                    // 品名必填 —— 4.7 起**后端也强制** (`CargoRequest.cargoNameCn`
                    // 有 `@NotBlank`, V44 把列改成 NOT NULL), 所以这条 `required`
                    // **不再是单边加严**。
                    // ⚠️ 但两边**不是完全同口径**: antd 的 `required` 走
                    // async-validator 的 `isEmptyValue(value, 'string')` ——
                    // **只把 `''` 当空, 不 trim**; 后端 `@NotBlank` 是 trim 后
                    // 长度 > 0 → 纯空格品名前端放行、后端 400 (PARAM_INVALID) 挡下。
                    rules={[{ required: true, message: '请填写品名' }]}
                  >
                    {/* VARCHAR(128) —— maxLength 跟着列宽走 */}
                    <Input placeholder="品名" style={{ width: 160 }} maxLength={128} />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'pkgQty']}
                    label={zhCN.freightOrder.cargo.pkgQty}
                    // 件数 ≥ 0 (不是 > 0) —— 0 或不传表示「件数未知」(散货拼箱 LCL 常见),
                    // 与后端 @PositiveOrZero + DDL 的 NOT NULL DEFAULT 0 同口径
                  >
                    <InputNumber placeholder="件数" min={0} />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'weightKg']}
                    label={zhCN.freightOrder.cargo.weight}
                  >
                    <InputNumber placeholder="重量 kg" min={0} />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'volumeCbm']}
                    label={zhCN.freightOrder.cargo.volume}
                  >
                    <InputNumber placeholder="体积 m³" min={0} />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'hsCode']}
                    label={zhCN.freightOrder.cargo.hsCode}
                  >
                    {/* VARCHAR(16) */}
                    <Input placeholder="HS 编码" style={{ width: 140 }} maxLength={16} />
                  </Form.Item>
                  {/*
                    4.7 Task 7 —— **危险品申报**。

                    后端 `CargoRequest` / `t_order_cargo` 本来就有
                    `isDangerous` / `unNo` / `dangerClass` 三列, 但门户表单一直
                    只暴露 5 项 → 客户**报不出**危险品, 只能提工单; 客服**能**代勾
                    「危险品 = 是」(admin-web `Order/Form.tsx` 有 `isDangerous`
                    的下拉), 但 **UN 编号与危险品类别任何界面都填不了**
                    (admin 端没有对应的输入项) —— 这三项一起开放, 客户才能
                    一次把申报填全。

                    `isDangerous` 提交的是**真 boolean** (不是 1/0) ——
                    请求侧类型 `FreightOrderCargoInput.isDangerous` 就是
                    `boolean | null` (响应侧 `FreightOrderCargo.isDangerous` 是
                    `number | null`, 由 `cargoToInput` 的 `toBool` 转)。
                  */}
                  <Form.Item
                    {...restField}
                    name={[name, 'isDangerous']}
                    label={zhCN.freightOrder.cargo.isDangerous}
                    valuePropName="checked"
                  >
                    <Switch />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'unNo']}
                    label={zhCN.freightOrder.cargo.unNo}
                    rules={[
                      {
                        validator: (_rule, value: string | undefined) =>
                          !isDangerousRow(name) || (value && value.trim().length > 0)
                            ? Promise.resolve()
                            : Promise.reject(new Error('危险品必须填 UN 编号')),
                      },
                    ]}
                  >
                    {/* VARCHAR(16) —— 后端 `CargoRequest.unNo` 是 @Size(max = 16) */}
                    <Input placeholder="UN1234" style={{ width: 140 }} maxLength={16} />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'dangerClass']}
                    label={zhCN.freightOrder.cargo.dangerClass}
                  >
                    {/* VARCHAR(16) —— 后端 `CargoRequest.dangerClass` 只有 @Size,
                        **不强制** (选填), 所以这里不加 required 规则。 */}
                    <Input
                      placeholder="3 / 4.1 / 8"
                      style={{ width: 120 }}
                      maxLength={16}
                    />
                  </Form.Item>
                  {/*
                    「删除」按钮也得跟 8 个输入框**在同一条线上** —— 它是
                    `<Space align="start">` 的一个 flex 子项, 直接放进去的话它会
                    顶到**标签行**那一层 (比输入框高出一截)。

                    所以把它也包进一个 `Form.Item`, label 用一个
                    `visibility: hidden` 的**占位** —— 占位**保留高度**, 于是按钮
                    落在与另外 8 个控件严丝合缝的位置; 占位文字本身用
                    `aria-hidden` 藏掉 (DOM 里不会凭空多出一段可见文字)。
                    *
                    * (已知项: 这个 Form.Item 的 `marginBottom: 0` 与其余 8 个的
                    * 默认 24px 不一致 —— 纯观感问题, `Space` 开了 `wrap`,
                    * 换行时行间距会不齐; 复审定性「可不改」, 本轮不改。)
                  */}
                  <Form.Item
                    label={
                      <span aria-hidden style={{ visibility: 'hidden' }}>
                        &nbsp;
                      </span>
                    }
                    style={{ marginBottom: 0 }}
                  >
                    <Button danger onClick={() => remove(name)}>
                      删除
                    </Button>
                  </Form.Item>
                </Space>
              ))}
              <Button onClick={() => add({})}>{zhCN.freightOrder.addCargo}</Button>
              {meta.errors.length > 0 && (
                <div style={{ color: '#ff4d4f', marginTop: 8 }}>{meta.errors}</div>
              )}
            </Card>
          )}
        </Form.List>

        <Form.List
          name="serviceItems"
          // 至少一行 —— 后端 `OrderServiceImpl.requireServiceItems` 对空集合抛
          // SERVICE_ITEM_EMPTY (400_102), 前端先挡住。
          rules={[
            {
              validator: async (_, value) => {
                if (!value || value.length === 0) {
                  throw new Error('请至少添加一行服务项');
                }
              },
            },
          ]}
        >
          {(fields, { add, remove }, meta) => (
            <Card size="small" title={zhCN.freightOrder.serviceTitle} style={{ marginBottom: 16 }}>
              {fields.map(({ key, name, ...restField }) => (
                <Space key={key} wrap align="start">
                  <Form.Item
                    {...restField}
                    name={[name, 'feeName']}
                    label={zhCN.freightOrder.column.feeName}
                    rules={[{ required: true, message: '请填写费用名称' }]}
                  >
                    {/* VARCHAR(128) —— maxLength 跟着列宽走 */}
                    <Input placeholder="费用名称" style={{ width: 160 }} maxLength={128} />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'feeType']}
                    label={zhCN.freightOrder.column.feeType}
                    rules={[{ required: true, message: '请选择费用类型' }]}
                  >
                    {/* feeType 是 @NotBlank + 受控词表 —— 自由输入必被后端 400_106 打回 */}
                    <Select
                      placeholder="费用类型"
                      style={{ width: 140 }}
                      options={FEE_TYPE_OPTIONS}
                    />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'calcBasis']}
                    label={zhCN.freightOrder.column.calcBasis}
                    rules={[{ required: true, message: '请选择计费基准' }]}
                  >
                    {/* calcBasis 是 @NotBlank (V42: calc_basis VARCHAR(16) NOT NULL)
                        —— 不给这个字段 = undefined = JSON 里直接省略 = 后端必 400 */}
                    <Select
                      placeholder="计费基准"
                      style={{ width: 140 }}
                      options={CALC_BASIS_OPTIONS}
                    />
                  </Form.Item>
                  <Form.Item
                    {...restField}
                    name={[name, 'feeCategory']}
                    label={zhCN.freightOrder.column.feeCategory}
                  >
                    <Select
                      placeholder="费用大类"
                      style={{ width: 120 }}
                      allowClear
                      options={FEE_CATEGORY_OPTIONS}
                    />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'qty']}>
                    <InputNumber placeholder="数量" min={0} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'unitPrice']}>
                    <InputNumber placeholder="单价" min={0} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'amount']}>
                    <InputNumber placeholder="金额" min={0} />
                  </Form.Item>
                  <Form.Item {...restField} name={[name, 'currencyCode']}>
                    {/* CHAR(3) */}
                    <Input placeholder="币种" style={{ width: 80 }} maxLength={3} />
                  </Form.Item>
                  <Button danger onClick={() => remove(name)}>
                    删除
                  </Button>
                </Space>
              ))}
              <Button onClick={() => add({})}>{zhCN.freightOrder.addServiceItem}</Button>
              {meta.errors.length > 0 && (
                <div style={{ color: '#ff4d4f', marginTop: 8 }}>{meta.errors}</div>
              )}
            </Card>
          )}
        </Form.List>

        <Space>
          <Button type="primary" loading={submitting} onClick={onSubmit}>
            {zhCN.common.submit}
          </Button>
          <Button
            onClick={() =>
              navigate(
                props.mode === 'edit' ? `/freight-orders/${props.orderId}` : '/freight-orders'
              )
            }
          >
            {zhCN.common.cancel}
          </Button>
        </Space>
      </Form>
    </Card>
  );
};

export default FreightOrderForm;
