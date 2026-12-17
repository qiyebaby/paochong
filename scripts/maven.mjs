import { spawnSync } from 'node:child_process';
import { existsSync, mkdirSync } from 'node:fs';
import path from 'node:path';
import { root } from './runtime.mjs';

const goal=process.argv[2] || 'test';
if(!['compile','test','package','dependency:tree'].includes(goal)) throw new Error('Unsupported Maven goal');
const maven=process.env.STUDIO_MAVEN_HOME ? path.join(process.env.STUDIO_MAVEN_HOME,'bin/mvn.cmd') : 'D:/Program Files/IntelliJ IDEA Community Edition 2025.2.6.2/plugins/maven/lib/maven3/bin/mvn.cmd';
const javaHome=process.env.STUDIO_JAVA_HOME || 'C:/Program Files/Java/jdk-17.0.12';
if(!existsSync(maven) || !existsSync(path.join(javaHome,'bin/java.exe'))) throw new Error('Configure STUDIO_MAVEN_HOME and STUDIO_JAVA_HOME for installed Maven/JDK17');
const temp=path.join(root,'.runtime/tmp'); mkdirSync(temp,{recursive:true});
const args=['-s',process.env.STUDIO_MAVEN_SETTINGS || path.join(root,'backend/maven-settings.xml'),'-Dmaven.repo.local='+path.join(root,'.runtime/m2').replaceAll('\\','/'),'-Dfile.encoding=UTF-8','-f',path.join(root,'backend/pom.xml'),goal];
if(process.argv.includes('--isolated'))args.push('-Dstudio.build.directory='+path.join(root,'.runtime/backend-build').replaceAll('\\','/'));
if(process.argv.includes('--skip-tests')) args.push('-DskipTests');
const quote=value=>{if(/["\r\n%]/.test(value)) throw new Error('Unsupported character in command path');return '"'+value+'"';};
const command='"'+quote(maven)+' '+args.map(quote).join(' ')+'"';
const result=spawnSync('cmd.exe',['/d','/s','/c',command],{cwd:root,env:{...process.env,JAVA_HOME:javaHome,TEMP:temp,TMP:temp},windowsHide:true,windowsVerbatimArguments:true,stdio:'inherit'});
if(result.error) throw result.error;
process.exitCode=result.status ?? 1;
