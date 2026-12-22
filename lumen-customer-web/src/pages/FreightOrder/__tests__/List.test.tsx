/**
 * 4.6 — 门户端货运委托单列表页测试。
 *
 * 写法照 `src/pages/Billing/__tests__/BillingPagination.test.tsx`:
 * `vi.mock('../../../services/portalFreightOrderService')` + MemoryRouter + render +
 * waitFor, 并且**整个文件都用 `<ConfigProvider locale={antdZhCN}>` 包一层** ——
 * 和真实应用 (`src/main.tsx`) 一样。没有这层, antd 的默认 locale 是 en_US,
 * 空态会显示 "No data" 而不是「暂无数据」。
 *
 * <p><b>各用例的超时统一写成 90000</b> —— 与同目录 `Create.test.tsx` 同口径:
 * antd 的 Select / Table 在 jsdom 下渲染很重 (这里要 `mouseDown` 打开 antd
 * Select 下拉), 本机高负载时单条要跑好几秒到二十几秒, 会撞上 vitest 默认的
 * 5s 超时。这个数字**必须写在 `it()` 的第三个参数上** —— 配置文件与命令行
 * `--testTimeout` 都**盖不住**它 (实测 `--testTimeout=180000` 覆盖不了
 * `it(name, fn, 30000)`)。留着 30000 时, 本机负载一高就随机超时, 而且
 * **每次失败的用例集合都不一样** —— 下一轮审查会把它当成回归重复查。
 */

import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { MemoryRouter } from 'react-router-dom';
import { ConfigProvider } from 'antd';
import antdZhCN from 'antd/locale/zh_CN';
import FreightOrderList from '../List';
import { portalFreightOrderService } from '../../../services/portalFreightOrderService';
import type { FreightOrderRow } from '../../../types/freightOrder';

vi.mock('../../../services/portalFreightOrderService');
const mockList = vi.mocked(portalFreightOrderService.list);

const ROWS: FreightOrderRow[] = [
  {
    id: 1,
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
  },
  {
    id: 2,
    orderNo: 'FO-2026-0002',
    customerId: 7,
    businessType: 'AIR',
    tradeDirection: 'IMPORT',
    incoterms: 'CIF',
    serviceType: 'D2D',
    originAddress: '深圳',
    destAddress: '法兰克福',
    totalQty: 3,
    totalWeightKg: 260,
    totalVolumeCbm: 1.2,
    orderStatus: 'CONFIRMED',
    settlementCurrency: 'EUR',
    etd: '2026-11-25',
    eta: '2026-12-05',
    createdAt: '2026-11-02T09:00:00',
  },
];

function renderList() {
  return render(
    <ConfigProvider locale={antdZhCN}>
      <MemoryRouter initialEntries={['/freight-orders']}>
        <FreightOrderList />
      </MemoryRouter>
    </ConfigProvider>
  );
}

