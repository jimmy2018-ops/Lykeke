# 架构三件套设计规格书（Lykeke 车机桌面 一体化 · 全面重做版）

面向**多平台车机**独立实现的「工具箱 + 卡片桌面」一体化架构。

**目标平台（四类，详见 [车机适配矩阵.md](车机适配矩阵.md)）**：

| 平台 | 芯片 | 系统 | API | 定位 |
|---|---|---|---|---|
| CS11 安卓车机 | 恩智浦 IMX6 系列 + 安卓层 | Android 4.4+ | **19（硬件下限，不可上抬）** | 主力目标 |
| E03 车机 | 联发科 | Android（版本未确认） | ≥19 | 兼容 |
| 820A 车机 | 高通骁龙 820A | Android（版本未确认） | ≥19 | 兼容 |
| E01 车机 | 联发科 | Android（版本未确认） | ≥19 | 兼容 |
| ~~CS11 Linux 车机~~ | 恩智浦 IMX6D/6Q | Linux，无安卓层 | — | **不支持（装不了 APK）** |

**本版为全面重做版**，覆盖三款桌面参考软件已确认的全部可复刻功能。
明确排除项见第 5 节。

---

## 0. 单 APK 多平台策略（用户确认的方案 A）

**一个 APK 覆盖全部安卓车机**，`minSdk 19` 保证 CS11 安卓 4.4+ 能装。
功能按 `Build.VERSION.SDK_INT` 在**运行时**判定，不按车机型号硬编码。

### 0.1 分层解锁规则

```
domain/CapabilityGate.java  ← 唯一的能力判定入口（单例，启动时算一次并缓存）
  ├─ MIN_API_19  全部功能可用（CS11 安卓）
  ├─ MIN_API_21  BLE 扫描走 BluetoothLeScanner（否则走已废弃的 startLeScan）
  ├─ MIN_API_23  运行时权限申请（否则安装时权限）
  ├─ MIN_API_26  ActivityView 小窗 / NotificationChannel / 自适应图标
  └─ 平台签名类  虚拟屏 / 仪表投屏 / 系统写入 —— 任何版本都不做
```

### 0.2 硬性规则

1. **禁止**在 UI 层写 `if (Build.VERSION.SDK_INT >= xx)`。判定只能发生在 `CapabilityGate`，
   UI 层只问 `gate.can(FEATURE_X)`。
2. **禁止**按车机型号（CS11 / E03 / 820A）分支。只按系统能力分支——因为 E03/820A 的
   确切安卓版本未确认，按型号分支必然出错。
3. 低版本车机上不可用的功能：**界面保留，控件置灰，点击弹提示**「本车机系统版本不支持」。
   不允许隐藏功能——用户需要知道有这个功能、只是他的车机用不了。
4. `CapabilityGate` 的判定结果必须可单测（纯函数，输入 SDK_INT 输出能力集）。

---

## 1. 模块划分（三层隔离，严禁互穿）

```mermaid
graph TD
    subgraph UI ["UI 表现层 (Presentation)"]
        LauncherActivity["desktop/LauncherActivity (卡片桌面容器)"]
        MainActivity["MainActivity (工具箱控制台)"]
        ToolboxWiring["ui/ToolboxWiring (磁贴装配)"]
        ToolboxTileView["ui/ToolboxTileView (单磁贴渲染)"]
        ToolboxGrid["ui/ToolboxGrid (两列网格排布)"]
        LauncherPages["desktop/LauncherPages + ModeSwipeContainer (三模式容器)"]
        subgraph Pages ["桌面三模式 (横向翻页)"]
            WallpaperModeView["WallpaperModeView (壁纸模式)"]
            VehicleModeView["VehicleModeView (车辆模式)"]
            MapModeView["MapModeView + MapBackdropView (地图模式)"]
            AppDrawerView["AppDrawerView (应用抽屉)"]
            MusicPageView["music/MusicPageView (音乐全屏页)"]
        end
        subgraph Cards ["卡片与自绘视图"]
            AmapGuideCardView["AmapGuideCardView (导航引导卡)"]
            MusicCardView["MusicCardView (正在播放卡)"]
            WeatherCardView["WeatherCardView (天气卡)"]
            TireCardView["TireCardView (胎压卡)"]
            VehicleCardView["VehicleCardView (车辆状态卡)"]
            ClockTileView["ClockTileView (时钟磁贴)"]
            WidgetCardView["WidgetCardView (浮动小卡)"]
            TempDialView["climate/TempDialView (温度旋钮)"]
            TireTopView["tire/TireTopView (胎压车模)"]
            SeatLevelView["climate/SeatLevelView (座椅档位条)"]
            FanLevelView["climate/FanLevelView (风扇档位条)"]
            LyricWipeTextView["music/LyricWipeTextView (歌词擦除)"]
            WallpaperView["wallpaper/WallpaperView (壁纸/视频壁纸)"]
        end
        DockBarView["desktop/DockBarView (槽位式底栏)"]
        DesignerOverlayView["desktop/DesignerOverlayView (设计画布)"]
        FloatWindow["floatball/FloatWindowService (悬浮小窗)"]
        PageOverlay["ui/PageOverlay (全屏页弹层)"]
    end

    subgraph Domain ["业务领域层 (Domain)"]
        AmapBridge["amap/AmapBridge (高德广播总线)"]
        Camera360Controller["camera360/Camera360Controller (360 环视联动)"]
        CustomKeyManager["keys/CustomKeyManager (方控拦截派发)"]
        LauncherManager["desktop/LauncherManager (应用路由)"]
        NavBarController["desktop/NavBarController + DockBarController (底栏编排)"]
        MusicCore["music/Music + MusicPageController (多源音乐编排)"]
        CoverLoader["music/CoverLoader + CoverSearch (封面加载)"]
        NowPlaying["music/NowPlaying (正在播放态)"]
        HudDelivery["hud/HudDelivery + Chunker (HUD 分帧下发)"]
        DayNightController["daynight/DayNightController (日夜模式)"]
        WallpaperController["wallpaper/WallpaperController (壁纸/视频壁纸)"]
        DriveModeController["drive/DriveModeController (驾驶模式)"]
        TaskScheduler["task/TaskScheduler (定时任务)"]
        ClimateModel["climate/ClimateModel (空调界面状态机)"]
        TireModel["tire/TireModel (胎压界面状态机)"]
        LanTransfer["lan/LanTransferServer (局域网传输编排)"]
        DesignerController["designer/DesignerController (桌面版式编排)"]
        SignalSources["domain/VehicleSignalSources + NaviClientFactory (选源与构造收口)"]
        CapabilityGate["domain/CapabilityGate + FeatureFlags (能力门)"]
        ToolboxTiles["domain/ToolboxTiles (工具箱磁贴目录：顺序即焦点顺序)"]
    end

    subgraph Data ["数据与平台层 (Data & Platform)"]
        AmapBroadcastReceiver["amap/AmapBroadcastReceiver"]
        CarSignalReceiver["camera360/CarSignalReceiver (档位信号)"]
        PlayingListener["music/PlayingListener (通知监听)"]
        LocalMusicScanner["music/LocalMusicScanner (扫盘)"]
        StorageRepository["storage/StorageRepository (强制 commit)"]
        Http["net/Http / Tls12 / Json"]
        HudChannel["hud/HudChannel (本机目录 / SPP / BLE)"]
        CoverServer["cover/CoverServer (本机 HTTP)"]
        PlatformProbe["data/PlatformProbeImpl (平台探测)"]
        EcarxSources["data/Ecarx*SignalSource (820A 只读信号源)"]
    end

    UI --> Domain
    Domain --> Data
```

> **早期迭代新增模块边界**：下述旧 Domain → Data 与 domain 工厂出口是历史实现说明，不授权新模块反向依赖。氛围灯执行 §2.24.8：domain 仅依赖契约；独立非 UI composition 根选择并注入 data；UI 不装配 data。按实际职责判断 UI，不能用 `desktop` 包名规避。

### 1.1 职责与访问边界

| 层 | 目录 | 只做 | 严禁 |
|---|---|---|---|
| UI 表现层 | `ui/` | 绘制、事件分发、焦点遍历、动画 | 直接读写文件、解析原始 Intent、发 HTTP、碰 SharedPreferences |
| 业务领域层 | `domain/` | 状态机、编排、协议转换、槽位模型 | 直接碰 SharedPreferences、直接注册 Receiver、new View |
| 数据与平台层 | `data/` | 系统广播、通知、HTTP、落盘、蓝牙 | 知道任何界面细节 |

### 1.2 跨层唯一通道
- UI → Domain：只调 domain 类的公开方法 / 注册 listener
- Domain → Data：只调 data 类的公开方法
- **禁止** UI 直接 new data 类；**禁止** data 类 import ui 包任何类型

#### 1.2.1 收口出口（P5 交付，`desktop/` 已零 data/storage import）

UI 侧要拿 data 实现或碰配置，一律走下面四个 domain 出口，不再自己 `new` / `getInstance`：

| 出口 | 收口的东西 | 调用方 |
|---|---|---|
| `domain/VehicleSignalSources` | 胎压 / 车门 / 能量 / 里程 / 灯光信号源的**选源规则**（820A 原生 vs OBD 蓝牙）与构造 | `TireHost` / `DoorHost` / `EnergyHost` / `MileageHost` / `LightingHost` |
| `domain/NaviClientFactory` | 仪表投屏客户端与导航指令下发器的构造 | `DashboardCastHost` / `NaviQuickHost` |
| `domain/ISettingsStore` + `SettingsStores` | 配置读写原语（键值对），实现仍是 `storage/StorageRepository`（`commit()` 同步落盘） | `LauncherManager` / `NavBarController` / `WidgetPositionStore` / `WallpaperBackdropView` / `WallpaperModeView` / `WallpaperDimSettings` |
| `domain/CapabilityGate` | 平台能力判定 | 全体 |

> 口径：**只断直连，不重构数据流**。谁轮询、谁推卡片、谁落盘一概未变；
> 变的只是「UI 不再知道实现类叫什么」。
> 断电安全语义不变：`ISettingsStore` 的实现仍走 `commit()` 同步写闪存。

> **平台豁免（项目经理准予，详见项目约定.md §4）**：此豁免**仅限** Framework 实例化的 Service 类，目前两处：
>
> - ① `music/PlayingListener`（`NotificationListenerService`）由 Android Framework 实例化（继承该系统服务），无法构造注入，其 `static final CopyOnWriteArrayList<Callback>` 与 `static volatile NowPlaying current` 属平台标准跨组件通信。UI 层经其 `addCallback` / `removeCallback` / `current()` / `enabled()` 公开静态 API 读写播放态为合法通道，不构成本条红线。
> - ② `ui/KeyCaptureService`（`AccessibilityService`，由系统在用户授权后绑定）同样由 Framework 实例化，无法构造注入；其键码经 `data/KeyCaptureAccessibilitySource.deliver(int)` 静态桥落进 data 层缓冲，`data` 侧只以字符串常量 `SERVICE_CLASS` 记录类名、不 import `ui` 包，本条红线照旧成立。
>
> 其余 data 类仍禁止 UI 直连。

---

## 2. 接口契约（Interface Contracts）

### 2.1 高德广播总线 `IAmapBridge`
```java
public interface IAmapBridge {
    void startListening();
    void stopListening();
    void registerGuideListener(GuideListener l);
    void unregisterGuideListener(GuideListener l);
    void registerTmcListener(TmcListener l);      // 早期迭代新增
    void unregisterTmcListener(TmcListener l);    // 早期迭代新增

    interface GuideListener {
        void onGuideUpdate(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime);
        void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus);
        void onDayNightModeChanged(int mode);   // 0 日间 / 1 夜间
    }

    /** 早期迭代：路况色带段。单独接口，不动 GuideListener 的三个既有实现。 */
    interface TmcListener {
        void onTmcUpdate(int segCount, int[] levels);   // levels 为原始整数直译，等级语义归 hud/Tmc
    }
}
```

**TMC 段契约（早期迭代定案）**

- 触发判据 = `EXTRA_TMC_SEGMENT` **extra 存在**，不要求 `KEY_TYPE == 13011`（真实广播形态未在真机验证，容错优先）。
- `amap` 包**只做语法解析**：四种载荷形态（`int[]` / `byte[]` / 以 `[` 开头的 JSON 串 / 逗号·竖线·空格分隔串）
  一律解成整数序列，越界值**原样透传**，不钳制、不猜测语义。
- 段数上限 `MAX_TMC_SEGMENTS = 64`，超出截断（防一条伪造广播撑爆渲染与蓝牙链路）。
- 等级语义（`0` 畅通 / `1` 缓行 / `2` 拥堵 / `3` 严重拥堵 / 其余未知）由消费方 `hud/Tmc.normalize` 定义。
  `amap` **不得 import `hud`**。

### 2.2 导航栏槽位 `INavBarController`（桌面底栏的实际契约）

> 早期版本这里写的是 `IDockSlotManager`，但代码里从未出现该类。底栏编排的真实实现在
> `desktop/INavBarController`（槽位增删排序）+ `desktop/IDockBarController`（沉浸式显隐），
> 本节按实际代码订正。

```java
public interface INavBarController {
    // 槽位类型（早期迭代起：槽位 = 类型 + 载荷，不再是纯动作 token）
    String SLOT_TYPE_ACTION = "action";    // 绑一个动作 token，全 Dock 最多 slotCount() 个
    String SLOT_TYPE_CLOCK = "clock";      // 显示当前时间与日期，全 Dock 最多 1 个
    String SLOT_TYPE_LYRIC = "lyric";      // 显示当前一行歌词，全 Dock 最多 1 个

    int slotCount();                       // 恒为 4
    String typeAt(int slotIndex);          // 越界返回 null
    String actionAt(int slotIndex);        // 仅 ACTION 槽有动作；时间/歌词槽返回 null
    int maxCountOf(String type);           // ACTION=slotCount()，CLOCK/LYRIC=1，未知=0
    int countOf(String type);
    boolean canAdd(String type);           // countOf(type) < maxCountOf(type)
    boolean setSlotType(int slotIndex, String type);   // 超限/越界/未知类型返回 false 且不改数据
    void moveSlot(int fromIndex, int toIndex);
    void resetToDefault();
    boolean isReorderMode();
    void enterReorderMode();
    void exitReorderMode(boolean save);    // save=false 放弃本次调整（快照含类型与载荷）

    // 早期迭代：触摸导航的两个动作（与槽位数据无关，挂在同一接口上只因「出口只该有一处」）
    boolean goBack();                      // 收起最内层叠加层；没有可收的返回 false
    boolean goHome();                      // 一步到家：收起全部叠加层，焦点回当前模式磁贴
}

/**
 * 导航动作宿主（`NavBarController` 的 `NavigationTarget`）：domain 层不许 new View，
 * 所以两个动作转发给桌面实现。`goBack()` 直接复用 `handleBack()`（与实体 BACK 同一策略），
 * `goHome()` 复用 `closeDockOverlays()`（与 Dock「主页」同一条路）。
 */
public interface NavigationTarget {
    boolean onBackRequested();
    boolean onHomeRequested();
}

/** 底栏沉浸式（不隐藏状态栏，只把内容铺到系统栏下面）。 */
public interface IDockBarController {
    void applyImmersive(Activity activity);
    void clearImmersive(Activity activity);
    boolean isApplied();
}
```

数据流：`NavBarController` 经 `domain/ISettingsStore` 落盘槽位「类型 + 载荷」（`commit()` 同步写）→
`DockBarView` 把槽位段委托 `DockQuickSlotRow` 按类型渲染（ACTION → `DockQuickButton`、
CLOCK → `DockClockSlot`、LYRIC → `DockLyricSlot`）→ 重排模式下左 / 右移动槽位、上 / 下循环槽位类型，
退出时一次性落盘。

落盘串格式：`nav_bar_slots` = `type:payload` 逗号分隔，如
`action:camera360,clock:,action:media,lyric:`。解析器**同时认**旧的纯 token 串
`camera360,home,media,apps`（等价于 `action:` + 原 token），无版本 key、无迁移分支，
下一次写操作自然升级为新格式——这是「老配置零丢失」的全部实现。

### 2.2.1 底栏应用槽位 `IDockAppSlots`（P1-1 / P1-2 新增契约）

> `INavBarController` 的槽位自早期迭代起可绑三种类型（动作 / 时间 / 歌词），
> 但动作类型仍只能绑 7 个固定动作 token（360 / 回家 / 音乐 / 应用 /
> 最近 / 音量 / 设置），**放不进任意 App**。`LauncherManager` 里的
> `getDockApps / saveDockApps / buildDefaultDockApps` 早已写好并有单测，但全工程零调用方，
> 这就是缺口文档 §2 #2 / #3 记的「能力已写好、只差接线」。本节定义接线用的契约。

**设计约束（不可破）**

1. **不动 `INavBarController`**：它已被 4 处调用、单测覆盖、文档登记。新增能力走新接口，
   旧接口一行不改。
2. **两种槽位并存**：动作槽位（`INavBarController` 那 4 个）与应用槽位（本接口）分别落盘，
   各自独立 key，互不覆盖。
3. **不引权限**：读取已安装应用用 `PackageManager.queryIntentActivities`，图标用
   `ResolveInfo.loadIcon`，都不需要任何新权限。
4. **不复制图标资产**：图标在运行时从 `PackageManager` 取（系统 / 目标应用自带），
   本仓库不存任何原软件图标位图（C 类红线）。取不到时由 `AppIconPlate` 在浅色底衬上
   画一个通用应用轮廓（窗口框 + 底线），不指向任何具体软件。
5. **无触摸屏**：应用选择弹层必须能只靠方向键 + 确认键走完，不做拖拽。

```java
public interface IDockAppSlots {

    /** 应用槽位最多几格（含动作槽位后底栏总宽仍放得下）。 */
    int MAX_APP_SLOTS = 4;

    /** 当前应用槽位清单，顺序即显示顺序；返回快照，调用方不得直接改。 */
    List<AppItem> getSlots();

    /**
     * 覆写应用槽位清单并立即 commit() 落盘。
     *
     * <p>超长截断到 {@link #MAX_APP_SLOTS}、去掉重复包名、丢掉包名空白的条目；
     * 保存前不校验应用是否真的装了（卸载后槽位不清空，渲染时置灰，用户可再挑掉）。
     *
     * @return 实际落盘后的清单（已清理）
     */
    List<AppItem> saveSlots(List<AppItem> apps);

    /** 恢复默认槽位（高德 / 音乐 / 360 / 设置），立即落盘。 */
    void resetToDefault();

    /** 注册变化回调，新注册者立刻拿到当前清单。 */
    void addListener(Listener l);

    void removeListener(Listener l);

    interface Listener {
        /** @param slots 最新清单，可能是空表（表示底栏不显示应用槽位） */
        void onSlotsChanged(List<AppItem> slots);
    }
}
```

**落盘格式**：只存 `packageName + label`（`AppItem` 已有字段），Gson 序列化成 JSON 数组，
key 为 `dock_app_slots`。不存图标、不存 `Intent`、不存任何用户身份字段。

**应用图标解析的口径**（新增 `desktop/AppIcons`，纯函数 + 一次 `PackageManager` 查询）：

| 情况 | 表现 |
|---|---|
| 应用已安装且有图标 | 用该应用自己的图标（运行时读取，不入库） |
| 应用已安装但无图标 | `AppIcons` 返回 null，界面由 `AppIconPlate` 画通用应用轮廓（浅色板上） |
| 应用已卸载 | 槽位置灰 + 保留名称，点击提示「应用未安装」，提供移除入口 |
| 取图标抛异常 | 同「无图标」：返回 null → 通用轮廓，不崩 |

**桌面快捷方式（P1-2）的口径**：不新开数据模型，直接复用本接口——「桌面网格里放一个 App」
与「底栏放一个 App」在存储层是同一份 `AppItem`，只是落到不同 key（`dock_app_slots` /
`desktop_shortcuts`）。P1-1 只做底栏应用槽位，已交付；P1-2 的详细契约见 §2.2.2。

**数据流**

```mermaid
sequenceDiagram
    participant U as 用户（方向键）
    participant V as desktop/DockAppPickerView
    participant S as desktop/DockAppSlots
    participant SP as domain/ISettingsStore
    participant B as desktop/DockAppSlotView
    participant PM as PackageManager

    U->>V: 选一个应用 → 确认
    V->>S: saveSlots(list)
    S->>S: 截断 / 去重 / 去空
    S->>SP: putString("dock_app_slots", json)  // commit() 同步落盘
    S-->>B: onSlotsChanged(slots)
    B->>PM: loadIcon(pkg)（取不到回落自绘占位）
    B->>B: 渲染槽位（按方向键聚焦）
```

### 2.2.2 桌面快捷方式 `IDesktopShortcuts`（P1-2 新增契约）

> 与 §2.2.1 的差别只有两处：**上限不同**（桌面网格放得下更多）与**落盘 key 不同**。
> 数据模型、清理规则、图标口径、回调机制**完全复用** §2.2.1，不写第二套。

**为什么要独立接口而不是给 `IDockAppSlots` 加参数**

1. 两个清单的生命周期不同：底栏是「常驻一排」，桌面快捷方式是「随手放一个」，用户会频繁增删后者。
2. 上限不同：底栏含动作槽位后总宽有限，桌面磁贴行容量更大。
3. 两者都必须能单独清空而不影响对方——若共用一个 key，清桌面会把底栏一起清掉。

```java
public interface IDesktopShortcuts {

    /** 桌面快捷方式最多几个（磁贴行 + 小卡行的合计容量）。 */
    int MAX_SHORTCUTS = 8;

    /** 当前快捷方式清单，顺序即显示顺序；返回快照，调用方不得直接改。 */
    List<AppItem> getShortcuts();

    /**
     * 覆写清单并立即 commit() 落盘。
     *
     * <p>清理规则与 {@link IDockAppSlots#saveSlots} 完全一致（截断到 {@link #MAX_SHORTCUTS}、
     * 去重、丢空包名），实现复用同一个清理函数，不许各写一份。
     *
     * @return 实际落盘后的清单（已清理）
     */
    List<AppItem> saveShortcuts(List<AppItem> apps);

    /** 清空全部快捷方式并立即落盘；空表是合法状态。 */
    void clearAll();

    /** 注册变化回调，新注册者立刻拿到当前清单。 */
    void addListener(Listener l);

    void removeListener(Listener l);

    interface Listener {
        /** @param shortcuts 最新清单，可能是空表 */
        void onShortcutsChanged(List<AppItem> shortcuts);
    }
}
```

**实现约束**

- 落盘 key 固定为 `desktop_shortcuts`，与 `dock_app_slots` 严格分开。
- 只存 `packageName + label`，不存图标、不存 `Intent`。
- 清理函数必须与 `DockAppSlots` 共用同一份实现（抽成同包内的静态方法），不许复制粘贴。
- 空表合法：清空后重启仍为空，不回落任何默认。
- 坏 JSON 回落空表（**不是**默认表——桌面快捷方式没有「出厂默认」这一说，
  出厂就是空的，不能凭空给用户塞 8 个格子）。

