# 820A 导航 binder 广播版架构（FEATURE_NAVI_BINDER = 102）

> 本文档是 820A 平台独有功能的第二块：**放弃不可用的导航 binder，改用 `ecarx.navi.*` 广播实现「回家 / 去公司 / 停止导航 / 静音」4 个导航快捷动作**。
>
> 依据：
> - `docs/820A仪表投屏与导航binder接口调研.md` §2.7（binder 需 `privileged|signature`，广播 receiver 无 `android:permission`）、§5.2（判定口径改为「能调起车机导航」）
> - `docs/平台分档架构改造.md` §3.3 / §3.4（`FEATURE_NAVI_BINDER = 102` 的判定链路）
> - `docs/ARCHITECTURE.md` §1（三层隔离）、§2（接口契约）、§3（数据流）
> - 现有代码：`domain/ICapabilityGate`、`domain/CapabilityGate`、`data/PlatformProbeImpl`（探测已修为 PackageManager 查 `ecarx.naviservice`）、`desktop/QuickMenuView`、`desktop/LauncherActivity`
>
> 本批次**只出架构文档，不写实现代码**。接口签名、数据流、接入点即实现阶段的验收基线。

---

## 0. 结论速览

| 判定项 | 结论 |
|---|---|
| `bindService` + `INaviServer` | ❌ 不可用。服务 `protectionLevel="privileged\|signature"`，本工程无平台签名，不做 |
| `ecarx.navi.*` 广播 | ✅ 可用。`BaseWidgetProvider` 的 `<receiver>` 未声明 `android:permission`，任何应用可发 |
| 能力门语义 | `FEATURE_NAVI_BINDER` = **「能调起车机导航」** = `PackageManager` 查到 `ecarx.naviservice` 已安装 |
| 覆盖动作 | 4 个：回家 / 去公司 / 停止导航 / 静音切换 |
| 交互方向 | 单向 fire-and-forget，**无回传、无状态、不落盘** |
| 无触摸屏 | 4 个入口放快捷菜单，方向键上下遍历，确认键触发 |
| 不做的部分 | AIDL 复刻、导航状态读取、`ecarx.naviservice.startnavi` 广播（会 `startActivity` 拉起高德页面，危险） |

**交付清单（实现阶段）**

| 文件 | 层 | 性质 | 一句话 |
|---|---|---|---|
| `navi/INaviCommander.java` | domain | 新增 | 4 个 boolean 方法的契约，纯 Java 不依赖 Android |
| `navi/NaviCommand.java` | domain | 新增 | 4 个动作枚举，UI 入口清单的唯一真相 |
| `data/EcarxNaviCommander.java` | data | 新增 | 纯字符串 action + `Intent` 发广播，4 方法各自 try-catch |
| `desktop/NaviQuickHost.java` | desktop | 新增 | 接线点：过能力门、把 UI 回调翻成 Commander 调用、失败提示 |
| `res/layout/view_quick_menu.xml` | desktop | 改 | 加 2×2 网格的 4 个入口行 |
| `desktop/QuickMenuView.java` | desktop | 改 | 加 `OnNaviAction` 接口 + `setOnNaviAction` + `setNaviEnabled(boolean)` |
| `desktop/LauncherActivity.java` | desktop | 改 | **只加 1 行**装配（见 §4.2 行数约束） |
| `res/values/strings.xml` | desktop | 改 | 4 条入口文案 + 1 条失败提示（能力门不过整组 GONE，不另设「不支持」文案） |

> **命名遗留**：`FEATURE_NAVI_BINDER` 常量名已不准确（实际走广播）。改名会波及 `CapabilityGate` 登记表、`CapabilityGatePlatformTest`、`FeatureFlags` 与 5 条 UI 文案，本批次**保留常量名**，只把 `ICapabilityGate` 第 93~97 行的注释语义改成「能调起车机导航（广播路径）」。

---

## 1. 模块划分（三层）

