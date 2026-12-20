import axios from 'axios';
import { useAuthStore } from '../store/authStore';

/** 4.48 供应商门户 axios 实例：Bearer 注入 + 401 清除登录态跳登录。 */
export const http = axios.create({ baseURL: '/api' });

http.interceptors.request.use((cfg) => {
  const token = useAuthStore.getState().token;
  if (token) cfg.headers.set('Authorization', `Bearer ${token}`);
  return cfg;
});

http.interceptors.response.use(
  (r) => r,
  (err) => {
    if (err.response?.status === 401) {
      useAuthStore.getState().logout();
      if (typeof window !== 'undefined') window.location.href = '/login';
    }
    return Promise.reject(err);
  },
);