**渲染位置**：桌面壁纸模式的 `tilesSmallRow`（小卡行）末尾，一块快捷方式占一格
（复用 `designer/IDesignerController.SIZE_SMALL` 的格子尺寸）。**不进设计器白名单**——
设计器管的是 4 个固定磁贴，快捷方式是用户数据，混进白名单会让「磁贴 token」这个概念失真。

**入口**：与 P1-1 共用 `desktop/DockAppPickerView`，但构造时传不同的清单来源与上限；
在桌面「更多」菜单里新增一行「桌面快捷方式」。**不新增第二个选择弹层**。

**数据流**

```mermaid
sequenceDiagram
    participant U as 用户（方向键）
    participant M as desktop/QuickMenuView
    participant V as desktop/DockAppPickerView
    participant S as desktop/DesktopShortcuts
    participant SP as domain/ISettingsStore
    participant R as desktop/TileLayoutHelper

    U->>M: 选「桌面快捷方式」
    M->>V: 打开弹层（清单来源 = DesktopShortcuts，上限 = 8）
    U->>V: 勾选 / 取消
    V->>S: saveShortcuts(list)
    S->>SP: putString("desktop_shortcuts", json)  // commit() 同步落盘
    S-->>R: onShortcutsChanged(shortcuts)
    R->>R: 按小卡格尺寸排进 tilesSmallRow
```


### 2.3 空调界面状态机 `IClimateModel`
```java
public interface IClimateModel {
    /** 界面只读这一份快照 */
    ClimateState getState();
    void setPower(boolean on);
    void setDriverTemp(float c);          // 16.0 ~ 30.0，步进 0.5
    void setPassengerTemp(float c);
    void setFanLevel(int level);          // 0 ~ 7
    void setAc(boolean on);
    void setAuto(boolean on);
    void setSync(boolean on);
    void setCirculation(boolean inner);
    void setDefrostFront(boolean on);
    void setDefrostRear(boolean on);
    void setSeatHeat(int zone, int level);   // zone: 0 主驾 / 1 副驾
    void setSeatVent(int zone, int level);
    void addListener(ClimateListener l);
}
```
> `ClimateModel` 只维护界面状态与本地缓存。**没有数据源时进入演示态**（界面可点、有本地记忆）；
> 探测到公开只读通道后由 `data/VehicleSignalSource` 注入真实值，`domain` 接口不变。

### 2.4 胎压界面状态机 `ITireModel`
```java
public interface ITireModel {
    TireState getState();                 // 四轮压力 + 单位 + 状态
    void setUnit(int unit);               // 0 bar / 1 psi / 2 kPa
    void addListener(TireListener l);
}
```
> 同上：无数据源时按「传感器离线」渲染，不编造数值。

### 2.5 壁纸 `IWallpaperController`
```java
public interface IWallpaperController {
    /** 静态壁纸： assets 自绘 PNG 或用户自选图 */
    void setStaticWallpaper(int index);
    /** 视频壁纸：本地视频，静音循环 */
    void setVideoWallpaper(String path);
    /** 动态壁纸：自绘矢量动画 */
    void setLiveWallpaper(int index);
    int getCurrentIndex();
    void addListener(WallpaperListener l);
}
```

#### 2.5.1 用户自选本地图片做壁纸（P1-4 增量）

> 现有 `IWallpaperController` 只认内置 9 张（索引 0~8），**放不进用户自己的图**。
> 但 `docs/新版式设计方向.md` §6 已把「用户自选本地图片」列为本轮该做、代码却未落地。
> 本节定义增量契约：**扩一个枚举值 + 三个方法，不改既有方法签名**。

**为什么要新增 `WallpaperKind.CUSTOM` 而不是复用 `STATIC`**

索引 0~8 与内置资源是硬绑定的（`WallpaperBitmaps.RES_IDS` 是一张定长数组），
把用户图塞进索引区间会出现「第 3 张是内置还是用户图」的二义性，且用户换图后索引会串。
新增一档、单独存一个路径，语义清晰、旧配置零迁移成本（老车机读不到 CUSTOM 就仍是 STATIC）。

```java
public enum WallpaperKind {
    STATIC("static", 0),   // 内置 9 张
    VIDEO("video", 1),     // 本地视频
    LIVE("live", 2),       // 自绘动态
    CUSTOM("custom", 3);   // 用户自选本地图片（P1-4 新增）
}
```

```java
/** 壁纸控制器增量方法（追加到 IWallpaperController，既有方法一个不改）。 */
public interface IWallpaperController {

    /**
     * 用户自选本地图片做静态壁纸。
     *
     * <p>路径必须是存在的图片文件（扩展名白名单 jpg / jpeg / png / webp），
     * 否则**整体忽略、保持当前态不变**——不要静默回落内置图，用户会觉得"选了没用"。
     *
     * @param path 图片绝对路径；为空 / 不存在 / 扩展名不符时不生效
     * @return true 已生效并落盘；false 路径非法，未做任何改动
     */
    boolean setCustomWallpaper(String path);

    /** 当前自选图片路径；非 CUSTOM 态返回 null。 */
    String getCustomPath();

    /**
     * 清掉自选图并回到内置第 0 张。
     *
     * <p>给"想换回内置图"的用户一个明确出口，不必靠猜。
     */
    void clearCustomWallpaper();
}
```

**图片选取口径**

| 步骤 | 做法 |
|---|---|
| 打开选择器 | `Intent.ACTION_GET_CONTENT` + `type="image/*"`（API 1 起可用，无需新权限） |
| 拿到 URI | 用 `ContentResolver.openInputStream` 复制到 `getFilesDir()/wallpaper/custom.<ext>` |
| 为什么复制 | 用户可能从 U 盘 / 相册选，原 URI 重启后可能失效；复制到应用私有目录才断电可靠 |
| 体积上限 | 复制时若原图 > 8MB，先降采样到屏幕长边再存（老车机内存 + 闪存都有限） |
| 权限 | **不新增任何权限**。`ACTION_GET_CONTENT` 由系统选择器授权，不需要 `READ_EXTERNAL_STORAGE` |
| 安全性 | 只接受 `image/*`，不解析 SVG / 不执行任何内容；文件名固定，不接受用户输入的路径片段 |

**渲染口径**（沿用现有 `WallpaperView` 的 STATIC 管线，不新写一套绘制）

- CUSTOM 态与 STATIC 态共用 `centerCrop` + `RGB_565` + 后台解码 + 位图缓存。
- 解码入口从 `WallpaperBitmaps.decode(context, index, w, h)` 扩一个
  `decodeFile(File, w, h)`，两条路径共用同一份降采样与 OOM 兜底逻辑。
- 解码失败（文件被删 / 损坏）→ 回落内置第 0 张并落盘改正，不留黑屏。

**旧配置兼容**：`WallpaperKind.fromToken` 未知值仍回落 `STATIC`，
因此老版本 APK 或老配置读到 `custom` 只会显示内置壁纸，不会崩。

**明确不做**：不引第三方图片库（Glide/Picasso 等）、不做图片裁剪界面、
不做多图轮播（那是 P4-4）、不改内置 9 张的索引语义。

### 2.6 方控拦截 `ICustomKeyManager`
```java
public interface ICustomKeyManager {
    boolean handleKeyEvent(int keyCode, int eventAction);
    void setKeyAction(int keyCode, int actionId);
    int getKeyAction(int keyCode);
    boolean isValidAction(int actionId);

    int ACTION_NONE = 0;
    int ACTION_MUTE = 1;         int ACTION_NEXT_TRACK = 2;  int ACTION_PREV_TRACK = 3;
    int ACTION_TOGGLE_360 = 4;   int ACTION_HOME = 5;
    int ACTION_VOICE = 6;        int ACTION_DRIVE_MODE = 7;  int ACTION_SCREEN_OFF = 8;
    int ACTION_NAVI_CAST = 9;
    int ACTION_MAX = ACTION_NAVI_CAST;
}
```

> action 常量区由项目经理统一维护。新增动作只能在 `ICustomKeyManager` 里追加，
> 业务层不得另立一套同义常量。`CustomKeyManager.executeAction` 的 switch 分支
> 与常量一一对应，未实现的分支显式走 `default`，不留空 case。

### 2.7 本地音乐扫盘 `ILocalMusicScanner`
```java
public interface ILocalMusicScanner {
    /** 后台扫描，分批回调，避免首屏卡顿 */
    void scan(ScanCallback cb);
    interface ScanCallback {
        void onBatch(List<LocalSong> batch);   // 每 50 首一回
        void onFinished(int total);
    }
}
```

### 2.8 日夜模式 `IDayNightController`
```java
public interface IDayNightController {
    int SCHEDULE_MANUAL = 0;     // 手动：只认 setManualMode
    int SCHEDULE_TIMED  = 1;     // 定时：按 setSwitchTime 配的起止时间（默认）
    int SCHEDULE_SENSOR = 2;     // 跟随光感 / 系统 UiMode，无光感时降级为定时

    void start(Listener l);      // 新注册的监听立刻收到一次当前模式
    void stop();                 // 取消闹钟并摘掉全部监听
    int currentMode();           // 0 日 / 1 夜 / -1 未判定
    void setManualMode(int mode);
    void setScheduleMode(int mode);
    int scheduleMode();
    void setSwitchTime(int dayHour, int dayMin, int nightHour, int nightMin);

    interface Listener {
        void onModeChanged(int newMode);
        void onError(String reason);   // 已本地化的人话说明
    }
}
```
读取当前落盘配置（给日夜设置页回填用，P1-3 新增，实现在 `DayNightController`）：
`dayStartHour()` / `dayStartMinute()` / `nightStartHour()` / `nightStartMinute()`。
界面只经控制器读写，不碰 `DayNightSettings` 背后的存储；时间合法性唯一口径是
`DayNightSettings.isValidTime`。

数据流：`ui/DayNightSettingsPage` 调 `setScheduleMode` / `setSwitchTime` →
`DayNightController` 校验并 `commit()` 同步落盘 → 重排下一次切换闹钟 →
`DayNightApplier` 应用到桌面 / 工具箱；设置页再从四个只读 getter 回读确认。

### 2.9 主题系统 `IThemeApplier`（P12 交付，批 A 简化为日夜两档）
```java
public interface IThemeApplier {
    void apply();                        // 应用当前主题色（按当前日夜档重算）
    ThemeColors currentColors();          // 当前生效的主题色
    void onDayNightChanged(int mode);     // 日夜切换通知
    void addListener(Listener l);         // 新注册者立刻拿到当前值
    void removeListener(Listener l);
    interface Listener { void onThemeChanged(ThemeColors colors); }
}
```
数据流：daynight 模块通知日夜档→ThemeApplier.apply() 取 ThemeColors.dayColors() / nightColors()→
回调 LauncherTheme 上色。主题只有日夜两档，无预设维度、无用户可选项、不落盘。

### 2.10 应用更新 `IUpdateChecker`（P12 交付）
```java
public interface IUpdateChecker {
    void check(Callback cb);              // 异步检查 GitHub Releases
    interface Callback {
        void onUpdateAvailable(UpdateInfo info);
        void onUpToDate();
        void onError(String reason);
    }
}
```
数据流：UpdateChecker GET GitHub `/repos/{owner}/{repo}/releases/latest`→语义版本比较→
UpdateManager 状态机(检查/下载/安装)→ApkDownloader 流式落盘 cacheDir/update→
ApkInstaller 引导安装(ACTION_VIEW+package-archive，API 24+ 走 FileProvider)。
分档：FEATURE_INSTALL_PACKAGES_PERM(26+)/FEATURE_FILE_PROVIDER(24+) 走 ICapabilityGate。

### 2.11 HUD 设置页 `IHudSettings`（P2-1 新增）

> **先说清现状（这是缺口文档 §2 #8 记的「半截」）**：
> `hud/HudSettings` 有 `sppAddress` / `bleAddress` 的读写方法，
> **但 `setSppAddress` / `setBleAddress` 全工程零调用方**（已核实）。
> 而 `desktop/HudHost.start()` 的第一句就是 `if (!HudSettings.hasAnyAddress(context)) return;`，
> 因此桌面上的 HUD 永远不连接 —— 用户以为配了就能用，实际一次都没连过。
> 工具箱里的「HUD」区只能当场选设备推一张图（`HudHelper.pushHud`），不会记住选择。
> 本节的契约就是补这一环：**让用户选的 HUD 设备被记住，并让桌面按它自动连**。

```java
public interface IHudSettings {

    /** 读当前配置快照，永不返回 null。 */
    HudConfig load();

    /**
     * 保存配置并立即 commit() 落盘。
     *
     * @return true 已落盘；false 入参非法（地址格式不对），一个字段都不写
     */
    boolean save(HudConfig config);

    /** 清空全部 HUD 配置（等于「不用 HUD」），立即落盘。 */
    void clear();

    /**
     * 当前这台车机实际会走哪条通道。
     *
     * <p>与 `HudController.chooseKind()` 同一套判定，但本方法<b>只回答不连接</b>，
     * 供设置页显示「本机将走 BLE / SPP / 不支持」。
     *
     * @return {@link #CHANNEL_SPP} / {@link #CHANNEL_BLE} / {@link #CHANNEL_NONE}
     */
    int effectiveChannel();

    int CHANNEL_NONE = 0;
    int CHANNEL_SPP = 1;
    int CHANNEL_BLE = 2;

    /** 配置快照（不可变）。 */
    final class HudConfig {
        /** SPP 通道设备地址；空串表示未配。 */
        public final String sppAddress;
        /** BLE 通道设备地址；空串表示未配。 */
        public final String bleAddress;
        /** 用户显式关掉 HUD 自动连（不删地址，只是别连）。 */
        public final boolean autoConnect;
    }
}
```

**硬性约束**

1. **不改 `HudSettings` 的公开方法**：它是既有配置入口，`HudHost` / `HudController` 已依赖它。
   `IHudSettings` 的实现<b>内部委托</b>给 `HudSettings`，不另存一份地址。
2. **地址校验唯一口径**：只接受 `AA:BB:CC:DD:EE:FF` 形态（6 组 2 位十六进制、冒号分隔），
   校验函数写一处，设置页与保存入口都调它。
3. **`autoConnect` 默认 true**：已有地址的用户升级后应继续自动连，不能因为加了这个开关就断掉。
   该键缺失时按 true 处理。
4. **不引权限**：蓝牙地址是字符串，读写落盘不需要任何权限。
   列已配对设备仍走既有 `BleHudChannel.bondedDevices()`（需 `BLUETOOTH`，已在清单里）。
5. **断电安全**：写入仍走 `StorageRepository`（`commit()` 同步写）。
6. **无触摸屏**：设置页所有控件可获焦，方向键遍历 + 确认键操作；地址选择用列表而非文本输入。
7. **不落任何可识别信息**：只存蓝牙 MAC，不存设备名、不存位置。

**数据流**

```mermaid
sequenceDiagram
    participant U as 用户（方向键）
    participant P as ui/HudSettingsPage
    participant S as domain/IHudSettings
    participant ST as hud/HudSettings（既有）
    participant SP as storage/StorageRepository
    participant H as desktop/HudHost

    U->>P: 选设备 → 确认
    P->>S: save(HudConfig)
    S->>S: 校验地址格式（唯一口径）
    S->>ST: setSppAddress / setBleAddress
    ST->>SP: commit() 同步落盘
    Note over H: 下次桌面可见时
    H->>ST: hasAnyAddress() == true
    H->>H: HudController.start() 按能力门挑通道
```

**明确不做**：不扫新设备（只用系统已配对列表）、不做多 HUD 同时连、不改 `HudController`
的重连策略、不动 `Lane` 出图逻辑。

### 2.12 关于页 `IAboutInfo`（P2-3 新增）

> **先说清这一页为什么必须有**：开源发布的门禁要求仓库含 `LICENSE`，
> 而 `README.md` 第 520 行至今写着「许可证由维护人在 Apache-2.0 与 MIT 之间确认后写入」——
> **这个选择还没做**。同时 `third_party/` 里已有三份许可证全文，App 内却无处可看。
> 关于页承担两件事：①让用户能看到版本号与开源许可 ②让「许可清单」只有一个真相来源，
> 不靠人肉同步 README、仓库文件和界面三份文本。

```java
public interface IAboutInfo {

    /** 应用版本名（如 "0.1.0"），读不到时返回空串。 */
    String versionName();

    /** 应用版本号（versionCode），读不到时返回 -1。 */
    int versionCode();

    /**
     * 开源许可清单（顺序即展示顺序）。
     *
     * <p>清单由 {@link #BUILT_IN} 一处维护，界面只负责渲染，不内联任何许可证名。
     *
     * @return 不可变清单，永不返回 null
     */
    java.util.List<LicenseEntry> licenses();

    /** 一条许可记录：组件名 + 许可证标识 + 可选主页。 */
    final class LicenseEntry {
        /** 组件名，如 "Gson"。 */
        public final String name;
        /** 许可证标识，如 "Apache-2.0" / "MIT" / "EPL-1.0"。 */
        public final String license;
        /** 主页或仓库地址；空串表示没有。 */
        public final String url;
        /** 该项目在仓库内的许可证全文路径；空串表示只有标识没有全文。 */
        public final String licenseAsset;
    }
}
```

**许可清单的唯一真相**：清单写在 `domain/AboutInfo` 的静态表里（纯 Java，可单测逐条核对），
`README.md` 的第三方表格与 `third_party/` 的文件必须与之一致。
新增依赖时只改这一处，再补 `third_party/` 全文。

**界面约束**

- 走 `ui/PageOverlay` 弹层，不新增 Activity。
- 无触摸屏：整页可获焦，方向键滚动 + 确认键展开许可全文。
- 不显示任何设备标识、不读定位、不发网络请求。
- 版本号从 `PackageManager` 读，**不硬编码**（硬编码必然与 `build.gradle` 漂移）。

**明确不做**：不做检查更新（已在 `UpdatePageView`）、不做使用统计、不做「评分/反馈」外链。



---

### 2.13 模式切换的按键路由（早期迭代定案）

桌面三模式（壁纸 / 车辆 / 地图）的左右切换由 `desktop/DesktopGestureHost` 统一出口。
早期迭代之前它把「冒泡上来的左右键」一律当切换命令吃掉，导致**系统焦点导航永远轮不到**：
壁纸模式右侧的胎压卡按任何方向键都到不了（无触摸屏车机上等于丢功能）。

**现行契约（不可破）：**

1. 左右键先走一次焦点导航：`focusSearch(方向)` 找得到可获焦邻居 → **移动焦点并吃掉按键**，不切模式。
2. 移不动（已在最左 / 最右）→ 才切模式；自动重复（长按）只在首次按下时切，不重复切模式。
3. 叠加层打开时（快捷菜单 / 应用抽屉 / 音乐全屏页 / 挑图器）← `keyGuard.blocksModeKey()`
   为真 → 一律不切模式（本分支一个字不动）。
4. 上下键行为不动；`DockBarView` 重排模式下的左右换位、上下换型、确认保存、返回取消优先级最高，
   先于本契约生效。
5. 焦点导航的判据照 Android 框架 `ViewRootImpl.performFocusNavigation` 口径：在 `modeContainer`
   的根视图内 `findFocus()` → `focusSearch(direction)` → 用
   `offsetDescendantRectToMyCoords` / `offsetRectIntoDescendantCoords` 校正矩形 → `requestFocus()`。

**验收判据（设备实测，缺一不可）：** 壁纸模式焦点在天气卡按右键 → 焦点到胎压卡且模式不变；
胎压卡（最右）再按右键 → 切车辆模式；天气卡（最左）按左键 → 切地图模式；
Dock 槽位间左右逐格移动、到最右才切模式；快捷菜单 / 抽屉 / 音乐页开着时左右键不切模式。

**诚实边界**：本契约依赖真实 View 焦点树，工程无 Robolectric，`moveFocus` **无法 JVM 单测**，
只能靠上列设备实测验收；不许写假单测凑覆盖率。

### 2.14 设计器退出契约（早期迭代定案）

`IDesignerController.exitEditMode(boolean save)` 的 `save` 参数必须有两个可达入口——
`save=true` 走 **MENU 键**（`DesignerOverlayView.handleEditActionKey`），落盘并 toast「布局已保存」；
`save=false` 走 **BACK 键**，回滚到进入编辑前的快照并 toast「已放弃本次布局修改」。
任何新增的退出入口都必须明确二选一，不允许出现「只能放弃、不能保存」的状态。

**背景（为什么写进契约）**：早期迭代复审发现 `DesignerController.exitEditMode(boolean)` 的
`save=true` 分支虽已实现，但全仓只有测试调用它，编辑态唯一出口是返回键 → `endEdit(false)`，
用户在设计器里做的每一次改动（换位 / 显隐 / 加卡删卡）结局都是被丢弃，`R.string.designer_saved`
成了不可达死文案。无触摸屏车机上设计器是**唯一**的布局自定义入口，故按 P0 修复：MENU 键由
「静默吞掉」改为「确认并保存」，HOME 键仍静默（编辑中途不许切模式），确认键仍是切显隐。

**诚实边界**：`DesignerOverlayView` 是 `FrameLayout` 子类，`onKeyDown` 需要 Android 运行时，
JVM 单测里是空实现桩，**不为它写单测**（早期迭代定案：禁止假测试）；本契约只靠设备按键实测验收。

### 2.15 槽位拖拽换位契约（早期迭代定案）

三处横排槽位（T1 `DockAppSlotRow` 底栏应用槽位 / T2 `DesktopShortcutRow` 桌面快捷方式 /
T3 `DockQuickSlotRow` Dock 快捷槽位）共用同一个拖拽器 `desktop/SlotDragReorder`（ui 层，≤200 行），
三处只实现它的 `Listener`（`onSwap` / `onDragEnd`），**不各写一套手感**。

**起拖与换位（不可破）：**

1. **起拖手势 = 长按**，时长取 `ViewConfiguration.getLongPressTimeout()`（不写死数字，跟随厂商 ROM）；
   长按监听**必须返回 true**，否则「长按起拖 + 抬手」会顺手把应用也打开。
2. **换位 = 拖起格的当前中心 x 落在哪一格**（`indexAtCenter`，中心包含法）。
   **不许**用「位移 ÷ 固定格宽」——Dock 快捷段是等权 1f、应用槽位是固定宽度，子视图宽度不等。
   都不包含时取中心最近的一格，故格列左侧恒为 0、右侧恒为 `count-1`。
3. **实时相邻换位**：过一格中线立刻换一格（`|from − to|` 恒为 1），抬手 `translationX = 0`。
4. **零动画**：不 new 动画器、不调 `animate()`、不缩放、不抬 Z（API 19 无 `setElevation`）、
   不 `bringChildToFront`（那会打乱「子视图下标 = 槽位下标」）。
