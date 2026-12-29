# Veksel 界面规范（DESIGN.md）

写新页面、改界面之前先读这份。**以代码为准**：颜色在 `app/src/main/java/app/veksel/ui/Theme.kt`，
组件在 `ui/Components.kt`。改了那两个文件里的数值，记得同步这里。

参考过 [awesome-design-md](https://github.com/VoltAgent/awesome-design-md) 里金融类产品（Wise、Revolut、Mercury、Linear 等）
的通用做法，只借原则，不照搬任何品牌的配色、字体、图形。

## 1. 基本原则

- **数字是主角**：页面上最大的字是金额（首页本月支出 32sp、统计概览 30sp）。所有金额用等宽数字（`Tnum`），小数点上下对齐。
- **大金额分层**：`AmountText` 在 ≥20sp 时把小数部分缩到 72%，字距 -0.5sp；币种是后面的小字（55%，淡一点）。
- **一个主色**：MD 墨绿、HyperOS 蓝。主色只用在主要操作、选中状态、链接文字上。图表的多种颜色只出现在图表里，不做按钮。
- **靠底色分层，不靠阴影**：页面底色 → 卡片 → `raised`（速记面板、弹窗）。深色模式卡片加 0.5dp 细描边（`stroke`）。只有悬浮底栏和「记一笔」按钮有阴影。
- **支出不标红（默认）**：支出用正文颜色，收入用绿色，转账用蓝色。红色和橙色留给警告（疑似重复、待核对、缺汇率）。「我的 → 界面风格」可以打开「支出金额用红色」。
- **金额可隐藏**：`LocalHideAmounts` 为 true 时，`AmountText` 和用 `money()` 包过的文字显示成 ••••。正在输入或需要核对的金额（速记键盘、待确认卡片）传 `maskable = false`。
- **中文界面**，文案短、说人话；说明文字用 `muted` 12sp。

## 2. 颜色（`VColors`）

| 角色 | MD 浅色 | MD 深色 | HyperOS 浅色 | HyperOS 深色 |
|---|---|---|---|---|
| bg 页面底色 | `#F4F6F4` | `#0C110F` | `#F2F3F5` | `#000000` |
| card 卡片 | `#FFFFFF` | `#171E1B` | `#FFFFFF` | `#1C1C1E` |
| raised 面板/弹窗 | 同卡片 | `#212A26` | 同卡片 | `#2C2C2E` |
| stroke 卡片描边 | 无 | 白 7% | 无 | 白 6% |
| primary 主色 | `#1F6E5A` | `#8BD5BE` | `#0D84FF` | `#3B9BFF` |
| text 正文 | `#17201C` | `#E3EAE6` | `#000000` | `#FFFFFF` |
| muted 次要文字 | `#5F6B66` | `#A9B5AF` | `#8A8A8F` | `#8E8E93` |
| faint 更淡 | `#8A9590` | `#7F8B85` | `#9E9EA3` | `#6E6E73` |
| income 收入 | `#2F9E44` | `#9BDB6E` | `#1AA34A` | `#34C759` |
| transfer 转账 | `#1D64B8` | `#8AB8FF` | `#0D84FF` | `#3B9BFF` |
| expense 支出（打开红色时） | `#C2412D` | `#FF8A75` | `#E5484D` | `#FF6B6B` |

- 支出默认等于 `text`（在 `VekselTheme` 里替换）。
- 收入绿和 MD 主色（墨绿）要能分开：收入偏黄绿。
- `primarySoft` = 主色 10%（深色 18%），用于选中块、标签底。
- MD 可以「跟随壁纸取色」（Android 12+），会替换 primary / bg / card / raised。

## 3. 字号

| 用途 | 字号 |
|---|---|
| HyperOS 页面大标题 | 28sp Bold，字距 -0.5sp |
| MD 页面标题 | 20sp Bold |
| 首页本月支出 | 32sp（HyperOS）/ 26sp（MD 主色卡） |
| 统计概览 | 30sp；净资产 28sp |
| 流水金额 | 15sp（HyperOS）/ 14sp（MD） |
| 列表标题 | 15sp Medium（HyperOS）/ 14sp SemiBold（MD） |
| 组头、说明 | 11–12sp |

## 4. 形状和间距

- 卡片圆角 18dp，面板/底部弹窗 24–26dp，标签 6–8dp，分段按钮 12dp（滑块 9dp）。
- 卡片左右离屏幕边 14dp；卡片内行距：HyperOS 11dp、MD 9dp。
- 分割线：MD 整行，HyperOS 从文字处开始（让出图标宽度）。
- 分类图标：HyperOS 圆形，MD 圆角方块，底色是分类色调 14%（深色 22%）。

## 5. 组件（都在 `Components.kt`）

- `VTopBar` / `VBackBar`：一级页面 / 二级页面顶栏，两种风格写法不同。
- `VCard`、`VPanel`、`Modifier.vSurface()`：卡片表面，**新写的卡片一律用它们**，深色描边才会统一。
- `AmountText`、`money()`、`HideAmountsToggle`：金额显示和隐藏。
- `VSegmented`：两种风格共用的分段按钮（不透明颜色，深色模式不加阴影）。
- `CategoryIcon(kind, name, size, icon)`：用户自选的 emoji 优先，其次按名字找默认图标。
- `VFloatingNavBar`：毛玻璃胶囊底栏（Haze），往下滚自动收起。

## 6. 动效和反馈

- 环形图进入时从 0 画到实际比例（700ms，FastOutSlowIn）；点一块高亮、其他变淡，再点一次下钻。
- 速记键盘按下缩到 94%（90ms）+ 轻振动；「记一笔」用确认振动。
- 速记金额位数变多时字号逐级变小（34 → 28 → 23 → 19sp）。
- 速记面板自己做滑入滑出（240 / 170ms），不用系统窗口动画。

## 7. 不要做

- 不要在页面里写死颜色，都从 `V.colors` 取（图表的分类色板除外）。
- 不要给普通卡片加阴影；深色模式不要用阴影分层。
- 不要把主色当成「成功」或「收入」色。
- 不要用红色表示普通支出（除非用户打开了开关）。
- 不要在金额上用比例数字（要 `Tnum`）。
- 新页面要两种风格（MD / HyperOS）× 深浅两种模式都看一遍。
