<script setup lang="ts">
import {computed,onMounted,reactive,ref} from 'vue';
import {Alert,Button,Descriptions,Drawer,Empty,Form,Input,Modal,Select,Switch,Table,Tabs} from 'ant-design-vue';
import StudioIcon from '../../components/StudioIcon.vue';
import CorosConnection from './CorosConnection.vue';
import {deviceApi} from '../../api/devices';
import {adminApi} from '../../api/admin';import type {PlatformPolicy} from '../../api/admin';
const policies=ref<PlatformPolicy[]>([]);
import {errorMessage} from '../../api/client';
import type {Authorization,DeviceConfig,DevicePage,LogPage,Provider} from '../../types/device';
const providers=ref<Provider[]>([]);const data=ref<DevicePage>();const logs=ref<LogPage>();const loading=ref(false);const logLoading=ref(false);const error=ref('');const feedback=ref('');const feedbackType=ref<'success'|'warning'>('success');const tab=ref('devices');
const page=ref(1);const size=ref(20);const provider=ref<string>();const enabledFilter=ref<string>();const keyword=ref('');const logPage=ref(1);const logProvider=ref<string>();const logOperation=ref<string>();const logStatus=ref<string>();
const editorOpen=ref(false);const editing=ref<DeviceConfig>();const saving=ref(false);const formError=ref('');const form=reactive({providerCode:'COROS',displayName:'',deviceModel:'',notes:'',enabled:true});
const showLogs=ref(false);const toggling=ref('');const activeDevice=computed(()=>data.value?.records.find(item=>item.enabled));
const detailOpen=ref(false);const detail=ref<DeviceConfig>();const authorization=ref<Authorization>();const detailLogs=ref<LogPage>();const detailLoading=ref(false);const deleting=ref<DeviceConfig>();const deleteLoading=ref(false);const checking=ref('');
const providerOptions=computed(()=>providers.value.map(value=>({value:value.code,label:value.name,disabled:policies.value.some(item=>item.code===value.code&&!item.enabled)})));
const corosDevice=ref<DeviceConfig>();
const columns=[{title:'设备 / 数据来源',key:'name',width:220},{title:'连接状态',key:'connection',width:100},{title:'授权状态',key:'authorization',width:100},{title:'最近成功同步 / 入库',key:'sync',width:165},{title:'启用状态',key:'enabled',width:95},{title:'操作',key:'actions',width:290}];
const logColumns=[{title:'检查 / 请求时间',key:'time',width:165},{title:'设备配置',key:'device',width:180},{title:'来源',dataIndex:'providerCode',key:'provider',width:110},{title:'操作类型',key:'operation',width:120},{title:'结果',key:'status',width:100},{title:'说明',dataIndex:'errorMessage',key:'message',width:300},{title:'处理条数',key:'count',width:100}];
function date(value:string|null|undefined){return value?new Date(value).toLocaleString('zh-CN',{hour12:false}):'—';}
function authLabel(status:string){return status==='NOT_REQUIRED'?'无需授权':status==='AUTHORIZED'?'已授权':status==='EXPIRED'?'已失效':'未授权';}
function connectionLabel(status:string){return status==='CONNECTED'?'官方已验证':status==='NOT_APPLICABLE'?'不适用':status==='NOT_CONNECTED'?'未连接':'未接入';}
function operation(kind:string){return kind==='READINESS_CHECK'?'条件检查':'同步请求';}
function syncStatus(status:string,kind?:string){if(kind===`READINESS_CHECK`&&status===`SUCCEEDED`)return `检查通过`;return status==='SUCCEEDED'?'入库成功':status==='FAILED'?'处理失败':status==='BLOCKED'?'条件未满足':status;}
async function loadDevices(){loading.value=true;error.value='';try{data.value=await deviceApi.list({page:page.value,pageSize:size.value,provider:provider.value,enabled:enabledFilter.value===undefined?undefined:enabledFilter.value==='enabled',keyword:keyword.value||undefined});}catch(cause){error.value=errorMessage(cause);data.value=undefined;}finally{loading.value=false;}}
async function loadLogs(){logLoading.value=true;error.value='';try{logs.value=await deviceApi.logs({page:logPage.value,pageSize:20,provider:logProvider.value,operation:logOperation.value,status:logStatus.value});}catch(cause){error.value=errorMessage(cause);logs.value=undefined;}finally{logLoading.value=false;}}
function filter(){page.value=1;void loadDevices();}
function logFilter(){logPage.value=1;void loadLogs();}
async function refresh(){if(tab.value==='devices')await loadDevices();else await loadLogs();}
async function refreshCoros(){await loadDevices();if(corosDevice.value){const id=corosDevice.value.id;corosDevice.value=await deviceApi.detail(id);}}
async function switchTab(){await refresh();}
function openEditor(value?:DeviceConfig){editing.value=value;formError.value='';form.providerCode=value?.providerCode??'COROS';form.displayName=value?.displayName??'';form.deviceModel=value?.deviceModel??'';form.notes=value?.notes??'';form.enabled=value?.enabled??true;editorOpen.value=true;}
async function save(){if(saving.value)return;formError.value='';if(!form.displayName.trim()){formError.value='请输入设备或来源名称';return;}saving.value=true;try{const body={displayName:form.displayName.trim(),deviceModel:form.deviceModel.trim()||null,notes:form.notes.trim()||null,enabled:form.enabled};if(editing.value)await deviceApi.update(editing.value.id,{...body,version:editing.value.version});else await deviceApi.create({...body,providerCode:form.providerCode});editorOpen.value=false;feedbackType.value='success';feedback.value='设备配置已保存，连接和授权状态由后端独立管理';await loadDevices();}catch(cause){formError.value=errorMessage(cause);}finally{saving.value=false;}}
async function remove(){if(!deleting.value)return;deleteLoading.value=true;try{await deviceApi.delete(deleting.value.id,deleting.value.version);deleting.value=undefined;feedbackType.value='success';feedback.value='设备配置已删除，操作记录已保留';await loadDevices();}catch(cause){error.value=errorMessage(cause);}finally{deleteLoading.value=false;}}
async function check(value:DeviceConfig){checking.value=value.id;error.value='';try{const result=await deviceApi.check(value.id);feedbackType.value=result.allowed?'success':'warning';feedback.value=result.allowed?'同步启动条件已满足，可在高驰自动同步中查看进度':'条件检查已记录：'+result.reasons.join('；');await loadDevices();if(detail.value?.id===value.id)await showDetail(value);}catch(cause){error.value=errorMessage(cause);}finally{checking.value='';}}
async function showDetail(value:DeviceConfig){detailOpen.value=true;detailLoading.value=true;error.value='';try{const result=await Promise.all([deviceApi.detail(value.id),deviceApi.authorization(value.id),deviceApi.deviceLogs(value.id)]);[detail.value,authorization.value,detailLogs.value]=result;}catch(cause){error.value=errorMessage(cause);detail.value=undefined;}finally{detailLoading.value=false;}}
function pagination(value:{current?:number;pageSize?:number}){page.value=value.current??1;size.value=value.pageSize??20;void loadDevices();}
function logPagination(value:{current?:number}){logPage.value=value.current??1;void loadLogs();}
function tableAction(record:Record<string,unknown>,action:'detail'|'edit'|'check'|'delete'|'coros'){const value=data.value?.records.find(item=>item.id===String(record.id));if(!value){error.value='列表已更新，请重新选择配置';return;}if(action==='detail')void showDetail(value);else if(action==='edit')openEditor(value);else if(action==='check')void check(value);else if(action==='coros')corosDevice.value=value;else deleting.value=value;}
async function toggleEnabled(value:DeviceConfig,checked:boolean){if(toggling.value)return;const apply=async()=>{toggling.value=value.id;error.value='';try{await deviceApi.update(value.id,{displayName:value.displayName,deviceModel:value.deviceModel,notes:value.notes,enabled:checked,version:value.version});feedbackType.value='success';feedback.value=checked?`已切换数据来源为 ${value.displayName}，其他来源已自动关闭`:`已停用 ${value.displayName}，自动同步暂停`;await loadDevices();}catch(cause){error.value=errorMessage(cause);await loadDevices();}finally{toggling.value='';}};
 if(checked&&activeDevice.value&&activeDevice.value.id!==value.id){Modal.confirm({title:'切换数据来源',content:`数据来源同时只能启用一个。启用“${value.displayName}”后，“${activeDevice.value.displayName}”将自动关闭并停止自动同步。`,okText:'切换',cancelText:'取消',onOk:apply});}else await apply();}