5. **事件只走行容器**的 `onInterceptTouchEvent` + `onTouchEvent`；子视图上**只允许**挂长按监听。
   `DockAppSlotView` 的触摸监听已被 `motion/PressFeedbackMotion.attach(this)` 占用，
   任何 `child.setOnTouchListener(...)` 都会顶掉按压反馈 —— 一律不许。
6. 祖先容器（桌面边缘滑切在 `ModeSwipeContainer`）在起拖时被
   `parent.requestDisallowInterceptTouchEvent(true)` 挡住；**挡的是父容器，不是自己**
   （对自己调会把本行的 `FLAG_DISALLOW_INTERCEPT` 立起来，本行拦截从此失效，拖拽直接死掉）。
   拖拽中第二根手指落下即取消本次拖拽。

**三处落盘差异（其余全同）：**

| 处 | 拖拽期间 | 抬手（committed=true） | 取消（committed=false） |
|---|---|---|---|
| T1 | 只改工作副本 + 视图顺序，**不落盘** | `slots.saveSlots(工作副本)`（一次） | 按 `slots.getSlots()` 重画 |
| T2 | 同上 | `shortcuts.saveShortcuts(工作副本)`（一次） | 按 `shortcuts.getShortcuts()` 重画 |
| T3 | 每次换位调 `controller.moveSlot(from,to)`（重排模式只改内存） | 宿主 `endReorder(true)` | 宿主 `endReorder(false)`（整段回滚） |

**T3 抬手即确认退出重排模式**：触摸用户没有确认键（重排模式的确认 / 返回出口在
`DockBarView.dispatchKeyEvent`，那是按键路径）。从快捷菜单进重排 → 拖一格 → 抬手即确认落盘并退出，
语义与按键路径「确认键 = 确认退出」完全一致，**不新增触摸出口、不新增 UI**；要连续拖两格就再进一次。

**按键（DPAD）路径一字不改**：T1/T2 方向键在槽位间移动焦点、确认键触发；T3 重排模式下
LEFT/RIGHT 换位、UP/DOWN 换类型、确认/ENTER 确认退出、BACK 回滚（`DockBarView.dispatchKeyEvent`）。
拖拽是**叠加**在按键路径上的第二条路径，不是替代。三处的 `requestFocus()` 与 `setFocusable` 照旧。

**诚实边界**：`SlotDragReorder` 的触摸时序与视图重排需要真实 View 树，工程无 Robolectric，
**只对两个纯函数**（`indexAtCenter` / `moveInPlace`）写 JVM 单测（12 个用例）；
拖拽手感、落盘时机、零动画与按键回归全部只靠设备实测验收，不写假单测。

### 2.16 竖直手势分区与视频壁纸切换契约（早期迭代定案）

模式区（`ModeSwipeContainer`）上的**竖直滑**按「起手点落点 + 当前模式」分成三条互不重叠的出口。
横向手势（左/右边缘滑切模式）**行为与阈值一字未改**，竖直是新增的第三条路径。

**分区表（唯一判定处 = `desktop/VerticalGestureRouter`）：**

| 起手位置 | 方向 | 当前模式 | 动作 |
|---|---|---|---|
| 左/右边缘 48dp（`EDGE_WIDTH_DP`） | 水平 | 任意 | 切模式（**既有路径，本轮零改动**） |
| 下部 160dp 带（`BOTTOM_BAND_DP`，起手 `y ≥ 高度 − 160dp`） | 上滑 | 任意 | 打开应用抽屉 |
| 带外（中部） | 上 / 下 | 壁纸模式 + 视频壁纸态 | 上滑 = 下一条，下滑 = 上一条 |
| 带外（中部） | 上 / 下 | 车辆 / 地图模式，或非视频壁纸 | **放行**（无动作，行为与上一轮一致） |

**160dp 的来历**：Dock 占屏幕最底 `[512, 584]`（`nav_bar_height 72dp` + `nav_bar_margin 16dp`），
只认最底 48dp 会整条压在 Dock 底下收不到事件；160dp 带 = `y > 440`，其中 `[440, 512)` 是 Dock 之上
模式区真正能收到触摸的空白带，同时罩住桌面快捷方式行（T2）。T2 是横向拖拽、本手势是竖向，一笔只走一条路。

**契约与分层：**

1. `ModeSwipeContainer` 新增公有嵌套接口 `OnVerticalSwipeListener`
   （`boolean onVerticalSwipe(float startX, float startY, float dy)`，`dy` 向上为负）+ `setOnVerticalSwipeListener(...)`。
   **只新增**，既有 `setOnSwipeListener` / `getMode` / `setMode` 签名不变。
2. 竖直手势在**越阈值那一帧触发一次**（`VERTICAL_SWIPE_DP = 48`），**不做跟手**；
   出口返回 false 时容器**不吞事件**，子视图照常收到后续 MOVE / UP。
   事件仍只走容器既有的 `onInterceptTouchEvent` / `onTouchEvent` 链，**不许 `setOnTouchListener`**
   （`motion/PressFeedbackMotion.attach` 已占用子视图的触摸监听）。
3. 分层：`GestureZones`（分区算术）与 `wallpaper/VideoRotation`（下标算术）是**纯 Java，零 Android import**；
   `DesktopGestureHost` 只算「方向 + 是否在带内」，**不判断业务**；
   业务判定全在 `VerticalGestureRouter`；`LauncherActivity` 只装配、零业务判断。
4. 多指一律放行 / 作废（与既有 `cancelTap` 口径一致），不支持多指手势。

**视频切换（`desktop/WallpaperVideoSwitch`，ui 层）：**

顺序固定，不许重排：①`getCurrentKind() != VIDEO` → 放行（返回 false）；
②清单未加载 → 触发**一次**异步 `load` 并认领本笔手势（本次不切）；③当前路径不在清单里 → 清缓存、
再触发一次异步 load 并认领；④其余 → `VideoRotation.nextIndex(size, current, up ? 1 : -1)`，
`next < 0` 认领但不动作，否则 `controller.setVideoWallpaper(list.get(next))`。

- **落盘只有一个入口**：`IWallpaperController.setVideoWallpaper(String)`（内部立即 `commit()`），
  落盘 key `wallpaper_video_path` **一字未改**，不新增任何 key、不改存储格式。
- 清单归 `wallpaper/VideoLibrary`（既有异步查盘 + 主线程回调），下标算术归 `wallpaper/VideoRotation`（纯函数），
  本类**不存新字段以外的东西**、不新增线程池、不做 Toast / 音效 / 震动 / 缩略图 / 切换动画。
- 视频壁纸在壁纸模式与车辆模式下都会播放（`WallpaperBackdropView` 两处各嵌一块），
  但**手势切视频只在壁纸模式生效**——车辆 / 地图模式的中部竖直滑保持放行。

**抽屉转场（`motion/OverlayRevealMotion` 的转场档）：**

`AppDrawerHost.open()/close()` 改用 `revealVertical` / `concealVertical`（面板整屏滑入 / 滑出，
位移 = `slidePx(container, panel)`，回落链 **面板高 → 容器高 → 根视图高 → 0**，全 0 时照常跑 160ms 遮罩淡入）。
时长 160ms、`MotionEasing.standard()`、无缩放、无回弹，**三条硬约束一条不少**：
①先置 `VISIBLE` + `requestFocus()` 再动画；②收起动画结束才 `setVisibility(GONE)` 并跑 `afterHidden`；
③重入先 `state.stop()` 打断。位移档口径见 `docs/动效层架构.md` §2.1.1 / §4（浮层入场类 ≤16dp，转场类 = 容器短边）。
`QuickMenuView` / `DesignerOverlayView` 继续用 `reveal` / `conceal`（6dp 上浮档），行为不变。

**诚实边界**：容器触摸时序需要真实 View 树，工程无 Robolectric —— 只对
`GestureZones.isBottomBand`（5 用例）与 `VideoRotation.nextIndex`（6 用例）写 JVM 单测；
分区路由、转场位移、落盘时机与设备手感全部只靠设备实测（V1~V9）验收，不写假单测。

### 2.17 背景模糊底图统一管线（早期迭代定案）

**一个底图来源、一个开关、两类消费者。** 面板、浮层遮罩、桌面卡片三类目标全部走
同一个 `ui/PanelBlurBackdrop.of(view, night)`（裁当前壁纸的那一块 → `ui/PanelBlurPainter`
的 `ScriptIntrinsicBlur` → 压既有遮罩色与既有描边、切既有圆角）与同一个落盘开关
`blur_enabled`（`ui/DayNightSettingsPage.KEY_BLUR_ENABLED`，默认 **false**）。
**不存在第二条虚化来源**：不做参考软件那种桌面像素快照（早期迭代已定壁纸底图路线）。

**三个消费者与各自入口：**

| 消费者 | 入口 | 是否碰 padding / alpha | 是否登记重刷 |
|---|---|---|---|
| 全屏页面板（五个页的段容器） | `PagePanelStyle.applySection` → `applyPanel(view, night, enabled)` | **是**（面板要连内边距与半透明档一起刷） | 面板类 |
| 浮层遮罩（`ui/PageOverlay` 的外壳 `shell`） | `PageOverlay.applyGlass` → `PagePanelStyle.applyGlassBackground(view, night, enabled, blurAvailable)` 包私有钩子 | **否** | **不登记**（浮层每次 `open()` 重建，下次打开自然生效） |
| 桌面卡片（四张卡 + 三块 1×1 小卡） | `PagePanelStyle.applyGlassBackground(view, night)` 公有入口 | **否**（只换背景） | 玻璃类 |

**判定只有一个布尔函数**：`PagePanelStyle.shouldGlass(enabled, blurAvailable)` =「开关开 && 本机可模糊」。
公有入口只做三件事：null 判断 → 读 `isBlurEnabled()` 与 `PanelBlurPainter.canBlur()` → 委托包私有钩子。
玻璃路径的语义是**两分支**：开关开着 → 贴玻璃；关着或本机不能模糊 → **还回视图自己的底**
（`restoreBase`）。贴之前先把 `view.getBackground()` 记进 `BASE_BACKGROUNDS`，没记过（从未贴过玻璃）
时还底是**空操作**，所以出厂默认与「开关开过又关掉」两种情况都零视觉差异。

**回退账本不许泄漏**：Drawable 经 `setBackground` 会把 callback 指回 View，因此**贴上去的那张玻璃底
绝不能用强引用存**（强引用 drawable ＝ 把 View 钉死在静态表里）。`BASE_BACKGROUNDS` 是
`WeakHashMap<View, BaseBackground>`，`applied` 那一侧也包在 `WeakReference` 里；`applied` 弱引用失效
即视为「不是我们贴的」，退化成重新记一次底，结果仍然正确。纯判定抽成
`shouldCaptureBase(current, applied)`：当前这张不是上次贴的那张才记。

**重刷分派（`refreshBlurPanels`）**：`BLUR_TARGETS` 里每条目标带一个 `glass` 标志。

- `glass == false`（面板类）→ 调 `applyPanel(view, night, enabled)`，连 padding / alpha 一起重算；
- `glass == true`（玻璃类）→ 调 `applyGlassBackground(view, night, enabled, blurAvailable)`，**只重算背景**。

**绝不能**给卡片走面板路径：`applyPanel` 会 `setPadding(card_padding…)` 并 `setAlpha(0.90)`，
套到桌面卡片上就是一圈多出来的内边距加一层灰。这条分派规则是本节的唯一要点，改它前先读这段。

**贴玻璃的位置只有一个**：每张卡 / 每块磁贴都在**自己的** `setDayNightMode` 里、紧跟既有
`setBackgroundResource` 之后调一次。父容器（`VehicleModeView` / `WallpaperModeView`）**不许再贴第二遍**
——同一视图贴两次会白做一次模糊，且第二次会把「上一次的玻璃底」记成 base，正好把上面的回退逻辑破坏掉。
这条由 `PagePanelStyleGlassTest` 的两条用例（每张卡只许出现一次调用、父容器零调用）锁住。

**布局时机**：宽高一任一 ≤0 时统一走私有 `applyBackdropAfterLayout`（`post` 一次等布局，
**只试一次、不重投**——重投会在 `setBackground` 触发的二次布局上打转）。面板与玻璃共用这一个方法，
参数 `withAlpha` 区分「要不要连 alpha 一起压」。

**浮层的窗口调暗**：`PageOverlay.applyGlass` 返回 true 的依据是**前置条件成立**（开关开 + 本机可模糊），
此时 `window.setDimAmount(0f)`。注意 `PanelBlurBackdrop.of()` 仍可能返回 null（壁纸解码失败 / OOM），
那一刻遮罩没换成玻璃底、窗口也不再压暗——靠 `shell` 自己的 `overlay_scrim`（80% 不透明深色）兜底，
最坏只是少压一层暗、不会不可读。**本轮接受这条降级，不改分支**。

**拿不到就什么都不做**：`PanelBlurBackdrop.of` 任一步失败（未测量 / 壁纸解码失败 / RenderScript 缺席 /
OOM）都返回 `null`，此时玻璃路径不换背景，视图留在调用点自己画的那块底上。

### 2.18 第一页全屏歌词舞台 `LyricWindowListener`（早期迭代 F1 定案）

**一条 tick、两条订阅、零新增定时器。** 歌词仍然只有一份来源：音乐卡已经持有的
`music/DesktopLyricController`（三级取词顺序、`LyricClock` 真实进度优先）。本轮在它上面加了
**第二条独立的订阅通道**——单行 `Listener` 给卡片歌词行，邻行窗口 `LyricWindowListener` 给全屏舞台。
两条订阅在同一个 `TICK_INTERVAL_MS` tick 里各自判空分发，**没有新起第二个 `Handler`，也没有第二份取词器**。

**窗口口径（夹边不补空行）**：`DesktopLyricController.WINDOW_RADIUS = 2`，窗口恒为
`2*2+1 = 5` 行。`windowOf(all, current, radius)` 是纯静态函数（JVM 单测直验）：
`all` 为 null/空、`current` 越界 → 空列表；否则先按「当前行居中」算起点，再整体夹回
`[0, size-(2*radius+1)]`，因此**不越界、也不补空行**；`all.size() < 2*radius+1` 时返回整个列表
（3 行歌就显示 3 行）。返回的是 `LyricLine.text` 组成的**文本串列表**，界面不必认识行对象。

**舞台只画不取词**：`music/LyricStageView`（程序化构建、零 XML）实现 `LyricWindowListener`，
`applyWindow` 就是它的回调实现——舞台是这份窗口唯一的消费者，不再套一层转发类。
五档字号 `34 / 24 / 19sp`（间距 6dp），最外层仍 ≥ 16sp；深浅用既有 `R.color` 组两套
（日间 `text_primary_light → text_secondary_light → text_muted_light`，夜间
`fg_night → fg_secondary_night → muted_fg_night`），底色 `overlay_scrim`、占位复用
`R.string.dock_lyric_placeholder`——**零新增颜色、零新增占位字符串**。无歌词时整列收起、露居中占位。

**层级与显隐**：舞台由宿主造好交给 `desktop/WallpaperModeView.attachLyricStage(View)`，
摘挂机制在 `LyricStageView.attachTo(parent, current, incoming)` 一处（摘旧 → 挂新成最后一层 →
默认 `GONE`）。挂成最后一层＝**盖住磁贴行与上排大字时间**（对标「歌词压在壁纸上」的语义）。
舞台的 show / hide / isShowing 三个薄方法转发给 `LyricStageView`，容器类不重复实现一遍。

**接线（谁找谁）**：`desktop/LauncherActivity.wireLyricStage()` 只做四行装配——
造舞台、交 `attachLyricStage`、把歌词热区回调接成 `showLyricStage()`、把舞台挂成音乐卡的
`setWindowListener`。`MusicCardView` 是 `WallpaperModeView` 的子视图、实例由它持有，因此
**Activity 不去 `findViewById` 找子 View**：卡片那一侧的三条入口
（`attachLyricStage` / `setOnLyricStageRequested` / `setLyricWindowListener`）全部由
`WallpaperModeView` 统一转发。

**焦点（不抢整卡入口）**：卡片根 `contentRoot` 在 `view_music_card.xml` 里就是 `focusable="true"`，
`ViewGroup` 默认 `descendantFocusability = FOCUS_BEFORE_DESCENDANTS`，所以从卡片外面进来时
焦点**先落在卡本身**，再按方向键才走到歌词行。歌词行只被标成 `focusable` + `clickable`
（`View.onKeyDown` 对可点视图会把确认键 / ENTER 转成 `performClick()`），
**不改 `nextFocus*`、不改挂载顺序**，既有「卡 → 封面区 → 三键」的走法一字未动。

**BACK 与日夜**：舞台是 `LauncherBackRouter` 里最内层的叠加层（重排模式之后、
快捷菜单之前）——舞台开着时 BACK 只收舞台，不切模式、不退桌面；收起后焦点还给桌面
（`requestInitialFocus()`），不停在已经 `GONE` 的视图上。日夜不新立第三套判定：
`WallpaperModeView.setDayNightMode` 末尾把同一档转发给舞台，舞台晚挂上时由
`attachLyricStage` 补一次（新建视图不知道当前档）。`onDestroy` 里
`releaseLyricStage()` 摘掉窗口回调与点击回调，不留静态泄漏。

### 2.19 360 环影触发配置 `ICamera360Settings`（早期迭代 F2 定案）

**四路触发、两个纯函数、一条既有防抖管线。** 原实现只有 `KEY_AUTO_TRIGGER` 一个开关，
触发源与延时全写死在 `camera360/Camera360Controller` 里。本轮把「谁触发」收成两个
**纯静态函数**（零 Android 依赖，JVM 单测铺满真值表）：

| 信号 | 判定 | 动作 |
|---|---|---|
| `GEAR_R` | `autoTriggerEnabled`（**沿用既有键**，默认 true） | OPEN |
| `GEAR_D` | `openOnD` | OPEN |
| `GEAR_N` / `GEAR_P` | `closeOnNp` | CLOSE |
| 其余档位 / null | — | NONE |
| 雷达出现 | `openOnRadar` | OPEN |

动作常量在 `ICamera360Controller`：`ACTION_NONE = 0` / `ACTION_OPEN = 1` / `ACTION_CLOSE = 2`。
**R 档既有语义不变**：默认 `debounceMs = 300` 未改，判断仍走 `actionForGear`，切出 R 档时
「本控制器拉起的才关」的 `autoLaunched` 对账也原样保留。

**延时只作用于打开**：`openDelayMs() = max(debounceMs, config.triggerDelayMs)`，复用既有
`DebounceScheduler`（**不新起第二套定时器结构**）；关闭类触发（N·P）直接用 `debounceMs`，
立即生效——关影像被拖慢比多显示一会儿危险。延时四档 `0 / 300 / 800 / 1500 ms`，
`TriggerDelay.indexOf` 对表外值取**最近档**、`valueAt` 对越界下标**钳到合法档**，两个都是纯函数。

**落盘五个键，键名逐字固定**：既有 `camera360_auto_trigger_enabled`（**不改名**）+
新增 `camera360_open_on_d` / `camera360_close_on_np` / `camera360_open_on_radar` /
`camera360_trigger_delay_ms`。实现 `camera360/Camera360SettingsStore` 只经
`domain/ISettingsStore` + `domain/SettingsStores`（**不 import `storage/`**），
`save()` **逐键累积**布尔结果（任一键失败即 false，不让界面把半成功当成功），
`clear()` 只删这 5 个键、不动别人的键。三个新增开关默认 **false**（老用户升级后
不会凭空多出自动动作），R 档开关缺键按 **true**（与既有 `Camera360Controller` 同口径，
否则升级会把用户的自动倒车关掉）。

**构造与接口**：新增 `Camera360Controller(Context, ICamera360Settings)` 注入配置源；
既有 3 参构造 `(Context, StorageRepository, DebounceScheduler)` **签名与语义一字不改**，
内部用 `new Camera360SettingsStore(SettingsStores.adapt(storage))` 收敛到同一实现——
`Camera360ControllerTest` 与 `CustomKeyManagerTest` 一行不用改。`getInstance(Context)` 签名不变，
内部兜底 `Camera360SettingsStore.create(...)`。`ICamera360Controller` 只加 `onRadarAppeared()`。

**雷达识别**：`camera360/CarSignalReceiver` 的 extras 认布尔键 `radar` / `RADAR`，
**只认 true**（false 表示雷达消失，而雷达消失不关环影）；同一条广播既报档位又报雷达时
两件事各做一次、互不吞掉。既有 4 个 action 常量与 `parseGear` 行为一字不改。

**设置页**：`ui/Camera360SettingsPage`（照 `ui/HudSettingsPage` 范式：标题行 + 三段面板 +
状态行 + 保存/恢复默认 + 按键提示，控件全来自新建的 `res/layout/page_camera360_settings.xml`）
只绑事件、刷界面；四项开关取反与延时钳制搬进纯 Java 的 `ui/Camera360SettingsDraft`
（JVM 直测，不 new View）。页面**不 import `storage/`、不 import `desktop/`**，读写只经契约。
无触摸屏：四个开关都是可聚焦按钮（不用 `Switch`，避免焦点跳格），延时用既有 `Spinner` +
`android.R.layout.simple_spinner_item`（**零新增 drawable**）。

**入口（三处小改 + 1 个空容器）**：`domain/FeatureFlags.FEATURE_CAMERA360_SETTINGS = 1021`
（映射 `FEATURE_BASE`，API 19 即可跑）→ `domain/ToolboxTiles` 在 HUD 设置磁贴之后插一项
（图标**复用既有 `ic_camera_360`**，零新增 drawable）→ `ui/ToolboxWiring.createBindings()`
加一项指向新容器 `toolbox_content_camera360`，确认动作接 `btnCamera360Settings` →
`MainActivity.initPageEntries()` 加一条 `pageOverlay.bind(...)`。`AndroidManifest` /
`app/build.gradle` **零 diff**、零新增权限与组件。

### 2.20 音乐进度拖动（早期迭代 A 部分）

**一条判据、两个纯函数类、三处换算归一。** 进度条能不能拖只有一个判据：
`music/SeekMath.canSeek(durationMs)`（时长 > 0）。调用链：

```
ticker(500ms) → MusicPageController.publishProgress()
   ├─ 本机源 : playback.positionMs() / playback.durationMs()
   └─ 外部源 : NowPlaying.realPositionMs() / realDurationMs()，任一缺失 → (0, 0)
        ↓ onProgress(position, duration)
MusicPageView.onProgress → SeekMath.canSeek(duration)
   ├─ true  : progress.setVisibility(VISIBLE) + setSeekable(true) + syncProgress
   └─ false : progress.setVisibility(GONE)   + setSeekable(false)
```

**换算全部外置**：`SeekMath` 负责 `msFromFraction` / `fractionFromMs` / `stepMs`，
`SeekGestureState` 负责 `IDLE ↔ DRAGGING` 两态与「拖动中忽略外部进度」。
`SeekProgressBar` 只做三件事——把触摸位置换成比例交给 `SeekMath`、把方向键换成
`stepMs(±5s)`、把回调转给宿主。**它自己不做任何毫秒运算**，因此「拖到 50% 到底是多少秒」
在 JVM 上就能验完。

