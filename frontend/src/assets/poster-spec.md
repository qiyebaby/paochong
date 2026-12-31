# 跑虫海报开发规定

> 用途：把这份文件给任意 AI 或设计者，照此产出一个 JSON，即可在跑虫后台「分享海报管理 → 导入 JSON」直接导入成模板。
> 维护：海报参数、字段映射、校验规则有任何变更，必须同步更新本文件（唯一源：`frontend/src/assets/poster-spec.md`，后台下载按钮下载的就是它）。

## 1. 输出要求（给 AI）

- 只输出一个 JSON 对象，不要解释、不要 markdown 代码块以外的文字。
- 用第 2 节的完整格式；`code` 用英文小写加横线，全系统唯一，重复会导入失败。
- 背景不要外链图片、不要 base64：用渐变，或用第 4 节的 preset 引用。想要照片背景时先用渐变占位，导入后在编辑器里上传/AI 生成。
- 数据只用第 5 节的 `fieldCode`，不要自创字段，不要把示例数值写死成 TEXT（真实数据由系统填充）。
- 所有元素坐标在画布内，左右边距建议 80，内容宽 920（1080 − 80×2）。

## 2. JSON 完整格式

```json
{
  "version": 1,
  "type": "paochong-poster-template",
  "template": {
    "code": "my-poster",
    "name": "我的海报",
    "category": "专业运动",
    "description": "一句话说明",
    "width": 1080,
    "height": 1440,
    "sortOrder": 99,
    "enabled": true,
    "config": {
      "width": 1080,
      "height": 1440,
      "background": { "type": "gradient", "from": "#0B2E1F", "to": "#2E7D46", "angle": 150, "overlay": 0.2 },
      "elements": [ ]
    }
  }
}
```

也兼容两种简写：裸 config `{ "width":1080, "height":1440, "background":{...}, "elements":[...] }`（名称/编码自动生成，导入时可改）；`template.configJson` 为 config 的 JSON 字符串。推荐用完整格式。

模板字段：

| 字段 | 规则 |
|---|---|
| code | 必填唯一，`[A-Za-z0-9_-]{1,64}`，重复导入报 409，改编码再导 |
| name | 必填，≤100 字 |
| category | 只能是：专业运动 / 自然摄影 / 卡通趣味 / 极简风格 / 科技运动 / 动漫风格 / 山野探索 / 复古纪念 / 通用；写错自动归入「专业运动」并警告 |
| description | 可空，≤500 字 |
| width / height | 默认 1080×1440（3:4 竖版）；范围宽 320–3000、高 320–4000。template 与 config 两处写一致 |
| sortOrder | 排序，越小越靠前，默认 99 |
| enabled | 默认 true；false 时用户端看不到 |

## 3. 坐标体系

- 原点左上角，x 向右、y 向下，单位是原始像素（1080×1440），与预览缩放无关，导出 PNG 即此尺寸。
- 元素 `x,y` 是左上角；`width` 决定对齐范围（center/right 在 width 内对齐）。
- 文字实际高度 = 标签高（labelSize+10，有标签时）+ fontSize；`height` 只是编辑器选框，排版时按实际高度留间距，不要靠 height 撑。
- 元素按 `zIndex` 从小到大绘制（大的在上层），默认 2。
- 建议版式：顶部品牌 y≈70；主数据（距离）y≈260–520；轨迹 y≈560–900；指标网格 y≈960 起每行约 130；底部标语 y≈1300。

## 4. 背景 background

| type | 字段 | 说明 |
|---|---|---|
| gradient | from / to / angle / overlay | 两色线性渐变，angle 默认 150（度）；另有右上白色光晕。overlay 是整图黑色遮罩 0–0.8，默认 0.2 |
| image | url / overlay | 图片 cover 居中裁剪铺满；系统自动加顶部、底部渐暗保证文字可读，overlay 默认 0.25 |

image 的 url 只接受两种，其它（外链、base64、相对路径）会被自动改成渐变并警告：

