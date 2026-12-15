/**
 * 4.25-T4 — 客户侧退货申请列表测试.
 * 只读列表 + 「详情」跳转；不做任何审批/状态操作。
 */

import { render, screen, waitFor } from '@testing-library/react';
import { userEvent } from '@testing-library/user-event';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter, Routes, Route } from 'react-router-dom';

vi.mock('../../../services/portalReverseService', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../../services/portalReverseService')>();
  return {
    ...actual,
    portalReverseService: { myRequests: vi.fn(), myRequest: vi.fn(), myOrder: vi.fn() },
  };
});

import { portalReverseService } from '../../../services/portalReverseService';
import RequestList from '../RequestList';

const REQUESTS = [
  {
    id: 5,
    returnNo: 'RTN-2026-0001',
    customerId: 9,
    orderId: 7,
    returnType: 'QUALITY',
    reason: '破损',
    returnQty: 2,
    requestStatus: 'APPROVED',
    approverId: 4,
    decisionAt: '2026-12-14T10:00:00',
  },
];

function renderList() {
  return render(
    <MemoryRouter initialEntries={['/returns']}>
      <Routes>
        <Route path="/returns" element={<RequestList />} />
        <Route path="/returns/:id" element={<div>detail page</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('Reverse/RequestList', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(portalReverseService.myRequests).mockResolvedValue(REQUESTS);
  });

  it(
    '渲染退货单号 / 类型中文 / 状态中文 / 数量 / 审批时间',
    async () => {
      renderList();

      expect(await screen.findByText('RTN-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('质量问题')).toBeInTheDocument();
      expect(screen.getByText('已通过')).toBeInTheDocument();
      expect(screen.getByText('2')).toBeInTheDocument();
      expect(screen.getByText('2026-12-14T10:00:00')).toBeInTheDocument();
      expect(portalReverseService.myRequests).toHaveBeenCalledTimes(1);
    },
    60000,
  );

  it(
    '操作列「详情」跳 /returns/{id}，且没有写操作按钮',
    async () => {
      const user = userEvent.setup();
      renderList();

      await user.click(await screen.findByText('详情'));

      expect(await screen.findByText('detail page')).toBeInTheDocument();
      // 锚定动作按钮文案：表头「审批时间」不能算写操作
      expect(
        screen.queryByText(/^提交审批$|^审批通过$|^退费核销$|^关单$|^收货验收$/),
      ).toBeNull();
    },
    60000,
  );

  it(
    '接口失败时显示错误提示',
    async () => {
      vi.mocked(portalReverseService.myRequests).mockRejectedValue(new Error('加载退货单失败'));

      renderList();

      expect(await screen.findByText(/加载退货单失败/)).toBeInTheDocument();
    },
    60000,
  );
});
