import {writeFileSync} from 'node:fs';
const results=[];
for(const url of ['https://mcpcn.coros.com/.well-known/openid-configuration','https://mcp.coros.com/.well-known/openid-configuration']){
  try{const response=await fetch(url,{signal:AbortSignal.timeout(12000)});results.push({url,status:response.status,reachable:response.ok});}
  catch(error){results.push({url,reachable:false,error:error.message,code:error.cause?.code??null,causes:error.cause?.errors?.map(item=>({code:item.code,address:item.address,port:item.port}))??[]});}
}
writeFileSync(new URL('../logs/test/BATCH_008_network.json',import.meta.url),JSON.stringify({checkedAt:new Date().toISOString(),results,scope:'Public OIDC metadata only; no credentials'},null,2));console.log(JSON.stringify(results,null,2));
