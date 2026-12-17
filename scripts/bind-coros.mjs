import {spawnSync} from 'node:child_process';
import {existsSync} from 'node:fs';
import net from 'node:net';
import path from 'node:path';
import {root,java,dataDirectory,environment,version} from './runtime.mjs';

// Local maintenance only: do not start an HTTP server or contact a device provider.
const jar=path.join(root,'.runtime/backend-build/studio-'+version+'.jar');
if(!existsSync(jar))throw new Error('Build first: node scripts/maven.mjs package --isolated --skip-tests');
if(!existsSync(path.join(dataDirectory,'h2/ai_running_studio.mv.db')))throw new Error('The existing database must be present; this command does not create a new project database');
const running=await new Promise(resolve=>{const socket=net.connect({host:'127.0.0.1',port:8080});socket.setTimeout(2000);socket.once('connect',()=>{socket.destroy();resolve(true);});socket.once('error',()=>resolve(false));socket.once('timeout',()=>{socket.destroy();resolve(true);});});
if(running)throw new Error('Stop the IDEA backend before local database maintenance');
const result=spawnSync(java,['-Dfile.encoding=UTF-8','-Duser.timezone=UTC','-Dloader.main=com.running.studio.system.DatabaseMaintenance','-cp',jar,'org.springframework.boot.loader.launch.PropertiesLauncher','bind-coros'],{cwd:root,env:environment(),windowsHide:true,stdio:'inherit'});
if(result.error)throw result.error;
process.exitCode=result.status??1;
