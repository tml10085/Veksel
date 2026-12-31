# Veksel

个人记账 Android app：读取 Revolut、微信、Google Wallet 的付款通知，支付宝的「交易提醒」（只有金额）和 MobilePay 的收款通知，弹出确认后入账；通知里没有的商户和漏掉的单，靠截屏识别和账单导入补。多币种，数据只存在本机。

开发计划见 [docs/plan-2.0.md](docs/plan-2.0.md)（当前路线）和 [docs/plan.md](docs/plan.md)（各里程碑的技术设计）。

## 当前进度（正式版 1.1.0）

已完成（详见 [release-notes/1.1.0.md](release-notes/1.1.0.md)）：
- 里程碑 1.5 / 1.6：通知监听与撤回防漏、确认卡与待确认列表、商户和卡片记忆、速记磁贴与 `veksel://`、导出、样本自动打码、MD / HyperOS 两套风格
- 里程碑 2：按天锁定汇率（可离线）、统计、日历、分类管理、净资产

测试版里已经有（还没发正式版）：
- 1.2：备份恢复、定期自动备份（可加密，可写进云盘文件夹）、余额校准、冲减（退款、报销、别人还的钱从原来那笔支出里扣）
- 1.3 第一步：截图分享本机离线中文 OCR
- 2.1 换汇成本：跨币种转账、外币刷卡（填账户实际扣款）和当天欧洲央行中间价比，统计页按渠道汇总；外币消费填了实际扣款也会算进账户余额

还没做：
- **剩余来源的解析规则**：`revolut`、`wechat`、`googlewallet`、`alipay`（「交易提醒：你有一笔…元的支出」）、`mobilepay`（收款：「… sent you … kr.」，英文界面）已有真实样本规则；支付宝的收入提醒、普通扫码付款的提醒还没有样本（见下面「怎么加规则」）
- 截图识别的按 app 专门解析（等真实截图样本），账单导入、订阅（里程碑 3B）

## 权限

| 权限 | 用途 |
|---|---|
| 读取通知（系统设置里手动开） | 读付款通知 |
| 发通知 `POST_NOTIFICATIONS` | 确认卡 |
| 开机自启 `RECEIVE_BOOT_COMPLETED` | 开机后请系统重新连接通知监听 |
| 联网 `INTERNET` | 只做两件事：① 取汇率，访问 `api.frankfurter.dev`（欧洲央行参考汇率），请求里只有日期和币种代码，「我的 → 汇率与主币种」里可以关掉，关了只用手填汇率；② 检查更新，访问 `api.github.com` 取本仓库的 Releases 列表，下载新版本时访问 GitHub 的下载地址，不带任何个人信息，「我的 → 检查更新」里可以关掉每天自动检查 |
| 安装应用 `REQUEST_INSTALL_PACKAGES` | 检测到新版本后，把下载好的 APK 交给系统安装界面，每次都要你在系统界面点确认。第一次用时系统会让你在设置里允许「安装未知应用」 |

检查更新：测试版（版本名 `dev.N`）所有版本都提醒，正式版只提醒正式版。下载后会核对 GitHub 给的 SHA-256 和包名，签名不一致的安装包系统本身也会拒绝。

没有其他权限：不用无障碍、悬浮窗、短信、相册。账单、通知原文都只存在本机，不会上传。

截图记账（在支付宝、微信等页面截屏 → 分享 → Veksel 记账）用的是 ML Kit 中文 OCR，模型打包在 APK 里，在手机上离线识别；图片只在内存里处理，不存盘。ML Kit 自带的 Google 匿名使用统计（datatransport）在清单里去掉了，它要的 `ACCESS_NETWORK_STATE` 也去掉了。为了控制体积，APK 只带 64 位 ARM（arm64-v8a）的原生库。

自动备份写到你用系统文件夹选择器选的目录（可以是云盘 app 的目录，由云盘负责上传），不需要存储权限；用系统 JobScheduler 定时，不引入 WorkManager。
合并后的清单里还会出现 `app.veksel.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`，这是 AndroidX 自动加的、只给本 app 自己用的签名权限，不是系统权限。
`allowBackup=false`，云备份和换机迁移都关了。

## 第一次安装（HyperOS）

1. 从 Releases 下载 APK 安装。
2. 打开 app →「设置」标签页，按顺序把四项都变成 ✓：
   - **读取通知**：从 GitHub 装的 app，Android 13 以后这个开关可能是灰的。先点「打开应用信息」→ 右上角 ⋮ →「允许受限制的设置」，再回来开。
   - **发通知**：点「允许」。
   - **省电策略**：应用信息 → 省电策略 → 无限制。
   - **自启动**：点「去设置」打开。
3. **马上测试 Danske Mobilbank 能不能登录。** 能登录再继续用；被拦的话先卸载 Veksel，告诉我。
4. 付一笔小钱（Revolut 最方便），然后看「设置 → 调试：收到的原始通知」里有没有这条通知。

## 怎么加规则

1. 在调试页点开一条付款通知 →「复制为样本 JSON」。
2. 把金额打码（**保留格式**：货币符号位置、小数点和千位分隔符、商户名位置，例如 `kr. 1.234,56` 可以改成 `kr. 9.876,54`），存成 `samples/notifications/<来源>/<编号>.json`，把 `expect` 填上期望结果。格式见 [samples/README.md](samples/README.md)。
3. 在 `app/src/main/assets/rules/<来源>.json` 里写 `patterns`，版本号加 1。
4. `gradle :core:test` 会用所有样本测所有规则；写了 patterns 但没有样本的规则测试不通过。

规则字段说明见 `core/src/main/kotlin/app/veksel/core/ParserRule.kt`。

## 编译和发布

推送到 `main` 自动发测试版（预发布）；在 Actions 里手动运行并填版本号（需要先写 `release-notes/<版本号>.md`）发正式版。PR 只跑测试和编译检查，不签名。

需要在仓库 Settings → Secrets and variables → Actions 里加：

| Secret | 内容 |
|---|---|
| `KEYSTORE_BASE64` | keystore 文件的 base64（`base64 -w0 veksel.jks`） |
| `KEYSTORE_PASSWORD` | keystore 和 key 的密码（两者要一样） |
| `KEY_ALIAS` | 可选，key 的别名，默认 `veksel` |

新建 keystore：

```
keytool -genkeypair -v -keystore veksel.jks -alias veksel -keyalg RSA -keysize 4096 -validity 36500
```

keystore 丢了以后就没法覆盖安装更新，要自己另外存好。

本地编译：装好 Android SDK 后 `gradle :core:test testDebugUnitTest assembleRelease`（Gradle 8.9+，JDK 21）。
没有 Android SDK 时可以只测解析逻辑：`VEKSEL_CORE_ONLY=1 gradle :core:test`。

## 代码结构

```
core/      纯 Kotlin：金额解析、规则引擎、查重（不依赖 Android，可以直接在电脑上测）
app/
  assets/rules/   每个来源一份解析规则（JSON）
  capture/        通知监听、确认通知和按钮、开机重连
  data/           Room 数据库、Repository
  system/         系统设置状态检测（小米自启动、电池优化）
  ui/             Compose 界面
samples/notifications/   真实通知样本（金额打码），规则测试用
```

## 许可证

MIT。参考过的 GPL / BSL / 无许可证项目只借鉴思路，没有复制代码。
