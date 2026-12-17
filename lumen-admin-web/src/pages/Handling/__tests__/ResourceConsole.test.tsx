/**
 * pages/Handling/ResourceConsole — RTL 测试（Iteration 4.27, T2）.
 *
 * 锁四件事：
 *   1. 枢纽表 + 资源表渲染，状态中文化。
 *   2. 点枢纽行联动 `availableResources(hubId)`。
 *   3. 占用弹窗提交把 payload 交给 `occupyResource()`；释放调 `releaseResource()`。
 *   4. 无 `handling:resource` 权限时不渲染占用/释放按钮（只读）。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/handling/handling', () => ({
  handlingService: {
    hubs: vi.fn(),
    availableHubs: vi.fn(),
    availableResources: vi.fn(),
    occupyResource: vi.fn(),
    releaseResource: vi.fn(),
  },
  default: {},
}));

import { handlingService } from '@/services/handling/handling';
import ResourceConsolePage from '@/pages/Handling/ResourceConsole';
import { renderPage } from '@/test/renderPage';

const hub = {
  id: 21,
  hubNo: 'HUB-0021',
  hubName: '上海转运枢纽',
  hubType: 'SEA',
  country: 'CN',
  region: '华东',
  address: '上海洋山港',
  capacity: 100,
  hubStatus: 'ACTIVE',
};
const resource = {
  id: 5,
  resourceNo: 'RES-0005',
  resourceType: 'FORKLIFT',
  capacity: 3,
  transitHubId: 21,
  resStatus: 'IDLE',
  occupiedBy: undefined,
  remark: '叉车 A',
};

describe('pages/Handling/ResourceConsole', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(handlingService.hubs).mockResolvedValue([hub]);
    vi.mocked(handlingService.availableHubs).mockResolvedValue([hub]);
    vi.mocked(handlingService.availableResources).mockResolvedValue([resource]);
  });

  it(
    '渲染枢纽表与资源表（枢纽号 / 资源号 / 状态中文）',
    async () => {
      renderPage(<ResourceConsolePage />, ['handling:view']);

      await waitFor(() => {
        expect(screen.getByText('HUB-0021')).toBeInTheDocument();
      });
      expect(screen.getByText('上海转运枢纽')).toBeInTheDocument();
      expect(screen.getByText('RES-0005')).toBeInTheDocument();
      // 资源状态 IDLE → 空闲
      expect(screen.getAllByText('空闲').length).toBeGreaterThan(0);
    },
    60000,
  );

  it(
    '点枢纽行的「查看资源」联动 availableResources(hubId)',
    async () => {
      renderPage(<ResourceConsolePage />, ['handling:view']);

      fireEvent.click(await screen.findByText('查看资源'));

      await waitFor(() => {
        expect(handlingService.availableResources).toHaveBeenCalledWith(21);
      });
    },
    60000,
  );

  it(
    '有 handling:resource 时渲染「占用」，提交把 payload 交给 occupyResource()',
    async () => {
      vi.mocked(handlingService.occupyResource).mockResolvedValue({
        ...resource,
        resStatus: 'OCCUPIED',
      });

      renderPage(<ResourceConsolePage />, ['handling:view', 'handling:resource']);

      fireEvent.click(await screen.findByText('查看资源'));
      await waitFor(() => expect(screen.getByText('RES-0005')).toBeInTheDocument());

      fireEvent.click(screen.getAllByText('占用')[0]);
      const opInput = await screen.findByLabelText('占用方');
      fireEvent.change(opInput, { target: { value: 'OP-9' } });
      const reqInput = screen.getByLabelText('请求 ID');
      fireEvent.change(reqInput, { target: { value: 'req-1' } });
      fireEvent.click(screen.getByText(/确\s*认/));

      await waitFor(() => {
        expect(handlingService.occupyResource).toHaveBeenCalledTimes(1);
      });
      const payload = vi.mocked(handlingService.occupyResource).mock.calls[0][0];
      expect(payload.resourceId).toBe(5);
      expect(payload.occupiedBy).toBe('OP-9');
      expect(payload.requestId).toBe('req-1');
    },
    60000,
  );

  it(
    '有 handling:resource 时渲染「释放」，点击调 releaseResource(id)',
    async () => {
      vi.mocked(handlingService.releaseResource).mockResolvedValue({
        ...resource,
        resStatus: 'IDLE',
      });

      renderPage(<ResourceConsolePage />, ['handling:view', 'handling:resource']);

      fireEvent.click(await screen.findByText('查看资源'));
      await waitFor(() => expect(screen.getByText('RES-0005')).toBeInTheDocument());

      fireEvent.click(screen.getAllByText('释放')[0]);

      await waitFor(() => {
        expect(handlingService.releaseResource).toHaveBeenCalledWith(5);
      });
    },
    60000,
  );

  it(
    '无 handling:resource 权限时不渲染「占用」/「释放」按钮（只读）',
    async () => {
      renderPage(<ResourceConsolePage />, ['handling:view']);

      fireEvent.click(await screen.findByText('查看资源'));
      await waitFor(() => expect(screen.getByText('RES-0005')).toBeInTheDocument());

      expect(screen.queryByText('占用')).toBeNull();
      expect(screen.queryByText('释放')).toBeNull();
    },
    60000,
  );
});
