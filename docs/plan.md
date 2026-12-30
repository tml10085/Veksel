# Veksel 记账 App 演进开发计划（v2.1）

> 基于 `tml10085/Veksel` 当前进度（`build-8`）与 Xiaomi 15（HyperOS 国行版）真机实测结果修订。  
> 编写日期：2026-12-29
> v2.1（2026-12-29）：里程碑 1.5 已完成（`82868bf`）；插入**里程碑 1.6**（修 bug + 规则没写完也能用 + 先能导出 → 正式版 1.0.0，然后 UI 改版 1.1.0），**MD / HyperOS 双风格切换从里程碑 2 提前到 1.6**。细节见 [plan-1.6.md](plan-1.6.md)。
> **v3（2026-12-30）**：1.1.0 已发布。定位改为给跨境生活的人用，之后的版本顺序以 [plan-2.0.md](plan-2.0.md) 为准；本文里 3A / 3B / 4 的技术设计继续有效。

---

## 1. 现状基线与已实锤的约束

### 1.1 已完成基线（阶段 1 `build-8` + 里程碑 1.5）
- **核心架构已跑通**：纯 Kotlin `:core`（金额解析、JSON 正则规则引擎、5 分钟窗口查重、真实样本单测门禁）+ Android `:app`（`PaymentListenerService`、带三按钮的确认通知、待确认/流水/账户/设置/调试页、HyperOS 自启动与省电状态检测、GitHub Actions 编译签名发版）。
- **首批规则与包名核实**：
  - `revolut`（刷卡消费 v2）与 `wechat`（已支付 v2）已按真实样本上线；
  - 真机已确认包名：Google Wallet（`com.google.android.apps.walletnfcrel`）、MobilePay（`dk.danskebank.mobilepay`）、支付宝（`com.eg.android.AlipayGphone`），以及本机已安装的国内银行/支付应用：工商银行（`com.icbc`）、中国银行（`com.chinamworld.bocmbci`）、买单吧（`com.bankcomm.maidanba`）、云闪付（`com.unionpay`）。
- **里程碑 1.5 已完成**（`82868bf`）：撤回补救、`TRANSFER` 转账、商户记忆、快捷磁贴 + 速记面板、`veksel://` 路由。

### 1.2 真机验证的核心结论与设计原则更新

> [!IMPORTANT]
> **Danske Mobilbank 风控边界（已实测确认）**：Danske 只拦截 **「当前已开启 `AccessibilityService` 且安装来源非 Google Play / Galaxy Store」** 的应用；对侧载应用的 `NotificationListenerService`、控制中心磁贴（`TileService`）、URL Scheme、系统图片分享（`ACTION_SEND`）均 **100% 放行**。因此 **Veksel 本体永远不声明 `AccessibilityService`，也不申请 `SYSTEM_ALERT_WINDOW` 悬浮窗权限**。

- **定位升级（不强求极简，追求顺手与完整）**：在严守「零无障碍、零悬浮窗」和「数据 100% 本地隐私安全（`allowBackup=false`、无追踪 SDK）」的前提下，不再刻意限制 APK 体积与功能厚度，允许引入**离线中文截图 OCR**、**半屏四则运算速记弹窗**、**完整图表日历**等提升日常体验的能力。
- **权限最小且透明**：阶段 2 拉取汇率需首次引入 `INTERNET` 权限（提供「完全离线/手动汇率」总开关）；任何新增 Android Manifest 权限前必须先向你确认。**依赖库通过清单合并带进来的权限也算**，CI 会检查合并后的清单（见 plan-1.6 A5）。
- **真实样本门禁**：通知解析规则与账单/OCR 解析逻辑一律放进 `:core`（或纯 JVM 可测层），基于脱敏真实样本编写单元测试，不凭猜测写正则。
- **已经在天天用**：数据库只做加法迁移并带迁移测试，永远不用破坏性迁移；一次改一件事，真机验过再做下一件。

---

## 2. 针对「多渠道 + 扫码不弹通知」的四层采集架构