**拖动中必须屏蔽外部进度**：ticker 每 500ms 会刷一次真实位置，若不屏蔽，手指还按着
进度就被拽回去，用户看到的是「拖不动」。判据只有 `SeekGestureState.shouldIgnoreExternalProgress()`
一句，`SeekProgressBar.syncProgress` 直接问它，不自己判。

**提交失败必须回弹**：`MusicPageController.seekTo` 失败时回调 `Listener.onSeekRejected()`，
`MusicPageView` 把进度条拨回 `lastPositionMs`（提交成功前不改写）并给一次 Toast。
`SeekGestureState.cancel()` 只在**拖动中**有效，提交之后调用返回 `NO_POSITION`——
已交给播放器的位置不能被一次无意义的取消拨回拖动原点。

**数据源（两条，各自诚实降级）**：

| 源 | 位置 | 时长 | seek 出口 |
|---|---|---|---|
| 本机文件 `LocalPlayback` | `MediaPlayer.getCurrentPosition()` | `getDuration()` | `MediaPlayer.seekTo`（仅 prepared 后，异常返回 false） |
| 外部 App（API 21+） | `PlaybackState.getPosition()` | `MediaMetadata.METADATA_KEY_DURATION` | `MediaController.TransportControls.seekTo` |
| 外部 App（API 19） | 无 | 无 | 无——**进度条整条 GONE** |

**时长与位置同寿命**：`NowPlaying.realDurationMs` 与 `realPositionMs` 在切歌
（`applySessionTrack` 返回 true）、`STATE_NONE` / `STATE_ERROR`、`stop()` 三处一起清。
不清的后果是「下一首沿用上一首的时长」——进度条照常显示、比例全错，比隐藏更难发现。

**只有 API 21+ 的类碰 `android.media.session`**：业务层 `MusicSessionTracker` 只做版本门后转发
（`seekTo` 在 API 19 恒 false），真正的系统调用在 `MediaSessionBridge` 里。
业务层不出现 `SDK_INT`，符合 `项目约定.md` §4 的版本分档口径。

### 2.20A 网络音乐来源（`music/source/` 包，已落地）

**四层结构、单向依赖、零 UI 侧破坏。** 本模块为曲库引入 Subsonic/Navidrome/Emby 三类远端服务器，与本机文件曲库合流后统一暴露给 UI 层。全部数据层类位于 `music/source/`，不含任何 Android UI 类型，可 JVM 单测。

#### 数据值类型层（零依赖，可直接单测）

- **`SourceKind`**：服务器类型枚举（`SUBSONIC` 默认端口 4040、`NAVIDROME` 4533、`EMBY` 8096）及协议归属（`Protocol.SUBSONIC` / `Protocol.EMBY`）。新增兼容 Subsonic 的服务只需加枚举值，不改解析器。
- **`SourceConfig`**：不可变配置对象，包含地址、名称、认证模式（`TOKEN` 推荐 / `PASSWORD` 兼容 LDAP）和凭据字段。要改任何字段必须构造新对象，避免同步线程与 UI 层持有半旧半新配置。
- **`RemoteTrack`**：单条远端曲目的值对象，含 `id / title / artist / album / durationMs / size / remotePath / suffix / sourceLabel / userId`。`sourceLabel` 存配置名，播放时用作 `SourceLibrary.configOf()` 的查找键。
- **`MergedSong`**：合流曲目，持有两态之一——本机行持 `LocalSong`（`new File(path)` 可直接播），远端行持 `RemoteTrack`（播放时现拼流地址）。界面侧统一通过 `title() / artist() / durationMs()` 访问，不需要改行渲染逻辑。
- **`CatalogResult`**：纯数据结果容器，三类状态：`of()`（全量成功）、`partial()`（部分有权限错误）、`fail()`（完全失败）。错误信息直接可显示，不抛异常。

#### 协议解析层（纯函数，零 Android import）

- **`CatalogJson`**：递归下降 JSON 解析器，不引入任何第三方库。容错：坏 JSON 返回 `null`；嵌套深度上限 `MAX_DEPTH=32`；输入长度上限 `MAX_BYTES=2 MB`；数值以字符串保留，避免 JSON 大整数精度丢失。
- **`SubsonicCatalog`**：解析 Subsonic / Navidrome 的 `getAlbumList2.view` + `getAlbum.view` 响应（`f=json`）。`song` 字段可能挂在 `song` 或 `entry` 键下；`status=failed` 时走 `failureMessage` 而非返回空列表；缺 `id` 的曲目直接丢弃。
- **`EmbyCatalog`**：解析 Emby / Jellyfin Items API 响应。`RunTimeTicks` 转毫秒除以 `TICKS_PER_MS=10000`（100 ns → 1 ms）；`Type != Audio` 或缺 `Id` 的条目直接丢弃；支持两种服务共用一套解析逻辑。
- **`EmbyUsers`**：Emby 用户 ID 取值器，顺序尝试 `/Users/Public`（免认证）→ `/Users`（带认证），结果缓存避免重复请求。诊断用标志记录是否来自 Public 接口。单用户服务器只打一次请求。

#### 同步调度层

- **`SourceSync`**：唯一负责「拼地址 → 发 HTTP → 解析 → 汇总」的类。不含 Android 类型，不起线程，不碰 UI，可 JVM 单测。两种协议走各自分支：Subsonic 分页拉专辑（`MAX_ALBUMS=20`），Emby 单次递归拉全量。失败结果不抛异常，汇入 `Result.errors`。
- **`SourceUrl`**：纯函数 URL/认证头构建器。Subsonic 使用令牌认证（`t=MD5(密码+盐)` + `s=盐`），明文密码不出网络请求；Emby 凭据走认证头；全部参数 RFC 3986 百分号编码（空格 `%20`）。
- **`SourcePlayable`**：播放桥接，把 `RemoteTrack + SourceConfig` 转为 `ExoPlayback.Source`。对 `cloud/` 包只依赖值对象，不含播放逻辑——source 知道「要播什么」，不知道「怎么播」。Subsonic 凭据走查询串，Emby 凭据走请求头。

#### 门面层（UI 层唯一入口）

- **`SourceLibrary`**：数据层门面，对 UI 暴露 `refresh()` / `merged()` / `sourceOf()` / `explain()` 四个接口。冷启动时先从 `SourceIndexStore` 读落盘索引（让「进曲库就有远端歌」成立），后台同步成功才覆盖；取消的结果不落盘，避免把完整歌单换成一份中途拉到的残缺表。`sourceOf()` 每次调用都重算流地址——Subsonic 盐与 Emby `PlaySessionId` 是一次性凭据，缓存 URL 会被服务端判重放。
- **`SourceStores`**：进程单例门面，管理 `SourceStore`（配置持久化）→ `SourceSync`→ `SourceLibrary` 的完整装配链。`Context` 为 `null` 时返回 `null`（调用方显示错误态），不抛异常。`create()` 供单测注入；`of()` 供生产代码使用双检锁单例。

**调用链概览：**

```
UI 层（MusicSources / MusicPageController）
        ↓
SourceStores.of(ctx)                    进程单例门面
        ↓
SourceLibrary.refresh(executor, cb)     后台拉取 + 合流
    ├─ SourceStore.all()                 读配置列表
    ├─ SourceSync.syncAsync(configs)     按协议分发
    │       ├─ SourceUrl               拼地址/认证头
    │       ├─ SubsonicCatalog          Subsonic 解析
    │       └─ EmbyCatalog / EmbyUsers  Emby 解析
    └─ callback.onRefreshed(merged, result)
            ↓
        SourceLibrary.merged(localSongs) 本机 + 远端合流 → List<MergedSong>
                ↓
            播放时: SourceLibrary.sourceOf(song) → SourcePlayable → ExoPlayback.Source
```

**分层硬约束（不可破）：**

1. `music/source/` 内的数据层类**不 import** 任何 `android.*` 类（`SourceStores` 除外，它持有 `Context` 用于读写 `SharedPreferences`）。
2. `SourceLibrary` / `SourceStores` 是 UI 层访问数据层的**唯一出口**，UI 侧不直接 `new SourceSync()` 或调用协议解析器。
3. 播放桥接 `SourcePlayable` 只依赖 `ExoPlayback.Source` 值对象，不 import `cloud/ExoPlayback` 以外的播放类。
4. UI 侧已有的 `LocalSong` 列表继续照旧使用，`merged()` 在其头部拼入远端曲目；UI 侧改动只有「列表类型从 `List<LocalSong>` 换成 `List<MergedSong>`」，行渲染逻辑不变。

**诚实边界**：`SourceSync` / `SubsonicCatalog` / `EmbyCatalog` / `CatalogJson` 全部纯 Java，可写 JVM 单测；`SourceLibrary.merged()` 的合流算法亦可单测。`SourceStores.of()` 需要真实 `Context`，只靠设备实测验收。

### 2.21 全局方控（早期迭代 B 部分）

**一份纯策略、两条通道、一个接线点。** 分层：

```
通道 1  keys/GlobalKeyReceiver  (manifest, ACTION_MEDIA_BUTTON, priority=1000)
通道 2  ui/KeyCaptureService    (AccessibilityService, 先送诊断再问策略)
                ↓ 都只调这三个（通道侧零规则）
        keys/GlobalKeyRouter    取开关 + 前台快照 + 查映射 + 记账 + 主线程执行
                ↓
        keys/GlobalKeyPolicy    纯 Java 零 android import，唯一判定处
                ↓ CONSUME
        keys/CustomKeyManager.executeAction(int)   全工程唯一执行出口
```

**判定顺序不可调换**（`GlobalKeyPolicy.decide`）：
①开关关 → PASS ②自身广播 → PASS ③本应用前台 → PASS ④抬起 / 长按连发 → PASS
⑤受保护键 → PASS ⑥透传动作（NONE / 上一首 / 下一首）→ PASS ⑦350ms 内同键已处理过 → PASS
⑧其余 → CONSUME。

| 规则 | 为什么 | 破坏后的表现 |
|---|---|---|
| 默认关 | 接管全系统按键必须是用户明确要求 | 装完就吃键，用户无从判断 |
| 只接管「被改派给本应用动作」的键 | 没配过的键不属于我们 | 静音 / 语音等键被莫名吞掉 |
| 上一曲 / 下一曲透传 | `executeAction(NEXT_TRACK)` 内部又发一次媒体键广播 | 一次按键切两首 |
| 受保护键永不消费 | BACK / HOME / MENU / DPAD / ENTER 是唯一出路 | 无触摸屏车机上被困死 |
| 本应用前台不消费 | 前台归 `LauncherActivity` 原有入口 | 一次按键执行两遍 |
| 自身广播忽略 | `MediaKeys` 自己也发 `ACTION_MEDIA_BUTTON` | 点一下播放键 → 死循环 |
| 350ms 去重 | 两条通道可能同时看到同一个物理按键 | 一次按键执行两遍 |

**受保护键清单与透传动作清单只在 `GlobalKeyPolicy` 里写一次**，别处不许再写。

**自身标记**：`domain/MediaKeys.EXTRA_FROM_LAUNCHER`（公开常量）。早期迭代把
`MusicCardView` 与 `CustomKeyManager` 各自拼的广播收敛到 `MediaKeys.sendKey`，
全工程拼 `ACTION_MEDIA_BUTTON` 的地方**只剩 MediaKeys 一处**，标记不会漏。
`MediaKeys.isSelfIntent(Intent)` 是这条判定的唯一读法。

**前台快照唯一来源**：`ForegroundTracker.isAppForeground()`（`Application.ActivityLifecycleCallbacks`
的 started 计数，只在 0↔1 翻转时写 `volatile`）。不复用到 `dockoverlay/DockOverlayForeground`
——那是悬浮 Dock 自己的订阅式计数，Dock 关掉时不工作。

**开关读取必须轻量**：接收器在每次按键时问一句，可能把进程从零唤醒。所以
`GlobalKeySettings.isEnabledFast(Context)` 直读 `SharedPreferences`，不经 `StorageRepository`
单例；`PREF_NAME` 与 `StorageRepository` 一字不差由单测静态守卫。

**不新增权限**：`ACTION_MEDIA_BUTTON` 没有可申请的权限位；非媒体键复用既有
`ui/KeyCaptureService`（用户已授权无障碍才可用）。两份能力面刻意不重叠。

**红线**：不做 820A 厂商常驻接管（会抢音乐键且无真机证据，留 v2）；不做长按 / 双击 / 组合键；
不做 ecarx 键事件订阅。

**平台限制（实测，写进 §7.10 与冒烟记录 §B0）**：
1. API 19 上系统优先把媒体键直送已注册的 `RemoteControlClient`；**没有播放器占用媒体键时**
   才广播出来（模拟器实测：系统音乐 App 持有 `RemoteControlClient` 时无广播；禁用后立刻收到）。
2. `adb shell input keyevent` 注入的键**不经**无障碍输入过滤器，`onKeyEvent` 收不到；
   只有内核级真实按键（模拟器 `emu event send EV_KEY:...`）才回调。

### 2.22 仪表多媒体卡 + 媒体键转发（早期迭代）

早期迭代清单里的最后两条 P1。**两条都是「有就用、没有就静默」，降级必须是零可见变化。**

#### 2.22.1 仪表多媒体卡（清单 #1）

**与导航投屏是两条线，不是一条线的两个方法。** 导航走 `IDashboardCast`（8 个方法，
`DashboardContractTest` 钉死），多媒体走**新的** `IDashboardMediaCast`（4 个方法）。
不塞进旧接口的理由：两条能力各自独立降级（完全可能「推得进导航、探不到多媒体管道」），
合成一个就表达不出这种组合；而且加方法要先过项目经理那关。

```
desktop/DashboardMediaCastHost   唯一翻译点：NowPlaying → MediaCastInfo（纯函数，可单测）
            ↓
dashboard/IDashboardMediaCast    契约（domain，零 android import）
            ↓
data/DimMediaCastClient          反射推送 + 节流 + 分项兜底
data/DimMediaCarriers            按 token 找方法 + 实参适配
dashboard/MediaCoverBudget       封面字节预算（纯算术，可单测）
data/MediaCoverCodec             字节 → Bitmap / 字节准入
```

**厂商接口形态是读出来的，方法名是推的。** `DimInteraction` 侧只有 `create(Context)`
一个方法名有据可查；**多媒体那一层没有任何稳定方法名**——参考软件的多媒体桥也是运行期
枚举所有无参 `getXxx()` 逐个试探，命中后按方法名的语义 token 反射调用
（证据：`reu/MusicBridge-媒体接口-证据.md` §1.2 / §1.3）。我方照同一条路走，
**token 表自行编写**、不复制对方字符串。硬编码某个方法名等于赌某个固件。

**封面防大**：Binder 事务约 1 MB，一张 1080² 的 ARGB_8888 位图约 4.37 MB。
所以封面**在送入跨进程调用之前**就按 `MediaCoverBudget` 判一次：像素口径走
`fitEdge`（每轮缩 3/4，缩到 32px 仍装不下就返回 0 = 跳过封面），字节口径走 `clip`
（超了就 null）。默认预算 256 KB 而**不是** 1 MB：1 MB 是整个事务的额度，
同一次里还有字符串与整型，拿满等于赌别人一分钱不花。

**推送顺序固定**：播放态 → 歌名 → 歌手 → 进度 → 时长 → 封面 → 开始/停止信号。
播放态必须在最前，否则仪表会先把新歌名配上一首遗留的暂停图标。

**节流**：内容指纹（歌名/歌手/播放态/封面采样指纹）不变时 1 秒窗口内只放行一次；
**不排队、不缓存待推列表**——500ms 一次的进度更新只是反复覆盖同一个 `long`。
`clear()` 不受节流挡（停止是必须立刻生效的动作）。

#### 2.22.2 媒体键转发（清单 #2）

**我方原来是放行，不是定向转发。** `GlobalKeyRouter` 判 PASS 之后就交给系统去猜，
车上猜错是常态。现在在**同一条 PASS 路径的末尾**补一句转发：

```
keys/GlobalKeyReceiver          (标准 MEDIA_BUTTON)
keys/VendorMediaKeyReceiver     (厂商 hozon.intent.action.SWC_MEDIA_KEY)
ui/KeyCaptureService            (无障碍)
            ↓ 三条通道都只调 GlobalKeyRouter（通道侧零规则）
keys/GlobalKeyRouter           既有 CONSUME 判定原样保留，返回 true 就结束
            ↓ 只有上面全部放行才走到这里
keys/MediaKeyRelay             执行 + 记账（有状态，只有两个 long 与一个 int）
            ↓
keys/MediaKeyRelayPolicy       纯 Java 零 android import，唯一判定处
            ↓
data/MediaKeyRelayLink → data/MediaSessionPicker → TransportControls
```

**判定顺序**（`MediaKeyRelayPolicy.decide`，不可调换）：
①开关关 / 自家广播 / 前台 → SKIP；②不是媒体键 → SKIP；③**本机有映射 → SKIP**
（有映射就是原逻辑的，转发绝不插手，否则双触发）；④不是 DOWN 或 repeatCount>0 → SKIP
（**UP 根本不进转发路径**，这是「down/up 只转一次」的实现方式）；⑤250ms 内同键转过 → SKIP；
⑥**有外部会话 → RELAY（转发并消费）**；⑦没有 → **PASS（放行，绝不吞）**。

| 规则 | 为什么 | 破坏后的表现 |
|---|---|---|
| 没会话必须放行 | 吞掉就是「按了没反应」 | 用户以为方控坏了 |
| 有映射不转发 | 原逻辑已经执行过一次 | 按一下切两首 |
| 只有 DOWN 进转发 | UP 也转就是成对两次 | 按一下跳两首 |
| 250ms 去重 | 广播与无障碍同时看到同一按键 | 一次按键两首 |
| 排除 `Object` 的 `notify*` | `getMethods()` 会带出 `Object.notify()` | 任意对象都像管道，降级全失效 |

> 最后一条是早期迭代实测踩到的坑：`Object.notify()` / `notifyAll()` 恰好以 `notify`
> 开头，不做 `getDeclaringClass() == Object.class` 过滤时，`isSupported()` 在所有设备上
> 都变成 true——降级路径彻底失效，而且不报错。`DimMediaCastClient.collectWriters` 与
> `DimMediaCastClientTest.unsupportedWhenPipelineHasNoWriters` 一头一尾把它钉住。

**没有新权限、没有新外联**：`MEDIA_BUTTON` 没有可申请的权限位；
`getActiveSessions` 复用 `PlayingListener` 已有的「通知使用权」。
API 19 上 `MediaSessionPicker.available()` 为假，`MediaCapabilityFactory` 直接返回 null
——那些类永远不会被类加载器碰。

### 2.23 恢复出厂设置 / U 盘用途选择 / 副屏自愈（早期迭代，清单 #8 / #7 / #10）

三条互相独立，共同点是：**都只补一层节奏或一层询问，不推翻任何既有实现**。

#### 2.23.1 恢复出厂设置（#8）

| 组成部分 | 文件 | 职责（一层只说一件事） |
|---|---|---|
| 重置范围 | `domain/FactoryResetPlan` | **清单唯一真相来源**：8 组、约 90 个整键 + 8 组前缀族 + 受保护键表 |
| 执行 | `data/FactoryResetRunner` | 写标记 → 逐键删 → 清标记；未完成时下次启动补清 |
| 界面 | `ui/FactoryResetPage` | 两步确认（先列清会重置什么，再弹确认框） |
| 入口 | `PageEntries` → `btnFactoryReset`（在既有「系统设置」磁贴内） | 过 `FEATURE_FACTORY_RESET`(1037) 能力门（BASE） |

**四条硬约束**（与单测一一对应）：

| 约束 | 为什么 | 破坏后的表现 |
|---|---|---|
| 只删 `FactoryResetPlan.resets(key)` 认的键 | 云盘凭据与音乐库索引删了重填成本极高；安全模式计数删了等于给崩溃循环开后门 | 用户丢云盘密码 / 崩溃不再熔断 |
| 受保护判定先于一切 | 以后有人把 `cloud_*` 误写进组里也不该被删 | 一次改清单就把保护破掉 |
| 标记先写、后删、最后清 | 熄火即断电，删到一半断电要能认出 | 一半新一半旧的桌面，车主不知道该再点一次 |
| 标记写不上就一步不删 | 否则断电后无从判断删到了哪里 | 不可恢复的半重置状态 |

**为什么不用 `clear()`**：`clear()` 也能让首屏进来（各单例都有「读不到就回出厂」的兜底），
但那不是本功能要的行为——用户丢的是敏感数据，不是配置。`reset` 与 `clear` 的差别
就是本功能与「格式化」的差别。

#### 2.23.2 U 盘插入用途选择（#7）

```
UsbAttachWatcher（data，接 4 条广播；探卷丢后台）
      ↓ 主线程 post
UsbStickSession（domain，纯状态机 + 注入 Port）
      ↓ Port
UsbStickHost（UI 装配，弹框 / Toast / 交给既有音乐宿主）
```

| 决定 | 口径 | 理由 |
|---|---|---|
| 卷标识用 UUID，取不到退回路径 | `StorageVolume.getUuid()` 反射 | 换 USB 口 / 重新上电后 UUID 不变，路径可能变 |
| 默认档是 `IGNORE` | `UsbStickChoice.defaultChoice()` | 插盘可能只是充电；默认扫一整卷是几百毫秒到的 IO 且可能塞进不相干的歌 |
| 记忆只认三个合法标识 | `UsbStickMemory.parseChoice` 精确匹配 | 认不出时退回默认会让坏行变成「永久忽略」，那块盘从此不再问 |
| 探卷不在广播线程 | `onReceive` 只记 Uri，`worker.execute` 里探 | 部分固件 `getStorageVolumes()` 要几百毫秒，压在广播线程上就是卡主线程 |
| 拔出走 `rescanLocalLibrary` 而不是「直接停播放器」 | `Port.stopUsing` → 既有重扫 | MediaStore 的行已被系统删掉，重扫完列表自然只剩本机曲目；不碰可能已失效的句柄 |
| 只订阅 4 条 action | 不接 `UNMOUNTED` / `SHARED` | 那是「正要拔」的中间态，此刻停会让正在播的歌白停 |

**不做 U 盘读写**：卷发现仍是 `data/StorageRoots`，扫描仍是 `music/LocalMusicScanner`。
`UsbStickHost` 里没有一行 `listFiles` / `FileInputStream`，由 `UsbAttachWatcherTest` 钉住。

#### 2.23.3 副屏掉线指数退避自愈（#10）

```
ClusterDisplayHealer（domain，纯状态机 + 注入 Available/Probe/Timer/Listener）
      ↑ 平台接线
ClusterDisplayHealHost（DisplayManager + Handler + DisplayListener）
      ↑ 唯一调用点
ClusterLyricOverlay.showNow()「找不到副屏」那条分支
```

