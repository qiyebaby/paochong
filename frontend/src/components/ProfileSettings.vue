<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue';
import {Alert,Button,Form,Input,InputNumber,message,Modal} from 'ant-design-vue';
import {toastOnError} from '../error-toast';
import {profileApi,type UserProfile} from '../api/profile';
import {clubApi,type MyRunner} from '../api/club';
import {errorMessage} from '../api/client';
import defaultAvatar from '../assets/images/logo-mark.webp';
const props=defineProps<{profile:UserProfile;prompt:boolean;embedded?:boolean}>();
const emit=defineEmits<{(event:'close'):void;(event:'saved',value:UserProfile):void}>();
const form=reactive({nickname:'',avatar:null as string|null,birthYear:null as number|null,birthMonth:null as number|null,weightKg:null as number|null,signature:'',maxHeartRate:null as number|null,restingHeartRate:null as number|null,lactateThresholdHeartRate:null as number|null});
const dirty=ref(false);const saving=ref(false);const uploading=ref(false);const error=ref('');toastOnError(error);const picker=ref<HTMLInputElement>();const avatarFailed=ref(false);const version=ref(props.profile.version);
const edited=new Set<string>();
watch(()=>props.profile,value=>{if(dirty.value)return;Object.assign(form,{nickname:value.nickname,avatar:value.avatar,birthYear:value.birthYear,birthMonth:value.birthMonth,weightKg:value.weightKg,signature:value.signature??'',maxHeartRate:value.maxHeartRate,restingHeartRate:value.restingHeartRate,lactateThresholdHeartRate:value.lactateThresholdHeartRate});version.value=value.version;},{immediate:true});
watch(()=>form.avatar,()=>avatarFailed.value=false);
const avatar=computed(()=>!avatarFailed.value&&form.avatar?form.avatar:defaultAvatar);
const currentYear=new Date().getFullYear();
const displayAge=computed(()=>{if(form.birthYear==null)return null;let years=currentYear-form.birthYear;if(form.birthMonth!=null&&new Date().getMonth()+1<form.birthMonth)years--;return years>=1&&years<=120?years:null;});
const missing=computed(()=>props.profile.missingFields.map(key=>({nickname:'昵称',age:'出生年月',birthYear:'出生年月',weightKg:'体重',maxHeartRate:'最大心率',restingHeartRate:'静息心率'} as Record<string,string>)[key]??key).join('、'));
function changed(field:string){dirty.value=true;edited.add(field);}
async function chooseAvatar(event:Event){const file=(event.target as HTMLInputElement).files?.[0];if(!file)return;if(!['image/png','image/jpeg','image/webp'].includes(file.type)||file.size>3*1024*1024){error.value='请选择3MB以内的PNG、JPEG或WebP图片';return;}uploading.value=true;error.value='';const url=URL.createObjectURL(file);try{const image=new Image();image.src=url;await image.decode();const canvas=document.createElement('canvas');canvas.width=256;canvas.height=256;const context=canvas.getContext('2d');if(!context)throw new Error('当前浏览器无法处理图片');const side=Math.min(image.width,image.height);context.fillStyle='#ffffff';context.fillRect(0,0,256,256);context.drawImage(image,(image.width-side)/2,(image.height-side)/2,side,side,0,0,256,256);form.avatar=canvas.toDataURL('image/jpeg',.88);changed('avatar');}catch{error.value='图片无法读取，请重新选择';}finally{URL.revokeObjectURL(url);uploading.value=false;if(picker.value)picker.value.value='';}}
const runner=ref<MyRunner>();
onMounted(async()=>{try{runner.value=await clubApi.me();}catch{/* 无跑团权限时不展示跑友信息 */}});
async function copyRunnerCode(){
 if(!runner.value)return;
 try{await navigator.clipboard.writeText(runner.value.runnerCode);}
 catch{
  const area=document.createElement('textarea');area.value=runner.value.runnerCode;area.style.position='fixed';area.style.opacity='0';
  document.body.appendChild(area);area.select();
  const ok=document.execCommand('copy');area.remove();
  if(!ok){message.error('复制失败，请长按编码手动复制');return;}
 }
 message.success('跑友编码已复制：'+runner.value.runnerCode);
}
async function save(){if(saving.value||uploading.value)return;saving.value=true;error.value='';try{const latest=await profileApi.get();version.value=latest.version;const value=await profileApi.save({nickname:edited.has('nickname')?(form.nickname.trim()||'跑虫'):latest.nickname,avatar:form.avatar,age:null,birthYear:form.birthYear,birthMonth:form.birthYear==null?null:form.birthMonth,weightKg:form.weightKg,signature:form.signature.trim()||null,maxHeartRate:form.maxHeartRate,restingHeartRate:form.restingHeartRate,lactateThresholdHeartRate:form.lactateThresholdHeartRate,version:version.value,fields:[...new Set([...edited,'nickname'])]});emit('saved',value);}catch(cause){error.value=errorMessage(cause);}finally{saving.value=false;}}
</script>
<template>
 <component :is="embedded?'div':'Modal'" v-bind="embedded?{}:{open:true,title:prompt?'完善个人信息':'个人信息设置',width:560,footer:null,maskClosable:!saving,closable:!saving}" @cancel="emit('close')">
  <div class="profile-settings">
   <p class="profile-intro">让跑虫更了解你。已授权设备中的资料会自动补齐，手动修改会优先保留。</p>
   <Alert v-if="prompt&&missing" type="info" show-icon :message="'还可以完善：'+missing+'。今天最多提醒一次，也可以稍后填写。'"/>
   <Form :model="form" layout="vertical" @finish="save">
    <div class="profile-avatar-editor"><img :src="avatar" alt="个人头像" referrerpolicy="no-referrer" @error="avatarFailed=true"/>
     <div class="profile-identity">
      <div class="profile-name-row">
       <Form.Item label="昵称" class="profile-nickname"><Input v-model:value="form.nickname" :maxlength="100" placeholder="跑虫" @update:value="changed('nickname')"/><small v-if="profile.sources.nickname==='COROS'" class="profile-source">已从高驰补齐</small></Form.Item>
       <div v-if="runner" class="runner-info">
        <span class="runner-code"><i>跑友编码</i><strong>{{runner.runnerCode}}</strong>
         <button type="button" class="runner-copy" title="复制编码" aria-label="复制跑友编码" @click="copyRunnerCode"><svg viewBox="0 0 24 24"><rect x="9" y="9" width="12" height="12" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/></svg></button></span>
       </div>
      </div>
      <div class="profile-avatar-actions"><span class="profile-avatar-hint">头像支持PNG、JPEG、WebP，最大3MB</span><Button :loading="uploading" :disabled="saving" @click="picker?.click()">更换头像</Button><Button :disabled="saving" @click="form.avatar=null;changed('avatar')">使用跑虫头像</Button></div>
     </div><input ref="picker" type="file" accept="image/png,image/jpeg,image/webp" hidden @change="chooseAvatar"/></div>
    <div class="profile-form-grid"><Form.Item label="出生年月"><div class="birth-ym"><InputNumber :value="form.birthYear??undefined" :min="currentYear-120" :max="currentYear" :precision="0" placeholder="出生年，如 1990" addon-after="年" @update:value="value=>{form.birthYear=typeof value==='number'?value:null;if(form.birthYear==null)form.birthMonth=null;changed('birthYear')}"/><InputNumber :value="form.birthMonth??undefined" :min="1" :max="12" :precision="0" placeholder="月（可选）" addon-after="月" :disabled="form.birthYear==null" @update:value="value=>{form.birthMonth=typeof value==='number'?value:null;changed('birthYear')}"/></div><small class="profile-source">{{displayAge!=null?`年龄自动计算：${displayAge} 岁${profile.birthApprox&&form.birthYear===profile.birthYear&&form.birthMonth===profile.birthMonth?'（由原年龄近似换算，可核对出生年月）':''}`:'填出生年后年龄自动计算，不用每年修改'}}<template v-if="profile.sources.birthYear==='COROS'||profile.sources.age==='COROS'"> · 已从高驰资料补齐</template></small></Form.Item><Form.Item label="体重"><InputNumber :value="form.weightKg??undefined" :min="20" :max="500" :precision="2" placeholder="请输入体重" addon-after="kg" @update:value="value=>{form.weightKg=typeof value==='number'?value:null;changed('weightKg')}"/><small v-if="profile.sources.weightKg==='COROS'" class="profile-source">已从高驰补齐</small></Form.Item></div>
    <div class="profile-form-grid"><Form.Item label="最大心率"><InputNumber :value="form.maxHeartRate??undefined" :min="120" :max="230" :precision="0" placeholder="如 170" addon-after="bpm" @update:value="value=>{form.maxHeartRate=typeof value==='number'?value:null;changed('maxHeartRate')}"/><small class="profile-source">用于跑步分区，高驰资料未提供此项，请手动填写</small></Form.Item><Form.Item label="静息心率"><InputNumber :value="form.restingHeartRate??undefined" :min="30" :max="120" :precision="0" placeholder="如 60" addon-after="bpm" @update:value="value=>{form.restingHeartRate=typeof value==='number'?value:null;changed('restingHeartRate')}"/></Form.Item></div>
    <div class="profile-form-grid"><Form.Item label="乳酸阈值心率（可选）"><InputNumber :value="form.lactateThresholdHeartRate??undefined" :min="100" :max="220" :precision="0" placeholder="如 168" addon-after="bpm" @update:value="value=>{form.lactateThresholdHeartRate=typeof value==='number'?value:null;changed('lactateThresholdHeartRate')}"/><small class="profile-source">填了则跑步分区优先按乳酸阈值模型计算，请填实测或设备确认值</small></Form.Item></div>
    <Form.Item label="个性签名"><Input v-model:value="form.signature" :maxlength="200" show-count placeholder="例如：保持热爱，跑好每一步。" @update:value="changed('signature')"/></Form.Item>
    <div class="profile-footer"><Button v-if="!embedded" :disabled="saving" @click="emit('close')">{{prompt?'暂时跳过':'取消'}}</Button><Button type="primary" html-type="submit" :loading="saving" :disabled="uploading">保存个人信息</Button></div>
   </Form>
  </div>
 </component>