你的日常消费中，**DKK 渠道（Revolut / Google Wallet）** 高频且通知稳定；MobilePay（真机确认）付款不推通知、只有收款有通知，平时主要用来转账收款，付出去的钱靠 Danske 账单导入或速记（Danske 固定账单也靠月度导出）。**CNY 渠道**里微信支付有通知，**支付宝**原以为完全不推付款通知；2026-12-30 真机收到「交易提醒：你有一笔…元的支出」（余额宝付款的转账，只有金额、没有商户），已按样本写规则，商户靠截屏 OCR 和账单导入补。Veksel 采用四层互补架构实现「零无障碍不漏单」：

```mermaid
flowchart TD
    A1["第 1 层：系统通知监听<br/>Revolut / Wallet / 微信支付 / MobilePay 收款 / 国内银行App"] --> P["统一预处理：规则解析 + 商户分类记忆 + 模糊查重"]
    A2["第 2 层：下拉快捷磁贴 & URL Scheme<br/>半透明底部弹窗（加减键盘 + 草稿暂存）"] --> P
    A3["第 3 层：截屏系统分享 (ACTION_SEND)<br/>本机离线中文 OCR（付款成功页 / 账单列表长截图）"] --> P
    A4["第 4 层：定期账单文件导入<br/>支付宝 CSV / 微信 XLSX / Danske CSV"] --> B["导入预检：外部账户映射 + 过滤花呗还款 + 跨渠道去重"]
    P --> C["确认入账（通知三按钮 / 待确认页 / 半屏确认卡）"]
    B --> D["批量入账（带 importBatchId，支持一键整批撤销）"]
    C --> L["本地 Room 账本（锁定入账时汇率）"]
    D --> L
```

### 各层关键设计

1. **第 1 层：通知监听防漏与规则补全**
   - **`onNotificationRemoved` 撤回抢救**：在 `PaymentListenerService` 中补充 `onNotificationRemoved(sbn)` 调用 `handle(sbn)`（`repo.capture` 已有 `REPOST_WINDOW_MILLIS` 同 key 防重），挽救 HyperOS 偶发漏投递 `Posted` 且通知被支付 App 在 20~30 秒内自动撤回的场景。**只处理 24 小时内推送的通知**，免得把很久以前的旧通知翻出来。
   - **没认出来的也不漏**（1.6 新增）：白名单 app 的通知没匹配上规则时，用通用金额提取兜底生成「请核对」的待确认，并提供「复制为样本」，规则慢慢补。
   - **补齐规则与花呗防重**：随着真实样本收集，`mobilepay` 收款规则已按样本写好（记成收入，或在确认卡上点「是还我的钱」冲减 AA 的支出）；继续补你微信绑卡对应的国内银行/云闪付规则。支付宝只有「交易提醒」（只有金额），已有规则；花呗还款防重放到第 4 层账单导入里处理，避免消费与还款双倍计入支出。
   - **商户 → 分类/账户自动记忆（`MerchantMemory`）**：当你在确认卡中为某个商户（如 `Netto`、`7-Eleven`）选定分类和账户后，自动更新本地记忆表；下次同一商户触发待确认或导入时默认预填。

2. **第 2 层：控制中心快捷磁贴 + 半透明速记/确认弹窗 + URL Scheme（零新增权限）**
   - **`QuickRecordTileService`**：系统下拉控制中心添加「记一笔」磁贴（兼容 Android 14+ `PendingIntent` 自动收起控制中心）。
   - **`QuickRecordActivity`（半透明底部卡片样式 `Activity`）**：不用悬浮窗权限，直接半屏叠在支付宝/微信当前页面上方，保存或取消后 `finish()` 原地退回支付 App：
     - 内置支持 `+` / `-` 运算的数字键盘（方便扣除丹麦瓶子押金 Pant 或 AA 分摊）；
     - 默认选中上次使用的快捷账户（或按参数指定 CNY/DKK 账户）；
     - **中途退出自动暂存草稿**（例如切回支付宝看一眼具体金额，几分钟内重开自动恢复已输内容）。
   - **`SchemeRouter`（`veksel://dialog` 与 `veksel://create`）**：在 `:core` 实现纯函数 URI 参数解析（支持 `amount`、`currency`、`merchant`、`account`、`kind`、`note`；**不兼容 `xxjz://`**，已决定删掉）。既服务磁贴拉起，也允许 Google Play 装的自动化工具未来按需外部联动弹预填确认卡。**外部拉起一律只预填，必须由你点「记一笔」才入账，不提供 `silent` 静默入账**（入口是 `exported` + `BROWSABLE`，任何网页都能拉起）。