**退避**：1.5 s → 3 s → 6 s → 12 s → 24 s → 48 s → **60 s 封顶**。

| 决定 | 理由 |
|---|---|
| **无限退避，只封顶 60 s** | 副屏是长期存在的设备。它可能被拔线检修、可能因上下电顺序晚上电十分钟、也可能一直不在。前两种情形下「重试用完就永久放弃」会让功能永久失效，而车主没有任何办法让它重新开始试；稳态成本是一分钟一次 `getDisplays()`（无 IO、无线程、无唤醒锁） |
| 退避只算「下一跳等多久」 | 插拔事件走 `onDisplayAdded()` 立即重试并重置退避，不等到期——否则插上要等满 60 s |
| 找到就停，撤窗也停 | 一个不可见的桌面不该每分钟探一次屏 |
| 无 `DisplayManager` 时零重试 | 绝大多数车机只有一个屏，这是常态不是故障 |
| 探测抛异常按「还没找到」继续 | 探测走隐藏 API 反射，个别固件会抛 `SecurityException`；那是「探不到」，不是「桌面该崩」 |

**与既有 `cluster/` 协同、不推翻**：`ClusterDisplayFinder` 的公开 API（`findClusterDisplay` /
`isClusterTargetDisplay` / `availableOnThisDevice` / `NO_DISPLAY` / `Candidate` / `DisplaySource`）
一个未改，自愈只是它的调用方；`ClusterDisplayHealWiringTest.finderPublicApiIsUnchanged` 钉住。

### 2.24 氛围灯最小阶段架构（早期迭代纳入，基于早期迭代技术建议）

> **本节性质**：项目经理已批准的「氛围灯最小阶段」正式架构章节，**不是建议稿**。
> 由 `docs/氛围灯业务与数据层技术建议.md`（早期迭代，经技术复审）经主理裁决边界后纳入。
> 首批阶段的 `domain/ambient/` 契约、状态机、`data/ambient/PendingAmbientLightAdapter` 与 JVM 测试已落地；§2.24.5A 批准的 `IAmbientLightPrefs`、`AmbientLightController` 与 `AmbientLightPrefsImpl` 已有实现；生产装配和页面接线仍未实现。早期迭代接入设计以 §2.24.8 为准，本轮仅定架构，不授权编写功能代码。真实车辆适配仍须真车证据和另行审批。
> 引用的现有衔接点（`VehicleSignalSources` / `ISettingsStore` / `ICapabilityGate` 最高号 119 等）均已核实存在；后续实现须按本节口径执行，不得机械拷贝建议稿候选代码。

#### 2.24.0 主理裁决的最小阶段边界（不可越）

本阶段**只批准**以下范围，其余一律不接：

| 维度 | 本阶段批准 | 本阶段不接（后续另派） |
|---|---|---|
| 领域 | 纯 Java 领域契约（接口 + 值类型）、不可变状态、命令状态机 | — |
| data 侧 | 默认拒绝 / 待适配实现（`PendingAmbientLightAdapter`） | 厂商真实实现（`EcArxAmbientLightAdapter` 等真车证据后才建文件） |
| 测试 | 隔离的 JVM 单元测试（`app/src/test`，注入 Fake 适配器） | 设备测 / 真车测 |
| UI | **不接** | 启动链 / 任何 UI 页接入 |
| 装配 | **不接** 生产工厂（`AmbientLightSources` 本阶段可定义候选签名但不在启动链接线） | 生产工厂接线 |
| 权限 / 依赖 | 不新增任何权限、不新增任何第三方依赖 | `RECORD_AUDIO` 等待真车验证后报用户 |
| 设备 / 逆向 / 联网 / 上传 | **全部不做** | — |

**五功能（颜色 / 亮度 / 分区开关 / 总开关 / 音乐同步）× 四平台（CS11 / E03 / 820A / E01）都是适配目标，不是已支持**。
> 现有所有静态证据来自 `EcarxAudioService.apk` 一个未归属样本（SHA-256 见 `docs/氛围灯跨平台证据与待采集清单.md` §二），
> 该样本与任何具体平台的关联尚未确认——因此在归属确认前**不得向任何平台发出任何控制指令**。

#### 2.24.1 模块边界（遵循 §1.1 三层隔离）

- **业务领域层**只放契约与状态机，**不依赖数据层的具体包**：契约（接口 + 值类型）放 `domain/ambient/`，实现类由数据层提供并在装配点注入。
- **数据与平台层**实现 `domain/ambient` 的适配器接口；不 import `ui` 包、不调用业务层编排方法。
- **严格不越界**：`domain/ambient/*` **不得 import** `com.lykeke.launcher.data.*` 任何类，只 import `domain` 内的接口与值类型；
  `data/ambient/*` 不得 import `ui` 包。
- **装配留在边界**：采用 §2.24.8 的独立非 UI `composition/ambient` 装配根。撤销旧 `domain/AmbientLightSources` 候选位置；`VehicleSignalSources` 只作历史参照，不授予 domain → data 例外。
  > **契约归 domain、实现在 data，domain 不得 import data**——这是本节的硬边界；
  > 装配点不得借「工厂例外」引入新的 domain → data 反向依赖。

```
业务领域层（domain）
  domain/ambient/
    IAmbientLightController     ← 对 UI 暴露的唯一入口：命令 + 快照读取
    IAmbientLightAdapter        ← domain 侧适配器契约，由 data 层实现并注入
    AmbientCapabilities         ← 不可变：本机已确认可用的功能 × 操作能力
    AmbientStateSnapshot        ← 不可变快照，不含可变字段
    AmbientZoneId / AmbientFeature / AmbientOperation / AmbientDomainStatus
    CommandTicket / CommandOutcome
    AmbientCommandMachine       ← 纯状态机（可 JVM 单测，不碰线程 / 系统）
    IAmbientLightPrefs          ← 偏好契约（§2.24.5A）；首批阶段不实现偏好持久化

数据与平台层（data）
  data/ambient/
    PendingAmbientLightAdapter  ← 默认实现：一切写入拒绝，状态 PENDING
    EcArxAmbientLightAdapter    ← 待适配：需真车证据后才存在；本节仅定义其前置条件
    AmbientLightPrefsImpl       ← 偏好实现（§2.24.5A）；首批阶段不实现偏好持久化
```

#### 2.24.2 动态分区，能力按 功能 × 操作 × 分区 独立描述

- **分区身份是经证据验证的动态集合**，不写死 `ZONE_1 / ZONE_2 / ZONE_3`，不预设「全平台都是三区」。
  分区集合由 `AmbientCapabilities.zones()` 给出，可为空（未知）、可为 1 个、可为 N 个；不假定 3 个。
  未知平台 / 未知权限 / 未知参数域一律不写。
- **能力按 功能 × 操作 分别描述**：一个功能拆成读 / 写两个操作（颜色可读不可写时应可分别暴露）。
  分区控制按颜色 / 亮度 / 开关分别描述（不笼统写一个「分区控制有 / 无」）。
- **不假定能力位（`FEATURE_CAR_CONTROL` 等）能一并推导氛围灯可用性**；
  **不把 PackageManager 查到某个包当作能力开放的充分条件**（查包只是「该包已安装」这一静态事实的线索，能力描述必须来自真车验证 / 证据）。
- **本阶段不申请新的固定能力号**：当前 `ICapabilityGate` 用到的最高号是 `FEATURE_IMMERSIVE_POLICY = 119`
  （`app/src/main/java/com/lykeke/launcher/domain/ICapabilityGate.java:669`，已核实）。
  氛围灯是「五项功能 × 每项按平台有读写是否可用」的复合能力，单号只能表达「整块开 / 关」、表达不出细粒度描述，
  且接口证据（全部来自未归属样本）不足以定出门槛。**过早编号 + 早挂门禁 = 把未知写成已知**。
  待真车验证给出确定的平台 × 功能 × 操作 可用性后，如需入口级门控再按当时在用号往后排（当前是 119 之后），不复用旧号。

#### 2.24.3 值类型（候选签名，先定后定接口）

> 下列类名 / 字段为**候选**，实现阶段以本节口径为准。**不保留「raw 透传通道」**：
> 颜色 / 亮度的写入参数类型是 `DomainIntValue`（或等价受限类型），**未核实域无法构造可写入的值**。

- **`AmbientZoneId`**：结构化身份，由经证据验证的适配器给出键；
  **不允许在此出现「前排 / 中部 / 后排」等物理名称**（物理映射未确认，见 §2.24.5 待裁决项 R3）。
  不提供 `ZONE_ALL` 常量当「全局区」用：「全局」语义是否为「所有区」未核实，只当适配器描述出来的可选键，业务层不特殊对待。
- **`AmbientOperation`**：`READ` / `WRITE`。
- **`AmbientFeature`**：`COLOR` / `BRIGHTNESS` / `ZONE_POWER`（分区开关）/ `MASTER_POWER`（总开关）/ `MUSIC_SYNC`（音乐同步）。
- **`AmbientDomainStatus`**：`VERIFIED`（真车素材 / 读回已确认该值的含义与取值范围）/ `UNKNOWN`（尚未核实，建议默认）/ `UNSUPPORTED`（有实测证据表明此平台无该域，不是推断）。
  > 用独立类型而不是 `-1` 这类魔法数：值域本身未知，任何 int 都可能是合法值。
- **`DomainIntValue`**：一个可能读取到的值，要么是已知域内的 int，要么是「域未核实故无值」；
  调用方无法误把「未核实」当某个合法值使用。建议提供 `ofVerified(int)` / `unknown()` / `unsupported()` 三个构造入口。
- **`CommandTicket`**：每条命令的关联标识，业务层自己发号。`sessionId`（一个连接 / 适配器生命周期内唯一）+ `requestId`（session 内单调递增）。
- **`CommandOutcome`** 与 **`ReadbackMatch`**：见 §2.24.4。

#### 2.24.4 命令回执：ACCEPTED 非生效，读回匹配非因果

**`CommandOutcome`（命令结果，明确区分「被接受」与「生效」）：**

| 值 | 含义 |
|---|---|
| `ACCEPTED` | 适配器 / 服务接受了命令；**不表示车端生效**。controller 层仅在 §2.24.5A 要求的偏好原子保存成功后，才向上游返回 `ACCEPTED` |
| `NO_PERMISSION` | 明确权限不足（系统或服务拒绝） |
| `DOMAIN_UNKNOWN` | 该域值含义未核实 → 拒绝下发（不是失败，不是成功） |
| `NOT_IMPLEMENTED` | 适配器对该能力未实现（待适配） |
| `NO_INTERFACE_EVIDENCE` | 本平台无有效接口证据 |
| `DISCONNECTED` | 服务未连接或已断开 |
| `TIMEOUT` | 下发超时 |
| `FAILED` | 其他失败（服务返回失败、参数被拒绝等） |

**`ReadbackMatch`（读回是否可能对应该命令）：**

| 值 | 含义 |
|---|---|
| `MATCHES` | 读回观测值与该命令期望值形状 / 域一致（**不证明因果**） |
| `MISMATCH` | 读回与期望不一致 |
| `UNATTRIBUTED` | 读回无关联性（迟到 / 无法判定是哪次命令造成） |

**硬约束（不可破）：**

1. **`ACCEPTED` 只表示服务 / 适配器接受了请求**。任何「已生效」判断必须等到一次明确关联到该 `ticket` 的读回且 `ReadbackMatch.MATCHES` 才算**观测匹配**——且仍**不能断言因果**（读回只说明当前值等于期望，不说明是这一次命令造成的）。
2. **每条写入命令必须携带 `ticket`**，读回须以服务回传的 `matchingTicket`，或同一会话内可核实的请求关联信息关联命令；仅值相等不能建立关联，时间戳也不能单独建立关联。无法关联的一律 `UNATTRIBUTED`。
3. **恢复只读不重放**：启动 / 重连 / 恢复只调 `refreshFromVehicle()` 触发读回，**不读偏好去下发**。读偏好 → 下发这类做法会以用户旧意图覆盖车端当前状态，且在事实未知时会下发未验证参数——明确违反本节。
4. **不自动重试写**：一条写入命令失败（任一非 `ACCEPTED`）后，业务层记录终态并**不重新排队**；下一次用户明确操作才会再发。超时（业务层指定时限内无关联读回）记为 `TIMEOUT`（终局），不自动重试写入。
5. **断线**：所有在场 `ticket` 立即失效为终局（`DISCONNECTED`）；之后若收到迟到回调 / 读回，一律 `UNATTRIBUTED`，**不覆盖新状态**。
6. **会话**：每次连接获得新 `sessionId`；旧 session 的迟到回调即使带 `ticket`，其 `sessionId` 不匹配即丢弃（防旧回调覆盖新状态）。

#### 2.24.5 最小阶段范围裁决

> 项目经理批准以下最小阶段边界。后续车辆接入、权限或界面变更另行审批，本章不授权执行。

| 编号 | 歧义项 | 当前状态 |
|---|---|---|
| R1 | 最小起步范围 | 批准纯 domain 契约、不可变状态、命令状态机、默认拒绝适配器与隔离单测；偏好持久化、控制器装配及生产接线本阶段不实现 |
| R2 | 是否需要在证据充分后为某平台申请入口级能力号 | 本阶段不申请；后续有证据且确需入口能力时另审 |
| R3 | Zone 物理名称（如「前排 / 中部 / 后排」）何时写入资源 | 等真车 C7 验证后由界面设计 + 用户确认，本阶段不预设 |
| R4 | 是否给生产源码树加「无 SelfTest / Fake 痕迹」静态检查 | 本阶段以限定新增文件的静态核验守门，不新增生产检查器 |
| R5 | `MUSIC_SYNC` 何时 / 是否申报 `RECORD_AUDIO` 权限 | 未核实，当前不声明；真车验证后报用户决策 |
| R6 | `EcArxAmbientLightAdapter` 何时 / 由哪轮实现 | 等样本归属 + 真车 C1–C11 落盘后由主理排期 |
| R7 | 偏好存储与最小控制器 | 用户批准另阶段：仅实现 `IAmbientLightPrefs` / `AmbientLightPrefsImpl` 与控制器契约/实现；不接 UI、启动链、生产工厂、车辆适配、权限、依赖、设备、REA/REU、网络或上传 |

> 其余事实性未知项（颜色 / 亮度值域、Zone 物理映射、音乐同步声源绑定方式、`setIntProperty` 第二参数固定传 `1` 的含义、
> 权限校验位置、服务实例能否取到、样本与各平台归属关系、Zone2 / Zone3 写方法体、总开关读方法体、分区集合是否就是三个）
> 见 `docs/氛围灯业务与数据层技术建议.md` §1.3，**对应代码路径保持待适配状态，不下发参数，不假成功**。

#### 2.24.5A 后续阶段：偏好存储与最小控制器（早期迭代批准）

> 本节只批准偏好存储与最小控制器，不扩展 §2.24.0 首批模块范围，也不批准 UI、启动链接线、生产工厂、真实车辆适配或环境权限。

**模块边界**

- `domain/ambient/IAmbientLightPrefs`：纯 Java 偏好契约。只保存用户明确请求且适配器同步返回 `ACCEPTED` 的意图；绝不保存 `observed`。只允许通过 `ISettingsStore` 契约表达存储需求，domain 不依赖 data。
- `domain/ambient/IAmbientLightController` 与 `AmbientLightController`：纯 Java 编排；拥有状态机、偏好契约、适配器接口和执行资源。不得 import data、ui 或 android 包。
- `data/ambient/AmbientLightPrefsImpl`：实现偏好契约，接收 `ISettingsStore`。不新增 `AmbientLightSources` 或其他生产装配文件。本阶段构造时显式注入 adapter/prefs；控制器自建并拥有执行资源，生产启动链接线保持不变。
- 本阶段不扩展真实车端域；默认 `PendingAmbientLightAdapter` 仍然拒绝写入，故不会产生成功控制能力。

**接口与调用语义**

- `IAmbientLightController` 暴露 `capabilities()`、`snapshot()`、各功能 `request*`、`refreshFromVehicle()`、`onConnected()`、`onDisconnected()`、`release()`。具体同步签名须与现有 `CommandOutcome` 契约兼容。
- `request*` 只允许后台调用者使用，必须在有界时间内返回；本阶段不接 UI。控制器自建并拥有一个单线程写 worker（队列容量 16）和一个 scheduler；最多 17 个在场请求（含等待读回的 ticket），超限新请求返回 `FAILED`。定时任务取消后须从队列移除，任务句柄在完成路径清理。release 取消任务并关闭自有执行资源，不等待线程退出。不得注入共享 executor。
- 所有状态机调用由 controller 私有短时状态锁串行保护；machine 不要求固定线程，但禁止未受锁保护的并发调用。锁内不得调用 adapter、同步存储或等待。disconnect/release 直接取得状态锁终结在场 ticket，不排在写队列后等待。
- 每个请求从提交时以单调时钟计算总 deadline，覆盖排队、adapter 回执、偏好保存与读回等待。worker 在锁内检查 session、ticket、release 状态与 deadline；通过检查并开始调用是写调用授权点。过期请求不调用 adapter；授权后遇 deadline 或生命周期变化无法撤销已开始的同步调用，其迟到结果丢弃，既有终态不变。仅允许有限完成的 adapter 与存储；本阶段只接非阻塞 `PendingAmbientLightAdapter`，不得以无限线程或无界队列规避。
- 只有 adapter 同步调用已返回 `ACCEPTED` 才能向调用方返回 `ACCEPTED`，排队不算接受。队列满返回 `FAILED`，关闭或断连返回 `DISCONNECTED`；存储失败返回明确 `FAILED`，并保留“adapter 已接受”的事实，不声称车端回滚。
- `refreshFromVehicle()` 仅读取适配器，任何无关联读回（包括 `UNATTRIBUTED`、空 ticket）不得更新 `observed`。controller 本阶段对全部功能只记录刷新不可用：`ReadReply` 虽含 value，但没有足够可信的 feature、zone 和布尔域解码信息，不得伪造关联 ticket、合成 `VehicleObserved` 或更新 observed。machine 只有在 ticket 仍处于 inFlight 且已由同步 `ACCEPTED` 标记时，才接受当前 session 的关联 `MATCHES`；未知、终态、未接受或旧 session ticket 均返回 false，不改 observed。accepted 标记必须在终态、断连和 release 时清理。
- `onDisconnected()` 立即使在场 ticket 终结为 `DISCONNECTED`；`onConnected()` 开新 session 并只触发读刷新；不自动重试写、不从偏好重放。`release()` 幂等；调用后所有请求拒绝，未完成回执不得更新 controller 状态快照或新授权保存偏好。偏好保存授权在线程锁内为仍有效的 accepted ticket 登记 reservation 时线性化；disconnect/release/deadline 先发生则不准登记。reservation 先登记的同步原子提交允许完成，因为无法撤销已开始的同步存储；生命周期事件后不得向 controller 发布新偏好快照或返回 `ACCEPTED`。此例外仅允许已授权在途提交完成，不允许事件后新发起保存。

**偏好格式与失败处理**

- `AmbientStateSnapshot.UserPreferences` 必须表达“未设置”与显式 `false` 的差异；布尔值采用 nullable `Boolean`。分区值采用不可变映射，以 `AmbientZoneId` 为键，不假设分区数量；不另建并行偏好模型。zone key 编码使用 Java UTF-16 code unit 固定 4 位小写 hex，按 feature 前缀隔离，可逆无碰撞。固定 registry 与 schema 键须与值及域标记在同一次 `putAll` 写入。`clear()` 由 registry 枚举自有键并以单次 `putAll(null)` 删除，绝不调用全局 `ISettingsStore.clear()`；未知 schema 或损坏 registry 时拒绝写入/清除并明确失败。
- 持久化整数不得在读取时直接包装为 `ofVerified`。每个值必须同时保存域验证标记/版本；标记缺失、未知或版本不兼容时恢复为 `unknown()`，绝不据旧偏好直接下发。
- 必须验证 `ISettingsStore` 实例的 `putAll` 真正具备单次同步原子提交语义。正式存储适配器使用已核实的 `StorageSettingsAdapter → StorageRepository.putAll` 单 editor/commit 路径；`KeyPrefixedStore` 只可委托到同一已核实原子实现。拒绝继承逐键 default `putAll` 的 store；测试替身显式实现全有全无语义。不得用空 map 探测原子性。`putAll` 返回 false 时不更新 controller 已发布的内存偏好快照，且返回明确写入失败；此保证不延伸为 SharedPreferences 进程内缓存或磁盘旧值保证。
- 偏好仅在同步 adapter 回执 `ACCEPTED` 且 ticket 仍属于当前 session、未超时、controller 未 release 时获准保存。兼容 schema 的偏好只恢复历史已核实意图；缺失或不兼容的 schema/domain 标记恢复为 `unknown()`。持久化标记不代表真车认证；每次写入仍校验当前 capability/domain，绝不重放偏好。`ACCEPTED` 仍不代表车端生效；关联读回只更新 observed，不反向改写偏好。

**数据流**

1. 调用者发起 request → controller 校验能力与值域 → 建立 ticket → 在有界串行执行资源执行同步 adapter write。
2. adapter 非 `ACCEPTED` 回执 → ticket 终结并返回该 outcome，不保存偏好、不重试。
3. adapter 返回 `ACCEPTED` 且 ticket 仍有效、未到 deadline、未 disconnect/release → 在状态锁内登记偏好保存 reservation；锁外执行一次原子 `putAll`。reservation 前生命周期事件已终结 ticket 时丢弃回执且不保存；reservation 先发生时提交允许完成。存储失败返回明确 `FAILED`，保留 adapter 已接受事实且不发布新 controller 偏好快照。存储成功且 ticket 仍有效时发布快照并返回 `ACCEPTED`；若生命周期事件或 deadline 先终结 ticket，则不发布快照、不返回 `ACCEPTED`。ticket 保持在场等待关联读回或 deadline；不报告生效。
4. refresh/connect → 只读，不读取偏好用于写入；仅状态机认可的关联读回更新 observed。无关联读回不改 observed。
5. timeout/disconnect/release → 使 ticket 终结；迟到回调按 session/ticket/生命周期校验丢弃，不能保存偏好或覆盖当前 snapshot。

**实现验收（JVM）**

- 排队期间不返回 `ACCEPTED`；队列满、关闭、断连有确定结果；adapter 同步回执及偏好原子保存成功前不可向调用者报告 `ACCEPTED`。测试覆盖 deadline 在排队期到达、queue full，以及写授权与 deadline/disconnect/release 的先后顺序。
- `refreshFromVehicle` 写调用计数为 0；`UNATTRIBUTED`、null ticket、旧 session 回调均不改变 observed。
- 仅当前有效 ticket 的同步 `ACCEPTED` 保存一次偏好；其他 outcome、timeout/disconnect/release 先终结后的迟到回执均不保存。测试分别覆盖保存 reservation 之前与之后发生生命周期事件。
- timeout 终局且无自动重试；release 幂等并拒绝后续请求。
- 偏好 round-trip 保留未设置/false、多分区键无碰撞；旧/缺失域标记恢复 unknown；损坏 registry 明确失败；clear 不触及其他设置；原子写失败不改变已发布 controller 偏好快照。
- `PendingAmbientLightAdapter` 仍然默认拒绝；Manifest、依赖、启动链、UI、生产装配均零改动。