### 1.1 目录结构

```
app/src/main/java/com/lykeke/launcher/
├── navi/                                  ← domain 层（纯 Java，零 Android 依赖）
│   ├── INaviCommander.java                ← 【新增】导航快捷契约
│   └── NaviCommand.java                   ← 【新增】动作枚举
├── data/
│   └── EcarxNaviCommander.java            ← 【新增】ECARX 广播实现
└── desktop/                               ← UI 表现层（接线，不含业务判断）
    ├── NaviQuickHost.java                 ← 【新增】能力门 + 回调翻译 + 失败提示
    ├── QuickMenuView.java                 ← 【改】4 个入口的渲染与回调
    └── LauncherActivity.java              ← 【改】装配接线点
```

### 1.2 依赖方向（只许单向）

```
desktop/QuickMenuView ──► desktop/NaviQuickHost ──► navi/INaviCommander（接口）
                                                        ▲
                                          data/EcarxNaviCommander（实现）
```

- UI 只认 `INaviCommander` 接口与 `NaviCommand` 枚举，**不 import `data/EcarxNaviCommander`**；
- `EcarxNaviCommander` 只 import `android.content.Context/Intent` 与 `navi.*`，**不 import 任何 `com.ecarx.*`**；
- `navi/` 包只 import `java.*`，不放 Android 类型、不放资源 id、不放 action 字符串。

### 1.3 各层职责边界

| 层 | 只做 | 绝不做 |
|---|---|---|
| `navi/` | 定义 4 个动作的语义与方法签名 | 发广播、读 Context、查 PackageManager、判能力 |
| `data/` | 把方法翻成一条广播发出去，逐方法兜异常 | 判能力门、弹提示、改 UI、注册接收者 |
| `desktop/` | 过能力门、显隐入口、把点击翻成调用、提示结果 | 拼 action 字符串、`sendBroadcast`、判 `SDK_INT` |

### 1.4 文件行数约束（硬性）

`项目约定.md` §2 规定单文件 ≤ 500 行。现状：

| 文件 | 现有行数 | 剩余预算 | 结论 |
|---|---|---|---|
| `desktop/LauncherActivity.java` | **497** | **3** | **只能加 1 行**，其余全部外移 |
| `desktop/QuickMenuView.java` | 155 | 345 | 够用 |
| `data/PlatformProbeImpl.java` | 283 | 217 | 本批次不动 |

因此接线点的组织方式必须是：**`QuickMenuView` 只对外暴露一个 `OnNaviAction` 接口（方法 `onNaviAction(NaviCommand)`），`NaviQuickHost` 实现它并自取 Commander**。`LauncherActivity` 只加一行 `new NaviQuickHost(this, CapabilityGate.getInstance()).attach(quickMenu);`——不新增字段、不在 `wireQuickMenu()` 里写 4 个匿名类方法。若实现阶段发现 497 行是虚高（注释多），可先把 `LauncherActivity` 拆薄再接线，但**拆文件属独立改动，不与本批次混做**。

## 2. 接口契约

### 2.1 `INaviCommander`（domain）

```java
package com.lykeke.launcher.navi;

/**
 * 车机导航快捷动作契约（domain 层，纯 Java，不依赖 Android）。
 *
 * <p>4 个动作都是「发一条指令就返回」的写操作：不等结果、不回传状态、不注册回调。
 * 返回 true 只代表指令已交给系统，<b>不代表导航 App 真的动了</b>——广播没有 ack。
 */
public interface INaviCommander {

    /** 发起回家导航。@return true 指令已发出；false 未能发出 */
    boolean goHome();

    /** 发起去公司导航。@return true 指令已发出；false 未能发出 */
    boolean goCompany();

    /** 停止当前导航。@return true 指令已发出；false 未能发出 */
    boolean stopNavi();

    /** 切换导航播报静音（切换语义，不是「设为静音」）。@return true 指令已发出；false 未能发出 */
    boolean toggleMute();
}
```