3. **第 3 层：系统截屏分享 → 本机离线中文 OCR（零无障碍、零相册读取权限）**
   - **触发方式**：在支付宝/微信「付款成功」页三指截屏 → 点截屏预览「分享 → Veksel」（通过标准 `Intent.ACTION_SEND` / `ACTION_SEND_MULTIPLE` 接收 `image/*` 流，无需申请 `READ_MEDIA_IMAGES` 相册权限，图片仅在内存识别后立即释放，不落盘）。
   - **离线引擎**：采用 Google ML Kit 中文离线文字识别（`com.google.mlkit:text-recognition-chinese` 捆绑模型，完全本机离线推理，不发网络请求）。**注意**：ML Kit 的依赖很可能通过清单合并带进 `INTERNET` / `ACCESS_NETWORK_STATE`，接入时要用 `tools:node="remove"` 去掉，并让 CI 的权限检查兜底。
   - **双版面解析器**：
     - **单笔页**（支付宝/微信付款成功页、账单详情页）：结合文字块字号/位置（全页最大字号数字即为金额）与标签提取金额、币种、商户、时间、支付方式，直接打开 `QuickRecordActivity` 预填确认；
     - **账单列表长截图**（支付宝/微信「账单」列表）：一张长图拆出多行候选交易，自动与账本已有记录做模糊查重标记，勾选后批量入账。

4. **第 4 层：支付宝 / 微信 / Danske 账单文件导入兜底**
   - **三种格式原生解析（不引入 Apache POI 等巨型库）**：
     - **支付宝 CSV**：自动探测 `GB18030` / `UTF-8` 编码，动态定位表头行（跳过前 ~25 行导出说明），过滤关闭交易；
     - **微信支付 XLSX**：实现零重型依赖的纯 Kotlin OOXML `.xlsx` 读取器（基于 `ZipInputStream` + XML 解析 `sharedStrings` 与日期格式）；
     - **Danske Bank CSV**：适配丹麦语导出列、欧洲千位点/小数逗号格式（`1.234,56`）与 DKK 固定扣款账单。
   - **防重与回滚闭环**：
     - **外部账户映射记忆**：记住账单中的 `花呗`、`账户余额`、`零钱`、`工商银行储蓄卡(xxxx)` 对应哪个本地 `Account`，首次映射后自动匹配；
     - **内部资金流转识别**：自动识别花呗还款、信用卡还款、零钱提现为「转账」或默认跳过，防止双倍记支出；
     - **跨渠道模糊查重**：与平时通过通知/磁贴/截图记下的交易按「同币种 + 同金额 + 时间窗口（同日/±30 分钟梯度提示）」比对，疑似已记过的条目默认取消勾选并高亮提示；
     - **`ImportBatch` 一键整批撤销**：每次导入记录批次元数据（文件名、时间、条数），选错映射或导重时可一键撤回整批流水。

---

## 3. 数据模型演进（Room Schema 增量迁移）

当前数据库是 **v2**（1.5 加了 `toAccountId`、`toAmountMinor` 和 `merchant_memories`）。后续通过带完整 Robolectric 测试的 Room `Migration` 逐步扩展，只做加法：

| 表 / 枚举 | 变更类型 | 核心字段与设计说明 |
|---|---|---|
| `TxKind` | 扩展枚举（✓ 1.5） | `EXPENSE`、`INCOME`、**`TRANSFER`（转账/还款）**（配合 `TransactionEntity.toAccountId: Long?` 与 `toAmountMinor: Long?`，同时支持同币种还花呗/信用卡与跨币种 Revolut 换汇，不计入收支统计但精准增减两端账户余额） |
| `TxOrigin` | 扩展枚举（✓ 1.5） | `MANUAL`、`NOTIFICATION`、`QUICK_PANEL`、`SCREENSHOT_OCR`、`IMPORT`、`RECURRING` |
| `transactions` | 新增列 | ✓ `toAccountId: Long?`、✓ `toAmountMinor: Long?`；待加 `importBatchId: Long?`（外键 `SET_NULL` 或随批次撤销删除）、`recurringId: Long?` |
| `merchant_memories` | 新增表（✓ 1.5） | `merchantKey` + `sourceId`（联合唯一）、`categoryId`、`accountId`、`hitCount`、`updatedAt` |
| `exchange_rates` | 新增表 | `date`（`YYYY-MM-DD`）、`base`、`quote`、`rate`（精确十进制字符串）、`isManual: Boolean`、`updatedAt` |
| `import_batches` | 新增表 | `id`、`source`（`ALIPAY` / `WECHAT` / `DANSKE` / `SCREENSHOT_LIST`）、`fileName`、`importedAt`、`txCount` |
| `external_account_maps` | 新增表 | `source`、`externalAccountName`、`accountId` |
| `recurring_rules` | 新增表 | `id`、`title`、`kind`、`amountMinor`、`currency`、`accountId`、`categoryId`、`period`（`WEEKLY` / `MONTHLY` / `YEARLY` / `EVERY_N_DAYS`）、`intervalCount`、`nextDueDate`、`autoConfirm: Boolean`、`active: Boolean` |

