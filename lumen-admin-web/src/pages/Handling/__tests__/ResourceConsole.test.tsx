/**
 * pages/Handling/ResourceConsole — RTL 测试（Iteration 4.27, T2；4.42 扩展）.
 *
 * 锁：
 *   1. 枢纽表 + 资源表渲染，状态中文化。
 *   2. 点枢纽行联动 `listResources({hubId})`；全量列表含占用中资源。
 *   3. 占用弹窗提交把 payload 交给 `occupyResource()`；释放调 `releaseResource()`。
 *   4. 无 `handling:resource` 权限时不渲染占用/释放按钮（只读）。
 *   5. 4.42：状态筛选、枢纽/资源 CRUD 表单与权限守卫。
 */

import { beforeEach, describe, it, expect, vi } from 'vitest';
import { fireEvent, screen, waitFor } from '@testing-library/react';

vi.mock('@/services/handling/handling', () => ({
  handlingService: {
    hubs: vi.fn(),
    availableHubs: vi.fn(),
    availableResources: vi.fn(),
    listResources: vi.fn(),
    getHub: vi.fn(),
    getResource: vi.fn(),
    createHub: vi.fn(),
    updateHub: vi.fn(),
    deleteHub: vi.fn(),
    createResource: vi.fn(),
    updateResource: vi.fn(),
    deleteResource: vi.fn(),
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
const occupied = {
  ...resource,
  id: 6,
  resourceNo: 'RES-0006',
  resStatus: 'OCCUPIED',
  occupiedBy: 'OP-9',
};

const ALL_MANAGE = ['handling:view', 'handling:resource', 'handling:hub:manage', 'handling:resource:manage'];

describe('pages/Handling/ResourceConsole', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(handlingService.hubs).mockResolvedValue([hub]);
    vi.mocked(handlingService.availableHubs).mockResolvedValue([hub]);
    vi.mocked(handlingService.availableResources).mockResolvedValue([resource]);
    vi.mocked(handlingService.listResources).mockResolvedValue([resource]);
    vi.mocked(handlingService.getHub).mockResolvedValue(hub);
    vi.mocked(handlingService.getResource).mockResolvedValue(resource);
    vi.mocked(handlingService.createHub).mockResolvedValue(hub);
    vi.mocked(handlingService.updateHub).mockResolvedValue(hub);
    vi.mocked(handlingService.deleteHub).mockResolvedValue(undefined);
    vi.mocked(handlingService.createResource).mockResolvedValue(resource);
    vi.mocked(handlingService.updateResource).mockResolvedValue(resource);
    vi.mocked(handlingService.deleteResource).mockResolvedValue(undefined);
    vi.mocked(handlingService.occupyResource).mockResolvedValue(occupied);
    vi.mocked(handlingService.releaseResource).mockResolvedValue(resource);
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
      expect(screen.getAllByText('空闲').length).toBeGreaterThan(0);
    },
    60000,
  );

  it(
    '点枢纽行的「查看资源」联动 listResources({hubId})',
    async () => {
      renderPage(<ResourceConsolePage />, ['handling:view']);

      fireEvent.click(await screen.findByText('查看资源'));

      await waitFor(() => {
        expect(handlingService.listResources).toHaveBeenCalledWith({ hubId: 21 });
      });
    },
    60000,
  );

  it(
    '有 handling:resource 时渲染「占用」，提交把 payload 交给 occupyResource()',
    async () => {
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

  // ---------------- 4.42 新增 ----------------

  it(
    '全量列表显示占用中资源，状态筛选「已占用」联动 listResources({status})',
    async () => {
      vi.mocked(handlingService.listResources).mockResolvedValue([resource, occupied]);
      renderPage(<ResourceConsolePage />, ['handling:view']);

      await waitFor(() => expect(screen.getByText('RES-0006')).toBeInTheDocument());
      expect(screen.getAllByText('已占用').length).toBeGreaterThan(0);
      expect(screen.getByText('OP-9')).toBeInTheDocument();

      fireEvent.click(screen.getByRole('button', { name: '已占用' }));
      await waitFor(() => {
        expect(handlingService.listResources).toHaveBeenCalledWith({ status: 'OCCUPIED' });
      });
    },
    60000,
  );

  it(
    '有 handling:hub:manage 时「新建枢纽」提交 createHub(payload)',
    async () => {
      renderPage(<ResourceConsolePage />, ALL_MANAGE);

      fireEvent.click(await screen.findByText('新建枢纽'));
      const noInput = await screen.findByLabelText('枢纽编号');
      fireEvent.change(noInput, { target: { value: 'HUB-NEW' } });
      const nameInput = screen.getByLabelText('枢纽名称');
      fireEvent.change(nameInput, { target: { value: '新枢纽' } });
      fireEvent.click(screen.getByRole('button', { name: /保\s*存/ }));

      await waitFor(() => expect(handlingService.createHub).toHaveBeenCalledTimes(1));
      expect(vi.mocked(handlingService.createHub).mock.calls[0][0]).toEqual(
        expect.objectContaining({ hubNo: 'HUB-NEW', hubName: '新枢纽' }),
      );
    },
    60000,
  );

  it(
    '有 handling:resource:manage 时「新建资源」提交 createResource(payload)',
    async () => {
      renderPage(<ResourceConsolePage />, ALL_MANAGE);

      fireEvent.click(await screen.findByText('新建资源'));
      const noInput = await screen.findByLabelText('资源编号');
      fireEvent.change(noInput, { target: { value: 'RES-NEW' } });
      const typeInput = screen.getByLabelText('资源类型');
      fireEvent.change(typeInput, { target: { value: 'DOCK' } });
      fireEvent.click(screen.getByRole('button', { name: /保\s*存/ }));

      await waitFor(() => expect(handlingService.createResource).toHaveBeenCalledTimes(1));
      expect(vi.mocked(handlingService.createResource).mock.calls[0][0]).toEqual(
        expect.objectContaining({ resourceNo: 'RES-NEW', resourceType: 'DOCK' }),
      );
    },
    60000,
  );

  it(
    '有维护权限时删除资源走 deleteResource(id)',
    async () => {
      renderPage(<ResourceConsolePage />, ALL_MANAGE);

      fireEvent.click(await screen.findByText('查看资源'));
      await waitFor(() => expect(screen.getByText('RES-0005')).toBeInTheDocument());
      fireEvent.click(screen.getAllByText('删除')[0]);
      fireEvent.click(await screen.findByRole('button', { name: /确\s*定|OK/ }));

      await waitFor(() => expect(handlingService.deleteResource).toHaveBeenCalledWith(5));
    },
    60000,
  );

  it(
    '无维护权限时不渲染新建/编辑/删除按钮',
    async () => {
      renderPage(<ResourceConsolePage />, ['handling:view']);

      await waitFor(() => expect(screen.getByText('HUB-0021')).toBeInTheDocument());
      expect(screen.queryByText('新建枢纽')).toBeNull();
      expect(screen.queryByText('新建资源')).toBeNull();
      expect(screen.queryByText('编辑枢纽')).toBeNull();
      expect(screen.queryByText('删除枢纽')).toBeNull();
      expect(screen.queryByText('编辑')).toBeNull();
      expect(screen.queryByText('删除')).toBeNull();
    },
    60000,
  );
});
