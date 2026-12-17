<script setup lang="ts">
import { Button, Drawer, Select, Switch } from 'ant-design-vue';
import { useAppearanceStore } from '../stores/appearance';
import { useThemeStore } from '../stores/theme';
import AppearanceColorField from './AppearanceColorField.vue';

const props = defineProps<{ open: boolean }>();
const emit = defineEmits<{ (event: 'update:open', value: boolean): void }>();
const appearance = useAppearanceStore();
const theme = useThemeStore();
const presets = [
  { name: '跑虫蓝', color: '#2288f6' }, { name: '经典蓝', color: '#2563eb' },
  { name: '天空蓝', color: '#0284c7' }, { name: '翡翠绿', color: '#059669' },
  { name: '鸢尾紫', color: '#7c3aed' }, { name: '暖橙', color: '#ea580c' },
];
</script>

<template>
  <Drawer :open="props.open" title="外观设置" :width="380" :body-style="{ padding: '20px' }"
    style="max-width:100vw" @close="emit('update:open',false)">
    <div class="appearance-settings">
      <section>
        <h3>显示模式</h3>
        <div class="appearance-modes">
          <Button :type="theme.theme==='light'?'primary':'default'" :aria-pressed="theme.theme==='light'" @click="theme.theme==='dark'&&theme.toggle()">亮色模式</Button>
          <Button :type="theme.theme==='dark'?'primary':'default'" :aria-pressed="theme.theme==='dark'" @click="theme.theme==='light'&&theme.toggle()">暗色模式</Button>
        </div>
      </section>
      <section>
        <h3>交互主题色</h3>
        <p>用于按钮、选中状态和导航，配速保持独立的灰绿色。</p>
        <div class="appearance-presets" role="group" aria-label="主题色预设">
          <button v-for="preset in presets" :key="preset.color" type="button" :style="{background:preset.color}"
            :class="{selected:appearance.settings.primary===preset.color}" :title="preset.name+' '+preset.color"
            :aria-label="preset.name+' '+preset.color" :aria-pressed="appearance.settings.primary===preset.color"
            @click="appearance.color('primary',preset.color)" />
        </div>
        <AppearanceColorField id="appearance-primary" label="自定义主题色" :value="appearance.settings.primary" @update:value="appearance.color('primary',$event)" />
        <div class="appearance-role-preview" aria-label="颜色分工预览">
          <span class="interaction-preview">选中状态</span><span :style="{color:appearance.paceInk}">配速</span>
          <span class="route-preview-label"><svg viewBox="0 0 42 18" aria-hidden="true"><path d="M3 14 12 4 22 12 32 4 39 8" :stroke="appearance.routeInk" :stroke-width="appearance.settings.routeWidth" /></svg>轨迹</span>
        </div>
      </section>
      <section>
        <h3>运动轨迹</h3>
        <p>列表地图与详情路线共用此颜色，调整主题色不会改变轨迹。</p>
        <AppearanceColorField id="appearance-route" label="轨迹主色" :value="appearance.settings.routeColor" @update:value="appearance.color('routeColor',$event)" />
        <div class="appearance-option"><label for="appearance-route-width">轨迹线宽</label>
          <Select id="appearance-route-width" v-model:value="appearance.settings.routeWidth" aria-label="轨迹线宽"
            :options="[2,3,4,5,6].map(value=>({value,label:value+' px'}))" />
        </div>
        <p class="appearance-hint">配速分段着色、起点与终点标记保留各自的颜色。</p>
      </section>
      <section>
        <h3>背景与卡片</h3>
        <p>{{ theme.theme==='dark'?'暗色':'亮色' }}背景单独保存，文字与占位提示自动保持可读对比。</p>
        <AppearanceColorField id="appearance-background" label="页面背景" :value="appearance.background" @update:value="appearance.color('background',$event)" />
        <AppearanceColorField id="appearance-surface" label="卡片背景" :value="appearance.surface" @update:value="appearance.color('surface',$event)" />
        <div class="appearance-option"><span>彩色指标卡</span><Switch v-model:checked="appearance.settings.tinted" aria-label="彩色指标卡" /></div>
        <div class="appearance-option"><label for="appearance-radius">卡片圆角</label><Select id="appearance-radius" v-model:value="appearance.settings.radius" aria-label="卡片圆角" :options="[6,8,10,12,16].map(value=>({value,label:value+' px'}))" /></div>
      </section>
      <Button block @click="appearance.reset">恢复默认外观</Button>
      <p class="appearance-note">输入 #2288f6 这样的 HEX 色值即可，设置自动保存。</p>
    </div>
  </Drawer>
</template>

<style scoped>
.appearance-settings section{padding-bottom:20px;margin-bottom:20px}.appearance-settings h3{font-size:14px;margin:0 0 12px}.appearance-settings p{color:var(--muted);font-size:12px;line-height:1.7;margin:8px 0 12px}
.appearance-modes{gap:8px}.appearance-modes :deep(.ant-btn){flex:1}.appearance-presets{gap:12px;margin:16px 0}.appearance-presets button{width:32px;height:32px}.appearance-presets button:focus-visible{outline:2px solid var(--blue);outline-offset:3px}
.appearance-role-preview{display:flex;justify-content:space-between;align-items:center;gap:10px;padding:10px;border:1px solid var(--border);border-radius:8px;background:var(--soft);font-size:12px;font-weight:600}.interaction-preview{padding:3px 8px;border-radius:5px;background:var(--blue-soft);color:var(--blue-text)}.route-preview-label{display:flex;align-items:center;gap:6px}.route-preview-label svg{width:42px;height:18px}
.appearance-option{margin-top:14px;font-size:13px}.appearance-option :deep(.ant-select){width:105px}.appearance-settings .appearance-hint{margin:12px 0 0}.appearance-settings .appearance-note{margin:16px 0 0;font-size:12px!important}
</style>
