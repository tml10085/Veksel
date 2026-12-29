# Veksel

个人记账 Android app：读取 Revolut、支付宝、微信、Google Wallet、MobilePay 的付款通知，弹出确认后入账。多币种，数据只存在本机。

开发计划见 [docs/plan.md](docs/plan.md)。

## 当前进度（阶段 1 + 里程碑 1.5）

已完成：
- 通知监听（只读白名单里的 app，含 `onNotificationRemoved` 撤回防漏）→ 原文入库 → 按规则解析 → 查重 → 确认通知「记一笔 / 修改 / 忽略」+ app 内「待确认」列表
- 商户历史记忆：确认或手动记账后自动记住「商户 → 分类 / 账户」，下次同一商户自动带出分类
- 控制中心「记一笔」快捷磁贴 + 半透明底部速记面板（不用悬浮窗权限）：支持 `+` / `-` 加减运算键盘、一键切换账户、未完成自动暂存 30 分钟草稿，并支持 `veksel://dialog` / `veksel://create` 外部拉起（只预填，点「记一笔」才入账）
- 账户（带币种，有交易后锁定币种）、交易列表、手动记一笔 / 修改 / 删除、支持支出 / 收入 / 转账（含还花呗、跨币种换汇）
- 调试页：看收到的原始通知、解析结果，一键「复制为样本 JSON」，可临时记录所有 app 的通知来找包名
- 设置页：检查读取通知、发通知、电池优化、小米自启动四项，一键将「记一笔」磁贴加入控制中心
- GitHub Actions：跑测试 → 编译 → 签名 → 发 Release

还没做：
- **剩余来源的解析规则**：`revolut` 和 `wechat` 已有首批真实样本规则；`alipay`、`googlewallet`、`mobilepay` 等继续按真实通知样本补充（见下面「怎么加规则」）
- 截图分享本机离线中文 OCR（里程碑 3A），汇率、统计、双主题（里程碑 2），账单导入、订阅（里程碑 3B），备份（里程碑 4）

## 权限

| 权限 | 用途 |
|---|---|
| 读取通知（系统设置里手动开） | 读付款通知 |
| 发通知 `POST_NOTIFICATIONS` | 确认卡 |
| 开机自启 `RECEIVE_BOOT_COMPLETED` | 开机后请系统重新连接通知监听 |
| 联网 `INTERNET` | **只用来取汇率**：访问 `api.frankfurter.dev`（欧洲央行参考汇率），请求里只有日期和币种代码。「我的 → 汇率与主币种」里可以关掉，关了只用手填汇率 |

没有其他权限：不用无障碍、悬浮窗、短信、安装应用。账单、通知原文都只存在本机，不会上传。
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