#### 2.24.6 与现有代码的衔接点（已核实存在）

| 现有代码 | 路径（已核实） | 氛围灯最小阶段如何复用 |
|---|---|---|
| `VehicleSignalSources` 工厂范式 | `app/src/main/java/com/lykeke/launcher/domain/VehicleSignalSources.java` | 仅参考集中选源与测试注入思想；实际装配位置见 §2.24.8，禁止 domain 工厂 import data；不在 `VehicleSignalSources` 上叠氛围灯 |
| 不可用哨兵范式 | `climate/SeatSignalSource.java`、`climate/ISeatWriteChannel.java` | `PendingAmbientLightAdapter` 与它们同型（始终表示待适配 / 无能力），调用方据此置灰不造假成功 |
| 能力门 | `domain/ICapabilityGate.java`（当前最高号 119，`FEATURE_IMMERSIVE_POLICY`，行 669）、`domain/CapabilityGate.java`、`domain/FeatureAccess.java` | 本阶段**不**申请新号、**不**走 `FeatureAccess` 单号门禁；氛围灯走自己的 `AmbientCapabilities` 细粒度描述 |
| 持久化原语 | `domain/ISettingsStore.java`（`putBoolean` / `putInt` / `putString` / `putAll`） | §2.24.5A 的 `IAmbientLightPrefs` / `AmbientLightPrefsImpl` 通过该接口落盘意图，调用方不碰 `SharedPreferences`；仅 §2.24.5 首批基础阶段不实现偏好存储 |
| 平台探测 | `data/PlatformProbeImpl.java`、`domain/IPlatformProbe.java` | 本阶段**不**在 `IPlatformProbe` 上新增 `hasAmbientLightAdapter()`：查包不足以决定能力，能力来自 `AmbientCapabilities` |
| 行车灯光 | `lighting/LightingSignalSource.java`、`lighting/LightingSnapshot.java` | **不改、不复用**：是 6 个行车灯光布尔（近 / 远 / 前 / 后 / 日行 / 双闪），与氛围灯是两件事 |

#### 2.24.7 最小阶段验收项（可检验）

本节验收项适用于 §2.24.5 首批基础阶段。偏好存储与最小控制器已由用户另行批准，按 §2.24.5A 实施及验收；不要求再次审批该阶段。其余后续功能仍须主理审批后派工。

1. **分层守卫**：`domain/ambient/*` 源码零 `com.lykeke.launcher.data.*` import；`data/ambient/*` 源码零 `ui` 包 import（静态扫描可验）。
2. **纯 Java 可单测**：`AmbientCommandMachine` 零 `android.*` import，状态机逻辑在 JVM 单测里钉住：
   `ACCEPTED` 后必须等关联读回才可能匹配；`TIMEOUT` 终局；断线令在场 `ticket` 全部失效；迟到读回 `UNATTRIBUTED` 不改 `observed`。
3. **偏好不自动重放**：首批基础阶段不新增生产 controller；§2.24.5A 控制器初始化、断线再建会话只允许读刷新意图，用测试适配器断言写调用计数为 0。
4. **域未知拒发**：`DomainIntValue.unknown()` 提交写入必须得到 `DOMAIN_UNKNOWN` 且 `adapter.write*` 计数为 0。
5. **默认拒绝适配器**：`PendingAmbientLightAdapter` 的 `status()` 恒为 `PENDING`、`capabilities()` 为空、`write*` 返回 `NOT_IMPLEMENTED`、`read*` 返回明确不可用回执。
6. **能力按 (功能 × 操作) 分别**：伪造 `COLOR.READ=AVAILABLE`、`COLOR.WRITE=UNKNOWN` 时，UI 侧读取状态可见而写入不可发（测试用 Fake 适配器验）。
7. **不越最小边界**：不新增权限（`AndroidManifest.xml` 零 diff）、不新增第三方依赖（`app/build.gradle` 零 diff）、不接启动链、不接任何 UI 页、不建 `EcArxAmbientLightAdapter` 文件、不跑 REA / REU、不联网、不接设备、不上传。
8. **自测隔离**：本阶段的 `FakeAmbientLightAdapter` 等测试替身只在 `app/src/test`，生产装配点不见任何 `Fake*` / `SelfTest*` 引用。首批阶段不创建偏好存储或其测试替身（仅适用首批阶段；后续阶段按 §2.24.5A 验收）。

> **诚实边界**：本阶段不测真车、不测厂商 SDK；上述验收项全部可在 JVM 单测里完成。
> 本节不决定配色 / 字号 / 间距 / 图标（归界面设计，等真车 C7 后由界面设计 + 用户确认）。

#### 2.24.8 通用页面接入裁决（早期迭代，正式复审 PASS：61e5975e）

本节是 PM 的新增接入设计，不是假称现有实现。前述首批及早期迭代“不接 UI / 工厂”是各阶段范围；本节只确定后续接入契约，**本轮零功能实现**。纠错依据为早期迭代记录中的早期迭代补充（commit `12166d11`），不重开已通过取证。视觉保留根 `界面规范.md` §18 的 B 版；G3 观测扩展、真车适配、权限和依赖均未批准。

**G1：装配与依赖**

- 唯一生产装配位置定为新增独立 `composition/ambient/`，不得放在 domain、data 或承担视图职责的 desktop/UI Host 中。装配根可依赖 domain 契约和 data 实现，不持 Activity/View，不渲染、不绑定控件。data 不反向依赖 composition/UI。
- 新增纯 Java `domain/ambient/IAmbientSessionProvider` 与页面会话契约 `IAmbientPageSession`（待实现）；UI 只消费这两个契约及不可变领域结果，不获取具体 data 类型，也不直接 new controller/prefs/adapter。provider 的 open/会话 submit/close 是非等待型投递；具体签名在实现派单前按本节固化，不改变既有 controller 同步接口。
- `LauncherApp` 仅作为注入根持有懒 provider，并把接口交给页面入口；`onCreate()` 不构造 controller、不读偏好、不启动氛围灯 worker。首次准入且打开页面后才后台装配 `PendingAmbientLightAdapter + AmbientLightPrefsImpl + AmbientLightController`。存储仅注入已核实原子 `putAll` 的 `ISettingsStore`。
- 每个页面会话独占一个 controller；全进程同时至多一个活跃页面会话。此为 provider 的全局准入限制，不是进程级 controller 单例；每次重新打开均新建会话，不跨页复用 controller。旧实例与迟到构造的清理限制仍按下文执行。测试替身仅在 test；domain/ambient 零 Android/data/composition 依赖。

**G2：入口、业务号与准入**

- 唯一主入口定为工具箱网格，经 `PageEntries` 打开 `PageOverlay` 方角满屏，返回工具箱宿主页。快捷菜单和桌面车控条不纳入。
- 业务号裁决为后续登记 `FEATURE_AMBIENT_LIGHT = 1048`（不是能力号）。**当前源码仍未分配、未登记、无生产消费方**。实现时先复核未占用，再一次性补齐 `FeatureFlags` 常量、业务全集、显式 capability 映射、`ToolboxTiles` 注册与动作绑定，并覆盖准入测试；若已占用须回 PM 重裁，不擅自换号。
- 页面只是 API19+ 的本地待适配信息页，入口明确映射 `FEATURE_BASE`，这是登记后的主动选择，不是利用未知业务号 fallback。仍经 `FeatureAccess.canOpen(1048, EffectiveGate.get())`；拒绝则不得打开或构造。页面恢复及动作投递再次检查准入；准入撤销按 close 处理。
- 此入口门只许可浏览，不表示车辆控制权限。不新增氛围灯固定 capability 号；全部写操作还须逐项满足 AmbientCapabilities 与 VERIFIED 域。Pending 阶段空分区、禁控，绝不发 request*；刷新仍只返回现有真实不可用结果。
- tile 不要求必加 XML：沿用绑定时须提供实际 content/action 控件；若改动态绑定，另审具体接线，不用虚构控件凑入口。

**后台执行与背压**

- 构造（含 prefs.snapshot）、capabilities/snapshot、refresh、request、连接事件和 release 均不在主线程执行。UI 只投递动作并接收不可变结果；主线程不 Future.get/join/await，不假定 snapshot/release 无阻塞。
- provider 使用进程共享但有界的接入执行资源：最多一个构造在途、一个等待打开；连续打开合并/拒绝，不每次新建线程。每会话一个串行调用通道，至多一个执行中、一个等待动作；刷新合并，写动作超限明确失败而非静默丢弃。controller 自有 worker 的容量与同步语义不变。
- 清理使用独立单线程有界通道，不排在可能阻塞的请求后；每进程最多一个已发布会话或待清理实例，旧实例 release 未返回及迟到构造未完成前不准再次构造。因此清理最多一个执行中、一个等待；所有权转移前须预留清理槽，不能因拒绝投递丢失实例。资源占满明确提示繁忙，不以无界线程/队列绕过。
- 本阶段无轮询与 controller listener 扩展；仅初次快照、显式刷新及动作完成后后台取快照。结果带页面 generation，主线程实际消费前再次校验未关闭且 generation 一致。

**关页、所有权与迟到任务**

1. 顶栏返回、系统 BACK、overlay 被替换/移除、宿主销毁、准入撤销统一执行 session.close。主线程先原子标记关闭并递增 generation，解绑回调、清除 View/Activity 引用，取消尚未开始的任务，然后立即关页；不等待 controller.release 返回。这是对界面规范“返回触发 release”的线程细化，不是取消释放义务。
2. close 与动作开始授权在同一会话状态锁下排序；close 先发生，不得新授权调用。已授权同步调用不可撤回；Future.cancel/中断不等于停止或释放。取消不能代替 cleanup；旧结果不渲染、不重试、不转交新会话。
3. 构造任务在拿到实例后、发布前持唯一所有权；在与 close 共用的短锁下检查 generation 并原子转交会话。关闭先发生或发布失败，构造任务在 finally 中安排独立后台 release；转交成功后只有会话 close 负责安排 release。不得先检查再无锁赋值，不得依赖 UI 回调被消费才释放。
4. 构造中途抛错由装配根逆序清理已经创建的资源；controller 构造器若启动资源后抛错，也必须在自身构造失败路径回收。仅有“未拿到返回值所以无需释放”不算验收通过。清理失败保留所有权与失败状态，不重开新实例或谎报已回收。
5. 每实例仅安排一次 release；release 自身幂等。release 未完成前显示的是“页面已关闭/清理中”，不是“线程已退出”。现有 release 不 join worker，50ms 仅为空闲等待；同步 adapter 或存储若卡住可能长期不退。不得承诺50ms退出、强杀线程或车端回滚。后续真实适配必须先证明有限完成，再单独审批。
6. controller 内的 session/ticket/deadline 与偏好 reservation 规则继续按 §2.24.5A：页面 generation 只隔离页面结果，不能取代控制器生命周期。已经授权的车辆调用/原子存储可能完成；不声称 close 可撤销外部副作用。

**实现前及验收门禁**

- 本节复审 PASS 只批准设计；后续实现另派，不在本轮创建契约/工厂/UI 文件。早期迭代已有实现状态与历史阶段限制分开理解。
- 后续用隔离测试钉住：未登记1048拒绝准入；显式映射与全集一致；准入失败零构造；主线程零同步 controller 调用；构造前/中/发布后关闭；发布与关闭竞态；回调排队后关闭；构造部分失败；cleanup 拒绝/阻塞；连续开关不增长线程和队列；释放不受请求队列阻塞；旧结果零渲染。
- 测试不得把实际线程退出期限或不存在的监听接口当作前提；Pending 写调用计数为零，启动/恢复不重放，preferences 与 observed 分开。功能实现阶段另跑构建、单测、静态与界面验收；本轮只做文档一致性与提交检查，不构建、不联网、不操作设备、不上传。

#### 2.24.8.1 Pending 页面接口固化（早期迭代 PM 裁决）

本节固化早期迭代后实施所需签名；早期迭代“本轮不实现”是历史轮次范围，不限制后续已授权的 Pending 页面实现。不得照搬建议中的 `void open(listener)`：构造完成前页面也必须立即持有可关闭句柄。没有预留写命令或 G3 监听。

```java
// 各类型独立放在 domain/ambient，同包已有类型无需 import。
public interface IAmbientSessionProvider {
    IAmbientPageSession open(java.util.concurrent.Executor delivery, AmbientPageListener listener);
}
public interface IAmbientPageSession {
    long generation();
    boolean isClosed();
    void refresh();
    void close();
}
public interface AmbientPageListener {
    void onResult(AmbientPageResult result);
}
```

- `AmbientPageResult` 为不可变 final 值对象：`Kind kind()`、`long generation()`、`AmbientCapabilities capabilities()`、`AmbientStateSnapshot snapshot()`、`CommandOutcome refreshOutcome()`；`Kind` 仅含 `READY, REFRESHED, DENIED, BUSY, FAILED`。READY/REFRESHED 携带非 null capabilities/snapshot，REFRESHED 另带实际 refreshOutcome；其余不携带状态，UI 先判断 kind。不得携带异常、Context、View、controller 或可执行动作。
- `open` 即时返回非 null 句柄（包括拒绝情况）；只进行短锁、内存准入与有界投递，不访问存储或 controller。拒绝句柄也可 close。DENIED/BUSY/FAILED 是打开或运行失败结果，不等于用户 close；其资源仍由 provider 负责清理。close 后丢弃一切结果，不发 onClosed 回调。
- generation 在 provider 内为每次 open 分配唯一序号；close 原子失效并改变 generation、清空 listener 与 delivery 引用。UI 调用 open 前先准备接收者，保存返回句柄；delivery 必须是不会内联执行的主线程投递器（UI 用 Handler.post 包装，禁止 Runnable::run）。provider 不持 Android 对象；注入器可持 applicationContext，禁止持 Activity。
- delivery 只投递持会话与不可变结果的 runnable，禁止捕获 listener/页面；真正执行时在短锁下复核 generation/closed 后再取 listener。UI 的 onResult 同样先检查页面已绑定句柄、未关闭且 generation 相等。UI open/close/结果消费统一在主线程排序，避免校验后与关页并发访问 View。delivery 拒绝投递触发关闭清理，不无限重试；排队结果至多一个，刷新结果合并。
- 初始 READY 由后台构造完成后取 capabilities/snapshot 生成。refresh 合并投递，未 READY 或关闭时不执行；后台调用 `refreshFromVehicle(3000L)` 后取实际 snapshot/capabilities，生成 REFRESHED。3000 为已有接口的相对 deadline 毫秒参数，不宣称外部调用必在三秒返回。页面不调用 onConnected/onDisconnected 或任何 request*；不新增周期轮询。
- 准入策略由 composition 注入自有纯 Java 接口 `IAmbientAccessGate { boolean canOpen(); }`（同放 domain/ambient），只查当前 FeatureAccess/EffectiveGate 内存门。禁止使用 API24 才提供的 java.util.function 类型；不加脱糖依赖。open、后台构造前、刷新授权前复核；失败关闭资源并报告 DENIED（用户已 close 则静默）。宿主恢复时 UI 复查准入并 close。明确已登记1048才可使用，不能依赖未知号 fallback。
- `LauncherApp` 提供懒 `IAmbientSessionProvider` getter；首次 getter 只建 provider 与惰性执行资源，不读盘。composition 后台使用真实 applicationContext 的 `SettingsStores.get(context)`，得到非 null repository 的 StorageSettingsAdapter，再检查原子 putAll 支持；不得 `adapt(null)`。prefs/controller 每会话新建，构造失败逆序清理。
- 实现前须同时移除 ambient 生产调用链内现有 `java.util.function.Supplier` 等 API24 类型，改同职责自有单方法接口并同步测试调用；JVM 测试通过不代表 API19 可加载。不提高 minSdk，不改构建依赖。controller 构造修复必须先初始化 worker 会读取的全部 final 字段，再 start；失败时 shutdown 已建 scheduler，并由装配根释放已经拥有的 prefs。不得采用“先 start 再赋 scheduler/worker final 字段”的建议。测试应有失败注入缝，不放生产 Fake，不放宽 Java8/minSdk19。
- 首批仅 Pending 页面和刷新，不实现写动作通道；§2.24.8 的写背压是将来扩展约束，不要求创建无消费者接口。每会话刷新最多一个执行中、一个等待，已关闭任务不再取 controller；controller、阻塞调用和 cleanup 上界继续按上节。

### 2.25 远端音乐来源摘除 SMB 后的接口契约

**背景**：首版摘除 SMB（Samba 共享）业务层与专用依赖（jcifs-ng）。保留 Subsonic、Navidrome、Emby 三种 HTTP 来源；旧 `kind=samba` 持久化条目须原样透传，不连接、不崩溃。

**SourceKind**
- 枚举仅含 `SUBSONIC / NAVIDROME / EMBY` 三种，内嵌 `Protocol{SUBSONIC, EMBY}` 无 SMB。
- `all()` 返回三元不可变列表，是 UI「添加来源」页的唯一消费口。
- `parse(id)` 对未识别 id（含 `"samba"`）返回 null，调用方负责丢弃或透传。

**SourceSync**
- 构造签名：`SourceSync(JsonFetcher fetcher)`，无 SMB 参数。
- `tracksOf(SourceConfig, out)` 仅分派 SUBSONIC / EMBY 路径，不含 SMB 分支。

**SourceLibrary**
- 构造签名：`SourceLibrary(SourceStore, SourceSync)` 或含可选 `SourceIndexStore` 的三参重载，无 SMB 参数。
- `playableOf(song)` 委托双参 `SourcePlayable.playable(config, track)`。

**SourcePlayable**
- 公开签名：`playable(SourceConfig config, RemoteTrack track)` 双参，无 SMB 参数。
- 通用 ExoPlayback DataSource 扩展接口保留，供后续非 SMB 协议复用。

**SourceStore — 未识别 kind 透传（preserved）**
- `parse(raw)` 解析时对 `SourceKind.parse(kind)==null` 且 address 非空的条目，不丢弃；片段按**盘串原文区间**截取（内部 `PreservedSpans` 只读扫描器，与 CatalogJson 同字符集与深度上限），存入内部 `preserved` 字段——**逐字节透传**：字段顺序、`enabled` 实值（含 `false`）、未知扩展字段（含嵌套对象 / 数组）、`secret` 编码形态全部原样，不 decode / re-encode，不引入新盐。解析器不记录偏移量、无法改它取原文，故由 SourceStore 自带扫描器补齐原文区间，而不是用固定八字段重建冒充原样保留。
- `all()` 返回已识别条目列表，不含 preserved 条目（不暴露给 UI / 播放层）。
- `commit(next)` 在已识别条目之后追加 preserved 原文片段，共同落盘，保证 add/update/remove 任何已识别来源时旧 samba 条目不被抹除、不被改写。
- **防御 guard**：原文区间截取与解析结果失配（盘串语法坏、扫描与解析对不齐、找不到某未知条目的原文）时置 `preservedGuard`，`commit` 拒写并返回 `false`——显式失败交调用方处理，不静默丢 preserved 字段；`clear()` 是用户显式动作，仍照常清空并复位 guard。JVM 单测钉住：未知条目在 add / update / remove 其他来源后原文逐字节不变，`clear()` 显式清空且幂等。
- `clear()` 直接写空 JSON 并同步清空内存四件套（cached / preserved / cachedRaw / loaded）并复位 guard，绕过 sameContent 早退。
- `sameContent` 比较仅参照已识别条目内容，不含 preserved（preserved 在盘串层透传，不参与内容相等判定）。

**数据流（摘除 SMB 后）**
```
MusicSourcesForm（UI）
  → SourceStore（KeyValueStore 落盘 music_sources_v1，preserved 透传旧条目）
  → SourceSync（JsonFetcher，HTTP 同步，无 SMB 分支）
  → SourceLibrary（合流）
  → SourcePlayable.playable(config, track)（双参）
  → ExoPlayback.Source（通用播放，DataSource 扩展接口保留）
```

**不变约束**
- 旧 `kind=samba` 配置不触发任何网络连接、不抛异常、不出现在 `SourceKind.all()` 或任何 UI 路径。
- UI 层（MusicSourcesForm 等）不改动，`SourceKind.all()` 收缩为三元后 UI 自动只展示三种类型。
- 许可证资产 `LICENSE-LGPL-2.1.txt` 保留，处置交后续角色。
- bcprov / slf4j 均为 jcifs-ng 传递依赖，jcifs-ng 移除后自动消失，无需单独处理。

### 2.26 三带式仪表皮肤（`cluster/skin/`，二期：副屏叠加 + 数据接入 + 开关持久化）

**背景**：一期只交付「画面」——纯几何 / 纯状态 / 自绘视图，不挂副屏窗、不接线车信号、不碰设置。二期把它变成能真跑的东西：一扇透明覆盖窗挂到仪表盘副屏上、五路信号接进来、开关落盘、缩放改成等比完整放下。

**公开接口契约（界面层只认这五个，签名一字不差）**

| 方法 | 语义 |
| --- | --- |
| `ClusterSkinOverlay.show(Context)` | 在副屏显示皮肤。**不看开关**（设置页预览 / 调试入口可直接调）。幂等：已显示时只补画最新一帧。 |
| `ClusterSkinOverlay.hide()` | 撤窗 + 停跟随。幂等，没显示时是空操作。 |
| `ClusterSkinOverlay.isShowing()` | 此刻在不在副屏上。 |
| `ClusterSkinOverlay.applyEnabled(Context)` | 按 `ClusterSkinSettings.isEnabled` 的落盘值 show / hide。宿主只需调这一个。 |
| `ClusterSkinOverlay.refreshTheme()` | 重读日夜档并换一帧。只调 `binder.refreshDayNight()`（重读当前档 → 写回台账 → `emitImmediately()` 出**一帧**），不 stop/start 重建跟随，**也不再自己补一次 `render()`**（同一帧会画两遍）；没显示时是空操作。 |

**开关契约 `ClusterSkinSettings`（`cluster/skin/`，配置类非 UI）**
- 落盘键 `cluster_skin_enabled`，出厂默认 `false`（皮肤整块盖住副屏原内容，须用户主动同意；先例：`StatusBarHideSettings` / `DockHideSettings`）。
- 双入口：静态 `isEnabled(Context)` / `setEnabled(Context, boolean)`（宿主不必自取 `SettingsStores`），与实例方法（注入 `ISettingsStore`，单测走内存实现）。两者共用 `SettingsStores` 进程单例，不会读写两份。
- 同值不写（底层是 `commit()`，老车机闪存写入寿命有限）。

