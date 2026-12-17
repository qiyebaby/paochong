# Frontend

Batch005新增/activities及详情、ActivityEditor模型表单、NullableNumberInput、日期/距离/类型/来源/名称/排序/分页；safeReturnPath允许本地活动回跳、防外部跳转。Vuebuild、AntD7、真实Axios11通过，原主题/设备/登录保留。浏览器自动失败，需用户访问实际页验收。

Batch004已实现/devices和/login，配置/日志双页签、CRUD/抽屉/筛选/详情/条件检查、动态导航、每次写操作取CSRF，沿用亮暗和原设计。首次设置本地访问密码后进入设备页，来源显示未接入/未授权或无需授权，不显示模拟成功。

Vite构建通过，设备路由按需435KB；真实Axios/H2 HTTP9项和主题源码10项通过。自动浏览器失败仍需人工视觉验收；旧Dashboard与003设计保持。下方为002基础记录。

Batch002已实现Vue3/TS/Vite/AntDesignVue/Pinia/Router/Axios，初始Dashboard调用真实API，运动数据为空；亮暗模式复用已验收设计变量及持久化key。npm安装103包、vue-tsc/Vite构建已通过。

frontend目录执行npm run build；从项目根node scripts/services.mjs start同时启动前后端。Vite的/api代理连接127.0.0.1:8080，端口严格5173。启动node脚本无需执行PowerShell脚本。

当前网络受限，使用scripts/cache-registry.cjs只读本机缓存作为安装源，原始URL与SRI已恢复进package-lock；支持恢复联网后正常npm ci。缓存源不属于产品服务，安装后已停止。

真实Pinia/HTML/Axios源代码10项集成检查通过，浏览器三种方式均目标崩溃，自动视觉/真实刷新/控制台未验收，不将源码检查替代浏览器验收。
