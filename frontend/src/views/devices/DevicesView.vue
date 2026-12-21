<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue';
import {Alert,Button,Descriptions,Drawer,Empty,Form,Input,Modal,Select,Switch,Table,Tabs,message} from 'ant-design-vue';
import {toastOnError} from '../../error-toast';
import StudioIcon from '../../components/StudioIcon.vue';
import SourceBrand from '../../components/SourceBrand.vue';
import CorosConnection from './CorosConnection.vue';
import GarminConnection from './GarminConnection.vue';
import XiaomiConnection from './XiaomiConnection.vue';
import HuaweiConnection from './HuaweiConnection.vue';
import {deviceApi} from '../../api/devices';
import {useAutoSyncStore} from '../../stores/auto-sync';
const autoSync=useAutoSyncStore();
import {adminApi} from '../../api/admin';import type {PlatformPolicy} from '../../api/admin';
const policies=ref<PlatformPolicy[]>([]);
import {errorMessage} from '../../api/client';
import {byBrandOrder,brandRank} from '../../brand-order';
import type {Authorization,DeviceConfig,DevicePage,LogPage,Provider} from '../../types/device';
const providers=ref<Provider[]>([]);const data=ref<DevicePage>();const logs=ref<LogPage>();const loading=ref(false);const logLoading=ref(false);const error=ref('');toastOnError(error);const feedback=ref('');const feedbackType=ref<'success'|'warning'>('success');const tab=ref('devices');
const page=ref(1);const size=ref(20);const provider=ref<string>();const enabledFilter=ref<string>();const keyword=ref('');const logPage=ref(1);const logProvider=ref<string>();const logOperation=ref<string>();const logStatus=ref<string>();
const editorOpen=ref(false);const editing=ref<DeviceConfig>();const saving=ref(false);const formError=ref('');toastOnError(formError);const form=reactive({providerCode:'COROS',displayName:'',deviceModel:'',notes:'',enabled:false});
const showLogs=ref(false);const toggling=ref('');const activeDevice=computed(()=>data.value?.records.find(item=>item.enabled));
const detailOpen=ref(false);const detail=ref<DeviceConfig>();const authorization=ref<Authorization>();const detailLogs=ref<LogPage>();const detailLoading=ref(false);const deleting=ref<DeviceConfig>();const deleteLoading=ref(false);const purging=ref<DeviceConfig>();const purgeCount=ref<number>();const purgeLoading=ref(false);const checking=ref('');
const UNOPENED=new Set(['LOCAL_IMPORT']);
const providerMeta:Record<string,{namePlaceholder:string;modelPlaceholder:string;hint:string;savedHint:string}>={COROS:{namePlaceholder:'例如：我的高驰手表',modelPlaceholder:'例如：COROS PACE 4（可选）',hint:'保存后，点击卡片上的「高驰连接 / 自动同步」完成授权，即可自动同步运动记录。',savedHint:'下一步：点击卡片上的「高驰连接 / 自动同步」完成授权。'},GARMIN:{namePlaceholder:'例如：我的佳明手表',modelPlaceholder:'例如：Garmin Forerunner 965（可选）',hint:'保存后，点击卡片上的「佳明连接」，按提示创建佳明 Personal API 密钥并粘贴测试。',savedHint:'下一步：点击卡片上的「佳明连接」完成连接。'},HUAWEI:{namePlaceholder:'例如：我的华为手表',modelPlaceholder:'例如：HUAWEI WATCH GT 5（可选）',hint:'实验功能（非官方）：保存后点击卡片上的「华为连接 / 同步」，按步骤授权登录华为账号后拉取运动记录，协议可能失效。',savedHint:'下一步：点击卡片上的「华为连接 / 同步」完成授权。'},XIAOMI:{namePlaceholder:'例如：我的小米手环',modelPlaceholder:'例如：Xiaomi Watch S4（可选）',hint:'实验功能（非官方）：保存后点击卡片上的「小米连接 / 同步」，扫码登录小米账号后拉取运动记录，协议可能失效。',savedHint:'下一步：点击卡片上的「小米连接 / 同步」扫码连接。'},LOCAL_IMPORT:{namePlaceholder:'例如：本地导入',modelPlaceholder:'',hint:'本地导入即将开放，开放后可在这里选择文件导入。',savedHint:''}};
const meta=computed(()=>providerMeta[form.providerCode]??providerMeta.COROS!);
const showModel=computed(()=>['COROS','GARMIN','HUAWEI','XIAOMI'].includes(form.providerCode));
const providerOptions=computed(()=>[...providers.value].sort(byBrandOrder(value=>value.code)).map(value=>({value:value.code,label:UNOPENED.has(value.code)?value.name+'（即将开放）':value.name,disabled:UNOPENED.has(value.code)||policies.value.some(item=>item.code===value.code&&!item.enabled)})));
const sortedRecords=computed(()=>[...(data.value?.records??[])].sort((a,b)=>brandRank(a.providerCode)-brandRank(b.providerCode)||Number(b.enabled)-Number(a.enabled)||b.updatedAt.localeCompare(a.updatedAt)));
const switchWarning=computed(()=>form.enabled&&activeDevice.value&&activeDevice.value.id!==editing.value?.id?activeDevice.value:undefined);
watch(()=>[form.displayName,form.providerCode,form.enabled],()=>{formError.value='';});
watch(feedback,(value)=>{if(value){if(feedbackType.value==='warning')message.warning(value,5);else message.success(value,4);feedback.value='';}});
const corosDevice=ref<DeviceConfig>();const garminDevice=ref<DeviceConfig>();const xiaomiDevice=ref<DeviceConfig>();const huaweiDevice=ref<DeviceConfig>();
const columns=[{title:'设备 / 数据来源',key:'name',width:220},{title:'连接状态',key:'connection',width:100},{title:'授权状态',key:'authorization',width:100},{title:'最近成功同步 / 入库',key:'sync',width:165},{title:'启用状态',key:'enabled',width:95},{title:'操作',key:'actions',width:290}];
const logColumns=[{title:'检查 / 请求时间',key:'time',width:165},{title:'设备配置',key:'device',width:180},{title:'来源',dataIndex:'providerCode',key:'provider',width:110},{title:'操作类型',key:'operation',width:120},{title:'结果',key:'status',width:100},{title:'说明',dataIndex:'errorMessage',key:'message',width:300},{title:'处理条数',key:'count',width:100}];
function date(value:string|null|undefined){return value?new Date(value).toLocaleString('zh-CN',{hour12:false}):'—';}
function authLabel(status:string){return status==='NOT_REQUIRED'?'无需授权':status==='AUTHORIZED'?'已授权':status==='EXPIRED'?'已失效':'未授权';}
function connectionLabel(status:string){return status==='CONNECTED'?'已连接':status==='NOT_APPLICABLE'?'无需连接':status==='NOT_CONNECTED'?'未连接':'即将开放';}
function operation(kind:string){return kind==='READINESS_CHECK'?'条件检查':'同步请求';}
function syncStatus(status:string,kind?:string){if(kind===`READINESS_CHECK`&&status===`SUCCEEDED`)return `检查通过`;return status==='SUCCEEDED'?'入库成功':status==='FAILED'?'处理失败':status==='BLOCKED'?'条件未满足':status;}
function onSourceChanged(){autoSync.invalidate();void loadDevices();}
async function loadDevices(){loading.value=true;error.value='';try{data.value=await deviceApi.list({page:page.value,pageSize:size.value,provider:provider.value,enabled:enabledFilter.value===undefined?undefined:enabledFilter.value==='enabled',keyword:keyword.value||undefined});}catch(cause){error.value=errorMessage(cause);data.value=undefined;}finally{loading.value=false;}}
async function loadLogs(){logLoading.value=true;error.value='';try{logs.value=await deviceApi.logs({page:logPage.value,pageSize:20,provider:logProvider.value,operation:logOperation.value,status:logStatus.value});}catch(cause){error.value=errorMessage(cause);logs.value=undefined;}finally{logLoading.value=false;}}
function filter(){page.value=1;void loadDevices();}
function logFilter(){logPage.value=1;void loadLogs();}
async function refresh(){if(tab.value==='devices')await loadDevices();else await loadLogs();}
async function refreshCoros(){await loadDevices();if(corosDevice.value){const id=corosDevice.value.id;corosDevice.value=await deviceApi.detail(id);}}
async function switchTab(){await refresh();}
function openEditor(value?:DeviceConfig){editing.value=value;formError.value='';form.providerCode=value?.providerCode??'COROS';form.displayName=value?.displayName??'';form.deviceModel=value?.deviceModel??'';form.notes=value?.notes??'';form.enabled=value?.enabled??((data.value?.summary.enabled??0)===0);editorOpen.value=true;}
async function save(){if(saving.value)return;formError.value='';const name=form.displayName.trim();if(!name){formError.value='请输入名称';return;}if(!editing.value&&UNOPENED.has(form.providerCode)){formError.value='该来源即将开放，暂时还不能添加';return;}if((data.value?.records??[]).some(item=>item.id!==editing.value?.id&&item.displayName.trim()===name)){formError.value=`已存在同名数据来源“${name}”，请换一个名称`;return;}saving.value=true;const previous=activeDevice.value;try{const body={displayName:name,deviceModel:showModel.value?form.deviceModel.trim()||null:null,notes:form.notes.trim()||null,enabled:form.enabled};if(editing.value)await deviceApi.update(editing.value.id,{...body,version:editing.value.version});else await deviceApi.create({...body,providerCode:form.providerCode});editorOpen.value=false;feedbackType.value='success';const switched=form.enabled&&previous&&previous.id!==editing.value?.id?`已启用“${name}”，“${previous.displayName}”已自动关闭。`:'';feedback.value=editing.value?switched||'已保存修改。':`已添加“${name}”。${switched}${meta.value.savedHint}`;await loadDevices();}catch(cause){formError.value=errorMessage(cause);}finally{saving.value=false;}}
async function remove(){if(!deleting.value)return;deleteLoading.value=true;try{await deviceApi.delete(deleting.value.id,deleting.value.version);deleting.value=undefined;feedbackType.value='success';feedback.value='已删除该数据来源，同步记录仍保留';await loadDevices();}catch(cause){error.value=errorMessage(cause);}finally{deleteLoading.value=false;}}
async function openPurge(value:DeviceConfig){purging.value=value;purgeCount.value=undefined;try{purgeCount.value=(await deviceApi.syncedCount(value.id)).activityCount;}catch(cause){error.value=errorMessage(cause);purging.value=undefined;}}
async function confirmPurge(){if(!purging.value)return;purgeLoading.value=true;try{const result=await deviceApi.purgeSynced(purging.value.id);feedbackType.value='success';feedback.value=`已彻底删除“${purging.value.displayName}”同步的 ${result.deletedCount} 条运动记录，可重新同步测试。`;purging.value=undefined;await loadDevices();}catch(cause){error.value=errorMessage(cause);}finally{purgeLoading.value=false;}}
async function check(value:DeviceConfig){checking.value=value.id;error.value='';try{const result=await deviceApi.check(value.id);feedbackType.value=result.allowed?'success':'warning';feedback.value=result.allowed?'可以同步，运动记录会自动更新。':'还不能同步：'+result.reasons.join('；');await loadDevices();if(detail.value?.id===value.id)await showDetail(value);}catch(cause){error.value=errorMessage(cause);}finally{checking.value='';}}
async function showDetail(value:DeviceConfig){detailOpen.value=true;detailLoading.value=true;error.value='';try{const result=await Promise.all([deviceApi.detail(value.id),deviceApi.authorization(value.id),deviceApi.deviceLogs(value.id)]);[detail.value,authorization.value,detailLogs.value]=result;}catch(cause){error.value=errorMessage(cause);detail.value=undefined;}finally{detailLoading.value=false;}}
function pagination(value:{current?:number;pageSize?:number}){page.value=value.current??1;size.value=value.pageSize??20;void loadDevices();}
function logPagination(value:{current?:number}){logPage.value=value.current??1;void loadLogs();}
function tableAction(record:Record<string,unknown>,action:'detail'|'edit'|'check'|'delete'|'coros'){const value=data.value?.records.find(item=>item.id===String(record.id));if(!value){error.value='列表已更新，请重新选择';return;}if(action==='detail')void showDetail(value);else if(action==='edit')openEditor(value);else if(action==='check')void check(value);else if(action==='coros')corosDevice.value=value;else deleting.value=value;}
async function toggleEnabled(value:DeviceConfig,checked:boolean){if(toggling.value)return;const apply=async()=>{toggling.value=value.id;error.value='';try{await deviceApi.update(value.id,{displayName:value.displayName,deviceModel:value.deviceModel,notes:value.notes,enabled:checked,version:value.version});feedbackType.value='success';autoSync.invalidate();feedback.value=checked?`已切换数据来源为 ${value.displayName}，其他来源已自动关闭`:`已停用 ${value.displayName}，自动同步暂停`;await loadDevices();}catch(cause){error.value=errorMessage(cause);await loadDevices();}finally{toggling.value='';}};
 if(checked&&activeDevice.value&&activeDevice.value.id!==value.id){Modal.confirm({title:'切换数据来源',content:`数据来源同时只能启用一个。启用“${value.displayName}”后，“${activeDevice.value.displayName}”将自动关闭并停止自动同步。`,okText:'切换',cancelText:'取消',onOk:apply});}else await apply();}
