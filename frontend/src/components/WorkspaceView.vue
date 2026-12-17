<script setup lang="ts">
import {cloneVNode,computed,defineComponent,markRaw,watch} from 'vue';
import type {PropType,VNode} from 'vue';
import {tabPath,useTabsStore} from '../stores/tabs';
const tabs=useTabsStore();
const name=(id:number)=>'Workspace_'+id;
const names=computed(()=>tabs.tabs.map(tab=>name(tab.cacheId)));
const wrappers=new Map<number,ReturnType<typeof defineComponent>>();
const current=(path:string)=>tabs.tabs.find(tab=>tab.path===tabPath(path));
function wrapper(id:number){
 if(!wrappers.has(id))wrappers.set(id,markRaw(defineComponent({name:name(id),props:{view:{type:Object as PropType<VNode>,required:true}},setup:props=>()=>cloneVNode(props.view)})));
 return wrappers.get(id);
}
watch(()=>tabs.tabs.map(tab=>tab.cacheId),ids=>{const live=new Set(ids);for(const id of wrappers.keys())if(!live.has(id))wrappers.delete(id);},{flush:'post'});
</script>
<template><RouterView v-slot="{Component,route}"><KeepAlive :include="names" :max="40"><component v-if="Component&&current(route.path)" :is="wrapper(current(route.path)!.cacheId)" :key="current(route.path)!.cacheId" :view="Component"/><component v-else :is="Component"/></KeepAlive></RouterView></template>
