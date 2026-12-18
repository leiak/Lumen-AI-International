/**
 * pages/Customs/Detail — RTL 测试（Iteration 4.23, T5）.
 *
 * 按钮矩阵按 V50 的 CUSTOMS 状态机逐格验证（规格 §3.3，14 条转移）：
 *   DRAFT            → 预提交（customs:submit）/ 退回（customs:create）/ 作废（customs:void）
 *   PENDING_DECLARE  → 申报（customs:submit）/ 作废
 *   DECLARED         → 查验（inspect）/ 放行（release）/ 退单（reject）/ 退关（cancel）
 *   INSPECTING       → 放行 / 查验异常（4.41 inspect_exception）
 *   RETURNED         → 重新编辑（4.41 redraft）
 *   RELEASED         → 结关（close）/ 退关
 *   其余终态          → 无动作
 *
 * antd 两字中文按钮自动插空格（「作 废」），断言一律用锚定正则，避免命中字段标签。
 */

import { describe, it, expect, vi, beforeEach } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/customs/customs', () => ({
  customsService: {
    list: vi.fn(),
    get: vi.fn(),
    create: vi.fn(),
    preSubmit: vi.fn(),
    submit: vi.fn(),
    inspect: vi.fn(),
    release: vi.fn(),
    reject: vi.fn(),
    close: vi.fn(),
    cancel: vi.fn(),
    voided: vi.fn(),
    returnToDraft: vi.fn(),
    redraft: vi.fn(),
    inspectException: vi.fn(),
  },
  default: {},
}));

import { customsService } from '@/services/customs/customs';
import CustomsDetailPage from '@/pages/Customs/Detail';
import { renderPage } from '@/test/renderPage';

const base = {
  id: 7,
  declarationNo: 'CD-2026-0001',
  customsNo: '310120260001',
  orderId: 11,
  declarationType: 'EXPORT',
  declarationStatus: 'DRAFT',
  totalDeclValue: 128000.5,
  totalTax: 9600.25,
  docStatus: 'MISSING',
  declareAt: '2026-12-14T10:00:00',
  items: [
    {
      itemNo: 1,
      hsCode: '6109100021',
      cargoNameCn: '针织女式上衣',
      qty: 1200,
      unit: '件',
      // 与头部合计刻意取不同金额：否则 getByText 会同时命中表头与明细行
      totalValue: 64000.25,
      docNo: 'DOC-01',
      taxAmount: 4800.25,
    },
  ],
};

const ALL_PERMS = [
  'customs:view',
  'customs:create',
  'customs:submit',
  'customs:inspect',
  'customs:release',
  'customs:reject',
  'customs:close',
  'customs:cancel',
  'customs:void',
];

function renderDetail(perms: string[] = ALL_PERMS) {
  return renderPage(<CustomsDetailPage />, perms, {
    initialEntries: ['/customs/declarations/7'],
    routePath: '/customs/declarations/:id',
  });
}

const P = /^预\s*提\s*交$/;
const RETURN = /^退\s*回$/;
const VOID = /^作\s*废$/;
const SUBMIT = /^申\s*报$/;
const INSPECT = /^查\s*验$/;
const RELEASE = /^放\s*行$/;
const REJECT = /^退\s*单$/;
const CANCEL = /^退\s*关$/;
const CLOSE = /^结\s*关$/;
const REDRAFT = /^重\s*新\s*编\s*辑$/;
const INSPECT_EXCEPTION = /^查\s*验\s*异\s*常$/;

