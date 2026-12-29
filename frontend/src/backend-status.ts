import { reactive } from 'vue';
import axios from 'axios';

/**
 * 后端不可达（重启中/网络断开/网关 502·503）与未登录（401）是两回事：
 * 前者保留当前页面、表单与登录态，顶部横幅提示并自动轮询健康接口，
 * 恢复后派发 studio-backend-recovered，由 App 刷新登录态与当前页数据；
 * 后者才走原有的跳登录流程。长效登录 cookie 不受影响。
 */
export const backendStatus = reactive({ offline: false, checking: false, since: 0 });

let pollTimer: ReturnType<typeof setInterval> | undefined;
let probing: Promise<boolean> | undefined;

/** 无响应（连接被拒/超时/DNS）或网关类状态码，判定后端不可达。 */
export function isBackendUnavailable(error: unknown): boolean {
  if (!axios.isAxiosError(error)) return false;
  const status = error.response?.status;
  // 后端返回的业务 JSON（带 message）说明本系统后端可达：502/503 多为外部平台
  // （佳明/华为/小米/高驰）连接失败，只提示检查网络/VPN，不弹系统重启横幅。
  if (typeof error.response?.data?.message === 'string' && error.response.data.message) return false;
  // 客户端超时多为单个长请求（拉模型/同步）慢，不直接判服务重启，交给探活确认。
  if (error.code === 'ECONNABORTED') return false;
  return !error.response || status === 502 || status === 503 || status === 504;
}

/** 开发代理在后端停机时回 500，与真实业务 500 混在一起，需探活确认。 */
export function isBackendSuspected(error: unknown): boolean {
  return axios.isAxiosError(error)
    && (error.response?.status === 500 || error.code === 'ECONNABORTED');
}

async function probeHealth(): Promise<boolean> {
  if (probing) return probing;
  probing = (async () => {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 2500);
    try {
      const response = await fetch('/api/health', { cache: 'no-store', credentials: 'omit' /* 探活不带凭证，避免消耗长效登录 token 轮换 */, signal: controller.signal });
      return response.ok;
    } catch {
      return false;
    } finally {
      clearTimeout(timer);
      probing = undefined;
    }
  })();
  return probing;
}

function startPolling() {
  if (pollTimer) return;
  pollTimer = setInterval(() => {
    if (document.visibilityState !== 'visible') return;
    void retryBackend();
  }, 3000);
}

function stopPolling() {
  if (pollTimer) clearInterval(pollTimer);
  pollTimer = undefined;
}

export function noteBackendUnavailable() {
  if (backendStatus.offline) return;
  backendStatus.offline = true;
  backendStatus.since = Date.now();
  startPolling();
}

/** 500 先探活：健康接口通说明是业务错误，不打扰；不通才按不可达处理。 */
export function noteBackendSuspected() {
  if (backendStatus.offline) return;
  void probeHealth().then(ok => { if (!ok) noteBackendUnavailable(); });
}

export function noteBackendReachable() {
  if (!backendStatus.offline) return;
  backendStatus.offline = false;
  backendStatus.since = 0;
  stopPolling();
  window.dispatchEvent(new Event('studio-backend-recovered'));
}

/** 手动重试与自动轮询共用：探活成功即恢复。 */
export async function retryBackend(): Promise<boolean> {
  if (backendStatus.checking) return false;
  backendStatus.checking = true;
  try {
    const ok = await probeHealth();
    if (ok) noteBackendReachable();
    return ok;
  } finally {
    backendStatus.checking = false;
  }
}
