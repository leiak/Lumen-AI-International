/**
 * 4.7 — 门户端委托单「自助编辑」页。
 *
 * <p>路由参数取 `id` → 交给共用表单 `FreightOrderForm` 的 edit 模式:
 * 进页面先拉明细回填, 提交调 update, 成功后回详情页。
 *
 * <p>**能不能编辑由后端说了算** (`detail.editable`) —— 不可编辑时表单组件
 * 自己回详情页, 本页不重复判断状态。
 */

import React from 'react';
import { Navigate, useParams } from 'react-router-dom';
import FreightOrderForm from './FreightOrderForm';

const FreightOrderEdit: React.FC = () => {
  const { id } = useParams();
  const orderId = Number(id);

  /**
   * 路由参数不是数字 (`/freight-orders/abc/edit` → `Number('abc')` = NaN) 时
   * **直接回列表**, 别拿 NaN 去请求。
   *
   * <p>为什么用 `<Navigate>` 而不是 `useNavigate()` —— 在渲染过程中调 navigate
   * 属于「渲染期改路由」, React 会告警; `<Navigate>` 是声明式的, 由路由器在
   * 渲染后完成跳转, 没有副作用。
   *
   * <p>为什么不是「报错页」 —— 客户只会手抖点错 URL, 给一个列表页让他重新点
   * 就够了, 不必弹错。
   */
  if (!Number.isFinite(orderId)) {
    return <Navigate to="/freight-orders" replace />;
  }

  return <FreightOrderForm mode="edit" orderId={orderId} />;
};

export default FreightOrderEdit;