1. 本系统已上传图片：`/api/generated-images/<uuid>.jpg`（编辑器上传背景图或 AI 生成背景后得到；换环境导入需重新上传）。
2. 内置预置背景：`preset:poster-male`（城市日出男跑者）、`preset:poster-female`（晨光背影女跑者）、`preset:poster-cartoon`（卡通跑虫）。

编辑器里可上传背景图（JPG/PNG/WEBP，≤12MB），也可「AI 生成背景」：5 个风格预设（男跑者城市日出 / 女跑者背影 / 卡通跑虫 / 山野自然 / 科技荧光）或自定义描述，系统自动要求无文字、主体在上、下三分之一留暗。用户分享时还能临时换自己的背景图（只本地合成，不改模板）。

## 5. 数据字段 fieldCode（DATA 元素）

值和单位由系统按真实运动记录填充，模板里不要写数值。缺失（无此数据）时整个元素自动隐藏，含标签和单位，不显示 null/0 占位；所以指标网格缺一项会留空位，排版别依赖每项必有。时长、配速 ≤0 视为缺失。

| fieldCode | 标签（默认） | 显示格式示例 | 单位 |
|---|---|---|---|
| distance | 运动距离 | 18.11 | km |
| duration | 总用时 | 1:32:45（不足 1 小时为 32:45） | 无 |
| avgPace | 平均配速 | 5'07" | /km |
| bestPace | 最快配速 | 4'38" | /km |
| avgHeartRate | 平均心率 | 152 | bpm |
| maxHeartRate | 最大心率 | 178 | bpm |
| avgCadence | 平均步频 | 182 | spm |
| avgStride | 平均步幅 | 1.08 | m |
| calories | 消耗热量 | 1156 | kcal |
| elevationGain | 累计爬升 | 128 | m |
| elevationLoss | 累计下降 | 121 | m |
| avgPower | 平均功率 | 268 | W |
| movingPace | 移动平均配速 | 5'02" | /km |
| location | 运动地点 | 赛事名（仅标注赛事时有，多数记录为空会隐藏） | 无 |
| sportDate | 运动日期 | 2026-12-26（月日不补零） | 无 |
| nickname | 用户昵称 | 跑者 | 无 |
| activityName | 运动名称 | 晨跑 | 无 |

标签与单位分离渲染：标签小字在值上方，单位小字跟在值右侧底部。`showLabel:false` 隐藏标签，`label` 可改文案（≤30 字，留空用上表默认标签）；`showUnit:false` 隐藏单位。`unitSize` 建议设为 fontSize 的约 40%（不写默认 28，大字号时会显得太小）。

## 6. 元素 elements

四种 `elementType`，共 1–100 个。通用字段（括号为默认值，导入时自动补齐并钳制范围）：

| 字段 | 说明 |
|---|---|
| elementId | 唯一字符串，重复自动改名；品牌元素用 `brand`、标语用 `slogan`（见第 8 节） |
| x / y | 左上角坐标（80 / 100）；超出画布会警告且可能看不见 |
| width / height | 宽（600）/ 高（110）；ROUTE 建议 920×380 |
| fontSize | 字号（56），范围 10–400 |
| fontFamily | `condensed`（运动窄体，内嵌字体，数字窄、1 不占宽，数据数字推荐）/ `sans`（默认，黑体）/ `serif`（宋体）/ `mono`（等宽）；写错按 sans。condensed 只有数字/字母/标点，中文自动回退黑体 |
| fontWeight | `bold`（默认）/ `normal`；写错按 bold |
| fontStyle | `normal`（默认）/ `italic` 斜体，粗斜数字用 bold+italic |
| color | 文字/轨迹/线条颜色，`#RGB`/`#RRGGBB`/`#RRGGBBAA`，不合法用默认并警告 |
| textAlign | `left`（默认）/ `center` / `right`，在 width 内对齐 |
| opacity | 0.05–1（默认 1） |
| zIndex | -10–99（默认 2），大在上 |
| visible | 默认 true；false 不绘制 |
| locked | 默认 false；仅编辑器锁定防拖动，不影响导出 |
| showLabel / label / labelSize / labelColor | 标签开关（默认开）/ 文案 / 字号（26）/ 颜色（#E8F5E9） |
| showUnit / unitSize / unitColor | 单位开关（默认开）/ 字号（28）/ 颜色（不写跟随 color） |
| letterSpacing | 字距 -5–30（默认 0） |
| textShadow | 默认 false；深色/图片背景上建议 true |
| lineWidth | 线宽 1–40（默认 6），LINE 与 ROUTE 用 |