/**
 * 按钮查找 —— 归一化掉所有空白。
 *
 * antd 的 `autoInsertSpaceInButton` 会给「两个汉字」的按钮文案中间插一个空格
 * (「查询」渲染成「查 询」), 所以这里不能直接用文案全等去比。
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

describe('FreightOrder 列表页', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('空列表展示空状态', async () => {
    mockList.mockResolvedValue({ records: [], total: 0, pageNum: 1, pageSize: 20 });

    renderList();

    await waitFor(() => {
      expect(mockList).toHaveBeenCalled();
    });
    await waitFor(() => {
      expect(screen.getAllByText('暂无数据').length).toBeGreaterThanOrEqual(1);
    });
  }, 180000);

  it('渲染委托单号与状态标签文案', async () => {
    mockList.mockResolvedValue({
      records: ROWS,
      total: ROWS.length,
      pageNum: 1,
      pageSize: 20,
    });

    renderList();

    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
      expect(screen.getByText('FO-2026-0002')).toBeInTheDocument();
    });
    // 状态标签走 FreightOrderStatusTag —— 文案来自 zhCN.freightOrder.status。
    expect(screen.getByText('待确认')).toBeInTheDocument();
    expect(screen.getByText('已确认')).toBeInTheDocument();
  }, 180000);

  it('按状态过滤时带上 status / current / size 三个查询参数', async () => {
    mockList.mockResolvedValue({
      records: [ROWS[1]],
      total: 1,
      pageNum: 1,
      pageSize: 20,
    });

    renderList();
    await waitFor(() => expect(mockList).toHaveBeenCalledTimes(1));

    await pickOption('状态', '已确认');
    fireEvent.click(buttonByText('查询'));

    await waitFor(() => {
      expect(mockList).toHaveBeenCalledWith({
        status: 'CONFIRMED',
        current: 1,
        // 每页 20 条 —— 与后端 `PortalFreightOrderController.list` 的 size 默认值一致
        size: 20,
      });
    });
  }, 180000);

  /**
   * 4.7 — 门户端支持按单号检索 (后端 `orderNo` 走 **LIKE 模糊匹配**)。
   *
   * <p>4.6 时后端 list 端点的入参里压根没有 `orderNo` —— 前端传了会被 Spring
   * 静默忽略, 所以那时把单号搜索框关掉了。现在后端支持了, 页面就得把单号
   * 真正带到请求里。
   */
  it('输入单号后查询 → 请求带上 orderNo', async () => {
    mockList.mockResolvedValue({
      records: ROWS,
      total: ROWS.length,
      pageNum: 1,
      pageSize: 20,
    });

    renderList();
    await waitFor(() => expect(mockList).toHaveBeenCalledTimes(1));

    fireEvent.change(screen.getByPlaceholderText('按单号查找'), {
      target: { value: 'FO-2026-0001' },
    });
    fireEvent.click(buttonByText('查询'));

    await waitFor(() => {
      expect(mockList).toHaveBeenCalledWith({
        status: undefined,
        orderNo: 'FO-2026-0001',
        current: 1,
        size: 20,
      });
    });
  }, 180000);

  /**
   * 4.7 — 单号输入框**只填空格**时, 请求里**不能带** orderNo。
   *
   * <p>页面上的口径是 `values.orderNo?.trim() || undefined` —— 纯空格 trim 完是空串,
   * 走 `|| undefined` 那条分支 = 「不过滤」(而不是把空串当单号发给后端)。
   *
   * <p><b>为什么要先查一次真实单号再清掉</b> —— 只输入纯空格的话, 筛选状态
   * (undefined → undefined) 压根没变, `useServerPage` 的 deps 是**元素级**比较,
   * 不会重新发请求 —— 那样断言的就只是首次加载那次请求, 与本分支无关。
   * 先用真实单号把筛选「打开」(undefined → 'FO-2026-0001', 会重发),
   * 再改成纯空格 (→ undefined, 又会重发), 第三次请求才是本用例要断言的那一次。
   */
  it('单号只填空格 → 请求里不带 orderNo', async () => {
    mockList.mockResolvedValue({
      records: ROWS,
      total: ROWS.length,
      pageNum: 1,
      pageSize: 20,
    });

    renderList();
    await waitFor(() => expect(mockList).toHaveBeenCalledTimes(1));

    // 先用真实单号把筛选打开
    fireEvent.change(screen.getByPlaceholderText('按单号查找'), {
      target: { value: 'FO-2026-0001' },
    });
    fireEvent.click(buttonByText('查询'));
    await waitFor(() => expect(mockList).toHaveBeenCalledTimes(2));

    // 再改成纯空格 → trim() 后是空串 → `|| undefined` 那条分支
    fireEvent.change(screen.getByPlaceholderText('按单号查找'), {
      target: { value: '   ' },
    });
    fireEvent.click(buttonByText('查询'));

    await waitFor(() => expect(mockList).toHaveBeenCalledTimes(3));

    const payload = mockList.mock.calls[2][0];
    expect(payload.orderNo).toBeUndefined();
    /**
     * 再加一条更直接的 —— **真正发出去的 query 里确实没有 orderNo**。
     *
     * <p>axios 序列化 params 时, 值为 undefined 的键会被**整个丢掉**, 所以
     * 「请求里没带 orderNo」= 「query 里没有值为非 undefined 的 orderNo」。
     *
     * <p>⚠️ 不能直接断言 `Object.keys(payload)` 里没有 'orderNo' ——
     * `List.tsx` 里的对象字面量 `list({ status, orderNo, current, size })`
     * **恒带**这个键 (只是值为 undefined), 用 `Object.keys` 判「键不存在」
     * 在这里会永远红。
     */
    const sentKeys = Object.entries(payload)
      .filter(([, v]) => v !== undefined)
      .map(([k]) => k);
    expect(sentKeys).not.toContain('orderNo');
  }, 180000);

  /**
   * 筛选变了 → 必须回到第 1 页。
   *
   * `useServerPage` 的 deps 变化**不会**重置页码 (它的 effect 只是用当前页码
   * 重新请求) —— 页面自己显式处理。不处理的话, 商家在第 3 页改筛选, 请求发的是
   * 「第 3 页 + 新筛选」, 表格多半是空的。
   */
  it('筛选变化后回到第 1 页', async () => {
    mockList.mockResolvedValue({ records: ROWS, total: 40, pageNum: 1, pageSize: 20 });

    renderList();
    await waitFor(() => expect(mockList).toHaveBeenCalledTimes(1));

    // 翻到第 2 页 (total=40 / size=20 → 两页)
    const page2 = await waitFor(() => {
      const el = document.querySelector('.ant-pagination-item-2') as HTMLElement;
      expect(el).toBeTruthy();
      return el;
    });
    fireEvent.click(page2);
    await waitFor(() => {
      expect(mockList).toHaveBeenCalledWith(expect.objectContaining({ current: 2 }));
    });

    // 改筛选 → 请求必须回到第 1 页
    await pickOption('状态', '已确认');
    fireEvent.click(buttonByText('查询'));

    await waitFor(() => {
      expect(mockList).toHaveBeenCalledWith({
        status: 'CONFIRMED',
        current: 1,
        size: 20,
      });
    });
  }, 180000);

  /**
   * 请求失败**不能**被静默吞掉 —— 商家要看到「加载失败」和重试入口,
   * 而不是 antd 默认的空态「暂无数据」(那会让人以为自己的单被系统删了)。
   */
  it('请求失败 → 显示加载失败与重试入口, 且不显示「暂无数据」', async () => {
    mockList.mockRejectedValue(new Error('boom'));

    renderList();

    await waitFor(() => {
      expect(screen.getByText('加载失败, 请稍后重试')).toBeInTheDocument();
    });
    // 表格空态是「加载失败, 请点击上方重试」, 不是「暂无数据」。
    expect(screen.getByText('加载失败, 请点击上方重试')).toBeInTheDocument();
    expect(screen.queryByText('暂无数据')).toBeNull();
    // 有重试入口 —— 商家能原地重试, 不用刷新浏览器。
    expect(screen.getByRole('button', { name: /重\s*试/ })).toBeInTheDocument();
  }, 180000);

  it('点「重试」→ 重新请求, 成功后错误提示消失', async () => {
    mockList.mockRejectedValueOnce(new Error('boom'));
    mockList.mockResolvedValue({
      records: ROWS,
      total: ROWS.length,
      pageNum: 1,
      pageSize: 20,
    });

    renderList();

    const retry = await waitFor(() => screen.getByRole('button', { name: /重\s*试/ }));
    fireEvent.click(retry);

    await waitFor(() => expect(mockList).toHaveBeenCalledTimes(2));
    await waitFor(() => {
      expect(screen.getByText('FO-2026-0001')).toBeInTheDocument();
    });
    expect(screen.queryByText('加载失败, 请稍后重试')).toBeNull();
  }, 180000);
});