onMounted(async()=>{try{policies.value=await adminApi.userPlatforms();providers.value=await deviceApi.providers();}catch(cause){error.value=errorMessage(cause);}await loadDevices();});
</script>
<template>
  <div class="page-heading"><div><h1>设备与数据来源</h1><p>数据来源同时只能启用一个，开启新的将自动关闭当前来源。</p></div><div class="page-actions"><button class="studio-button" type="button" @click="refresh"><StudioIcon name="refresh"/>刷新</button><Button type="primary" id="add-device" @click="openEditor()">添加设备 / 来源</Button></div></div>
  <Alert v-if="error" type="error" show-icon :message="error" class="page-alert"/><Alert v-if="feedback" :type="feedbackType" show-icon :message="feedback" closable class="page-alert" @close="feedback=''"/>
  <div class="notice"><StudioIcon name="info"/><span v-if="activeDevice">当前数据来源：<b>{{activeDevice.displayName}}</b>，运动记录将自动同步。</span><span v-else>尚未启用任何数据来源，开启一个来源后运动记录将自动同步。</span></div>
  <Empty v-if="!loading&&!data?.records.length" :image="Empty.PRESENTED_IMAGE_SIMPLE" :description="error?'设备配置暂时不可用':'还没有配置数据来源'"/>
  <article v-for="record in data?.records??[]" :key="record.id" class="panel source-card" :class="{active:record.enabled}">
    <div class="source-icon"><StudioIcon name="server"/></div>
    <div class="source-info">
      <div class="source-name">{{record.displayName}}<span v-if="record.enabled" class="tag success">当前来源</span></div>
      <div class="source-meta">{{record.providerName}}{{record.deviceModel?` · ${record.deviceModel}`:''}}<br/>连接 <b>{{connectionLabel(record.connectionStatus)}}</b> · 授权 <b>{{authLabel(record.authorizationStatus)}}</b> · 最近同步 <b>{{date(record.lastSuccessfulSyncAt)}}</b></div>
      <div class="source-ops">
        <button v-if="record.providerCode==='COROS'" type="button" @click="corosDevice=record">高驰连接 / 自动同步</button>
        <button type="button" :disabled="!!checking" @click="check(record)">{{checking===record.id?'检查中':'检查同步条件'}}</button>
        <button type="button" @click="showDetail(record)">详情</button>
        <button type="button" @click="openEditor(record)">编辑</button>
        <button class="danger" type="button" @click="deleting=record">删除</button>
      </div>
    </div>
    <div class="source-switch"><Switch :checked="record.enabled" :loading="toggling===record.id" :disabled="!!toggling" @change="(checked)=>toggleEnabled(record,checked===true)"/><small>{{record.enabled?'已启用':'未启用'}}</small></div>
  </article>
  <button type="button" class="logs-toggle" @click="showLogs=!showLogs;if(showLogs)void loadLogs()">同步记录 <span>{{showLogs?'收起':'查看每次检查与同步结果 →'}}</span></button>
  <section v-if="showLogs" class="panel device-panel">
    <div class="device-filters"><Select v-model:value="logProvider" placeholder="全部来源" allow-clear :options="providerOptions" @change="logFilter"/><Select v-model:value="logOperation" placeholder="全部操作类型" allow-clear :options="[{value:'READINESS_CHECK',label:'条件检查'},{value:'ACTIVITY_SYNC',label:'同步请求'}]" @change="logFilter"/><Select v-model:value="logStatus" placeholder="全部状态" allow-clear :options="[{value:'BLOCKED',label:'条件未满足'},{value:'SUCCEEDED',label:'真实同步成功'},{value:'FAILED',label:'同步失败'}]" @change="logFilter"/></div>
    <Table :columns="logColumns" :data-source="logs?.records??[]" row-key="id" :loading="logLoading" :scroll="{x:1100}" :pagination="{current:logPage,pageSize:20,total:logs?.total??0,showSizeChanger:false}" @change="logPagination"><template #emptyText><Empty :image="Empty.PRESENTED_IMAGE_SIMPLE" description="暂无匹配的检查或同步请求记录"/></template><template #bodyCell="{column,record}"><template v-if="column.key==='time'">{{date(record.startedAt)}}</template><template v-else-if="column.key==='device'"><span class="device-name">{{record.deviceName}}</span><span v-if="record.deviceDeleted" class="tag neutral archived-tag">已删除配置</span></template><template v-else-if="column.key==='operation'">{{operation(record.operationKind)}}</template><template v-else-if="column.key==='status'"><span class="tag warn">{{syncStatus(record.status,record.operationKind)}}</span></template><template v-else-if="column.key==='count'"><span class="cell-muted">{{record.totalCount===null?'未执行':record.totalCount}}</span></template></template></Table>
  </section>
  <Drawer v-model:open="editorOpen" :title="editing?'编辑设备配置':'添加设备 / 数据来源'" :width="480" :mask-closable="!saving"><Alert v-if="formError" type="error" show-icon :message="formError" class="page-alert"/><Form :model="form" layout="vertical" @finish="save" @finishFailed="formError='请检查必填项'"><Form.Item name="providerCode" label="数据来源" required><Select v-model:value="form.providerCode" :options="providerOptions" :disabled="!!editing"/></Form.Item><p v-if="editing" class="form-note">来源固定；若需更换平台，请创建新的设备配置。</p><Form.Item name="displayName" label="配置名称" :rules="[{required:true,whitespace:true,message:'请输入配置名称'}]"><Input v-model:value="form.displayName" :maxlength="100" placeholder="例如：我的跑步手表"/></Form.Item><Form.Item name="deviceModel" label="设备型号（可选）"><Input v-model:value="form.deviceModel" :maxlength="120" placeholder="由你填写，不代表系统已识别设备"/></Form.Item><Form.Item name="notes" label="备注（可选）"><Input.TextArea v-model:value="form.notes" :maxlength="500" :rows="3"/></Form.Item><Form.Item name="enabled" label="启用设备配置"><Switch v-model:checked="form.enabled"/></Form.Item><div class="form-note">保存设备后，可在高驰连接中完成授权。</div><div class="drawer-actions"><Button @click="editorOpen=false" :disabled="saving">取消</Button><Button type="primary" html-type="submit" id="save-device" :loading="saving">保存设备配置</Button></div></Form></Drawer>
  <Drawer v-model:open="detailOpen" title="配置详情与接入状态" :width="560"><div v-if="detailLoading" class="form-note">正在读取真实配置…</div><template v-else-if="detail"><Descriptions :column="1" bordered size="small"><Descriptions.Item label="配置名称">{{detail.displayName}}</Descriptions.Item><Descriptions.Item label="来源">{{detail.providerName}}</Descriptions.Item><Descriptions.Item label="型号">{{detail.deviceModel??'未填写'}}</Descriptions.Item><Descriptions.Item label="备注"><span class="device-notes">{{detail.notes??'未填写'}}</span></Descriptions.Item><Descriptions.Item label="连接状态">{{connectionLabel(detail.connectionStatus)}}</Descriptions.Item><Descriptions.Item label="授权状态">{{authLabel(authorization?.status??detail.authorizationStatus)}}</Descriptions.Item><Descriptions.Item label="平台凭证">{{authorization?.hasCredentials?'已有后端密文':'未存储平台凭证'}}</Descriptions.Item><Descriptions.Item label="最近成功同步 / 入库">{{date(detail.lastSuccessfulSyncAt)}}</Descriptions.Item><Descriptions.Item label="最近条件检查">{{date(detail.lastCheckAt)}}</Descriptions.Item><Descriptions.Item label="最近更新">{{date(detail.updatedAt)}}</Descriptions.Item></Descriptions><h3 class="detail-heading">最近检查 / 请求</h3><Empty v-if="!detailLogs?.records.length" :image="Empty.PRESENTED_IMAGE_SIMPLE" description="尚无操作记录"/><div v-for="item in detailLogs?.records" :key="item.id" class="detail-log"><div><span class="tag" :class="item.status===`SUCCEEDED`?`success`:`warn`">{{syncStatus(item.status,item.operationKind)}}</span><span>{{operation(item.operationKind)}} · {{date(item.startedAt)}}</span></div><p>{{item.errorMessage}}</p></div></template></Drawer>
  <Drawer :open="!!corosDevice" title="高驰官方授权与数据" :width="760" @close="corosDevice=undefined"><CorosConnection v-if="corosDevice" :key="corosDevice.id" :device="corosDevice" @updated="refreshCoros"/></Drawer>
  <Modal :open="!!deleting" title="删除设备配置" :confirm-loading="deleteLoading" ok-text="删除配置" cancel-text="取消" :ok-button-props="{danger:true}" @ok="remove" @cancel="deleting=undefined"><p>确定删除“{{deleting?.displayName}}”吗？检查和请求记录将保留，此操作只删除设备配置。</p></Modal>
