# Batch005 — 运动记录管理

2026-12-14，用户授权继续下一批次，已实施0.5.0/schema3；003保持暂缓，006导入/解析未提前执行。保留登录/CSRF、设备模块、H2与亮暗主题。

实际验证：后端29、Vuebuild、AntD7、真实Axios11、正式HTTP16通过，重启/新旧备份恢复通过；Chrome/Edge自动目标崩溃，视觉待用户。以下保留实施范围说明。

页面/activities：日期范围、距离、运动类型、来源、名称搜索，按日期/距离/配速/心率排序及分页；筛选结果次数/跑量/时长摘要；详情/编辑/删除及“手工添加”。/activities/:id显示真实摘要、来源和时间，缺GPS/采样时明确空状态，不制造曲线。

手工添加输入名称、运动日期时间、户外/室内/越野跑、距离km、计时时长HH:mm:ss，心率/步频/爬升/热量/备注可选。后端固定来源MANUAL并生成external_activity_id，不接受用户伪造设备来源/VO2max/训练负荷。未来导入记录只读编辑，删除保留逻辑记录；正式库不种示例。

running_activity：ASSIGN_ID、user_id、provider_code/external_activity_id唯一、activity_name/sport_type、start_time UTC、distance_m/duration_s/moving_duration_s、average_heart_rate/max_heart_rate/average_cadence、total_ascent/calories、vo2max/原始负荷可空、notes/version/deleted/create/update/delete时间。用户/时间及用户/来源索引；增量schema3，不清库。

配速按有效移动时长（存在时）或计时时长÷距离计算，返回口径；零/缺失数据不除零，缺心率/步频显示NULL。日期筛选使用用户浏览器本地日界转换UTC，服务端[start,end)参数绑定；距离筛选km转m。排序只允许固定字段及ASC/DESC，缺失值置后。

API：GET/POST /api/activities，GET/PUT/DELETE /api/activities/{id}。新接口要求本地会话与CSRF，user_id来自当前主体；跨用户/删除404、版本409、校验400。所有写Body白名单，手工来源不可改。已有公开Dashboard只增加真实跳转/未接入说明，不实施003汇总。

同批次补登录回跳白名单，允许activities列表/详情，避免登录后误到设备页；不允许外部URL。所有AntD表单绑定model/name并保留空输入反馈，沿用修复回归。

先备份0.4/schema2及旧Jar，再开发schema3/运行记录/备份表计数兼容。测试覆盖CRUD/筛选/排序/边界/权限/CSRF/冲突/来源伪造、NULL/配速、重启/备份恢复、实际AntD提交和真实Axios/浏览器尝试。完成后重启必要服务、更新文档/Git并停在005等待验收，不进入006。
