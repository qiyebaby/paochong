<script setup lang="ts">
import { onMounted, onActivated, ref } from 'vue';
import { Alert, Switch } from 'ant-design-vue';
import { adminApi, type PlatformPolicy } from '../../api/admin';
import { useAuthStore } from '../../stores/auth';
import SourceBrand from '../../components/SourceBrand.vue';
import { errorMessage } from '../../api/client';
import { byBrandOrder } from '../../brand-order';

const auth = useAuthStore();
const data = ref<PlatformPolicy[]>([]);
const error = ref('');
const busy = ref('');
const message = ref('');

async function load() {
  try { data.value = (await adminApi.platforms()).sort(byBrandOrder(platform => platform.code)); }
  catch (cause) { error.value = errorMessage(cause); }
}
async function change(value: PlatformPolicy, enabled: boolean) {
  busy.value = value.code; error.value = '';
  try {
    await adminApi.platform(value.code, enabled, value.version);
    message.value = enabled ? '平台已开放' : '平台已关闭，原有运动数据仍保留';
    await load();
  } catch (cause) { error.value = errorMessage(cause); }
  finally { busy.value = ''; }
}
onMounted(load);
onActivated(() => { if (data.value.length) void load(); });
</script>

<template>
  <div class="admin-heading">
    <div><h1>设备平台</h1><p>控制用户可使用的平台入口及自动同步能力。关闭后暂停新授权与后台同步，已保存数据仍可查看。</p></div>
  </div>
  <Alert v-if="error" type="error" show-icon :message="error" class="page-alert" />
  <Alert v-if="message" type="success" show-icon :message="message" closable class="page-alert" @close="message = ''" />
  <section class="panel platform-list">
    <div class="platform-row platform-head">
      <span>平台</span><span class="col-desc">说明</span><span>接入状态</span><span>开放状态</span><span class="col-action">启用</span>
    </div>
    <div v-for="platform in data" :key="platform.code" class="platform-row" :class="{ off: !platform.enabled }">
      <div class="platform-name">
        <SourceBrand :provider="platform.code" />
        <strong>{{ platform.name }}</strong>
      </div>
      <p class="col-desc">{{ platform.description }}</p>
      <span><span class="tag" :class="platform.integrated ? 'blue' : 'neutral'">{{ platform.integrated ? '已实现数据接入' : '接入开发中' }}</span></span>
      <span><span class="tag" :class="platform.enabled ? 'success' : 'neutral'">{{ platform.enabled ? '已开放' : '已关闭' }}</span></span>
      <span class="col-action">
        <Switch :checked="platform.enabled" :loading="busy === platform.code"
          :disabled="!auth.can('platform:write') || !!busy"
          :aria-label="(platform.enabled ? '关闭' : '开放') + platform.name"
          @change="change(platform, !!$event)" />
      </span>
    </div>
    <p v-if="!data.length && !error" class="platform-empty">暂无设备平台。</p>
  </section>
</template>

<style scoped>
.platform-list{overflow:hidden}
.platform-row{display:grid;grid-template-columns:310px minmax(0,1fr) 150px 110px 72px;align-items:center;gap:18px;padding:16px 22px;border-top:1px solid var(--border)}
.platform-row:first-child{border-top:none}
.platform-head{padding:12px 22px;font-size:12px;color:var(--muted);background:var(--soft)}
.platform-name{display:flex;align-items:center;gap:12px;min-width:0}
.platform-name strong{font-size:15px;line-height:1.5}
.platform-row p{font-size:13px;line-height:1.7}
.platform-row.off .platform-name,.platform-row.off p{opacity:.55}
.col-action{text-align:right}
.platform-empty{padding:28px 22px;text-align:center;font-size:13px}
@media(max-width:900px){
  .platform-row{grid-template-columns:minmax(0,1fr) auto auto;gap:12px}
  .col-desc{display:none}
}
</style>
