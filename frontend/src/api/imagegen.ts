import { get, send } from './client';

export interface ImageGenSettings {
  baseUrl: string; configured: boolean; model: string; size: string;
  quality: 'low' | 'medium' | 'high' | 'auto'; revision: number; updatedAt: string | null;
}
export interface ImageGenGroup {
  raceIds: number[]; status: 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED';
  message: string; imageUrls: string[];
}
export interface ImageGenJob {
  id: string; kind: 'SINGLE' | 'QUAD' | 'QUAD_BATCH';
  status: 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED';
  message: string; imageUrls: string[]; raceIds: number[]; createdAt: string;
  groups?: ImageGenGroup[]; totalGroups?: number; completedGroups?: number;
}

export const imageGenApi = {
  settings: () => get<ImageGenSettings>('/admin/settings/image-generation'),
  saveSettings: (body: { baseUrl: string; apiKey: string; clearKey?: boolean; model: string; size: string; quality: string; revision: number }) =>
    send<ImageGenSettings>('PUT', '/admin/settings/image-generation', body),
  submitSingle: (prompt: string) => send<ImageGenJob>('POST', '/admin/image-generation/jobs', { prompt }),
  submitQuad: (prompt: string, raceIds: number[]) =>
    send<ImageGenJob>('POST', '/admin/image-generation/quad-jobs', { prompt, raceIds }),
  submitQuadBatch: (groups: { prompt: string; raceIds: number[] }[]) =>
    send<ImageGenJob>('POST', '/admin/image-generation/quad-batch-jobs', { groups }),
  job: (id: string) => get<ImageGenJob>('/admin/image-generation/jobs/' + id),
  assignRaceImages: (items: { raceId: number; imageUrl: string }[]) =>
    send<{ assigned: number; skipped: number }>('POST', '/admin/races/ai-image/assign', { items }),
};

/** 轮询生图任务直到完成/失败；onTick 回报已等待秒数给进度提示。 */
export async function waitImageJob(id: string, onTick?: (seconds: number, job: ImageGenJob) => void): Promise<ImageGenJob> {
  const started = Date.now();
  for (;;) {
    const job = await imageGenApi.job(id);
    onTick?.(Math.round((Date.now() - started) / 1000), job);
    if (job.status === 'SUCCEEDED' || job.status === 'FAILED') return job;
    if (Date.now() - started > 60 * 60 * 1000) throw new Error('等待生图超时，请稍后重试');
    await new Promise(resolve => setTimeout(resolve, 2000));
  }
}
