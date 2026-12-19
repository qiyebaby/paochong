<script setup lang="ts">
import {reactive,ref,watch} from 'vue';
import {Button,Drawer,Form,Input,Select,message} from 'ant-design-vue';
import {clubManageApi,clubTypeLabels,joinTypeLabels,type ClubCard,type ClubInput} from '../../api/club';
import {errorMessage} from '../../api/client';
const props=defineProps<{open:boolean;club?:ClubCard}>();
const emit=defineEmits<{'update:open':[boolean];saved:[ClubCard]}>();
const saving=ref(false);
const form=reactive<ClubInput>({name:'',logo:null,description:null,region:null,clubType:'GENERAL',joinType:'APPROVAL',announcement:null});
watch(()=>props.open,open=>{
 if(!open)return;
 const club=props.club;
 Object.assign(form,club?{name:club.name,logo:club.logo,description:club.description,region:club.region,clubType:club.clubType,joinType:club.joinType,announcement:club.announcement}
  :{name:'',logo:null,description:null,region:null,clubType:'GENERAL',joinType:'APPROVAL',announcement:null});
});
function pickLogo(event:Event){
 const file=(event.target as HTMLInputElement).files?.[0];if(!file)return;
 if(!file.type.startsWith('image/')){message.warning('请选择图片文件');return;}
 if(file.size>150*1024){message.warning('Logo 图片不能超过 150KB，请压缩后重试');return;}
 const reader=new FileReader();
 reader.onload=()=>{form.logo=String(reader.result);};
 reader.readAsDataURL(file);
}
async function save(){
 saving.value=true;
 try{
  const saved=props.club?await clubManageApi.update(props.club.id,{...form}):await clubManageApi.create({...form});
  message.success(props.club?'跑团资料已保存':'跑团创建成功，你已成为团长');
  emit('saved',saved);emit('update:open',false);
 }catch(cause){message.error(errorMessage(cause));}
 finally{saving.value=false;}
}
</script>
<template>
 <Drawer :open="open" :title="club?'修改跑团资料':'创建跑团'" :width="480" :mask-closable="!saving" @close="emit('update:open',false)">
  <Form :model="form" layout="vertical" @finish="save">
   <Form.Item label="跑团名称" name="name" :rules="[{required:true,whitespace:true,message:'请输入跑团名称'}]">
    <Input v-model:value="form.name" :maxlength="100" show-count placeholder="如：清晨跑团"/>
   </Form.Item>
   <Form.Item label="跑团 Logo（可选）">
    <div class="logo-row">
     <img v-if="form.logo" :src="form.logo" alt=""/>
     <div v-else class="logo-empty">{{form.name.trim().slice(0,1)||'跑'}}</div>
     <label class="upload-button">上传图片<input type="file" accept="image/*" hidden @change="pickLogo"/></label>
     <Button v-if="form.logo" type="link" danger @click="form.logo=null">移除</Button>
    </div>
    <p class="form-hint">不超过 150KB；不上传时用名称首字作标识。</p>
   </Form.Item>
   <Form.Item label="跑团简介"><Input.TextArea :value="form.description??undefined" @update:value="form.description=$event??null" :maxlength="500" show-count :rows="3" placeholder="介绍跑团的定位、集合地点与训练节奏"/></Form.Item>
   <Form.Item label="所在地区（可选）"><Input :value="form.region??undefined" @update:value="form.region=$event??null" :maxlength="100" placeholder="如：上海 · 浦东"/></Form.Item>
   <Form.Item label="跑团类型"><Select v-model:value="form.clubType" :options="Object.entries(clubTypeLabels).map(([value,label])=>({value,label}))"/></Form.Item>
   <Form.Item label="加入方式">
    <Select v-model:value="form.joinType" :options="Object.entries(joinTypeLabels).map(([value,label])=>({value,label}))"/>
    <p class="form-hint">公开加入可直接入团；审核加入需管理员同意；邀请加入仅通过邀请。</p>
   </Form.Item>
   <Form.Item label="跑团公告"><Input.TextArea :value="form.announcement??undefined" @update:value="form.announcement=$event??null" :maxlength="1000" show-count :rows="3" placeholder="如：每周二、四晚 7 点世纪公园集合"/></Form.Item>
   <div class="drawer-actions"><Button :disabled="saving" @click="emit('update:open',false)">取消</Button>
    <Button type="primary" html-type="submit" :loading="saving">{{club?'保存修改':'创建跑团'}}</Button></div>
  </Form>
 </Drawer>
</template>
<style scoped>
.logo-row{display:flex;align-items:center;gap:14px}.logo-row img,.logo-empty{width:64px;height:64px;border-radius:14px;object-fit:cover}
.logo-empty{display:grid;place-items:center;font-size:26px;font-weight:700;color:#fff;background:linear-gradient(135deg,#2563eb,#38bdf8)}
.upload-button{padding:7px 16px;border:1px solid var(--border);border-radius:8px;cursor:pointer;background:var(--surface);color:var(--blue-text);font-size:13px}
.upload-button:hover{background:var(--blue-soft)}.form-hint{margin:6px 0 0;font-size:12px;color:var(--muted)}
.drawer-actions{display:flex;justify-content:flex-end;gap:10px;margin-top:8px}
</style>