**契约不变量**

| 不变量 | 说明 |
|---|---|
| 无参 | 不传目的地、不传坐标——「家 / 公司」由导航 App 自己的收藏夹决定，本工程不落盘任何位置 |
| 返回 boolean | `true` = 广播已交给系统；`false` = 没发出去（异常或 Context 缺失）。**不承诺导航执行成功** |
| 不抛异常 | 4 个方法内部各自兜住异常，任何情况下不向上抛 |
| 不阻塞 | 只调 `sendBroadcast` 即返回，不等待、不 sleep、不做 IO |
| 无状态 | 不缓存「当前是否静音」「当前是否在导航」，没有 getter，没有 `isMuted()` |
| 幂等性 | 前 3 个幂等；`toggleMute()` **不幂等**（连点两次回到原状态），UI 不做「已静音」状态显示 |
| 线程 | 只在主线程调用；方法内部不加锁、不开线程 |

### 2.2 `NaviCommand`（domain）

```java
package com.lykeke.launcher.navi;

/** 导航快捷动作的 4 个语义。纯领域枚举：不带 action 字符串、不带资源 id、不带图标。 */
public enum NaviCommand {
    GO_HOME, GO_COMPANY, STOP_NAVI, TOGGLE_MUTE
}
```

**为什么契约是 4 个显式方法而不是 `execute(NaviCommand)`**：显式方法在调用点可读、可被单测逐个断言，也避免 UI 为了「用上枚举」而多绕一层动态分发。枚举的职责收敛为两件：①UI 构建 4 个入口时的**唯一清单**（顺序与数量只写一处）；②UI 层把 `NaviCommand` 映射到文案资源。action 字符串的映射归 data 层（见 §6）。

### 2.3 可用性判定

- **唯一判定点**：`gate.can(ICapabilityGate.FEATURE_NAVI_BINDER)`，由 `NaviQuickHost` 在装配时调一次；
- **Commander 内部不再探测**：不查包、不查 receiver、不判 `SDK_INT`——探测已经在 `PlatformProbeImpl.create()` 里做过一次并缓存（老车机启动开销保护）；
- 判定链路（已落地）：`CapabilityGate.canByPlatform()` → `sdkInt >= 19 && probe.hasNaviBinder()` → `PackageManager.getPackageInfo("ecarx.naviservice")`；
- 不可用时：4 个入口 `GONE`（不是置灰），点击路径不存在，因此不出现「死按钮」。

---

## 3. 数据流

### 3.1 主链路（单向）

```
[用户] 快捷菜单点「回家」
   │
   ▼
desktop/QuickMenuView → OnNaviAction.onNaviAction(NaviCommand.GO_HOME)   ← UI 只报事件，不判能力
   │
   ▼
desktop/NaviQuickHost.onNaviAction(GO_HOME)          ← 能力门已过才走到这里
   │
   ▼
navi/INaviCommander.goHome()                        ← 接口调用
   │
   ▼
data/EcarxNaviCommander.goHome()
   │  try { ctx.sendBroadcast(new Intent("ecarx.navi.GO_HOME")) ; return true }
   │  catch (RuntimeException e) { 记日志（只记 action 名）; return false }
   ▼
[系统广播] ──► 车机导航 App 的 BaseWidgetProvider receiver
   │            （未声明 android:permission，任何应用可发）
   ▼
导航 App：mapBaseProxy.goHome() → 规划回家路线 → 进入导航
```

### 3.2 分支

| 分支 | 触发 | 行为 |
|---|---|---|
| 能力门不过 | `gate.can(102) == false` | 4 个入口 `GONE`；`NaviQuickHost` 不建 Commander（`commander == null`，`onNaviAction` 空判返回） |
| 广播发出 | `sendBroadcast` 未抛异常 | 方法返回 `true`；UI **不弹提示**（正常路径不打扰） |
| 广播失败 | `SecurityException` / `RuntimeException` | 方法返回 `false`；UI 提示「未能调起导航」 |
| 无接收者 | 导航服务被停用/卸载 | 广播静默丢弃，方法仍返回 `true`（系统不报错）。**这是已知假成功**，见 §7 第 8 项 |