---

## 4. 分阶段开发路线与验收标准

> [!TIP]
> 每个里程碑完成后均走 `gradle :core:test testDebugUnitTest` + 完整代码审查 → 推送触发 GitHub Actions 产出签名测试版 APK → 在你的 Xiaomi 15 上真机验收通过后再推进下一阶段。

### 里程碑 1.5：通知防漏 + 快捷磁贴半屏速记 + URL Scheme + 商户记忆 ✓ 已完成（`82868bf`）
- **内容**：
  1. `PaymentListenerService` 增加 `onNotificationRemoved` 抢救回调；清理仓库已跟踪的 `.kotlin/errors/` 临时日志并完善 `.gitignore`。
  2. 新增 `merchant_memories` 表与 `TRANSFER` 转账/还款交易类型基础支持（Database v2 迁移）：确认交易或手动编辑时自动学习「商户 → 分类/账户」，待确认卡自动应用记忆预选；同时支持记录账户间转账/还款（含跨币种 `toAmountMinor`）。
  3. 实现 `:core` 的 `SchemeRouter` + `:app` 的 `QuickRecordTileService` 与半透明底部弹窗 `QuickRecordActivity`（含 `+`/`-` 运算键盘、退出草稿暂存、`veksel://` 路由）。
  4. 随你日常收集的样本同步补充 `googlewallet`、国内银行通知规则（`mobilepay` 收款已有规则）（支付宝「交易提醒」已有规则，收入提醒等样本）（持续进行，见 plan-1.6 D）。
- **验收**：在支付宝/微信任意页面下拉控制中心点磁贴 → 原地弹出半屏键盘 → 输入 `50-5` 保存入账并自动退回原页面；同一商户第二次收到通知时默认带出上次分类；Danske Mobilbank 正常登录。

### 里程碑 1.6：能天天用 + UI 改版（插在 3A 之前，细节见 [plan-1.6.md](plan-1.6.md)）
- **内容**：
  1. **修 1.5 的问题**：去掉 `silent` 静默入账、防连点重复记账、收紧微信 `captureIf`（不存私人聊天）、跨币种转账缺转入金额时报错、CI 检查合并后清单的权限、撤回补救限 24 小时、保存失败不崩溃。
  2. **规则没写完也能用**：没认出来的白名单通知进「待确认」（通用金额提取，必须核对后入账）+ 复制样本自动打码。
  3. **先能导出**：JSON / CSV 导出提前到这里（`allowBackup=false` 又天天记账，手机丢了数据就全没了）。→ **发正式版 1.0.0**。
  4. **UI 改版（1.1.0）**：**MD / HyperOS 两套风格可在「我的」里切换**（从里程碑 2 提前）；悬浮胶囊底栏（账单 / 账户 / 我的，待确认并入首页横幅）；本月汇总卡、分类图标、按天小计、等宽数字金额。
- **验收**：见 plan-1.6 各节；两套风格浅色和深色各截图对照样式稿。

### 里程碑 3A：截屏分享 → 本机离线中文 OCR 入账
- **内容**：
  1. 接入捆绑式离线中文 OCR（ML Kit Chinese Text Recognition），注册系统图片分享入口（支持单图与多图，零相册权限）。接入后检查合并后的清单，确认没有带进联网权限。
  2. 在 `:core` 实现支付宝/微信「付款成功页 & 账单详情页」版面解析器 +「账单列表长截图」多行解析器，配真实脱敏 OCR 样本单测。
  3. 单笔截图跳半屏确认窗；列表长截图进批量预览勾选页（共用模糊查重与 `ImportBatch` 批次记录）。
