import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { randomBytes } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

export const root = fileURLToPath(new URL('../', import.meta.url));
export const dataDirectory = path.resolve(process.env.STUDIO_DATA_DIR || path.join(root, 'data'));
export const java = path.join(process.env.STUDIO_JAVA_HOME || 'C:/Program Files/Java/jdk-17.0.12', 'bin/java.exe');
export const version = JSON.parse(readFileSync(path.join(root,'frontend/package.json'),'utf8')).version;
export const jar = path.join(root, 'backend/target/studio-'+version+'.jar');
export function environment() {
  mkdirSync(path.join(root, '.runtime'), { recursive: true });
  const secretFile = path.join(root, '.runtime/backend-secret.json');
  let password = process.env.STUDIO_DB_PASSWORD;
  if (!password) {
    if (existsSync(secretFile)) password = JSON.parse(readFileSync(secretFile, 'utf8')).databasePassword;
    else {
      if (existsSync(path.join(dataDirectory, 'h2/ai_running_studio.mv.db'))) throw new Error('Existing database requires its original password; restore local credentials before starting');
      password = randomBytes(32).toString('hex');
      writeFileSync(secretFile, JSON.stringify({ databasePassword: password }), { mode: 0o600 });
    }
  }
  let credentialKey=process.env.STUDIO_CREDENTIAL_KEY;let credentialKeyId=process.env.STUDIO_CREDENTIAL_KEY_ID||'studio-v1';
  if(!credentialKey){const keyFile=path.join(root,'.runtime/credential-key.json');if(existsSync(keyFile)){const saved=JSON.parse(readFileSync(keyFile,'utf8'));credentialKey=saved.key;credentialKeyId=saved.id;}else{if(existsSync(path.join(dataDirectory,'credential-key.initialized')))throw new Error('Restore the original credential key before starting; do not generate a replacement');credentialKey=randomBytes(32).toString('base64');writeFileSync(keyFile,JSON.stringify({key:credentialKey,id:credentialKeyId}),{mode:0o600});}}
  mkdirSync(dataDirectory,{recursive:true});writeFileSync(path.join(dataDirectory,'credential-key.initialized'),credentialKeyId);
  return { ...process.env, STUDIO_DATA_DIR: dataDirectory.replaceAll('\\', '/'), STUDIO_DB_PASSWORD: password,STUDIO_CREDENTIAL_KEY:credentialKey,STUDIO_CREDENTIAL_KEY_ID:credentialKeyId, SPRING_PROFILES_ACTIVE: process.env.SPRING_PROFILES_ACTIVE || 'dev' };
}