onMounted(async()=>{try{policies.value=await adminApi.userPlatforms();providers.value=(await deviceApi.providers()).filter(value=>value.code!=='FIT_FILE');}catch(cause){error.value=errorMessage(cause);}await loadDevices();});
</script>
<template>
  <div class="page-heading"><div><h1>数据来源</h1><p>同时只能启用一个当前来源，自动同步只跑当前来源；已连接的来源随时可手动同步。</p></div><div class="page-actions"><button class="studio-button" type="button" @click="refresh"><StudioIcon name="refresh"/>刷新</button><Button type="primary" id="add-device" @click="openEditor()">添加数据来源</Button></div></div>
  <div class="notice"><StudioIcon name="info"/><span v-if="activeDevice">当前数据来源：<b>{{activeDevice.displayName}}</b>，运动记录将自动同步。</span><span v-else>尚未启用任何数据来源，开启一个来源后运动记录将自动同步。</span></div>
  <Empty v-if="!loading&&!data?.records.length" :image="Empty.PRESENTED_IMAGE_SIMPLE" :description="error?'数据来源暂时不可用':'还没有数据来源，点击右上角添加'"/>
  <article v-for="record in sortedRecords" :key="record.id" class="panel source-card" :class="{active:record.enabled}">
    <div class="source-icon" :class="record.providerCode.toLowerCase()"><SourceBrand :provider="record.providerCode" compact/></div>
    <div class="source-info">
      <div class="source-name">{{record.displayName}}<span v-if="record.enabled" class="tag success">当前来源</span></div>
      <div class="source-meta">{{record.providerName}}{{record.deviceModel?` · ${record.deviceModel}`:''}}<br/>连接 <b>{{connectionLabel(record.connectionStatus)}}</b> · 授权 <b>{{authLabel(record.authorizationStatus)}}</b> · 最近同步 <b>{{date(record.lastSuccessfulSyncAt)}}</b></div>
    </div>
    <div class="source-ops">
        <button v-if="record.providerCode==='COROS'" type="button" @click="corosDevice=record">高驰连接 / 自动同步</button>
        <button v-else-if="record.providerCode==='GARMIN'" type="button" @click="garminDevice=record">佳明连接</button>
        <button v-else-if="record.providerCode==='HUAWEI'" type="button" @click="huaweiDevice=record">华为连接 / 同步</button>
        <button v-else-if="record.providerCode==='XIAOMI'" type="button" @click="xiaomiDevice=record">小米连接 / 同步</button>
        <button v-else type="button" disabled title="文件导入即将开放">文件导入（即将开放）</button>
        <button type="button" :disabled="!!checking" @click="check(record)">{{checking===record.id?'检查中':'检查能否同步'}}</button>
        <button type="button" @click="showDetail(record)">详情</button>
        <button type="button" @click="openEditor(record)">编辑</button>
        <button class="danger" type="button" @click="openPurge(record)">删除已同步数据</button><button class="danger" type="button" @click="deleting=record">删除</button>
    </div>
    <div class="source-switch"><Switch :checked="record.enabled" :loading="toggling===record.id" :disabled="!!toggling" @change="(checked)=>toggleEnabled(record,checked===true)"/><small>{{record.enabled?'已启用':'未启用'}}</small></div>
  </article>
  <button type="button" class="logs-toggle" @click="showLogs=!showLogs;if(showLogs)void loadLogs()">同步记录 <span>{{showLogs?'收起':'查看每次检查与同步结果 →'}}</span></button>
  <section v-if="showLogs" class="panel device-panel">
    <div class="device-filters"><Select v-model:value="logProvider" placeholder="全部来源" allow-clear :options="providerOptions" @change="logFilter"/><Select v-model:value="logOperation" placeholder="全部操作类型" allow-clear :options="[{value:'READINESS_CHECK',label:'条件检查'},{value:'ACTIVITY_SYNC',label:'同步请求'}]" @change="logFilter"/><Select v-model:value="logStatus" placeholder="全部状态" allow-clear :options="[{value:'BLOCKED',label:'条件未满足'},{value:'SUCCEEDED',label:'真实同步成功'},{value:'FAILED',label:'同步失败'}]" @change="logFilter"/></div>
    <Table :columns="logColumns" :data-source="logs?.records??[]" row-key="id" :loading="logLoading" :scroll="{x:1100}" :pagination="{current:logPage,pageSize:20,total:logs?.total??0,showSizeChanger:false}" @change="logPagination"><template #emptyText><Empty :image="Empty.PRESENTED_IMAGE_SIMPLE" description="暂无匹配的检查或同步请求记录"/></template><template #bodyCell="{column,record}"><template v-if="column.key==='time'">{{date(record.startedAt)}}</template><template v-else-if="column.key==='device'"><span class="device-name">{{record.deviceName}}</span><span v-if="record.deviceDeleted" class="tag neutral archived-tag">已删除配置</span></template><template v-else-if="column.key==='operation'">{{operation(record.operationKind)}}</template><template v-else-if="column.key==='status'"><span class="tag warn">{{syncStatus(record.status,record.operationKind)}}</span></template><template v-else-if="column.key==='count'"><span class="cell-muted">{{record.totalCount===null?'未执行':record.totalCount}}</span></template></template></Table>
  </section>
  <Drawer v-model:open="editorOpen" class="device-drawer" :title="editing?'编辑数据来源':'添加数据来源'" :width="440" :closable="true" :mask-closable="!saving"><Form :model="form" layout="vertical" @finish="save"><Form.Item name="providerCode" label="数据来源" required><Select v-model:value="form.providerCode" :options="providerOptions" :disabled="!!editing"/></Form.Item><p v-if="editing" class="form-note">来源不能更换，如需换平台请添加新的数据来源。</p><Form.Item name="displayName" label="名称" :rules="[{required:true,whitespace:true,message:'请输入名称'}]"><Input v-model:value="form.displayName" :maxlength="100" show-count :placeholder="meta.namePlaceholder"/></Form.Item><Form.Item v-if="showModel" name="deviceModel" label="设备型号（可选）"><Input v-model:value="form.deviceModel" :maxlength="120" :placeholder="meta.modelPlaceholder"/></Form.Item><Form.Item name="notes" label="备注（可选）"><Input.TextArea v-model:value="form.notes" :maxlength="500" show-count :rows="2" placeholder="可选"/></Form.Item><Form.Item name="enabled" label="启用此来源"><Switch v-model:checked="form.enabled"/><span class="switch-hint">{{editing?'同时只能启用一个；自动同步只跑当前来源，手动同步不受影响':(data?.summary.enabled??0)>0?'已有启用来源，新建默认关闭；手动打开将切换为当前来源。自动同步只跑当前来源，手动同步不受影响':'当前没有启用来源，新建默认开启并成为当前来源；自动同步只跑当前来源，手动同步不受影响'}}</span></Form.Item><Alert v-if="switchWarning" type="warning" show-icon class="page-alert" :message="`保存后将启用此来源，并自动关闭当前来源“${switchWarning.displayName}”，它将停止自动同步。`"/><div class="form-note">{{meta.hint}}</div><div class="drawer-actions"><Button @click="editorOpen=false" :disabled="saving">取消</Button><Button type="primary" html-type="submit" id="save-device" :loading="saving">保存</Button></div></Form></Drawer>
  <Drawer v-model:open="detailOpen" class="device-drawer" title="数据来源详情" :width="520" :closable="true"><div v-if="detailLoading" class="form-note">正在读取…</div><template v-else-if="detail"><Descriptions :column="1" bordered size="small"><Descriptions.Item label="名称">{{detail.displayName}}</Descriptions.Item><Descriptions.Item label="来源">{{detail.providerName}}</Descriptions.Item><Descriptions.Item label="型号">{{detail.deviceModel??'未填写'}}</Descriptions.Item><Descriptions.Item label="备注"><span class="device-notes">{{detail.notes??'未填写'}}</span></Descriptions.Item><Descriptions.Item label="连接状态">{{connectionLabel(detail.connectionStatus)}}</Descriptions.Item><Descriptions.Item label="授权状态">{{authLabel(authorization?.status??detail.authorizationStatus)}}</Descriptions.Item><Descriptions.Item label="授权信息">{{authorization?.hasCredentials?'已保存授权，可自动同步':'尚未授权'}}</Descriptions.Item><Descriptions.Item label="最近成功同步 / 入库">{{date(detail.lastSuccessfulSyncAt)}}</Descriptions.Item><Descriptions.Item label="最近检查">{{date(detail.lastCheckAt)}}</Descriptions.Item><Descriptions.Item label="最近更新">{{date(detail.updatedAt)}}</Descriptions.Item></Descriptions><h3 class="detail-heading">最近检查与同步</h3><Empty v-if="!detailLogs?.records.length" :image="Empty.PRESENTED_IMAGE_SIMPLE" description="尚无操作记录"/><div v-for="item in detailLogs?.records" :key="item.id" class="detail-log"><div><span class="tag" :class="item.status===`SUCCEEDED`?`success`:`warn`">{{syncStatus(item.status,item.operationKind)}}</span><span>{{operation(item.operationKind)}} · {{date(item.startedAt)}}</span></div><p>{{item.errorMessage}}</p></div></template></Drawer>
  <Drawer :open="!!corosDevice" class="device-drawer" title="高驰连接与自动同步" :width="760" :closable="true" @close="corosDevice=undefined"><CorosConnection v-if="corosDevice" :key="corosDevice.id" :device="corosDevice" @updated="refreshCoros"/></Drawer>
  <Drawer :open="!!garminDevice" class="device-drawer" title="佳明连接" :width="640" :closable="true" @close="garminDevice=undefined"><GarminConnection v-if="garminDevice" :device="garminDevice"/></Drawer>
  <Drawer :open="!!huaweiDevice" class="device-drawer" title="华为连接 / 同步（实验）" :width="640" :closable="true" @close="huaweiDevice=undefined"><HuaweiConnection v-if="huaweiDevice" :key="huaweiDevice.id" :device="huaweiDevice" @updated="onSourceChanged"/></Drawer>
  <Drawer :open="!!xiaomiDevice" class="device-drawer" title="小米连接 / 同步（实验）" :width="640" :closable="true" @close="xiaomiDevice=undefined"><XiaomiConnection v-if="xiaomiDevice" :key="xiaomiDevice.id" :device="xiaomiDevice" @updated="onSourceChanged"/></Drawer>
  <Modal :open="!!purging" title="彻底删除已同步数据" :confirm-loading="purgeLoading" ok-text="彻底删除" cancel-text="取消" :ok-button-props="{danger:true,disabled:purgeCount===undefined}" @ok="confirmPurge" @cancel="purging=undefined"><p>确定彻底删除“{{purging?.displayName}}”（{{purging?.providerName}}）已同步的全部运动记录吗？</p><p v-if="purgeCount===undefined">正在统计记录数…</p><p v-else>共 <b>{{purgeCount}}</b> 条记录，含轨迹与详情，将被永久删除、无法恢复；其他来源和手动记录不受影响。删完可重新同步。</p></Modal>
  <Modal :open="!!deleting" title="删除数据来源" :confirm-loading="deleteLoading" ok-text="删除" cancel-text="取消" :ok-button-props="{danger:true}" @ok="remove" @cancel="deleting=undefined"><p>确定删除“{{deleting?.displayName}}”（{{deleting?.providerName}}）吗？同步记录会保留，已同步的运动记录不受影响。</p></Modal>
