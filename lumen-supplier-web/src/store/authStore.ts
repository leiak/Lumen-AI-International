import { create } from 'zustand';
import { persist } from 'zustand/middleware';

/** 4.48 供应商门户登录态（aud=supplier token + activeSupplierId）. */
export interface AuthState {
  token: string | null;
  userId: number | null;
  username: string | null;
  realName: string | null;
  activeSupplierId: number | null;
  setLogin: (data: {
    token: string;
    userId: number;
    username: string;
    realName: string;
    activeSupplierId: number | null;
  }) => void;
  setActiveSupplier: (id: number) => void;
  logout: () => void;
}

export const useAuthStore = create<AuthState>()(
  persist(
    (set) => ({
      token: null,
      userId: null,
      username: null,
      realName: null,
      activeSupplierId: null,
      setLogin: (d) => set({
        token: d.token, userId: d.userId, username: d.username,
        realName: d.realName, activeSupplierId: d.activeSupplierId,
      }),
      setActiveSupplier: (id) => set({ activeSupplierId: id }),
      logout: () => set({
        token: null, userId: null, username: null, realName: null, activeSupplierId: null,
      }),
    }),
    {
      name: 'lumen-supplier-auth',
      partialize: (s) => ({ token: s.token, userId: s.userId, activeSupplierId: s.activeSupplierId }),
    },
  ),
);
