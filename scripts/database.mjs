import { spawnSync } from 'node:child_process';
import { root, java, jar, environment } from './runtime.mjs';

const result=spawnSync(java,['-Dfile.encoding=UTF-8','-Duser.timezone=UTC','-Dloader.main=com.running.studio.system.DatabaseMaintenance','-cp',jar,'org.springframework.boot.loader.launch.PropertiesLauncher',...process.argv.slice(2)],{cwd:root,env:environment(),windowsHide:true,stdio:'inherit'});
if(result.error) throw result.error;
process.exitCode=result.status ?? 1;
