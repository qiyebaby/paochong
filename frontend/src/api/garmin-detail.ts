import {get} from './client';
import type {CorosDetail} from './coros-detail';

// Both providers expose normalized activity metrics alongside their own raw data.
export const garminDetailApi = {get: (id: string) => get<CorosDetail>('/activities/' + id + '/garmin-detail')};
