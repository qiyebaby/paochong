import { watch, type Ref } from 'vue';
import { message } from 'ant-design-vue';

/**
 * Surface a transient error/notice ref as a toast instead of a fixed in-page
 * Alert that permanently occupies layout space. The ref is cleared after
 * showing so the same message can fire again; identical repeats within 30s
 * (e.g. background polling failures) are de-duplicated.
 */
export function toastOnError(error: Ref<string>, type: 'error' | 'warning' | 'info' = 'error') {
  let last = '';
  let lastAt = 0;
  watch(error, value => {
    if (!value) return;
    const now = Date.now();
    if (value !== last || now - lastAt > 30_000) {
      message[type](value);
      last = value;
      lastAt = now;
    }
    error.value = '';
  });
}