### 3.3 明确没有回传

- 不注册 `BroadcastReceiver` 听执行结果——`ecarx.navi.*` 这套 action 没有对应的回执广播；
- 不读导航状态（`INaviServer.getNaviState` 需 binder，不可用；高德 `AUTONAVI_STANDARD_BROADCAST_SEND` 是另一条链路，属 `AmapBridge`，本批次不接）；
- 不回写任何 UI 状态：点完「静音」，界面上不会出现「已静音」标记——没有依据就不显示。

---

## 4. 接入点

### 4.1 选 `QuickMenuView`，不选 `DockBarView`

| 候选 | 结论 | 理由 |
|---|---|---|
| `desktop/DockBarView` | ❌ 不选 | ①`INavBarController.slotCount()` **固定 4 槽**，已被 360/主页/音乐/应用占满，加导航槽位要改 domain 槽位模型 + 落盘迁移 + 重排逻辑，超出本批次；②Dock 高度 `nav_bar_height = 48dp`、槽位 `88dp` 宽，放不下「去公司 / 停止导航」这种长文案；③Dock 是「切页面」语义，导航快捷是「跨应用下发指令」语义，混在一起职责不清 |
| `desktop/QuickMenuView` | ✅ 选定 | 它已是「桌面功能入口」的归属（应用抽屉 / 编辑布局 / 导航重排 / 设置），4 行单列、每行 `focusable`，天然满足旋钮遍历；加一组入口不改变现有结构 |

### 4.2 文件级改动点

| 文件 | 改动 | 规模 |
|---|---|---|
| `res/layout/view_quick_menu.xml` | 在「导航重排」行之后、「设置」行之前插入一个 `LinearLayout(id=qm_navi_group, orientation=vertical)`，内含 2 个横向 `LinearLayout`（每行 2 个 `TextView`，`layout_weight=1`）：`qm_row_navi_home` / `qm_row_navi_company` / `qm_row_navi_stop` / `qm_row_navi_mute`。每个 `clickable=true`、`focusable=true`、`background=@drawable/bg_item_selector`、高 `56dp` | +40 行 |
| `desktop/QuickMenuView.java` | ①新增 `LinearLayout naviGroup` 与 4 个行字段；②新增内嵌接口 `OnNaviAction { void onNaviAction(NaviCommand command); }` 与 `setOnNaviAction(OnNaviAction)`（**不动现有 `OnQuickMenuListener`**，避免宿主匿名类变长）；③`bindNaviRows()` 里按 `NaviCommand` 顺序逐行绑监听，回调只传枚举；④新增 `setNaviEnabled(boolean enabled)`：`false` 时整组 `GONE`（不是置灰） | +55 行 |
| `desktop/NaviQuickHost.java`（新增） | `implements QuickMenuView.OnNaviAction`；构造入参 `(Activity, ICapabilityGate)`，内部 `new EcarxNaviCommander(activity)`；`attach(QuickMenuView)` 里判 `gate.can(FEATURE_NAVI_BINDER)` → `setNaviEnabled(...)` + `setOnNaviAction(this)`；`onNaviAction(NaviCommand)` 用 `switch` 翻成 Commander 调用，`false` 时 Toast「未能调起导航」。**不拼 action 字符串** | ~85 行 |
| `desktop/LauncherActivity.java` | **只加 1 行**：`setupEvents()` 内 `new NaviQuickHost(this, CapabilityGate.getInstance()).attach(quickMenu);`。字段、匿名类、回调转发一概不加 | +1 行（497 → 498） |
| `res/values/strings.xml` | `quick_menu_navi_home`（回家）/ `quick_menu_navi_company`（去公司）/ `quick_menu_navi_stop`（停止导航）/ `quick_menu_navi_mute`（导航静音）/ `navi_quick_failed`（未能调起导航） | +5 条 |