各类型专有字段：

- `DATA`：必填 `fieldCode`（第 5 节），写错直接导入失败。
- `TEXT`：`text` 固定文案，≤200 字（超出截断）。
- `ROUTE`：GPS 轨迹，见第 7 节。
- `LINE`：分隔线，画 width 宽、lineWidth 高的色块（height 忽略）。

字体预设（编辑器一键套用，AI 可直接抄数值）：

| 预设 | fontFamily | fontWeight | fontStyle | color | unitColor | labelColor | textShadow |
|---|---|---|---|---|---|---|---|
| 运动窄体 | condensed | bold | normal | #FFFFFF | #FFFFFF | #D8DEE6 | true |
| 运动粗斜 | sans | bold | italic | #FFFFFF | #A6FF00 | #E8F5E9 | true |
| 清爽粗体 | sans | bold | normal | #FFFFFF | #CDE8D2 | #CDE8D2 | true |
| 荧光点缀 | sans | bold | italic | #A6FF00 | #FFFFFF | #FFFFFF | true |
| 优雅衬线 | serif | bold | normal | #FFF7ED | #FFC46B | #FFE3C2 | true |
| 极简深色 | sans | bold | normal | #1d2b1d | #2e7d46 | #5a6b5a | false |
| 科技等宽 | mono | bold | normal | #39FF6A | #9FD8C9 | #9FD8C9 | true |

## 7. GPS 轨迹 ROUTE

- 轨迹按经纬度等比缩放居中放进元素框（内边距 24），形状不变形；无 GPS 或点数 <2 时不绘制。起点白点、终点 color 色点。
- `color` 是默认轨迹颜色（单色模式带同色发光）；`lineWidth` 默认 6。
- `routeColorMode`：`solid`（默认，单色）或 `pace`（配速动态颜色）。pace 时每段按该段配速分段着色，与运动详情页同一套 6 档色阶，不是整条渐变：较快→较慢 `#2589ed → #31b2dd → #43bca6 → #80c876 → #d4c958 → #ed9a42`，按全部有效配速的 10%–90% 分位分档，相邻同色合并，无发光。无配速数据时自动回退单色 color。
- 旧字段 `routeStyle` / `routeFastColor` / `routeSlowColor` 仅兼容旧 JSON，不报错也不生效，现统一用上面色阶；新模板不要写。

## 8. 品牌图标开关

用户分享时有「跑虫图标」开关（默认开、记住选择）。关闭时隐藏品牌元素：`elementId` 为 `brand` 或 `slogan` 的元素，或 TEXT 文案含「跑虫 / PAOCHONG」的元素。若模板没有任何品牌元素且开关开，系统自动在左上 (80,70) 补「跑虫 PAOCHONG」。设计时品牌放 `brand`、底部口号放 `slogan`。

## 9. 校验规则（导入时）

直接失败（改完再导）：不是合法 JSON；缺 `config.elements` 或为空、超过 100 个；元素类型不是 DATA/TEXT/ROUTE/LINE；DATA 的 fieldCode 不在第 5 节；code 与已有模板重复；name 为空或 >100 字；尺寸超出宽 320–3000 / 高 320–4000；config 过大（>200KB）。

自动修正并警告（可继续导入）：颜色不合法用默认色；分类不在列表归入专业运动；背景外链改渐变；元素 id 重复改名；code 不合法自动生成；数值超范围钳制；坐标出画布仅警告。导入前有预览和警告列表，确认后才入库。

## 10. 完整示例（可直接导入）

