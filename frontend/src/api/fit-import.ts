import {get, send} from './client';

export interface FitPreviewItem {
  index: number; fileName: string; format: string; valid: boolean; error: string | null;
  startTime: string | null; distanceM: number | null; durationS: number | null;
  device: string | null; sportType: string | null; duplicate: boolean; duplicateReason: string | null;
}
export interface FitPreview { token: string; items: FitPreviewItem[]; validCount: number; duplicateCount: number; invalidCount: number; }
export interface FitImportResult { imported: number; skippedDuplicates: number; failed: number; messages: string[]; activityIds: string[]; }
export interface ManualImportRecord {
  id: string; fileName: string; format: string; successCount: number;
  skippedCount: number; failedCount: number; username: string; createdAt: string;
  activityId: string | null; activityStartTime: string | null;
}
export interface ManualImportRecordPage { records: ManualImportRecord[]; total: number; page: number; pageSize: number; }

export const fitImportApi = {
  preview(files: File[]) {
    const form = new FormData();
    files.forEach(file => form.append('files', file));
    return send<FitPreview>('POST', '/fit-import/preview', form, {timeout: 120000});
  },
  previewUrl(url: string) {
    return send<FitPreview>('POST', '/fit-import/preview-url', {url}, {timeout: 120000});
  },
  confirm(token: string, indexes: number[]) {
    return send<FitImportResult>('POST', '/fit-import/confirm', {token, indexes}, {timeout: 120000});
  },
  records(page: number, pageSize: number) {
    return get<ManualImportRecordPage>(`/fit-import/records?page=${page}&pageSize=${pageSize}`);
  },
};