**窗口契约**
- 类型走 `domain/OverlayWindowType.ofCurrent()`（API 26+ `TYPE_APPLICATION_OVERLAY`，更低 `TYPE_SYSTEM_ALERT`），与副屏歌词条同一套。
- 参数 `MATCH_PARENT × MATCH_PARENT`、`FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE | FLAG_LAYOUT_IN_SCREEN`、`PixelFormat.TRANSLUCENT`：副屏上的方向键与触摸仍归仪表盘自己。
- 副屏发现走 `ClusterDisplayFinder.findClusterDisplay`，Context 走 `createDisplayContext` + 应用主题；找不到副屏时交给既有的 `ClusterDisplayHealHost`（1.5 s→60 s 退避），不另起定时器。
- 副屏像素 < 1024×600（`ClusterSkinView.isDisplaySupported`）不挂窗——挤成一团的字比没有更糟。

**缩放口径（二期修正）**
- `scale = min(w/1920, h/720)`，`dx = (w - 1920·scale)/2`，`dy = (h - 720·scale)/2`（两者恒非负）。
- 一期 `min(w,h)/720` 只保证高度：1280×720 上画面宽 1920，左右卡（逻辑 60..420 / 1500..1860）整块落在可视区外，只剩中环。改为等比完整放下 + 居中留白后，4 种支持屏（1920×720 / 1280×720 / 1024×600 / 1600×720）左右卡全部落在 `[0,w]` 内。
- 画布、刻度 Bitmap（`ensureTickCache`）、折字号（`logicalTextSize`）**只认 `scaleFor` 一个数**，防「框缩了字没缩」；刻度 Bitmap ≤ `TICK_BITMAP_MAX_PX`，ARGB_8888 下 ≤ 4MB。

**数据接入清单（`ClusterSkinDataBinder`）**

| 信号 | 接哪个公开接口 | 缺失时 |
| --- | --- | --- |
| 车速 | **无**：本工程无车速信号源（`EcarxMileageSignalSource` 类头明写「车速不取」，`DrivingState` 同） | 恒 0（中环停在零位，刻度与底弧照画） |
| 挡位 | `data/ParkingState.peekGear()`（`camera360/CarSignalReceiver` 由 manifest 静态注册，收 `com.lynkco.action.GEAR_CHANGED` 等写入） | null（顶部开口留空） |
| 电量百分比 | **无**：`energy/EnergySnapshot` 只有电池提醒状态码与驱动模式码，无数值百分比 | -1（有挡位显挡位，否则留空） |
| 导航引导 | `amap/IAmapBridge.GuideListener.onGuideUpdate`（`AmapBridge.getInstance` + `startListening()`） | 导航卡与车道卡整块不挂 |
| 车道 | `IAmapBridge.GuideListener.onDriveWayUpdate` → 推荐位掩码 | 画兜底大箭头 |
| 日夜 | `AmapBridge.getCurrentDayNightMode()` 起手 + `onDayNightModeChanged`；兜底 `DayNightController.peekInstance().currentMode()`。`dayNightModeOf()`（`start()` 与 `refreshDayNight()` 共用）与 `restoreAmapSnapshot()` 同序：先问桥、再问调度器 | 按日间 |
| 歌词 | `cluster/ClusterLyricSource`（与副屏歌词条同一份实现） | 歌词卡整块隐藏 |

降级值（0 / null / -1）都是 `ClusterSkinState` 自己定义的未知档，binder 不发明第二套未知语义，也不编造数值——车主会把「猜的 0%」当真。

**节流契约（`ClusterSkinThrottle`）**
- 高频通道（车速、歌词进度）≤ 10Hz（`MIN_INTERVAL_MS = 100`）；低频事件（导航起止、车道、日夜、挡位）变化即渲染。
- 挡位在每个真发快照的出口都重取一次：`emitImmediately` / 节流放行 / 末帧补发三处各调 `syncGear()`（`ParkingState.peekGear()` 是纯字段读取，成本极低）——档位广播不会通知 binder，只在 start 时拉一次会让挂皮肤期间换挡永远不上屏。
- 车速与歌词**各自计时**：共用一份时间戳时，密集回调会互相吃掉额度，表现为「车速在变、歌词进度看起来卡住」。
- **末帧必到**：`admit` 返 `DROP` 时仍记账，`dueNow` 到点补发。纯丢弃式节流会让「车速 62→0」那一帧落在窗口内被扔掉，屏幕一直停在 62。
- 时钟由调用方给（生产 `SystemClock.uptimeMillis`），不 sleep、不起线程，单测可任意推时间。

**生命周期**
- `show` → `binder.start()` → `hide` / `LauncherTeardown` → `binder.stop()`：stop 摘 amap 监听（**不** `stopListening()`，接收器是进程级的）、解歌词 listener、停取词线程、清节流计时与待发任务、台账 `reset()`。stop 之后 sink 一帧都不会再收到。
- 宿主接线（各 1–2 行）：`LauncherActivity.resumeAfterFirstFrame` 里**先** `ClusterLyricOverlay.show(this)`、**再** `ClusterSkinOverlay.applyEnabled(this)`（顺序不能反：皮肤挂窗时会读宿主的歌词意愿决定要不要让位，歌词条还没立意愿时读到的是「不要」，让位就漏掉，后加窗的歌词条又压回皮肤上）；`onPause` 里 `hide()`、`LauncherTeardown.releaseProcessSingletons` 里 `hide()`。

**与既有副屏元件的关系**
- **底部歌词条**（本轮修正两处真机问题：让位不可逆、让位判定读到未布局的视图尺寸）。
  - **意愿与让位是两个量**：`cluster/LyricWishState`（纯 JVM，零 `android.*`）把「宿主想不想显示歌词条」(`wanted`) 与「皮肤要它临时让开」(`suppressed`) 分开记；窗挂不挂只由 `shouldBeShowing() = wanted && !suppressed` 一处回答。真值表四格 + 全部迁移由 `LyricWishStateTest` 钉死。
  - **三个入口各管一个量**：`show()` / `hide()` 只写 `wanted`；`ClusterLyricOverlay.suppressForSkin()` 只置 `suppressed` 并撤窗，**不动** `wanted`；`unsuppressForSkin()` 先清 `suppressed`，再按 `shouldBeShowing()` 决定是否重走 `showNow()`（期间被 `hide()` 过就什么都不做，后台不会误弹副屏歌词）。`isWantedVisible()` 只答 `wanted`。恢复用的应用级 `Context` 由 `show()` 记下，`hideNow()` 在意愿与让位都清空时一并置 null。
  - **让位判据**（`ClusterSkinOverlay.shouldYieldToLyric(w, h, lyricAtBottom)`，包内可见，不入公开契约）：按歌词条**真实所在那一带**算——导航投屏时贴屏底（`Gravity.BOTTOM`），平时贴屏顶（`Gravity.TOP`），由 `ClusterLyricOverlay.isAtBottom()`（认 `ClusterLayerOrder.lyricBelowNavi` 这一个判据）告知；屏底带比右下歌词卡**底沿**，屏顶带比**顶沿**，阈值 `LYRIC_STRIP_HEIGHT_PX = 120`。四种支持屏（1920×720 → 底沿 600 / 1280×720 → 520 / 1600×720 → 620 / 1024×600 → 360）与顶带 `[0,120)`、底带 `[h-120,h)` 两带都不重叠，因此**都不让位**；比 8:3 更扁的屏才真让位。
  - **尺寸取屏不取视图**：`yieldLyricIfOverlapping` 走 `display.getRealMetrics(new DisplayMetrics())`，与 `displaySupported` 同一口径。刚 `addView` 的视图还没测量布局，`getWidth()` / `getHeight()` 必为 0，用它算重叠会永远算出「不重叠」。
  - **可逆**：真让位过才置 `yieldedLyric`（且必须先过 `isWantedVisible()` 这道门——原本就关着的歌词条不许被它弹起来）；`hideNow()` 按该标记调 `unsuppressForSkin()` 并清标记。已显示时走的幂等分支**不重置**该标记。**不改任何落盘开关**——「显示过皮肤」不等于「用户关掉了歌词条」。
**变约束**
- `ClusterSkinView` 契约不变：禁 `setLayerType` / `LAYER_TYPE_HARDWARE`、禁 `ViewPropertyAnimator`、`onDraw` 零 `new`。
- 纯类（`ClusterSkinState` / `Geometry` / `Text` / `Throttle` / `Signals`）零 `android.*` 依赖，可纯 JVM 单测。
- 老车机不改 `AndroidManifest.xml`：窗类型由 `OverlayWindowType` 按 SDK 分档，权限沿用既有覆盖层声明。


## 3. 核心数据流（Data Flow）

### 3.1 底栏槽位渲染
```mermaid
sequenceDiagram
    participant S as 用户操作/配置读取
    participant NBC as NavBarController
    participant SS as domain/ISettingsStore
    participant D as DockBarView

    S->>NBC: moveSlot(2, 5)
    NBC->>NBC: 重排槽位动作 token
    NBC->>SS: putString("nav_slots", json)
    SS->>SS: StorageRepository.commit() 同步落盘
    D->>D: 按 token 渲染（DockQuickButton / DockClimateButton …）
```

### 3.1.1 路况色带下行（早期迭代新增，桌面 HUD 的首个下行数据源）
```mermaid
sequenceDiagram
    participant AM as 高德广播 AUTONAVI_STANDARD_BROADCAST_SEND
    participant AB as amap/AmapBridge
    participant R as hud/HudTmcRelay
    participant T as hud/Tmc
    participant HC as IHudController

    AM->>AB: EXTRA_TMC_SEGMENT（int[] / byte[] / 串）
    AB->>AB: 语法解析（不钳制，越界原样透传）
    AB->>R: onTmcUpdate(segCount, levels)
    R->>R: ①空段忽略 ②与上次相同跳过 ③不足 10s 跳过 ④未连接跳过
    R->>T: renderer.render(levels)（hud-tmc 单线程）
    T->>T: normalize → 自绘 480×24 → Lane.toJpegUnderLimit(8KB)
    T->>R: byte[] jpeg
    R->>HC: send(jpeg)  → 只有真发出才记 lastSentMs / lastLevels
```

- **为什么放 hud 不放 desktop**：`hud` 是 domain，`amap` 也是 domain，domain 内互相依赖已有先例
  （`pip/NavBridgeSubscriber` 实现 `IAmapBridge.GuideListener`）。`hud` **不得 import `ui` / `desktop`**。
- **为什么不加 `HudProtocol` 帧类型**：色带走的是既有通用 JPEG 分片（`Chunker`），
  `0x13` 是 HUD→车机方向，本轮无消费方，加了就是死代码。
- **节流与去重是链路约束不是优化**：HUD 是 SPP 低带宽链路（每帧有效载荷约 8 字节），
  一条 480×24 JPEG 要分几十帧，而高德广播是秒级的。`DEFAULT_MIN_INTERVAL_MS = 10_000`。
- **未连接不憋**：HUD 没连上时跳过且**不记**时间戳，否则连上后同一份路况还要再等一个窗口。
- **不做 pending 补发**：路况是「当前快照」，过期帧没有补发价值；高德约 3s 重发。

### 3.2 空调面板（无数据源演示态 → 有数据源实据态）
```mermaid
sequenceDiagram
    participant U as climate/ClimatePanelView
    participant CM as climate/ClimateModel
    participant SRC as data/EcarxClimateSignalSource(可选)
    participant SP as storage/StorageRepository

    U->>CM: setFanLevel(3)
    CM->>SP: 保存本地状态
    CM-->>U: 监听者刷新面板
    Note over CM,SRC: 探测到公开只读通道后（仅 820A）
    SRC->>CM: 推送真实值
    CM->>CM: 用真实值覆盖演示值
    CM-->>U: 监听者刷新面板
```

### 3.3 视频壁纸
```mermaid
sequenceDiagram
    participant U as 壁纸选择页
    participant WC as WallpaperController
    participant SP as StorageRepository
    participant WV as WallpaperView

    U->>WC: setVideoWallpaper(path)
    WC->>SP: saveImmediate("wallpaper", ...)
    WC-->>WV: onWallpaperChanged(kind, payload)
    WV->>WV: MediaPlayer + SurfaceView 静音循环
```

### 3.4 定时任务（断电安全）
```mermaid
sequenceDiagram
    participant U as 任务编辑器
    participant TS as TaskScheduler
    participant AM as AlarmManager
    participant SP as StorageRepository
    participant BR as ScheduledTaskReceiver

    U->>TS: addTask(延迟秒, 目标应用)
    TS->>SP: saveImmediate 任务列表
    TS->>AM: setExact / setRepeating
    Note over AM,BR: 到点或开机重发
    BR->>TS: onAlarm(taskId)
    TS->>TS: 延迟缓冲后 startActivity
```

### 3.5 氛围灯（分阶段：基础契约与已批准的偏好/控制器阶段）
```mermaid
sequenceDiagram
    participant U as 后台调用方（当前仅测试；UI 不在本阶段范围）
    participant C as domain/ambient/AmbientLightController
    participant M as AmbientCommandMachine（纯状态机）
    participant A as IAmbientLightAdapter（data/ambient，默认 PendingAmbientLightAdapter）
    participant P as IAmbientLightPrefs

    Note over U,A: 当前最小接入仍使用 PendingAmbientLightAdapter：status=PENDING、capabilities 空、write* 返回 NOT_IMPLEMENTED
    U->>C: 后台调用 request*(...)；总 deadline 从提交开始
    C->>M: 状态锁内校验并登记 ticket
    C->>C: 有界写 worker 执行；锁内检查 deadline/session/release 后授权
    C->>A: write*(ticket, ...)
    A-->>C: WriteReply(outcome=NOT_IMPLEMENTED / ACCEPTED)
    alt 非 ACCEPTED 或 ticket 已终结
        C-->>U: 返回 outcome；不保存偏好，不重试
    else ACCEPTED 且 ticket 仍有效
        C->>C: 状态锁内登记偏好 reservation
        C->>P: saveIntent(...)（锁外原子 putAll）
        alt 保存成功且 ticket 仍有效
            C-->>U: CommandOutcome.ACCEPTED（只表示 adapter 接受且意图保存成功）
        else 保存失败或生命周期先终结
            C-->>U: FAILED / TIMEOUT / DISCONNECTED；不发布迟到状态
        end
    end
    U->>C: refreshFromVehicle()（启动 / 重连 / 恢复）
    C->>A: read*（只读；本阶段读回不可安全关联）
    A-->>C: ReadReply（只记录不可用，不更新 observed）
    Note over C,M: machine 只接受仍在场且已 accepted 的当前 session 关联 MATCHES；终态迟到读回无效
    Note over C,U: disconnect/release 立即终结 ticket；不自动重试、不从偏好重放
```

> 数据流约束对应 §2.24.4 / §2.24.5A：恢复只读不重放、不自动重试写、ACCEPTED 非生效、读回匹配非因果；
> session / request 单调序列防旧回调。UI、启动链、生产工厂和真实车辆适配仍不在本阶段范围。

---

## 4. 启动路径（老车机硬约束）

```
Application.onCreate
  └─ 只做：StorageRepository 初始化 + 日志开关
LauncherActivity.onCreate
  └─ 首屏同步做：读 Dock 槽位配置、读壁纸配置、建 3 个主页面容器
  └─ 首屏后 post 到后台线程：
       · 已安装应用扫描（LauncherManager）
       · 本地音乐扫盘（LocalMusicScanner）
       · 天气刷新（Weather）
       · 蓝牙设备列表（HudChannel）
       · 平台与车辆只读探测（data/PlatformProbeImpl + vehicle/Probe）
MainActivity.onCreate（工具箱）
  └─ 首屏只建搜索框 + 天气卡 + 工具按钮
  └─ ToolboxWiring.install(this) 装配 16 块磁贴（顺序 = domain/ToolboxTiles.all()）
  └─ 探测结果、HUD 设备列表全部延迟（ProbeReportHelper 只负责渲染）
```

**红线**：`Application.onCreate` 与两个 Activity 的 `onCreate` 里不得出现网络请求、扫盘、蓝牙扫描。

> **车辆信号的懒起口径（UI 审查 P1 整改）**：落盘模式是「车辆」时，`onCreate` 里的
> `applyLauncherMode` **只恢复「哪一页可见」**，`VehicleModeView.setActive(true)` 仅记下
> 「宿主要车辆模式」这个意图。真正的 OBD 蓝牙连接与 4 条 820A 本态轮询由
> `VehicleModeView.syncSignals()` 统一起停，判定条件是
> **「宿主要本模式 + 已挂窗口 + 本视图与窗口都可见」** 三条同时成立；
> 且起信号 `post` 到首帧之后，停信号同步执行。
> 因此冷启动既不连 OBD、也不起轮询线程；切走 / 被盖住 / 视图摘掉立即停。
> 这与 `TireHost` 类注释自述的「不进启动路径」一致。

---

## 4.5 多平台能力门契约 `ICapabilityGate`（P10 交付）

```java
public interface ICapabilityGate {

    // ---- 能力枚举（与系统版本相关） ----
    int FEATURE_BASE            = 1;   // API 19：桌面/卡片/音乐/天气/HUD本机/探测/激活
    int FEATURE_BLE_SCAN_MODERN = 2;   // API 21+：BluetoothLeScanner（否则走 startLeScan）
    int FEATURE_RUNTIME_PERM    = 3;   // API 23+：requestPermissions
    int FEATURE_NOTIF_CHANNEL   = 4;   // API 26+：NotificationChannel
    int FEATURE_APP_WIDGET      = 5;   // API 26+：ActivityView 小窗
    int FEATURE_ADAPTIVE_ICON   = 6;   // API 26+：自适应图标

    /** 当前系统是否具备该能力。纯函数，可单测。 */
    boolean can(int feature);

    /** 当前 SDK_INT（仅供日志与调试，UI 层不得用它做判断）。 */
    int sdkInt();

    /** 能力缺失时给用户的说明文案（已本地化，不含技术术语）。 */
    String reasonOf(int feature);

    /** 低版本车机上不可用功能的统一提示。 */
    String unsupportedToast();
}
```

**实现规则**
1. `CapabilityGate` 是 domain 层单例，`Application.onCreate` 里构造一次并缓存。
2. `can()` 内部只比较 `sdkInt` 与常量阈值，**不读任何系统服务**（保证纯函数、可单测、启动零开销）。
3. UI 层只调 `can()` 与 `reasonOf()`；**禁止** import `android.os.Build`。
4. 需要运行时探测的能力（蓝牙是否打开、光感是否存在、是否装了高德）**不进** `can()`，
   由各 data 层自己探测后经 Domain 上报，UI 层同样只问 Domain。

**5. 分档口径（早期迭代定案，与 §5「明确不做」的分界）**

一条能力如果「**新机型能做、老机型降级也能做**」，就**不是** §5 意义上的「不做」，
必须拆成两条 `FEATURE_*` 常量进本能力门，由 `can()` 判定后分档实现。
只有下列两类才允许写进 §5：**合规边界**（素材 / 密钥来自他人，与版本无关）、
**需求边界**（需常驻后端服务）。因「老机型没有新 API」而放弃的，一律改判为分档。

老机型的降级方式二选一，且必须在实现处写明选了哪一种：

| 降级方式 | 含义 | 例子 |
|---|---|---|
| **旧 API 替代** | 同一功能、不同系统接口 | 最近任务：`GET_TASKS`（API 19）→ `UsageStatsManager`（API 22+） |
| **静态降级** | 效果减弱但功能不丢 | 背景模糊：`RenderScript ScriptIntrinsicBlur`（API 17+）→ `RenderEffect`（API 31+）；更低版本退半透明 |

能力门与 `PlatformType`（CS11 / E03 / 820A / E01）的分工**不变**：
`PlatformType` 只用于日志与提示文案，**永远不进判定分支**；
新增分档能力时同样**禁止**写 `if (platform == CS11)` 这类按机型写死的分支。

**先例**：`FEATURE_HOTSPOT_TETHER`（API 26 起反射拿不到 `startTethering`）
就是「低版本可行、高版本不可行」的反向分档，本轮新增的最近任务 / 背景模糊是同型问题的正向分档。

---

## 4.6 局域网传输的动作契约与口令鉴权（早期迭代定案，早期迭代补网关）

手机端通过浏览器访问车机的 18080 端口收发文件。**收上传是加法，下载与删除是减法或破坏**，
两者对「名字」的可信度要求不是一个量级，因此分成两条链：

| 路由（口令前缀之后） | 方法 | 名字处理 | 失败回什么 |
|---|---|---|---|
| `upload` | POST | `sanitizeName`（清洗后照用：去目录部分、去控制字符、`..`→`_`、超长截尾、空名回落 `upload.bin`） | 400 / 500 |
| `list` | GET | 不涉及名字 | — |
| `download?name=` | GET | **`SharedFileGuard.resolve`**（合法才服务，否则 null） | 404 |
| `delete?name=` | POST | **`SharedFileGuard.resolve`**（合法才删，否则 null） | 404 / 500 |

### 4.6.1 一次性口令网关（早期迭代）

早期迭代只解决了「名字可不可信」，没解决「**谁**在删」。四条路由原先全靠「同一 WiFi」隔离：
收到同一热点上的任何设备打开 `http://<ip>:18080/` 就有权删文件。早期迭代补一道会话级口令。

| 请求 | 结果 |
|---|---|
| `/t/<本次会话口令>/` 及前缀下四条路由 | 正常服务（200 / 400 / 404 / 500 照旧） |
| `/t/<本次会话口令>`（少结尾斜杠） | **302** → `/t/<本次会话口令>/`，`Location` 是相对路径 |
| 无前缀 / 前缀口令错 / 前缀不全 | **403** 人话页（「请扫车机屏幕上的二维码」），不回显收到的路径、不含任何口令参数 |
| `/t/<口令>/<未知路由>` | 404（口令这道门已过，404 与 403 的差别不泄露路由是否存在） |

**口令放在路径前缀里，不用 Cookie、不用请求头**：`http://<ip>:<port>/t/<token>/`。
页面内所有链接与 `fetch` 一律写**相对路径**（`list` / `download?name=` / `delete?name=` / `upload`），
浏览器按当前目录解析、前缀自动带下去。给每个 `href` 手拼 token 的话，漏一处就破一个洞；
相对路径把「漏一处」这件事在结构上排除掉。由此 `listenUrl()` **必须**以斜杠结尾——
少了它浏览器会把前缀最后一段当成文件名，`list` 被拼成 `/t/list`，整页按钮全 403。

**口令每次服务启动重新生成，不落盘**（`LanTransferServer#start` 里现生成，`stop` 里作废）。
停服再开旧书签自然失效，这是有意的：它是「本次打开」的凭证，不是设备身份。
字符集去掉易混的 `0O1lIi`、长度 8，**只由 `lan/LanTokenGate` 生成**，别处不得再写一份随机逻辑。

