<script setup lang="ts">
import { ref, watch } from 'vue';
import { Input } from 'ant-design-vue';
import { normalizeHexColor } from '../styles/colors';

const props = defineProps<{ id: string; label: string; value: string }>();
const emit = defineEmits<{ (event: 'update:value', value: string): void }>();
const draft = ref(props.value);
const invalid = ref(false);
watch(() => props.value, value => { draft.value = value; invalid.value = false; });
function input(event: Event) {
  draft.value = (event.target as HTMLInputElement).value;
  invalid.value = false;
  const value = normalizeHexColor(draft.value);
  if (value) emit('update:value', value);
}
function commit() {
  const value = normalizeHexColor(draft.value);
  invalid.value = !value;
  if (value) { draft.value = value; emit('update:value', value); }
}
</script>

<template>
  <div class="hex-color-field">
    <label :for="id">{{ label }}</label>
    <div class="hex-color-control">
      <span class="hex-color-swatch" :style="{ background: value }" aria-hidden="true" />
      <Input :id="id" :value="draft" :maxlength="7" placeholder="#2288f6" autocomplete="off"
        :spellcheck="false" :aria-invalid="invalid" :aria-describedby="invalid ? id + '-error' : undefined"
        :status="invalid ? 'error' : undefined" @input="input" @blur="commit" @pressEnter="commit" />
    </div>
    <small v-if="invalid" :id="id + '-error'" class="hex-color-error" role="status">请输入六位 HEX 色值，例如 #2288f6</small>
  </div>
</template>

<style scoped>
.hex-color-field{display:grid;grid-template-columns:1fr 148px;align-items:center;gap:8px 12px;margin:14px 0;color:var(--text);font-size:13px}
.hex-color-control{display:flex;gap:8px;align-items:center;min-width:0}.hex-color-swatch{width:28px;height:28px;flex-shrink:0;border:1px solid var(--border);border-radius:6px}
.hex-color-control :deep(input){min-width:0;font-family:Consolas,monospace;font-size:13px;height:32px}.hex-color-error{grid-column:1/-1;color:var(--text);font-size:12px;line-height:1.5}
</style>
