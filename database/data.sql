INSERT INTO sys_user (id, username, nickname)
SELECT 1, 'local', '本地跑者'
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE username = 'local');
INSERT INTO sys_setting (id, setting_key, setting_value)
SELECT 1, 'studio.name', 'AI Running Studio'
WHERE NOT EXISTS (SELECT 1 FROM sys_setting WHERE setting_key = 'studio.name');
INSERT INTO sys_setting (id, setting_key, setting_value)
SELECT 2, 'schema.version', '1'
WHERE NOT EXISTS (SELECT 1 FROM sys_setting WHERE setting_key = 'schema.version');
UPDATE sys_setting SET setting_value='2', updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='1';
UPDATE sys_setting SET setting_value='3', updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='2';
UPDATE sys_setting SET setting_value='4', updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='3';
UPDATE sys_setting SET setting_value='5', updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='4';

INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','running:access' WHERE NOT EXISTS(SELECT 1 FROM sys_role_permission WHERE role_code='USER' AND permission_code='running:access') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5');
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','device:manage' WHERE NOT EXISTS(SELECT 1 FROM sys_role_permission WHERE role_code='USER' AND permission_code='device:manage') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5');
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'ADMIN',permission_code FROM (VALUES('user:read'),('user:write'),('platform:read'),('platform:write'),('permission:manage')) AS permissions(permission_code) WHERE NOT EXISTS(SELECT 1 FROM sys_role_permission WHERE role_code='ADMIN' AND sys_role_permission.permission_code=permissions.permission_code) AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5');
INSERT INTO sys_platform(code,name,enabled) SELECT 'COROS','高驰',TRUE WHERE NOT EXISTS(SELECT 1 FROM sys_platform WHERE code='COROS');
INSERT INTO sys_platform(code,name,enabled) SELECT 'GARMIN','佳明',TRUE WHERE NOT EXISTS(SELECT 1 FROM sys_platform WHERE code='GARMIN');
INSERT INTO sys_platform(code,name,enabled) SELECT 'HUAWEI','华为运动健康（实验）',TRUE WHERE NOT EXISTS(SELECT 1 FROM sys_platform WHERE code='HUAWEI');
INSERT INTO sys_platform(code,name,enabled) SELECT 'XIAOMI','小米运动健康（实验）',TRUE WHERE NOT EXISTS(SELECT 1 FROM sys_platform WHERE code='XIAOMI');
INSERT INTO sys_platform(code,name,enabled) SELECT 'LOCAL_IMPORT','文件导入',TRUE WHERE NOT EXISTS(SELECT 1 FROM sys_platform WHERE code='LOCAL_IMPORT');
UPDATE sys_user SET nickname='跑虫' WHERE username='local' AND nickname='本地跑者';
UPDATE sys_setting SET setting_value='6',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='5';
UPDATE sys_setting SET setting_value='7',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='6';
UPDATE sys_setting SET setting_value='8',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='7';
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','fit:import' WHERE NOT EXISTS(SELECT 1 FROM sys_role_permission WHERE role_code='USER' AND permission_code='fit:import') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8');
DELETE FROM sys_platform WHERE code='FIT_FILE';
UPDATE sys_setting SET setting_value='9',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='8';
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','club:access' WHERE NOT EXISTS(SELECT 1 FROM sys_role_permission WHERE role_code='USER' AND permission_code='club:access') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8','9');
UPDATE sys_setting SET setting_value='10',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='9';
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.window-days','30' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM sys_setting WHERE setting_key='club.create.window-days');
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.min-distance-km','100' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM sys_setting WHERE setting_key='club.create.min-distance-km');
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.max-owned','1' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM sys_setting WHERE setting_key='club.create.max-owned');
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'USER','ranking:access' WHERE NOT EXISTS(SELECT 1 FROM sys_role_permission WHERE role_code='USER' AND permission_code='ranking:access') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8','9','10');
UPDATE sys_setting SET setting_value='11',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='10';
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'ai-user.enabled','false' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM sys_setting WHERE setting_key='ai-user.enabled');
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'ADMIN','ai-user:manage' WHERE NOT EXISTS(SELECT 1 FROM sys_role_permission WHERE role_code='ADMIN' AND permission_code='ai-user:manage') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8','9','10','11');
UPDATE sys_setting SET setting_value='12',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='11';
-- 创建跑团独立权限 club:create 只进权限目录，默认不授予普通用户，由管理员在后台按角色/用户分配。
-- 月跑量自动授予配置位（默认关闭）：开启后本月手表同步跑量达标即动态获得创建资格。
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.auto-grant.enabled','false' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM sys_setting WHERE setting_key='club.create.auto-grant.enabled');
INSERT INTO sys_setting (id, setting_key, setting_value) SELECT COALESCE(MAX(id),0)+1,'club.create.auto-grant.min-monthly-km','100' FROM sys_setting HAVING NOT EXISTS(SELECT 1 FROM sys_setting WHERE setting_key='club.create.auto-grant.min-monthly-km');
UPDATE sys_setting SET setting_value='13',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='12';
UPDATE sys_setting SET setting_value='14',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='13';
-- 历史共享范围：新用户默认最近30天(0=全部)，真实用户与AI用户一致。
UPDATE sys_setting SET setting_value='15',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='14';
-- 旧版AI用户建号时被写成共享全部(0)，与新用户默认30天不一致，一次性纠正为30天；真实用户自选的全部不受影响。
UPDATE running_data_sharing SET share_history_days=30 WHERE share_history_days=0 AND user_id IN (SELECT id FROM sys_user WHERE is_ai=TRUE) AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')='15';
UPDATE sys_setting SET setting_value='16',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='15';
UPDATE sys_setting SET setting_value='17',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='16';
-- 管理端跑团管理权限 club:admin：默认授予管理员角色，存量自定义权限管理员需在后台手动勾选。
INSERT INTO sys_role_permission(role_code,permission_code) SELECT 'ADMIN','club:admin' WHERE NOT EXISTS(SELECT 1 FROM sys_role_permission WHERE role_code='ADMIN' AND permission_code='club:admin') AND (SELECT setting_value FROM sys_setting WHERE setting_key='schema.version')IN ('1','2','3','4','5','6','7','8','9','10','11','12','13','14','15','16','17');
UPDATE sys_setting SET setting_value='18',updated_at=CURRENT_TIMESTAMP WHERE setting_key='schema.version' AND setting_value='17';
