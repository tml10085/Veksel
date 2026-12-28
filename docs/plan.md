# 个人记账 App 开发计划

> 交给 Claude Code 执行用。写于 2026-12-28。
> 仓库：`tml10085/Veksel`，用 GitHub Actions 编译和签名（流程同 tml10085/livesub）。

---

## 1. 背景与目标

用户在丹麦生活，日常消费分布在多个渠道：

| 渠道 | 频率 | 币种 | 能否读到通知 |
|---|---|---|---|
| Revolut（含绑在 Google Wallet 里刷的） | 高 | 主要 DKK，偶尔外币 | 每笔都推送 |
| 支付宝 | 低 | CNY | 待用样本确认 |
| 微信支付 | 低 | CNY | 经常不推系统通知（只在"微信支付"会话里发卡片） |
| Google Wallet / MobilePay | 中 | DKK | 待用样本确认 |
| Danske Bank | 固定账单 | DKK | **不推送通知**，靠每月导出文件 |

**目标**：做一个独立的 Android 记账 app。

- 读取上面这些 app 的付款通知，弹出确认后入账
- 多币种（克朗和人民币混记，统计时统一折算）
- 导入支付宝、微信、Danske 的账单文件
- 追踪订阅和周期账单
- 数据全部存在本地

## 2. 已确认的需求

- 独立 app，自带账本，不依赖其他记账软件
- 识别来源：Revolut、支付宝、微信、Google Wallet、MobilePay
- 入账方式：**弹确认卡，用户点了才记**
- 打包：新建 GitHub 仓库，用 Actions 编译 Release APK，私有签名
- 设备：小米/Redmi，HyperOS 国行版，没有 root

## 3. 已核实的约束（设计时必须遵守）

1. **Danske Bank 会封锁"非官方来源"的 app。** 手机上装了从 GitHub 下载的 app「羊跳跳」（用无障碍权限）后，Danske Mobilbank 直接拒绝登录，要求先卸载。Danske 的说明页（danskebank.dk/malicious-apps）只认 Google Play 和 Samsung Galaxy Store 是官方商店。换成从 Google Play 装的 GKD（同样用无障碍）之后就正常了。
   → 本 app **完全不用无障碍服务**，只用通知读取权限。
   → 阶段 1 装好后第一件事就是测 Danske 拦不拦。如果拦，需要重新考虑方案。
2. **微信支付经常不推系统通知**，单靠通知会漏单，要靠月底导入微信账单来补。
3. **小米系统会杀后台。** 引导用户打开自启动、关闭电池优化，并检测这两项的状态。
4. **汇率来源**：Frankfurter（`https://api.frankfurter.dev`，数据来自欧洲央行），已确认支持 DKK 和 CNY，共 30 种货币，不需要 API key。
5. **通知格式未知**：各 app 的通知原文要用真实样本确认，**不要凭猜测写解析规则**。样本放在 `samples/notifications/`（用户提供截图，金额打码）。

## 4. 设计原则

- **最小权限**：只申请通知读取、发通知、开机自启（用于恢复监听）。不申请无障碍、悬浮窗、短信、安装应用这几项权限。
- **默认不联网**：`INTERNET` 权限只用于拉取汇率，用户可以关掉，改成手动填汇率。不接入统计分析或崩溃上报 SDK。
- **确认卡用"带按钮的通知"实现，不用悬浮窗**：识别到交易后发一条通知，带「记一笔 / 修改 / 忽略」三个按钮；没处理的交易进 app 内的"待确认"列表。
- **解析规则做成数据，不写死在代码里**：每个来源一份规则（包名 + 正则 + 字段映射），存成 JSON。银行改了通知格式时，只改规则，不用改代码。
- **保存原文**：每条捕获都保存通知的原文（标题和正文），方便排查和重新解析。
- **关闭系统云备份**：`allowBackup=false`。

## 5. 架构与数据模型

技术栈：Kotlin + Jetpack Compose + Room（SQLite），minSdk 26。

```
NotificationListenerService
  └─ 按包名白名单过滤 → 原文入库 (RawCapture)
       └─ RuleEngine 用对应规则解析 → 得到 PendingTransaction（金额/币种/商户/时间/来源）
            └─ 去重检查 → 发出确认通知 / 进"待确认"列表
                 └─ 用户确认 → Transaction 入账（记下当时的汇率）
```

主要数据表（只是草案，Claude Code 可以调整）：

- `Account`：名称、币种（**有交易后锁定，不能再改**）、初始余额、对应的来源包名
- `Category`：两级分类
- `Transaction`：金额、币种、记账时折算成主币种的汇率、账户、分类、商户、备注、时间、来源（通知/手动/导入）、关联的 RawCapture
- `RawCapture`：包名、通知标题和正文、收到的时间、解析状态
- `ParserRule`：包名、正则、字段映射、版本号
- `ExchangeRate`：日期、币种对、汇率、来源（自动/手动）
- `Recurring`：周期、下次日期、金额、币种、账户、分类、是否自动生成
- `Settings`：主币种（默认 DKK）等

