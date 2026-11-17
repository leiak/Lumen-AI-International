/**
 * 4.6 / 4.7 — 门户端委托下单页。
 *
 * <p>表单本体在 `FreightOrderForm.tsx` —— 4.7 起新建与编辑**共用**那一份
 * (字段完全一样, 复制一份必然漂移)。本页只是「以新建模式渲染它」的薄包装。
 *
 * <p>提交后单子落在 DRAFT —— **要等销售提交 (DRAFT → PENDING_CONFIRM, 管理端动作),
 * 客户才能在详情页点「确认」进 CONFIRMED**。客户自己点「确认」只在
 * PENDING_CONFIRM 态有效 (V42 的 guard: DRAFT → PENDING_CONFIRM 是 role:order_sales,
 * PENDING_CONFIRM → CONFIRMED 才是 role:customer); 在 DRAFT 态点会拿到 409_101。
 * 客户能在门户自助撤单的只有 DRAFT / PENDING_CONFIRM 两个态。
 *
 * <p>**客户不能自己提交** —— submit 是管理端的动作 (order:submit)。
 */

import React from 'react';
import FreightOrderForm from './FreightOrderForm';

const FreightOrderCreate: React.FC = () => <FreightOrderForm mode="create" />;

export default FreightOrderCreate;

// 选项常量随表单一起搬到 FreightOrderForm.tsx 了 —— 这里**转出去**,
// 让既有引用 (`Create.test.tsx` 从 '../Create' 导入它们) 不用改。
export {
  BUSINESS_TYPE_OPTIONS,
  TRADE_DIRECTION_OPTIONS,
  INCOTERMS_OPTIONS,
  SERVICE_TYPE_OPTIONS,
  FEE_TYPE_OPTIONS,
  CALC_BASIS_OPTIONS,
  FEE_CATEGORY_OPTIONS,
} from './FreightOrderForm';
export type { FreightOrderOption } from './FreightOrderForm';