</template>
<style scoped>
.profile-settings{display:flex;flex-direction:column;gap:14px;color:var(--text)}.profile-intro{margin:0;color:var(--muted);font-size:13px;line-height:1.8}.profile-avatar-editor{display:flex;align-items:center;gap:20px;padding:18px 0 22px}.profile-identity{flex:1;min-width:0}.profile-name-row{display:flex;align-items:flex-end;gap:16px;flex-wrap:wrap}.profile-nickname{flex:1;min-width:200px;max-width:360px;margin-bottom:0}.profile-avatar-hint{font-size:12px;color:var(--muted);margin-right:4px}.profile-avatar-editor>img{width:78px;height:78px;border-radius:50%;object-fit:cover;background:white;border:1px solid var(--border)}.profile-avatar-editor strong{font-size:14px}.profile-avatar-editor p{font-size:12px;color:var(--muted);margin:5px 0 10px}.profile-avatar-actions{display:flex;align-items:center;flex-wrap:wrap;gap:8px;margin-top:12px}.birth-ym{display:grid;grid-template-columns:1.4fr 1fr;gap:8px}.profile-form-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:18px}.profile-form-grid :deep(.ant-input-number-group-wrapper){width:100%}.profile-source{display:block;margin-top:5px;color:var(--muted);font-size:12px}.profile-footer{display:flex;justify-content:flex-end;gap:10px;padding-top:6px}.runner-info{display:flex;align-items:center;padding-bottom:5px}
.runner-code{display:inline-flex;align-items:center;gap:6px;padding:2px 3px 2px 9px;border:1px solid var(--border);border-radius:999px;background:var(--green-soft);white-space:nowrap}
.runner-code i{font-style:normal;font-size:11px;color:var(--muted)}
.runner-code strong{font-size:13px;letter-spacing:.6px;font-family:Consolas,monospace;color:var(--green)}
.runner-copy{display:grid;place-items:center;width:24px;height:24px;padding:0;border:0;border-radius:50%;background:transparent;color:var(--muted);cursor:pointer}
.runner-copy:hover{background:var(--green-soft);color:var(--green)}
.runner-copy svg{width:13px;height:13px}
@media(max-width:520px){.profile-avatar-editor{gap:12px}.profile-avatar-editor>img{width:64px;height:64px}.profile-form-grid{grid-template-columns:1fr;gap:0}}
</style>