</template>

<style scoped>
.source-card{display:flex;gap:16px;align-items:center;padding:14px 20px;margin-bottom:10px}
.source-card.active{border-color:var(--blue)}
.source-icon{width:64px;height:48px;border-radius:12px;background:var(--blue-soft);color:var(--blue);display:grid;place-items:center;flex-shrink:0}.source-icon.garmin{background:#e8f0fe}.source-icon.fit_file,.source-icon.local_import{background:var(--soft)}
.source-icon svg{width:28px;height:28px}
.source-info{flex:1;min-width:0}
.source-name{font-size:17px;font-weight:650;display:flex;align-items:center;gap:10px}
.source-meta{font-size:13px;color:var(--muted);margin-top:4px;line-height:1.55}
.source-meta b{color:var(--text);font-weight:600}
.source-ops{display:flex;gap:8px;flex-wrap:wrap;justify-content:flex-end;margin-left:auto;flex-shrink:1}
.source-ops button{padding:5px 12px;border-radius:9px;font-size:13px;border:1px solid var(--border);background:var(--surface);color:var(--text);cursor:pointer}
.source-ops button:hover{border-color:var(--blue)}
.source-ops button:disabled{opacity:.55;cursor:not-allowed}
.source-ops button.danger{color:var(--danger)}
.source-switch{display:flex;flex-direction:column;align-items:center;gap:6px;flex-shrink:0}
.source-switch small{font-size:12px;color:var(--muted)}
.logs-toggle{background:none;border:none;cursor:pointer;font-size:14px;color:var(--text);padding:8px 0;margin-top:6px}
.logs-toggle span{color:var(--muted);font-size:13px;margin-left:8px}
@media(max-width:760px){.source-card{padding:18px;gap:14px}.source-icon{display:none}}
.switch-hint{margin-left:10px;font-size:12px;color:var(--muted)}
:global(.device-drawer .ant-drawer-body){padding:18px 22px}
:global(.device-drawer .ant-form-item){margin-bottom:14px}
:global(.device-drawer .ant-drawer-close){display:inline-flex;align-items:center;justify-content:center;width:32px;height:32px;margin-right:4px;font-size:16px;color:var(--muted)}:global(.device-drawer .ant-drawer-close svg){width:16px;height:16px;fill:currentColor;stroke:none}
:global(.device-drawer .form-note){margin-bottom:4px}
:global(.device-drawer .drawer-actions){margin-top:16px;padding-top:14px;border-top:1px solid var(--border)}
</style>