- **验收**：支付宝余额/花呗扫码后三指截屏分享给 Veksel，准确提取金额与商户并弹出确认；截一张微信/支付宝账单列表图能拆出多笔且自动标出已记过的重复项。

### 里程碑 2：多币种汇率与统计日历报表
- **内容**：
  1. **首次申请 `INTERNET` 权限（动工前二次确认）**：对接 `https://api.frankfurter.dev` 拉取并缓存汇率（支持主币种切换，默认 `DKK`；支持完全关闭联网改用手动汇率）。
  2. 入账时自动写入 `rateToBase` 与 `baseCurrency`（支持补填/重算未锁定项，历史已锁定交易不随当日汇率漂移）。
  3. 完整两级分类管理（增删改排序归档，分类可选图标）+ 统计与日历页：月度/年度收支总览（统一折算主币种并展示原币明细，自动排除 `TRANSFER` 还款/转账）、分类占比环形图与点击下钻、日历每日收支视图、按账户/币种/关键词筛选。
  4. ~~双视觉风格可选切换~~ → 已提前到里程碑 1.6（1.1.0）。这里只把新增的统计、日历页面做成两套风格。
- **验收**：同月混记 `DKK`、`CNY`、`EUR` 消费及一笔「银行卡还花呗」转账，月度总支出排除还款且折算数字与手算完全一致；断网/关闭联网开关时一切功能正常；新页面两套风格下都正常。
- **实现记录（2026-12-29，用户确认：加 INTERNET 带离线开关 / 每笔按发生当天锁定 / 整个里程碑一起做）**：
  - 数据库 v4（只做加法）：新表 `exchange_rates`（date, base, quote, rate 十进制字符串, isManual, updatedAt；联网取的都是 base=EUR）；`categories` 加 `icon`。
  - `core/Fx.kt`：`RateBook` 用欧元交叉换算，周末/节假日往前找最近一天（最多 7 天，前面没有再往后找）；联网汇率优先，缺了才用手填汇率（正反方向都能用，取生效日期在当天或之前最近的一条）。金额折算四舍六入五成双到主币种最小单位。验收场景写成了 `FxTest.acceptanceMixedMonth` 和 `FxRepositoryTest.mixedMonthConvertsAndExcludesTransfer`。
  - 锁定：保存/确认交易时按发生当天查汇率写进 `rateToBase`/`baseCurrency`（同币种记 1）；查不到先空着，后台取到后补上；已锁的不随新汇率变。换主币种时全部按新主币种重锁；「全部重新折算」按钮手动重锁。
  - 联网：只请求 `api.frankfurter.dev/v1/{日期或区间}?base=EUR&symbols=…`，User-Agent 就是 "Veksel"，只问欧洲央行报价的币种；只有一种币种时从不联网；自动同步 10 分钟最多一次。CI 权限白名单加了 INTERNET。
  - 界面：首页汇总可选「折成主币种一个数 / 按币种分开」（默认折算，外币行小字显示 ≈ 主币种）；账户页多币种时显示按今天汇率折合的净资产；「我的」加「汇率与主币种」「分类管理」；账单页顶栏加统计入口（统计：月/年概览、年度每月柱状图、分类环形图两级下钻到明细；日历：每天支出/收入，点某天看明细；账户/币种/关键词筛选）。新页面都用 `V.colors`/`V.hyper`，两套风格都适配。
  - 备份 JSON 升到 formatVersion 2：分类带 icon，带手填汇率（联网汇率是公开数据，不备份）。

### 里程碑 3B：三方账单文件导入 + 周期订阅追踪
- **内容**：
  1. 纯 Kotlin `XlsxReader` + 支付宝 CSV / 微信 XLSX / Danske CSV 导入引擎。
  2. 导入预检向导：外部账户映射记忆 → 花呗/信用卡还款自动转转账或跳过 → 跨渠道模糊查重对比 → 入账生成 `ImportBatch` → 设置页「导入历史与一键整批撤销」。
  3. 周期账单与订阅管理（`recurring_rules`）：打开 App 或每日定时检查到期项，按配置自动入账或推入「待确认」列表并发通知提醒。