</template>

<style scoped>
.source-card{display:flex;gap:20px;align-items:center;padding:22px 26px;margin-bottom:16px}
.source-card.active{border-color:var(--blue)}
.source-icon{width:56px;height:56px;border-radius:15px;background:var(--blue-soft);color:var(--blue);display:grid;place-items:center;flex-shrink:0}
.source-icon svg{width:28px;height:28px}
.source-info{flex:1;min-width:0}
.source-name{font-size:17px;font-weight:650;display:flex;align-items:center;gap:10px}
.source-meta{font-size:13px;color:var(--muted);margin-top:6px;line-height:1.7}
.source-meta b{color:var(--text);font-weight:600}
.source-ops{display:flex;gap:8px;flex-wrap:wrap;margin-top:12px}
.source-ops button{padding:7px 14px;border-radius:9px;font-size:13px;border:1px solid var(--border);background:var(--surface);color:var(--text);cursor:pointer}
.source-ops button:hover{border-color:var(--blue)}
.source-ops button:disabled{opacity:.5;cursor:wait}
.source-ops button.danger{color:var(--danger)}
.source-switch{display:flex;flex-direction:column;align-items:center;gap:6px;flex-shrink:0}
.source-switch small{font-size:12px;color:var(--muted)}
.logs-toggle{background:none;border:none;cursor:pointer;font-size:14px;color:var(--text);padding:8px 0;margin-top:6px}
.logs-toggle span{color:var(--muted);font-size:13px;margin-left:8px}
@media(max-width:760px){.source-card{padding:18px;gap:14px}.source-icon{display:none}}
</style>
