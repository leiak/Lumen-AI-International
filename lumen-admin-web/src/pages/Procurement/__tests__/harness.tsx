/**
 * pages/Procurement/__tests__/harness.tsx — 采购域页面测试基建（Iteration 4.21, T3）.
 *
 * 抽两份重复样板：
 *   1. jsdom 缺的浏览器 API（`matchMedia` / `getComputedStyle(pseudoElt)`）——
 *      ProTable 的响应式观察者与 rc-table 的滚动条测量都要它们，缺了就抛。
 *   2. Provider 包装（ConfigProvider + antd App + AuthContext + MemoryRouter）——
 *      `useAccess()` 依赖 AuthContext，`App.useApp()` 的 message 依赖 App context。
 *
 * 只服务新增用例，不改 `src/setupTests.ts` 与 `vitest.config.ts`，避免影响既有 191 条。
 */

import React from 'react';
import { render } from '@testing-library/react';
import { App, ConfigProvider } from 'antd';
import zhCN from 'antd/locale/zh_CN';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { vi } from 'vitest';

import { AuthContext } from '@/auth/AuthProvider';
import type { AuthContextValue } from '@/auth/types';

/** 补齐 jsdom 缺的 API。幂等：重复调用不会重复包装 getComputedStyle。 */
export function installJsdomShims(): void {
  if (typeof window === 'undefined') return;

  if (!window.matchMedia) {
    Object.defineProperty(window, 'matchMedia', {
      writable: true,
      value: (query: string) => ({
        matches: false,
        media: query,
        onchange: null,
        addListener: vi.fn(),
        removeListener: vi.fn(),
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
        dispatchEvent: vi.fn(),
      }),
    });
  }

  // jsdom 的 getComputedStyle 传 pseudoElt 会抛 "Not implemented"；rc-table 会问 ':after'。
  const w = window as unknown as { __procurementShimmed?: boolean };
  if (!w.__procurementShimmed) {
    const original = window.getComputedStyle.bind(window);
    window.getComputedStyle = ((elt: Element, pseudoElt?: string | null) => {
      if (pseudoElt) {
        return {
          getPropertyValue: () => '',
          width: '0px',
          height: '0px',
        } as unknown as CSSStyleDeclaration;
      }
      return original(elt);
    }) as typeof window.getComputedStyle;
    w.__procurementShimmed = true;
  }
}

/** V54 的 7 个采购权限码 —— 测试里按需给。 */
export const ALL_PURCHASE_PERMS = [
  'purchase:view',
  'purchase:supplier',
  'purchase:contract',
  'purchase:request',
  'purchase:approve',
  'purchase:order',
  'purchase:receive',
];

/** 渲染选项：详情页需要 `useParams` 拿到 id，所以要能给 MemoryRouter 一个初始路径 + 路由模板。 */
export interface RenderPageOptions {
  /** MemoryRouter 的初始条目，默认 `['/']`。 */
  initialEntries?: string[];
  /** 路由模板，如 `/procurement/requests/:id`；给了才会套 `<Routes>`。 */
  routePath?: string;
}

/** 构造一个已登录用户 + 指定权限的 Provider 包装器。 */
export function makeWrapper(
  perms: string[] = ['purchase:view'],
  options: RenderPageOptions = {},
): React.FC<{ children: React.ReactNode }> {
  const value: AuthContextValue = {
    user: {
      userId: 1,
      tenantId: 1,
      username: 'tester',
      roles: ['purchase_officer'],
      perms,
    },
    isAuthenticated: true,
    isLoading: false,
    login: async () => {},
    logout: () => {},
    refresh: async () => 'token',
    setUser: () => {},
  };
  return ({ children }) => (
    <AuthContext.Provider value={value}>
      <ConfigProvider locale={zhCN}>
        <App>
          <MemoryRouter initialEntries={options.initialEntries ?? ['/']}>
            {options.routePath ? (
              <Routes>
                <Route path={options.routePath} element={children} />
              </Routes>
            ) : (
              children
            )}
          </MemoryRouter>
        </App>
      </ConfigProvider>
    </AuthContext.Provider>
  );
}

/** `render(ui)` + Provider 包装，返回 RTL 的渲染结果。 */
export function renderPage(
  ui: React.ReactElement,
  perms: string[] = ['purchase:view'],
  options: RenderPageOptions = {},
) {
  installJsdomShims();
  const Wrapper = makeWrapper(perms, options);
  return render(ui, { wrapper: Wrapper });
}