```json
{
  "version": 1,
  "type": "paochong-poster-template",
  "template": {
    "code": "spec-example",
    "name": "规定示例·深绿",
    "category": "专业运动",
    "description": "按海报开发规定写的示例",
    "width": 1080,
    "height": 1440,
    "sortOrder": 99,
    "enabled": true,
    "config": {
      "width": 1080,
      "height": 1440,
      "background": { "type": "gradient", "from": "#0B2E1F", "to": "#2E7D46", "angle": 150, "overlay": 0.2 },
      "elements": [
        { "elementId": "brand", "elementType": "TEXT", "text": "跑虫 PAOCHONG", "x": 80, "y": 70, "width": 600, "height": 60, "fontSize": 40, "fontFamily": "sans", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "textShadow": true },
        { "elementId": "distance", "elementType": "DATA", "fieldCode": "distance", "x": 80, "y": 250, "width": 920, "height": 240, "fontSize": 170, "fontFamily": "condensed", "fontWeight": "bold", "fontStyle": "italic", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": true, "label": "运动距离", "labelSize": 30, "labelColor": "#E8F5E9", "showUnit": true, "unitSize": 64, "unitColor": "#A6FF00", "textShadow": true },
        { "elementId": "route", "elementType": "ROUTE", "x": 80, "y": 540, "width": 920, "height": 340, "fontSize": 56, "fontFamily": "sans", "fontWeight": "bold", "color": "#A6FF00", "textAlign": "left", "opacity": 1, "zIndex": 2, "lineWidth": 7, "routeColorMode": "pace" },
        { "elementId": "duration", "elementType": "DATA", "fieldCode": "duration", "x": 80, "y": 940, "width": 293, "height": 120, "fontSize": 60, "fontFamily": "condensed", "fontWeight": "bold", "fontStyle": "italic", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": true, "label": "总用时", "labelSize": 26, "labelColor": "#CDE8D2", "showUnit": false, "textShadow": true },
        { "elementId": "avgPace", "elementType": "DATA", "fieldCode": "avgPace", "x": 393, "y": 940, "width": 293, "height": 120, "fontSize": 60, "fontFamily": "condensed", "fontWeight": "bold", "fontStyle": "italic", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": true, "label": "平均配速", "labelSize": 26, "labelColor": "#CDE8D2", "showUnit": true, "unitSize": 26, "unitColor": "#A6FF00", "textShadow": true },
        { "elementId": "avgHeartRate", "elementType": "DATA", "fieldCode": "avgHeartRate", "x": 706, "y": 940, "width": 293, "height": 120, "fontSize": 60, "fontFamily": "condensed", "fontWeight": "bold", "fontStyle": "italic", "color": "#FFFFFF", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": true, "label": "平均心率", "labelSize": 26, "labelColor": "#CDE8D2", "showUnit": true, "unitSize": 26, "unitColor": "#A6FF00", "textShadow": true },
        { "elementId": "sportDate", "elementType": "DATA", "fieldCode": "sportDate", "x": 80, "y": 1120, "width": 460, "height": 60, "fontSize": 34, "fontFamily": "sans", "fontWeight": "normal", "color": "#E8F5E9", "textAlign": "left", "opacity": 1, "zIndex": 3, "showLabel": false, "showUnit": false, "textShadow": true },
        { "elementId": "slogan", "elementType": "TEXT", "text": "每一步都算数", "x": 80, "y": 1290, "width": 920, "height": 60, "fontSize": 40, "fontFamily": "serif", "fontWeight": "bold", "color": "#FFFFFF", "textAlign": "center", "opacity": 1, "zIndex": 3, "showLabel": false, "letterSpacing": 6, "textShadow": true }
      ]
    }
  }
}
```

## 11. 设计自查清单

- [ ] code 唯一、分类在列表内、宽高两处一致
- [ ] 背景是渐变或 preset，没有外链/base64
- [ ] 数据全用 fieldCode，没有写死数值；location 可能隐藏，不放关键位置
- [ ] 坐标在画布内，左右边距 80，文字实际高度留够不重叠
- [ ] 大字号配了 unitSize（约 40%），深色背景开了 textShadow
- [ ] 品牌 id=brand、口号 id=slogan
- [ ] 轨迹 routeColorMode 按需选 solid/pace，没写旧 routeStyle 字段
