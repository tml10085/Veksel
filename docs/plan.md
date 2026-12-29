# Veksel 记账 App 演进开发计划（v2）

> 基于 `tml10085/Veksel` 当前进度（`build-8`）与 Xiaomi 15（HyperOS 国行版）真机实测结果修订。  
> 编写日期：2026-12-29

---

## 1. 现状基线与已实锤的约束

### 1.1 已完成基线（阶段 1 `build-8`）
- **核心架构已跑通**：纯 Kotlin `:core`（金额解析、JSON 正则规则引擎、5 分钟窗口查重、真实样本单测门禁）+ Android `:app`（`PaymentListenerService`、带三按钮的确认通知、待确认/流水/账户/设置/调试页、HyperOS 自启动与省电状态检测、GitHub Actions 编译签名发版）。
- **首批规则与包名核实**：
  - `revolut`（刷卡消费 v2）与 `wechat`（已支付 v2）已按真实样本上线；
  - 真机已确认包名：Google Wallet（`com.google.android.apps.walletnfcrel`）、MobilePay（`dk.danskebank.mobilepay`）、支付宝（`com.eg.android.AlipayGphone`），以及本机已安装的国内银行/支付应用：工商银行（`com.icbc`）、中国银行（`com.chinamworld.bocmbci`）、买单吧（`com.bankcomm.maidanba`）、云闪付（`com.unionpay`）。

### 1.2 真机验证的核心结论与设计原则更新

- **Danske Mobilbank 风控边界（已实测确认）**：Danske 只拦截 **「当前已开启 `AccessibilityService` 且安装来源非 Google Play / Galaxy Store」** 的应用；对侧载应用的 `NotificationListenerService`、控制中心磁贴（`TileService`）、URL Scheme、系统图片分享（`ACTION_SEND`）均 **100% 放行**。因此 **Veksel 本体永远不声明 `AccessibilityService`，也不申请 `SYSTEM_ALERT_WINDOW` 悬浮窗权限**。
- **定位升级（不强求极简，追求顺手与完整）**：在严守「零无障碍、零悬浮窗」和「数据 100% 本地隐私安全（`allowBackup=false`、无追踪 SDK）」的前提下，不再刻意限制 APK 体积与功能厚度，允许引入**离线中文截图 OCR**、**半屏四则运算速记弹窗**、**完整图表日历**与**双视觉主题**等提升日常体验的能力。
- **权限最小且透明**：阶段 2 拉取汇率需首次引入 `INTERNET` 权限（提供「完全离线/手动汇率」总开关）；任何新增 Android Manifest 权限前必须先向用户确认。
- **真实样本门禁**：通知解析规则与账单/OCR 解析逻辑一律放进 `:core`（或纯 JVM 可测层），基于脱敏真实样本编写单元测试，不凭猜测写正则。

---

## 2. 针对「多渠道 + 扫码不弹通知」的四层采集架构

1. **第 1 层：通知监听防漏与规则补全**
   - `PaymentListenerService` 增加 `onNotificationRemoved(sbn)` 撤回抢救回调；
   - 按真实样本持续补齐 `alipay`、`googlewallet`、`mobilepay` 及国内银行/云闪付规则，支付宝排除花呗还款避免双倍记支出；
   - **商户 → 分类/账户自动记忆（`MerchantMemory`）**：确认入账时自动学习，下次同一商户自动预选。
2. **第 2 层：控制中心快捷磁贴 + 半透明速记/确认弹窗 + URL Scheme（零新增权限）**
   - `QuickRecordTileService`（兼容 Android 14+ `PendingIntent` 收起控制中心）+ 半透明底部弹窗 `QuickRecordActivity`（支持 `+`/`-` 运算键盘、记住上次账户、中途退出自动暂存草稿）+ `:core` `SchemeRouter`（支持 `veksel://dialog`、`veksel://create` 并兼容 `xxjz://` 参数）。
3. **第 3 层：系统截屏分享 → 本机离线中文 OCR（零无障碍、零相册读取权限）**
   - 通过 `ACTION_SEND` / `ACTION_SEND_MULTIPLE` 接收截图，使用捆绑式离线中文 OCR（ML Kit Chinese Text Recognition）纯本机识别支付宝/微信「付款成功页 / 账单详情页」单笔入账，以及「账单列表长截图」批量拆单去重入账。
4. **第 4 层：支付宝 CSV / 微信 XLSX / Danske CSV 账单文件导入兜底**
   - 纯 Kotlin `XlsxReader` + 编码自适应 CSV 解析器；带外部账户映射记忆、花呗/信用卡还款识别、跨渠道时间窗口模糊查重，以及 `ImportBatch` 一键整批撤销。

---

## 3. 分阶段开发路线（已确认顺序）

1. **里程碑 1.5（第 1 顺位）**：通知 `onNotificationRemoved` 防漏 + `TRANSFER` 转账/还款基础支持 + `MerchantMemory` 商户记忆 + 快捷磁贴 `TileService` & 半透明加减运算速记弹窗 & `veksel://` URL Scheme。
2. **里程碑 3A（第 2 顺位）**：系统截屏分享 → 本机离线中文 OCR（单笔付款页 + 账单列表长截图批量导入）。
3. **里程碑 2（第 3 顺位）**：多币种汇率（Frankfurter，首次按需引入可开关的 `INTERNET` 权限）+ 两级分类管理 + 统计环形图下钻 & 日历视图 + **原生 Material 3 / HyperOS (Miuix) 双视觉风格可选切换**。
4. **里程碑 3B（第 4 顺位）**：支付宝 CSV / 微信 XLSX / Danske CSV 账单导入（含账户映射记忆、还款过滤、模糊查重、整批撤销）+ 周期账单与订阅追踪。
5. **里程碑 4（第 5 顺位）**：JSON/ZIP 全量备份与预览恢复、CSV 导出、诊断与细节打磨。

---

## 4. 开源参考与许可证边界

- **可直接参考代码实现（兼容 MIT）**：`kelsuita/Starroad`（Apache-2.0）、`Jack-082/snap-ledger`（Apache-2.0）、`huanghhcri/SmartLedger`（MIT）。
- **只看思路，不复制代码**：`Caozl9021/MyMoney`（GPL-3.0）、`AutoAccountingOrg/AutoAccounting`（GPL-3.0）、`TNT-Likely/BeeCount`（BSL）、`Xander-299/xiaomao-keeping`（无许可证）、`HaloYu01/iJi`（无许可证）、`SSRYLJRSS/rstar-jizhang`（MITNC-1.0，绝不接触代码）。
