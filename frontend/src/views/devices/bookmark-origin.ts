// 华为训练营书签回传地址自动识别。
// 训练营是 https 页面：回传到 http 局域网 IP 会被混合内容/PNA 拦截，
// localhost 有豁免；部署 https 域名则直接回传该域名。
// 后台配置了公开访问地址时以配置为准（反向代理/域名与访问地址不一致时用）。
export interface BookmarkTarget { origin: string; loopback: boolean; note: string }
export type BookmarkAccessKind = 'loopback' | 'lan' | 'https' | 'http-public';
// 当前访问方式决定书签模式：本机/https 可自动回传；局域网 IP 只有浏览器与跑虫同机时
// 自动回传 localhost 才成立，其他电脑必须用复制模式（回传会指向那台电脑自己）。
export function classifyBookmarkAccess(currentOrigin: string): BookmarkAccessKind {
  try {
    const u = new URL(currentOrigin);
    if (u.protocol === 'https:') return 'https';
    if (isLoopback(u.hostname)) return 'loopback';
    if (isPrivateIpv4(u.hostname) || u.hostname.endsWith('.local')) return 'lan';
  } catch { /* fallthrough */ }
  return 'http-public';
}

function isPrivateIpv4(host: string): boolean {
  const m = host.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (!m) return false;
  const [a, b] = [Number(m[1]), Number(m[2])];
  return a === 10 || a === 127 || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) || (a === 169 && b === 254);
}
function isLoopback(host: string): boolean {
  return host === 'localhost' || host === '127.0.0.1' || host === '[::1]' || host === '::1';
}

export function resolveBookmarkTarget(currentOrigin: string, configuredOrigin?: string | null): BookmarkTarget {
  const configured = (configuredOrigin || '').trim().replace(/\/+$/, '');
  if (configured) {
    try {
      const u = new URL(configured);
      if (u.protocol === 'https:' || (u.protocol === 'http:' && isLoopback(u.hostname))) {
        return { origin: u.origin, loopback: isLoopback(u.hostname), note: `回传地址使用后台配置的公开访问地址 ${u.origin}` };
      }
    } catch { /* 配置不合法时回退自动识别 */ }
  }
  const u = new URL(currentOrigin);
  if (u.protocol === 'https:') {
    return { origin: u.origin, loopback: false, note: `已部署 https，书签将回传到 ${u.origin}` };
  }
  if (isLoopback(u.hostname)) {
    return { origin: u.origin, loopback: true, note: `书签将回传到本机 ${u.origin}` };
  }
  if (isPrivateIpv4(u.hostname) || u.hostname.endsWith('.local')) {
    const origin = `http://localhost${u.port ? ':' + u.port : ''}`;
    return { origin, loopback: true, note: `你正用局域网地址访问，书签已自动改回传本机 ${origin}（同一台电脑的跑虫），无需改配置` };
  }
  // 公网 http 域名：https 训练营回传 http 会被拦截，提示部署 https 或后台配置
  return { origin: u.origin, loopback: false, note: `当前是 http 公网地址，训练营回传可能被浏览器拦截；部署 https 后自动识别，或在后台「系统配置→基础配置」填写公开访问地址` };
}
