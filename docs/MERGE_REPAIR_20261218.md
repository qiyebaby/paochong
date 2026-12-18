# 远程合并修复（2026-12-18）

起点为本地主分支 `26bef47`（合并 `c59a5c6` 与 `776ae8f`）。合并说明已记录 GarminService/GarminConnection 两处冲突，但解决结果仍有逻辑遗漏。

复现问题：

- 后端 GarminController 调用三参数 sync，GarminService 保留两参数，Java 编译失败。
- 佳明前端保留两段同步请求和两次 `const data` 声明，类型检查失败；还遗漏了远程新增的登录/生成 KEY 教程入口。

远程检查：`git fetch origin` 后主分支没有新增提交，但 `origin/muse/general` 有 4 个未合入的相关回滚：`111eca4`、`44f0c30`、`023fdf1`、`857b42b`。它们撤回引起冲突的测试便利三件套（同步范围、来源批量删除、来源筛选动态化）。其他远程分支已包含于主分支。

处理：合入以上四个回滚，保留佳明数据补齐逻辑并解决注释冲突；前端同步只调用一次且继续识别 PARTIAL，恢复中国区/全球区登录与 KEY 页面入口。回滚的组件/服务及引用同步移除。此前的 GarminSummaryMapper/GarminDetailService、旧记录更新、FIT 复用/失败重试、采样/分圈/完整数据展示保持。

最终隔离 Java 编译、前端 vue-tsc/Vite 构建通过，冲突标记检查通过。正式服务、授权和数据库未改动；用户在 IDEA **Rebuild Project** 后启动后端，刷新前端，进入佳明连接同步并检查原有运动详情。实际账号云端与页面功能由用户测试。