**比较必须常量时间**：逐字符异或累积进同一个 `diff`，不在任何一个字节不同时提前返回。
提前返回会给攻击者一个按字节试错的计时侧信道，而口令只有 8 位，白送一位进度没必要。
`LanTokenGateTest` 有一条源码守卫钉住「`diff |= a ^ b;` 这一句在、`equals` 不在」。

**日志绝不出现口令**：`Log` / `AppLog` 一行都不许拼 token。口令一旦进了 logcat，
同机任何能读日志的应用都能拿到它，这道锁就白加了。403 页面同样不回显——
把试错结果写回页面，等于替正在猜口令的人省一轮。

**分层**：`lan/LanTokenGate` 是**纯 Java（零 Android import）**的纯函数类
（`newToken` / `matches` / `prefixOf` / `routeOf` / `redirectOf`），
`lan/SharedFileGuard` 与 `lan/HttpResponder` 同样零 Android import，三者都能在 JVM 上直接单测；
`LanTransferServer` 只允许碰 `android.util.Log`。

### 4.6.2 名字与传输的既有约束

**为什么上传能清洗、下载删除不能**：上传时客户端给的名字只用来决定**新文件叫什么**，
清洗后的名字与用户没什么关系；下载/删除时那个名字指向**已经在盘上的某个文件**，
清洗过的名字指向的是另一个文件——删错了没有任何补救。所以 `lan/SharedFileGuard`
**一条容错都不留**：不合法一律 `null`（调用方回 404），宁可少服务一个文件，不许多碰一个字节。

**拒绝清单**（每条都有单测，见 `SharedFileGuardTest`）：`null` / 空串 / 全空白 / `.` / `..` /
含 `/` / 含 `\` / 含 NUL 或其它控制字符 / 绝对路径 / 规范化后越出收件目录 / 目标不存在 /
目标是目录 / 目录本身为 `null` 或不是目录 / `.part` 半成品 / 指向目录外的符号链接。

**两道边界校验缺一不可**：先按「名字里不许有分隔符」挡住绝大多数穿越写法，
再用 `getCanonicalFile()` 的前缀比对（按目录边界比，不是按字符串前缀）挡住符号链接与
`..` 被文件系统解析后仍落在目录外的情况。

**删除只收 POST**：浏览器会预取页面里的 GET 链接，GET 删除等于给用户装了个自动删文件的机关。

**下载必须流式**：`lan/LanSharedFileService.download` 只出一份头（`HttpResponder.downloadHead`），
正文用 8KB 缓冲从 `FileInputStream` 往 socket 推。收件目录里可能是几百 MB 的视频，
整份读进内存会直接顶爆老车机 80MB 的上限。`Content-Disposition` 用 RFC 5987 的
`filename*=UTF-8''<百分号编码>`，中文名按 UTF-8 字节编码，不乱码不截断。

---

## 4.7 悬浮 Dock 栏 `dockoverlay`（早期迭代）

盖在**别的应用**上面的一条快捷栏：收起态是屏幕底部正中的一条细横条，点一下展开成一行
（应用槽位 ≤ 4 + 车控读数 + 时间 + 当前播放**含播放控制三键**），展开后无操作 5 秒自动收回；
本应用任一 Activity 回到前台时整条 Dock 摘窗消失。**默认关**，入口是工具箱的「悬浮 Dock」磁贴。

### 4.7.1 分层与文件

| 文件 | 层 | 职责 |
|---|---|---|
| `DockOverlayState` | 业务领域 | 三态状态机（隐藏 / 收起 / 展开）+ 两条熔断（用户开关、本应用是否在前台）。**零 android import** |
| `DockOverlayStyle` | 业务领域 | 底样式三档、自动收回时长、槽位上限的**唯一夹取入口**。**零 android import** |
| `DockOverlayController` | 业务领域 | 编排器：状态迁移交给 State、窗口动作交给 `DockWindow`、倒计时交给 `Scheduler`。**零 `android.view` / `android.content` / `android.app` import**，可在 JVM 单测里跑完整生命周期 |
| `DockOverlaySettings` | 业务领域 | 三个落盘键的读写（只依赖 `ISettingsStore` 契约，零 android import） |
| `DockOverlayForeground` | UI 表现 | 「本应用在不在前台」的唯一判定：数自家 Activity 的 started 计数 |
| `DockOverlayService` | UI 表现 | 接线层：把平台事件翻成控制器的四个入口，一行状态判断都不写 |
| `DockOverlayWindow` / `DockOverlayPlate` / `DockOverlayRow` | UI 表现 | 窗口、自绘底、展开态那一行 |
| `DockOverlayMediaState` | 业务领域 | 有没有曲目 / 在不在播 / 文字行 / 播放键三态图标的**唯一判定入口**。**零 android import**（早期迭代，见 §4.7.8） |
| `DockOverlayMediaControls` | UI 表现 | 播放控制三键：三个 Canvas 自绘按钮，只触摸、永不获焦（早期迭代，见 §4.7.8） |
| `DockOverlayPalette` | UI 表现 | 行内文字 / 分隔线**与播放三键图标**的日夜取色表（纯静态查表，只映射既有令牌，见 §4.7.7） |
| `DockOverlaySettingsPage` | UI 表现 | 开关 / 底样式三档 / 展开态预览 / 状态行，由 `ui/PageOverlay` 弹层承载 |

### 4.7.2 六条硬约束（与单测一一对应）

1. `DockOverlayController` 零 `android.view` / `android.content` / `android.app` import —
   由 `DockOverlayLayeringTest` 逐文件扫描源码守住。
2. `dockoverlay` 包内**零 `startActivity`**：启动应用只走既有
   `desktop/LauncherManager#launchApp`（路由、最近任务记录、未安装兜底都在那一处）。
3. `setSystemUiVisibility` 仍然只有 `desktop/DockBarWindowApplier` 一处；
   本包**一次都不调它**（窗口从不获焦，贴沉浸式标志位没有效果，也不该贴）。
4. 不加第三方依赖、不动 `minSdk` / `targetSdk` / `compileSdk`、不加新权限；
   `AndroidManifest.xml` 只 +1 个 service 声明（`exported=false`）。
5. 不复制任何参考实现的字符串 / 图标 / 色值 / 尺寸 / 布局 / 类结构；
   本包源码里出现参考软件的包名即判失败（字面量由守卫闸门持有，不在文档里复述）。
6. **任何状态都不撤 `FLAG_NOT_FOCUSABLE`**（PM 裁决 #1，见 §4.7.4），且
   `DockOverlayService#onDestroy` 必须调 `DockOverlayForeground.removeListener`
   （项目约定 §4 给该类的静态字段豁免，附加约束第三条）。两条各有一个
   `DockOverlayLayeringTest` 用例钉住：`overlayWindowNeverDropsNotFocusable` /
   `serviceUnsubscribesForegroundInOnDestroy`。
7. （早期迭代补）**播放控制三键同样永不获焦**，且**只有真实媒体时才出现**：
   `mediaControlsNeverTakeFocus` / `settingsPreviewNeverSendsMediaKeys` /
   `serviceForwardsMediaActionsAndResetsTheTimer` / `rowForwardsMediaStateInsteadOfGuessing`
   四个用例钉住，详见 §4.7.8。

### 4.7.3 为什么不用无障碍判前台

要知道「谁在前台」有三条路：无障碍服务（要用户单独授权）、系统的应用使用统计接口
（要授权且 API 21+）、截屏取包名（要额外权限）。**本工程自己就是桌面**，只需要知道
**自己**在不在前台，用 `Application.ActivityLifecycleCallbacks` 数 started 计数就够：
零权限、零跨进程查询、API 14 起就有。判定口径与既有 `ForegroundTracker` 完全一致，
两处不会各说各话。

### 4.7.4 窗口与退路

- 一个窗口两种形态（收起 / 展开），不拆两个窗口——切换时一摘一挂会闪一帧。
- 收起时窗口宽高只包住细横条，**两侧与上方压根不属于本窗口**，触摸自然落到下面的应用上，
  不靠 `FLAG_NOT_TOUCHABLE` 去模拟「透传」。
- **任何状态都保持 `FLAG_NOT_FOCUSABLE`**，展开态也不撤（早期迭代 PM 裁决 #1）。
  抢焦点就会打断用户正在导航的应用，这在车里是安全问题，不是体验问题。
  悬浮 Dock 因此**只做触摸**；「点应用 / 看时间 / 看播放」的方向键路径由**桌面内既有底栏**承担
  （产品口径见 `PRODUCT.md` §1.1）。窗口既从不获焦，本包也就不贴沉浸式标志位——
  系统按下面那个应用的标志位决定两条栏的可见性，`setSystemUiVisibility` 仍只有
  `desktop/DockBarWindowApplier` 一处。
- 挂窗失败（没授权 / 厂商裁掉）不抛异常，只表现为「没有那一条」，下次状态变化再试。
- 底样式三档（透明 / 半透明 / 渐变）只改「底有多实」，**不引入任何新色值**：
  底色取既有 `card_bg_light_alpha` / `card_bg_night_alpha`，只按档调不透明度。
- **换档作用于活窗口**：`DockOverlayWindow` 不缓存样式与日夜档，每次挂窗（`attach`）与每次
  重画（`render`）都从 `DockOverlaySettings#style()` 与 `PageNightMode#isNight()` 现读一次。
  设置页因此只负责落盘 + 刷自己的预览，不必摘窗重挂；用户退到别的应用时细横条一出现就是新档。
- 收起态横条做成「深色外壳 + 内层浅色棒」两层：单层浅色在白色网页上看不见、
  单层深色在深色导航上看不见（API 19 实测），两层保证任何底色上都至少有一层可见。

### 4.7.5 冒烟与实测

API 19 模拟器全链路（开关 → 退到别的应用 → 细横条 → 展开一行 → 点应用启动 →
5 秒自动收回 → 回桌面摘窗）逐项通过，截图与日志见内部冒烟记录。
冒烟中定位并修掉 4 个真实缺陷（服务不挂窗、开关不启停服务、白底横条消失、点格子无反应），
成因与修法见内部冒烟记录 §3；质检打回的 6 项（NOT_FOCUSABLE 撤位、活窗口不换档、CRLF、
死资源与死写入口、实读记录条目数、`onDestroy` 退订守卫）见内部冒烟记录 §5。

### 4.7.6 展开态车控读数（早期迭代）

展开态在「应用槽位」与「时间」之间插一段车控读数：主驾温度（`23.5°` / `23°`）、
风量（`风 3`）、座椅加热（`座 2`，**仅档位 > 0 时出现**），最多三格；点这一整段打开
既有空调面板（`HvacPanelManager#toggle(Context)`，与桌面底栏空调快控段的长按同一入口）。

**红线：绝不显示假数据。** 显示与否只由 `DockOverlayClimateSpec.cells(state, demo)` 决定：

| 条件 | 结果 |
|---|---|
| `demo == true`（没有真实车辆信号源，`ClimateModel#isDemoMode`） | 空表 → 整段 `GONE` |
| `state == null`（拿不到快照） | 空表 → 整段 `GONE` |
| `state.power == false`（空调关着） | 空表 → 整段 `GONE` |
| 其余 | `[温度, 风量]`，主驾座椅加热 > 0 时追加 `座 N` |

空表就是整段 `setVisibility(GONE)`——**不占位、不留空壳、不写「--」、不显示演示态的
22 度与 3 档**。分隔线长在读数段自己的里面，所以整段消失时分隔线一起消失，
演示态下的版面与早期迭代一致。副驾温度 / 吹风模式 / 两个除霜不进这一行（放不下，面板里有）。

**分层**：`DockOverlayClimateSpec` 是业务领域层，**零 `android.*` import（连 `R` 都不引）**，
只依赖纯 Java 的 `climate/ClimateState`，因此能在 JVM 单测里逐条钉死规则；
`DockOverlayClimateView` 是 UI 表现层，**不自取 `ClimateModel`**——模型由宿主
`DockOverlayService → DockOverlayWindow → DockOverlayRow` 逐层注入，
所以设置页预览那一段同一个视图不会去摸进程单例。

**监听**：`bind()` 时 `addListener`（模型会立刻回一帧快照），窗口 `detach()` / 视图
`onDetachedFromWindow` 时 `removeListener`；注册与否由布尔字段单独记账，重复调用幂等
（`CopyOnWriteArrayList` 里重复 add 会回调多次，幂等必须在注册侧守住），
与 `desktop/DockClimateControl` 同一范式。

**不新造数据通道**：仍只用既有 `climate/IClimateModel`（真信号源由 `LauncherApp` 在
能力门开启时注入 `data/EcarxClimateSignalSource`），不猜任何广播字段；
桌面底栏的 `desktop/DockClimateControl` 一行未改。

**验证**：`DockOverlayClimateSpecTest` 18 例（含「演示态必为空表」4 条硬断言与 2 条分层守卫）；
设备侧有数据时的显示由 debug 源集的 `dockoverlay/DockOverlayClimateProbeActivity` 取证
（注入**测试用**信号源，走真实视图与真实 Spec，不进 release），截图见
`内部实拍留档`。

### 4.7.7 展开态白天配色口径（早期迭代）

**问题**：底由 `DockOverlayPlate` 按日夜档画（日间 `card_bg_light_alpha` = `#E6FFFFFF`，近白），
而 `DockOverlayRow` / `DockOverlayClimateView` 的文字从早期迭代起就写死夜间令牌
（`fg_night` / `fg_secondary_night`）。**浅字压浅底**，白天整行发虚（早期迭代冒烟记录 §3 留档）。

**口径（唯一的取色入口）**：`dockoverlay/DockOverlayPalette` 三个纯静态查表方法，
只做「档位 → 既有令牌」的映射，**不新增任何色值**：

| 用途 | 日间（`night == false`） | 夜间（`night == true`） |
|---|---|---|
| `textRes` 主文字（时间 / 应用名 / 当前播放） | `text_primary_light` `#1A1A1A` | `fg_night` `#E2E8F0` |
| `secondaryRes` 次文字（占位 + 三格读数） | `text_secondary_light` `#3F4855` | `fg_secondary_night` `#BCC8D4` |
| `dividerRes` 段间竖分隔线 | `bg_card_stroke_light` `#40000000` | `dock_divider` `#14FFFFFF` |

**字与底同一次读档**：`DockOverlayWindow#applyCurrentStyle()` 里先取一个 `boolean night`，
再用同一个值调 `row.applyNight(night)` 与 `plate.applyStyle(style, night)`。
该方法在 `attach()` 与 `render()` 两处都被调用，所以**切日夜档不重开窗口就生效**；
**不许**在构造函数里读一次了事（否则切档不生效，与早期迭代「活窗口不换档」同类缺陷）。

**整行一起换**：`DockOverlayRow#applyNight(boolean)` 换完时间 / 播放 / 应用名 / 全部隔线，
并转调 `DockOverlayClimateView#applyNight(boolean)` 换三格读数与读数段自带那条隔线，
以及 `DockOverlayMediaControls#applyNight(boolean)` 换三个自绘图标（早期迭代）。
**应用槽位的图标底板不动**——它是 `desktop/AppIconPlate` 画的不透明浅色板，衬的是第三方图标亮度。

**验证**：`DockOverlayPaletteTest` 10 例——三档日夜各选对令牌（对着 `R.color.*` 断言，
不是字符串）、日/夜两项必须互不相同、三档主次不能同值；WCAG 2.x 对比度按 `colors.xml`
真实色值算（算法与 `ui/TextContrastTest` 同一份）：日间文字压**纯白**（`card_bg_light_alpha`
压白壁纸即纯白）与夜间文字压**纯黑**都 ≥4.5:1；另有三条源码静态守卫钉住
「渲染路径现读日夜档」「行视图与读数段不再写死夜间令牌」「构造里不许缓存档位」。
设备侧截图见 `内部实拍留档`。

### 4.7.8 展开态播放控制三键（早期迭代）

展开态的播放段由「一行字」变成「一行字 + 三个键」：上一首 / 播放暂停 / 下一首。
原型 `DesignDock.bindMediaSwipe` 有这个能力，本工程早期迭代只显示歌名，边导航边切歌
得退回桌面才点得到——这一轮把最后一半接上。

**五条口径（与单测一一对应）**

| 口径 | 实现 | 守卫 |
|---|---|---|
| 只做触摸、永不获焦 | 三个键 `setFocusable(false)` + `setFocusableInTouchMode(false)`，窗口标志位一个不动（`FLAG_NOT_FOCUSABLE` 保留，§4.7.2 第 6 条继续有效） | `DockOverlayLayeringTest#mediaControlsNeverTakeFocus` |
| 没有真实媒体信息就整组不出现 | 判据只有 `DockOverlayMediaState#controlsAvailable()`（= `NowPlaying#isValid()`）；false 时控制组 `GONE`，只剩既有占位「暂无媒体信息」，**不显示灰色假按钮** | `DockOverlayMediaStateTest#blankTitleAndArtistHaveNoTrack` 等 |
| 播放态未知不许编 | `playing` 是 `Boolean`，`null` 画「播放/暂停合一」形态；`true` 才画暂停、`false` 才画播放 | `DockOverlayMediaStateTest#playingNullDrawsCombinedIcon` |
| 图标一律 Canvas 自绘 | 三角 / 双竖条 / 双三角，无位图、无下载图标；颜色只走 `DockOverlayPalette#textRes` | `DockOverlayMediaStateTest#controlsTakeColorsOnlyFromPalette` |
| 可点区域 ≥48dp | `R.dimen.dock_overlay_media_touch` = 48dp（项目约定 §1：可能戴手套） | `DockOverlayMediaStateTest#touchTargetIsAtLeast48dp` |

**点击只做两件事**：调既有 `domain/MediaKeys`（`previous` / `playPause` / `next`）
+ 回报 `Host.onInteraction()` 重置 5 秒自动收回。**不新写广播、不 import 第三方音乐包名**——
键码与 DOWN/UP 成对发送的唯一实现是 `MediaKeys`，本包再写一遍就是两份规则各说各话。
`DockOverlayLayeringTest#serviceForwardsMediaActionsAndResetsTheTimer` 同时钉住
「三个动作都走 MediaKeys」与「动作后必有 `controller.onInteraction()`」，
并禁止本包出现 `ACTION_MEDIA_BUTTON` / `new KeyEvent(`。

**分层**：`DockOverlayMediaState` 是业务领域层，**零 `android.*` import**（连 `R` 都不引），
只依赖纯 Java 的 `music/NowPlaying`，因此「无曲目→隐藏 / 三态图标 / 文字拼接」全在 JVM 单测里钉死；
`DockOverlayMediaControls` 是 UI 表现层，**不自取** `PlayingListener`——状态由宿主
`DockOverlayService → DockOverlayWindow → DockOverlayRow` 逐层注入。

**文字拼接口径没变**：`NowPlaying` → 「歌名 - 歌手」的拼法从早期迭代的
`DockOverlayService#mediaLine` 原样搬到 `DockOverlayMediaState#lineOf`，
界面上看到的字一处未改（`DockOverlayMediaStateTest#lineJoinsTitleAndArtistExactlyAsBefore`）。

**设置页预览里三键看得见、按不响**：与「预览不真的启动应用」同一口径——
把三键的宿主传 `null`，键照样显示但点了不做事，且本页不 import `MediaKeys`。
`DockOverlayLayeringTest#settingsPreviewNeverSendsMediaKeys` 钉住。

**一个平台坑（本轮踩到并修掉）**：图标相对可点区域的比例最初写成
`<item name="…" format="float" type="dimen">`，`getDimension()` 在 API 19 上读它会抛
`Resources$NotFoundException: Resource ID … type #0x4 is not valid`，取证页一进去就崩。
比例本来也不是版面尺寸，已改成 `DockOverlayMediaControls` 里的几何常量 `ICON_RATIO`。
**新代码不要用 `<item format="float" type="dimen">`。**

**验证**：`DockOverlayMediaStateTest` 20 例 + `DockOverlayLayeringTest` 新增 4 例；
设备侧四态 × 日夜两档截图在 `内部实拍留档`，
「点下一首 → `KEYCODE_MEDIA_NEXT` 的 DOWN/UP」实据见内部冒烟记录。

---

## 5. 明确不做（架构层排除）

| 不做 | 原因 |
|---|---|
| 虚拟屏 / 副屏真实显示 | `VirtualDisplay` / `ADD_TRUSTED_DISPLAY` 需平台签名 |
| 仪表投屏 | `DimSupportManager` 需系统签名；已有本机 HUD 图片下发替代 |
| 车控写操作（座椅/空调/音量下发） | 厂商私有 SDK，不用 |
| 强制关应用 / 改系统时间 / 改系统日夜模式 / 注入事件 | 系统签名权限 |
| 应用商店 | 需账号与后端 |
| 承载第三方 App 的悬浮小窗（`ActivityView`） | **不是作弊项，已改判为分档候选**：API 26+ 可用，API 19 退「点击直接切应用」。当前两档都未实现，见 §4.5 规则 5 |
| 原版资源（700+ 转向箭头 PNG、车道线 PNG） | ECARX 版权，全部自绘 |
| 商业收费 / Gitee 授权清单 / 付款弹窗 | 项目约定合规红线 |

---

## 6. 交付批次（与派单对应）

| 批次 | 模块 | 依赖 |
|---|---|---|
| P1 | 桌面骨架：多页容器 + 页面指示点 + 槽位式 Dock + 抽屉 | 无 |
| P2 | 卡片族：导航 / 音乐 / 天气 / 胎压 / 车辆状态 / 快捷 | P1 |
| P3 | 音乐全屏页 + 黑胶 + 声波 + 歌词擦除 + 本地扫盘 | P2 |
| P4 | 空调面板 + 温度旋钮 + 座椅档位 + 风扇档位 | P1 |
| P5 | 壁纸（静态 / 视频 / 动态）+ 壁纸选择页 | P1 |
| P6 | 日夜模式三态 + 主题双套 + 设置覆盖层分栏 | P1 |
| P7 | 定时任务 + 驾驶模式 + 告警设置界面 + 悬浮球 | P1 |
| P8 | 局域网传输 + HUD 预览 + 车辆信号接入层 | P1 |
| P9 | 集成验证：构建 + 单测 + 静态检查 + 截图 | P1..P8 |
| P10 | `CapabilityGate` 多平台能力门 + 各功能置灰提示文案 + 工程模式 | P1 |
| P11 | 歌词获取层 + 增强导航栏 + HUD 模块 + 本地日志器 + 悬浮窗画中画降级 | P1 |
| P12 | 日夜定时 + 定时任务扩展 + 局域网传输 + 设计器 + 主题系统 + 应用更新 | P1 |
| P13 | 早期迭代：HUD 路况色带（TMC）透传：`hud/Tmc` 自绘 + `hud/HudTmcRelay` 节流下行 + `amap` TMC 解析 | P8 / P11 |

> 每批次验收标准：构建通过、单测不回归、单文件 ≤ 500 行、单函数 ≤ 50 行、圈复杂度 ≤ 10、
> 分层不被穿透（UI 不碰 data，data 不 import ui）、UI 层不直接判 `Build.VERSION.SDK_INT`。