**去重规则**：同一金额、同一币种、时间相差几分钟以内的视为可能重复，用于处理 Google Wallet 和 Revolut 对同一笔消费各推一条通知的情况。标记出来让用户决定，不自动丢弃。

## 6. 分阶段计划

### 阶段 0：准备（用户做）
- [ ] 建空仓库
- [ ] 收集每个来源至少 2–3 张真实付款通知截图（金额打码，但要保留格式：货币符号位置、小数分隔符、商户名位置）
- [ ] 导出一个月的支付宝、微信、Danske 账单文件

### 阶段 1：能用的最小版本
- 通知监听 + 原文入库 + 调试页（能看到收到的原始通知，方便写规则）
- Revolut、支付宝的解析规则
- 确认通知 + 待确认列表
- 账户（带币种）、交易列表、手动记一笔
- GitHub Actions：编译、签名、发 Release
- **验收**：真机上 Revolut 付一笔 → 弹出确认 → 入账；**Danske 不拦**

### 阶段 2：多币种和统计
- 主币种设置、汇率拉取与缓存、手动修改汇率
- 每笔交易保存当时的汇率，历史数据不随汇率变化
- 分类管理、月度收支、分类占比、按账户筛选
- **验收**：同一个月里 DKK 和 CNY 混记，统计数字和手算一致

### 阶段 3：导入、订阅、补全来源
- 支付宝、微信、Danske 账单导入（预览 → 去重 → 确认导入）
- 周期账单和订阅：到期自动生成或提醒
- 微信、Google Wallet、MobilePay 的解析规则（按样本写）
- **验收**：导入一个月账单后，和通知记过的交易不重复

### 阶段 4：备份
- 全量导出和恢复（JSON），交易导出为 CSV

## 7. 暂时不做

云同步、AI 识别、OCR、无障碍、悬浮窗、小组件、iOS 版。

## 8. 还没定的

1. App 名字和包名
2. 主币种（暂定 DKK）
3. 默认分类：先用一套通用分类（餐饮、交通、购物、住房、娱乐、医疗、订阅……），还是用户自己定

## 9. 可以参考的 GitHub 仓库

**许可证提醒**：GPL-3.0 的代码，复制进来以后，本项目也必须用 GPL-3.0。个人自用问题不大，但要先决定好。BSL 和没有许可证的仓库**只看思路，不复制代码**。

| 仓库 | 许可证 | 参考什么 |
|---|---|---|
| [Caozl9021/MyMoney](https://github.com/Caozl9021/MyMoney)（麦米） | GPL-3.0 | 最接近的参考。通知监听 + 确认卡 + 去重的整体流程，金额解析（`billkit/src/main/java/com/example/billkit/AmountParser.kt`、`PaymentResultParser.kt`），旧版通知监听在 `archive/legacy-capture/app/main/capture/PaymentNotificationListener.kt`。不足：只支持 CNY，只认微信和支付宝。 |
| [AutoAccountingOrg/AutoAccounting](https://github.com/AutoAccountingOrg/AutoAccounting) | GPL-3.0 | 规则驱动的识别思路（关键词、正则、金额提取），以及多渠道（通知、短信）采集的组织方式 |
| [TNT-Likely/BeeCount](https://github.com/TNT-Likely/BeeCount)（蜜蜂记账） | BSL（商业源代码许可），**只看不抄** | 支付宝和微信账单解析的思路（`lib/services/import/parsers/alipay_parser.dart`、`wechat_parser.dart`，包括支付宝旧版 CSV 用 GBK 编码、表头在第 25 行左右这类坑），多币种和汇率处理（`lib/services/currency/exchange_rate_service.dart`），账户有交易后锁定币种的规则 |
| [jameskokoska/Cashew](https://github.com/jameskokoska/Cashew) | GPL-3.0 | 交易类型设计（upcoming / subscription / repeating）、多币种账户和切换的交互、CSV 导入流程。注意：2024 年 10 月以后基本没有代码更新 |
| [zahedshareef/cashew-notif-bridge](https://github.com/zahedshareef/cashew-notif-bridge) | 无许可证，**只看不抄** | 用 NotificationListenerService 读银行通知、把规则做成可配置的思路（项目很小） |
| [FossifyOrg](https://github.com/FossifyOrg) 系列 | GPL-3.0 | 简洁、无追踪的 Android app 在 UI 和权限上的做法 |

**不要参考**：`SSRYLJRSS/rstar-jizhang`（R星记账）。它的许可证（MITNC-1.0）明确把 Anthropic 和 Claude 列为排除对象，不授予任何权利，Claude Code 不能读它的代码，也不能用它的代码。

## 10. 给 Claude Code 的工作约定

- **每次 push 之前完整审查一遍代码。**
- 签名密钥放在 GitHub Secrets 里，不提交到仓库。
- 解析规则必须有单元测试，测试数据用 `samples/` 里的真实通知原文。
- 每个阶段结束时，在真机（HyperOS）上验收后再进入下一阶段。
- 遇到需要新增权限的情况，先停下来问用户。