### 4.3 布局与尺寸预算

- 4 个入口用 **2×2 网格**，新增高度 = `2 × 56dp + 8dp = 120dp`；面板现有高度约 `14×2(内边距) + 24(标题) + 10 + 4×56 + 3×8 ≈ 310dp`，加完约 `438dp`；
- 目标屏 `1024×600 / 1080×600`，438dp 在 600dp 内留 162dp 余量，不会顶出屏幕；**不改现有 4 行的高度**（56dp → 44dp 会让老用户看到的版式变化，属无关改动）；
- 图标沿用 `DockQuickButton` 的 Canvas 自绘风格（房子 / 楼宇 / 停止符 / 喇叭），**不引入任何图片资源**；若实现阶段判定图标工作量过大，可先只放文字，不阻塞功能。

### 4.4 无触摸屏可达性

- 4 个新行都 `focusable=true`，方向键上下在两行间移动、左右在两列间移动，确认键触发；
- 面板 `show()` 时焦点仍落首行「应用抽屉」，方向键向下 4 次即到导航组，路径确定；能力门不过时整组 `GONE`，焦点跳过，不会停在不可见的死按钮上；
- 不需要新增按键路由：`LauncherActivity.onKeyDown` 只处理 BACK / HOME / MENU，方向键仍走系统焦点遍历。

---

## 5. 异常处理

**每方法独立 try-catch，不用一个 try 包住 4 个方法**——一个动作失败不能连累另外三个。

| 场景 | 处理 | 返回值 |
|---|---|---|
| `Context` 为 null | 直接返回，不构造 Intent | `false` |
| `sendBroadcast` 抛 `SecurityException`（个别固件给 receiver 加了权限） | `catch` → `AppLog.w("EcarxNavi", "广播被拒: " + action)` → 返回 | `false` |
| `sendBroadcast` 抛其它 `RuntimeException`（系统服务异常） | 同上 | `false` |
| 无接收者（导航服务被停用） | 系统静默丢弃，本端无从得知 | `true`（已知假成功，§7 第 8 项记录事实） |
| 连续快速点击 | 每条广播独立发出，不做去抖、不排队 | 各自返回 |

**不做的事**

- 不 `catch (Throwable)`、不注册全局 `UncaughtExceptionHandler`：前者会吞 `OutOfMemoryError`，后者与 `log/CrashHandler` 职责重叠；
- 不做重试、不做退避、不兜底 `startActivity` 拉起导航 App 首页：重试会在用户不知情时改路线，拉首页不属于这 4 个动作；
- 日志只写 action 名与异常类型，**不写目的地、不写坐标、不写 VIN、不写账号**。

---

## 6. 合规

| 红线 | 本方案如何守住 |
|---|---|
| 不 import 厂商类 | `EcarxNaviCommander` 只用 `android.content.Context` / `android.content.Intent`；全工程零 `com.ecarx.*`、零 `ecarx.naviservice.*` 引用 |
| 不用平台签名 | 不 `bindService`、不申请 `OPENAPI_NAVI_PERMISSION`、不读系统证书 |
| 不反射厂商实现 | 只发公开广播，`Class.forName` 一次都不出现 |
| 不复制原软件资源 | 4 个入口图标 Canvas 自绘（或纯文字），文案自写，不取导航 App 的图标/字体/字符串 |
| 无密钥与证书 | 不涉及 AppId / AppKey / API Key / 证书 |
| 不新增权限 | `sendBroadcast` 不需要任何权限，`AndroidManifest.xml` 零改动 |
| 来源可自证 | 4 个 action 名属 B 类「ECARX 导航服务」的行为观察（已存档的接口实读记录已登记 16 个 action 名），非代码复制 |

