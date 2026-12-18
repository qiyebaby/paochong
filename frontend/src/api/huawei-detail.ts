import {get} from './client';
import type {CorosDetail} from './coros-detail';
export const huaweiDetailApi = {get: (id: string) => get<CorosDetail>('/activities/' + id + '/huawei-detail')};