describe('pages/Customs/Detail', () => {
  beforeEach(() => {
    for (const fn of [
      'get',
      'preSubmit',
      'submit',
      'inspect',
      'release',
      'reject',
      'close',
      'cancel',
      'voided',
      'returnToDraft',
      'redraft',
      'inspectException',
    ]) {
      vi.mocked(customsService[fn as 'get']).mockReset();
    }
  });

  it(
    '渲染报关单头与明细行（含合计）',
    async () => {
      vi.mocked(customsService.get).mockResolvedValue(base);

      renderDetail();

      expect(await screen.findByText('CD-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('310120260001')).toBeInTheDocument();
      expect(screen.getByText('出口')).toBeInTheDocument();
      expect(screen.getByText('6109100021')).toBeInTheDocument();
      expect(screen.getByText('针织女式上衣')).toBeInTheDocument();
      expect(screen.getByText('1200')).toBeInTheDocument();
      expect(screen.getByText('64000.25')).toBeInTheDocument();
      expect(screen.getByText('4800.25')).toBeInTheDocument();
      // 头部合计
      expect(screen.getByText('128000.50')).toBeInTheDocument();
      expect(screen.getByText('9600.25')).toBeInTheDocument();
    },
    60000,
  );

  const matrix: Array<{ status: string; show: RegExp[]; hide: RegExp[] }> = [
    { status: 'DRAFT', show: [P, RETURN, VOID], hide: [SUBMIT, RELEASE, CLOSE] },
    { status: 'PENDING_DECLARE', show: [SUBMIT, VOID], hide: [P, INSPECT, RELEASE] },
    { status: 'DECLARED', show: [INSPECT, RELEASE, REJECT, CANCEL], hide: [P, CLOSE] },
    { status: 'INSPECTING', show: [RELEASE, INSPECT_EXCEPTION], hide: [REJECT, CANCEL, VOID, REDRAFT] },
    { status: 'RETURNED', show: [REDRAFT], hide: [P, RETURN, VOID, INSPECT, RELEASE, INSPECT_EXCEPTION] },
    { status: 'RELEASED', show: [CLOSE, CANCEL], hide: [INSPECT, RELEASE, VOID] },
  ];

  for (const row of matrix) {
    it(
      `${row.status} 只显示合法前置态的动作`,
      async () => {
        vi.mocked(customsService.get).mockResolvedValue({
          ...base,
          declarationStatus: row.status,
        });

        renderDetail();

        await screen.findByText('CD-2026-0001');
        for (const re of row.show) {
          expect(screen.getByText(re)).toBeInTheDocument();
        }
        for (const re of row.hide) {
          expect(screen.queryByText(re)).toBeNull();
        }
      },
      60000,
    );
  }

  for (const status of [
    'REJECTED',
    'CANCELLED',
    'VOIDED',
    'CLOSED',
    'INSPECTION_EXCEPTION',
  ]) {
    it(
      `${status} 是终态：除「返回列表」外无动作`,
      async () => {
        vi.mocked(customsService.get).mockResolvedValue({ ...base, declarationStatus: status });

        renderDetail();

        await screen.findByText('CD-2026-0001');
        expect(screen.getByText('返回列表')).toBeInTheDocument();
        // 用按钮角色断言：INSPECTION_EXCEPTION 的状态 Tag 文本也是「查验异常」，用 queryByText 会误命中
        for (const re of [P, RETURN, VOID, SUBMIT, INSPECT, RELEASE, REJECT, CANCEL, CLOSE, REDRAFT, INSPECT_EXCEPTION]) {
          expect(screen.queryByRole('button', { name: re })).toBeNull();
        }
      },
      60000,
    );
  }

  it(
    'DRAFT 点「作废」把原因交给 voided()',
    async () => {
      vi.mocked(customsService.get).mockResolvedValue(base);
      vi.mocked(customsService.voided).mockResolvedValue({ ...base, declarationStatus: 'VOIDED' });

      renderDetail();

      fireEvent.click(await screen.findByText(VOID));
      fireEvent.change(await screen.findByLabelText('作废原因'), {
        target: { value: '客户撤单' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(customsService.voided).toHaveBeenCalledWith(7, '客户撤单');
      });
    },
    60000,
  );

  it(
    'DECLARED 点「查验」把结果交给 inspect()',
    async () => {
      vi.mocked(customsService.get).mockResolvedValue({
        ...base,
        declarationStatus: 'DECLARED',
      });
      vi.mocked(customsService.inspect).mockResolvedValue({
        ...base,
        declarationStatus: 'INSPECTING',
      });

      renderDetail();

      fireEvent.click(await screen.findByText(INSPECT));
      fireEvent.change(await screen.findByLabelText('查验结果'), {
        target: { value: '放行' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(customsService.inspect).toHaveBeenCalledWith(7, '放行');
      });
    },
    60000,
  );

  it(
    'RELEASED 点「结关」调用 close()',
    async () => {
      vi.mocked(customsService.get).mockResolvedValue({
        ...base,
        declarationStatus: 'RELEASED',
      });
      vi.mocked(customsService.close).mockResolvedValue({ ...base, declarationStatus: 'CLOSED' });

      renderDetail();

      fireEvent.click(await screen.findByText(CLOSE));

      await waitFor(() => {
        expect(customsService.close).toHaveBeenCalledWith(7);
      });
    },
    60000,
  );

  it(
    '无 customs:void 时 DRAFT 不显示「作废」',
    async () => {
      vi.mocked(customsService.get).mockResolvedValue(base);

      renderDetail(['customs:view', 'customs:submit', 'customs:create']);

      await screen.findByText('CD-2026-0001');
      expect(screen.queryByText(VOID)).toBeNull();
    },
    60000,
  );

  it(
    'RETURNED 点「重新编辑」调用 redraft()（4.41）',
    async () => {
      vi.mocked(customsService.get).mockResolvedValue({ ...base, declarationStatus: 'RETURNED' });
      vi.mocked(customsService.redraft).mockResolvedValue({ ...base, declarationStatus: 'DRAFT' });

      renderDetail();

      fireEvent.click(await screen.findByText(REDRAFT));

      await waitFor(() => {
        expect(customsService.redraft).toHaveBeenCalledWith(7);
      });
    },
    60000,
  );

  it(
    'INSPECTING 点「查验异常」把原因交给 inspectException()（4.41）',
    async () => {
      vi.mocked(customsService.get).mockResolvedValue({ ...base, declarationStatus: 'INSPECTING' });
      vi.mocked(customsService.inspectException).mockResolvedValue({
        ...base,
        declarationStatus: 'INSPECTION_EXCEPTION',
      });

      renderDetail();

      fireEvent.click(await screen.findByText(INSPECT_EXCEPTION));
      fireEvent.change(await screen.findByLabelText('异常原因'), {
        target: { value: '箱体破损' },
      });
      fireEvent.click(await screen.findByText(/^确\s*定$/));

      await waitFor(() => {
        expect(customsService.inspectException).toHaveBeenCalledWith(7, '箱体破损');
      });
    },
    60000,
  );

  it(
    '无 customs:create / customs:inspect 时不显示两个 4.41 动作',
    async () => {
      vi.mocked(customsService.get).mockResolvedValue({ ...base, declarationStatus: 'RETURNED' });
      const { unmount } = renderDetail(['customs:view']);
      await screen.findByText('CD-2026-0001');
      expect(screen.queryByText(REDRAFT)).toBeNull();
      unmount();

      vi.mocked(customsService.get).mockResolvedValue({ ...base, declarationStatus: 'INSPECTING' });
      renderDetail(['customs:view']);
      await screen.findByText('CD-2026-0001');
      expect(screen.queryByText(INSPECT_EXCEPTION)).toBeNull();
    },
    60000,
  );
});