**action 字符串的位置**：4 个常量只存在于 `data/EcarxNaviCommander`（`ecarx.navi.GO_HOME` / `ecarx.navi.GO_COMPANY` / `ecarx.navi.STOP_NAVI` / `ecarx.navi.MUTE_CHANGED`），domain 层的 `NaviCommand` 不含字符串，OEM 专有标识全部收敛在 data 层一处，日后换平台只改一个文件。

**建议（由 PM 决定，本批次不做）**：在已存档的接口实读记录的「参考了什么」末尾补一句「本工程实际使用其中 4 个广播 action 作为导航快捷」，把使用范围写死，便于对外说明。

---

## 7. 真机验证项

全部在 820A 真机上逐项过，`adb logcat -s EcarxNavi:*` 留证。任一 ❌ 即回到实现阶段，不靠推测放过。

| # | 验证项 | 预期 | 失败判据 |
|---|---|---|---|
| 1 | 能力门 | 820A 上 `gate.can(102) == true`，4 个入口可见；CS11 / E03 上 `false`，整组隐藏 | 820A 上入口不出现 |
| 2 | `GO_HOME` | 点「回家」后导航 App 启动并规划回家路线 | 无任何反应 |
| 3 | `GO_COMPANY` | 点「去公司」后规划去公司路线 | 无任何反应 |
| 4 | `STOP_NAVI` | 导航进行中点「停止导航」后引导结束、回到巡航或空闲 | 仍在引导 |
| 5 | `MUTE_CHANGED`（第一次） | 点一次后导航播报静音 | 无声也无静音效果 |
| 6 | `MUTE_CHANGED`（第二次） | **再点一次恢复播报**，证明是 toggle 而非「设为静音」 | 第二次仍静音 → 说明是 set 语义，文档与文案要改 |
| 7 | 导航 App 未在前台 | 桌面状态下点「回家」，导航 App 被拉起并开始规划 | 无反应（说明 receiver 只在前台活） |
| 8 | 导航服务被停用 | `pm disable ecarx.naviservice` 后点入口：无反应但**不崩**；方法返回 `true` 属已知假成功 | 崩溃 / ANR |
| 9 | 冷启动 | 车机重启后首次点「回家」即生效，无落盘依赖 | 需先手动打开导航 App 才生效 |
| 10 | 方向键可达 | 只按方向键 + 确认键能走完 4 个入口并触发 | 焦点跳过导航组 |
| 11 | 连点压力 | 4 个入口各连点 10 次，无崩溃、无 ANR、无重复导航叠层 | 崩溃 / ANR / 导航被连开多次 |
| 12 | 日志合规 | logcat 中无 `SecurityException`；日志只有 action 名，无位置/VIN/账号 | 出现敏感字段 |

**必须真机才能定、本文档不编造的 3 项**

| 未确认项 | 为什么要真机 | 验证方法 |
|---|---|---|
| `MUTE_CHANGED` 是 toggle 还是 set | 调研文档反编译看到 `NaviAudioManager.switchNaviMute()`（切换），但 action 名写的是 `MUTE_CHANGED`（像状态通知），名称与行为不一致 | 第 5、6 项连点两次看结果 |
| Android 9+ 隐式广播限制是否影响该 receiver | `targetSdk 28` 下，系统对**发送端**无限制，限制针对清单注册的接收端；但个别 ROM 会额外收紧 | 第 2、7 项通过即视为不受影响 |
| 是否必须 `intent.setPackage("ecarx.naviservice")` | 若该 ROM 上有多个应用注册同名 action，不限定包名会广播给所有接收者 | 第 2 项通过且 logcat 无多余接收者日志，则保持不限定（与原型行为一致）；出现副作用再加 `setPackage` |

---

**文档状态**：架构定稿，待实现。实现阶段只填 §1 的 8 个文件，不改本文件的分层与契约；如真机第 6 项推翻 toggle 语义，先回 PM 改契约再动代码。
