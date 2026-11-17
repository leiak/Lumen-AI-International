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
import { useParams } from 'react-router-dom';
import FreightOrderForm from './FreightOrderForm';

const FreightOrderEdit: React.FC = () => {
  const { id } = useParams();
  return <FreightOrderForm mode="edit" orderId={Number(id)} />;
};

export default FreightOrderEdit;