- **验收**：导入一整月支付宝、微信和 Danske 账单文件，平时已记过的交易不重复入账，且点击「撤销本次导入」可无损回退。

### 里程碑 4：备份恢复与进阶体验打磨
- **内容**：
  1. 按 1.6 定下的导出格式（`formatVersion`）做「只读预览确认后恢复」；可选加密 ZIP；流水按筛选条件导出标准 UTF-8 BOM CSV。
  2. 设置/诊断页增强：可选加入「本机非官方商店无障碍风险自检」提示，以及界面细节与动效打磨。

---

## 5. 开源参考与许可证合规矩阵

| 仓库 | 许可证 | 允许程度 | 在 Veksel 中参考的具体模块 |
|---|---|---|---|
| `kelsuita/Starroad` | **Apache-2.0** | **可参考代码实现**（保留声明，与 MIT 兼容） | `TileService` Android 14+ 折叠启动、`SchemeRouter` + 半透明确认 `Activity`、零依赖纯 Kotlin `XlsxReader`、账单外部账户映射记忆、商户分类记忆 |
| `Jack-082/snap-ledger` | **Apache-2.0** | **可参考代码实现**（与 MIT 兼容） | 系统图片分享免权限接入、离线中文 OCR 版面特征解析（按最大字号定位金额、账单列表多笔拆单） |
| `huanghhcri/SmartLedger` | **MIT** | **可参考代码实现** | 花呗/信贷消费与还款防重复记账判定、聚合通知处理思路 |
| Miuix（HyperOS 风格 Compose 组件库） | 接入前核实（预期 Apache-2.0） | **作为依赖使用** | HyperOS 风格的组件与悬浮底栏 |
| `Caozl9021/MyMoney` | GPL-3.0 | **只看思路，不抄代码** | 半自动确认卡状态流转、多路径共享查重 |
| `TNT-Likely/BeeCount` | BSL | **只看思路，不抄代码** | 支付宝 GBK 编码与前导说明行避坑、多币种折算口径 |
| `Xander-299/xiaomao-keeping` | 无许可证 | **只看思路，不抄代码** | `onNotificationRemoved` 撤回瞬间抢救通知的防漏思路 |
| `HaloYu01/iJi` | 无许可证 | **只看思路，不抄代码** | 速记面板退出自动暂存草稿、四则运算键盘、导入历史批次管理 |
| `SSRYLJRSS/rstar-jizhang` | MITNC-1.0 | **只看产品概念，绝不碰代码**（许可证明确排除 Anthropic / Claude，Claude Code 不读它的代码） | 导入只读预检与整批一键撤销的用户流程 |

复制 Apache-2.0 代码时，保留原文件头和版权声明（有 NOTICE 的一并带上），并在 README「许可证」一节列出。

---

## 6. 已确认的设计决策（2026-12-29）

1. **里程碑实施顺序**（2026-12-30 起由 [plan-2.0.md](plan-2.0.md) §2 取代：1.2 自用补强 → 1.3 截屏识别 → 2.0 可分享 → 2.1 跨境特色 → 2.2 搬家与导入）。原顺序：里程碑 1.5 ✓ → **里程碑 1.6**（修 bug + 日常闭环 + 导出 → 1.0.0；UI 改版 → 1.1.0）→ 里程碑 3A（截屏 OCR）→ 里程碑 2（汇率 + 统计日历）→ 里程碑 3B（账单导入 + 周期订阅）→ 里程碑 4（恢复 + 打磨）。
2. **「转账 / 还款」交易类型**：正式加入 `TRANSFER`（支持银行卡还花呗/信用卡及 Revolut 跨币种换汇），不计入消费收支统计但精准联动两端账户余额。
3. **双 UI 风格可选**：同时支持 **Material 3（MD）** 与 **Miuix（HyperOS 风格）**，在「我的」里切换，提前到 1.6 做。
4. **底栏**：悬浮胶囊样式（离屏幕底边和两侧留空、半透明、选中项圆角色块高亮），3 个标签：账单 / 账户 / 我的；待确认并入首页横幅。
5. **外部拉起只预填不静默入账**：`veksel://create` 和 `dialog` 一样，必须点「记一笔」。
6. **不兼容 `xxjz://`**；**导出不带原始通知**。
