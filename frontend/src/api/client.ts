import axios from 'axios';
import type { ApiResponse } from '../types/api';
import type { AxiosRequestConfig } from 'axios';

export const http = axios.create({ baseURL: '/api', timeout: 10000, withCredentials: true, headers: { Accept: 'application/json' } });
http.interceptors.response.use(response => response, error => {
  if (axios.isAxiosError(error) && error.response?.status === 401 && !error.config?.url?.startsWith('/auth/')) {
    window.dispatchEvent(new Event('studio-session-expired'));
  }
  if(axios.isAxiosError(error)&&error.response?.status===403)window.dispatchEvent(new Event('studio-permissions-changed'));
  return Promise.reject(error);
});
export const IMPERSONATE_KEY = 'paochong-impersonate-token';
export function impersonating(): boolean { try { return !!sessionStorage.getItem(IMPERSONATE_KEY); } catch { return false; } }
http.interceptors.request.use(async config => {
  // 一键登录 AI 用户：令牌只存本标签页 sessionStorage，用户端请求带令牌头，管理端请求不带，两边会话互不影响
  try {
    const token = sessionStorage.getItem(IMPERSONATE_KEY);
    if (token && !(config.url ?? '').startsWith('/admin/')) config.headers.set('X-Paochong-Impersonate', token);
  } catch { /* storage restricted */ }
  if (['post','put','patch','delete'].includes(config.method?.toLowerCase() ?? '')) {
    const response = await http.get<ApiResponse<{token:string;headerName:string}>>('/auth/csrf');
    if (response.data.code !== 0) throw new Error('无法获取请求校验信息');
    config.headers.set(response.data.data.headerName,response.data.data.token);
  }
  return config;
});
export async function send<T>(method: 'POST'|'PUT'|'DELETE',path:string,data?:unknown,config?:AxiosRequestConfig):Promise<T> {
  const response=await http.request<ApiResponse<T>>({...config,method,url:path,data});
  if(response.data.code!==0)throw new Error(response.data.message||'接口返回异常');
  return response.data.data;
}
export async function get<T>(path: string): Promise<T> {
  const response = await http.get<ApiResponse<T>>(path);
  if (response.data.code !== 0) throw new Error(response.data.message || '接口返回异常');
  return response.data.data;
}
export function errorMessage(error: unknown): string {
  if (axios.isAxiosError(error)) return error.response?.data?.message ?? (error.code === 'ECONNABORTED' ? '请求超时，请稍后重试' : '无法连接后端，请确认服务运行后重试');
  return error instanceof Error ? error.message : '服务暂时不可用';
}
