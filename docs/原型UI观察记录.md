# 原型 UI / 排版观察记录（1093.apk + 内嵌 desktop.apk）

> 类别：B 类闭源软件。本文件只记录**可观察事实**（清单里有什么组件、资源表里有哪些名字与尺寸档位），
> 作为「界面自绘」前的排版参照。**不记录任何代码逻辑，不复制任何文案、图片、字体。**
> 观察手段：`aapt dump badging / xmltree / resources`，未反汇编。

## 1. 包结构

| 项 | 值 |
|---|---|
| 主包 | `<样本包>`，versionName `1.0.01093-lynkco-tool`，versionCode 4189 |
| minSdk / targetSdk | 18 / 29，compileSdk 29 |
| 主 APK 大小 | 11.3 MB |
| 内嵌桌面 APK | `assets/desktop.apk`，`1.0.20273116-session-desktop`，minSdk 28 / targetSdk 29 |
| 壳 | 主包 Application 为 `com.yqsh.protector.shell.ProxyApplication`（加固壳），dex 在 `assets/protector/dexes.zip` |
| 入口 Activity | `com.claunchercard.manager.MainActivity`（MAIN + LAUNCHER + HOME + DEFAULT），即**同时是桌面又是工具箱** |
| 应用名（资源表） | 此处原为品牌名，改为中性称谓 |

主包自身的布局资源极少（只有 `activity_main`、`activity_main2`、`custom_dialog`、`window_layout`、`activity_bridge_control`），
真正的桌面界面全部在内嵌的 `desktop.apk` 里，`com.claunchercard.*` 是它的包名。

## 2. 桌面端界面骨架（desktop.apk 布局清单）

布局文件 43 个，分四类。

### 2.1 顶层容器
- `activity_main`（`DesktopRoot` 根）—— 单个容器承载全部页面，不做多 Activity 跳转
- `card_combined` / `card_map`（`CardCombinedBinding` / `CardMapBinding`）—— 两种卡片复合体

### 2.2 页面（Page*，桌面横向多页）
| 布局 | 用途 | 关键子视图 |
|---|---|---|
| `page_scene` | 主场景页，控件最多 | `SceneRoot` 根 + `sceneBottomCards` 底部卡片行 + 6 张玻璃卡（`sceneGuide` 导航 / `sceneMusicCard` 音乐 / `sceneClimateCard` 空调 / `sceneTireCard` 胎压 / `sceneCarCard` 车辆状态 / `sceneQuickCard` 快捷）+ `sceneWallpaper` 壁纸 + 壁纸指示点 9 个 + `sceneWindowHit` 车窗行 |
| `page_music` | 音乐全屏页 | 黑胶 `musicPageVinyl`、封面 `musicPageArt`、声波 `musicPageWave`、歌词三行（`musicPageLyric` 当前 / Prev / Next）、进度条 `musicPageProg`、播放控制三键、音乐源菜单 `musicSourceMenu`（9 个源：QQ / 网易 / 酷狗 / 酷我 / 汽水 / 喜马 / USB / 蓝牙 / 通用） |
| `page_climate` | 空调面板页 | `view_hvac_panel` + `hvac_panel_root` |
| `page_drawer` | 应用抽屉 | `drawerGrid`（GridLayout）+ `drawerModeFull` / `drawerModeWin` 两种模式切换 + `drawerPanel` 玻璃底 + `drawerScrim` |
| `page_floats` | 悬浮窗层 | `floatLayer` + `floatBubbles` |
| `page_settings` | 设置页 | `BlurScrimFrame` 根 + 左侧导航列表 `setNavList` + 右侧内容 `setBody` + 两个 Tab（`setTabGlobal` / `setTabSystem` 带计数徽章）+ `setVin` 车架号显示 |

### 2.3 可复用视图（View*）
| 布局 | 用途 | 结构要点 |
|---|---|---|
| `view_design_dock` | 底部 Dock 栏 | 槽位式：`dock360` / `dockHome` / `dockMedia` / `dockApps` + 空调快控（`dockAc` `dockAuto` `dockCirc` `dockDefrostF` `dockDefrostR`）+ 风扇 7 档 `dockFanLevel1..7` + 媒体信息（封面 + 标题 + 歌手 + 进度） |
| `view_design_status` | 顶部状态条 | 状态槽位容器 |
| `view_enhanced_nav_bar` | 增强导航条（可挂到系统导航栏窗口或覆盖层） | `navBarPill` 胶囊 + `navBarSlotScroll` 横向滚动槽位容器 |
| `view_hvac_panel` | 空调面板 | 主/副驾温度、风量、AC/AUTO/同步/循环、前后除霜、四个座椅通风加热、5 个自定义档位视图 `HvacSeatLevelView` |
| `view_page_dots` | 页面指示点 | 3 个点 + 3 个热区（可点按） |

### 2.4 槽位项（item_nav_*，Dock/导航条的可插拔槽位）
`datetime_slot` / `divider` / `empty_slot` / `fan_slot` / `icon_slot` / `lyric_slot` / `media_slot` / `temp_slot` / `text_toggle` / `nav_slot_manage` / `dock_app_choice` / `scheduled_task` / `float_window`

### 2.5 弹窗（dialog_*，共 17 个）
`activation` `camera360` `car_model` `color_picker` `custom_keys` `daynight` `desktop_layout` `dock_app_pick` `dock_bar` `hud_scan` `hud_settings` `lan_transfer` `nav_slot_manage` `pay_qr` `restart_confirm` `settings` `start_switch` `task_editor` `task_list` `update_progress`

## 3. 自绘控件清单（自定义 View，供界面自绘时对齐「控件种类」）

| 控件 | 基类 | 用途 |
|---|---|---|
| `GlassLayout` | LinearLayout | 背景模糊卡片容器（统一卡片外观） |
| `BlurScrimFrame` | FrameLayout | 模糊遮罩层 |
| `DesignCanvas` | FrameLayout | 设计画布容器 |
| `FitStrip` | FrameLayout | 适配条 |
| `SceneRoot` / `DesktopRoot` | FrameLayout | 场景 / 桌面根容器 |
| `VinylView` / `CoverGlowView` | View | 黑胶唱片 / 封面辉光 |
| `MusicWaveView` | View | 音乐声波 |
| `RingView` | View | 环形进度（播放态） |
| `TireTopView` | View | 胎压车模俯视 |
| `TempDialView` | View | 温度旋钮 |
| `HvacSeatLevelView` | View | 座椅档位条 |
| `WallpaperView` | View | 壁纸 |
| `LyricWipeTextView` | TextView | 歌词擦除动画文本 |
| `LyricGradientProgressDrawable` / `LyricGradientRingDrawable` | Drawable | 歌词渐变进度 / 渐变环 |
| `HsvColorPickerView` | View | HSV 取色器 |

## 4. 尺寸与配色档位（`dimen` / `color` 资源读数）

以下为资源表中与界面直接相关的条目，**两个值分别为默认档与第二个限定档**（横屏/大屏）。

### 4.1 底栏 / 导航条
| 项 | 值 |
|---|---|
| `navbar_height` | 46dp ｜ 100dp |
| `navbar_padding_x` | 12dp |
| `navbar_pill_margin_h` / `_v` | 14dp ｜ 4dp |
| `navbar_pill_radius` | 12dp |
| `navbar_slot_size` | 30dp |
| `navbar_slot_radius` | 999dp（全圆角胶囊） |
| `navbar_divider_height` | 16dp |
| 媒体槽 | 封面 24dp、封面托 28dp、圆角 14dp、播放键 28dp、标题 11sp、歌手 9sp、文本最小 96dp、整槽最小宽 200dp |
| 歌词槽 | 当前行 13sp、次行 10sp、最小宽 150dp |
| 温度槽 | 数值 17sp、风车 24dp、风扇图标 26dp、档位条 24×7dp、最小宽 112dp |
| 时间槽 | 14sp / 14sp、最小宽 196dp |
| 应用图标 | 28dp、圆角 6dp；360 键 26dp |

### 4.2 空调面板
`hvac_panel_width` 480dp｜960dp；`hvac_panel_btn_h` 48dp｜64dp；风量区高 88dp；数值区高 40dp。

### 4.3 弹窗
`settings_dialog_min_w` / `daynight_dialog_min_w` 420dp｜560dp；`dock_dialog_width` 480dp｜720dp；
`settings_grid_tile` 126dp、`settings_grid_tile_h` 87dp、`settings_grid_icon` 28dp；
日夜弹窗：按钮宽 180dp｜240dp、选项高 52.8dp、表情 16.8sp、标签 13sp｜15sp、切换图标 34dp｜40dp、按钮内边距 10dp。

### 4.4 局域网传输
面板宽 600dp｜1100dp、二维码 200dp｜420dp、列表行高 88dp｜200dp、内边距 10dp｜24dp。

### 4.5 配色（默认档｜第二档）
| 角色 | 值 |
|---|---|
| 页面底 | `bg_page` #101010｜#F2F3F5 |
| 卡片 | `bg_card` #1A1A1A｜#FFFFFF |
| 面板 / 输入 / 按钮 | `bg_panel` `bg_input` `bg_button` #1A1A1A/#2A2A2A｜#FFFFFF/#F0F1F3 |
| 描边 | `bg_button_stroke` #3AFFFFFF｜#40000000 |
| 遮罩 | `bg_overlay` #80000000 |
| 导航条底 | `bg_nav_bar` #6B162E2C｜#8FFFFFFF |
| 导航条描边 | `bg_nav_bar_stroke` #28FFFFFF｜#0F000000 |
| 槽位底 | `bg_nav_slot` #0FFFFFFF｜#80FFFFFF |
| 槽位选中 | `bg_nav_slot_active` #3D4A9BFF｜#2E4A78DC |
| 玻璃卡 | `scene_glass` #6B162E2C｜#8FFFFFFF；`scene_glass_stroke` #33FFFFFF｜#66FFFFFF |
| 主/次/弱文字 | `text_primary` #FFFFFF｜#1A1A1A；`text_secondary` #B3B3B3；`text_muted` #8A8A8A |
| 强调 | `dock_accent` #4A9BFF｜#2A6FDB；`text_activate` #FFD700｜#C9A000 |
| 歌词 | `lyric_current` #FFFFFF；`lyric_next` #66B3B3B3；`lyric_past` #55B3B3B3 |
| 进度条 | `seekbar_track` #333333｜#D0D0D0；`seekbar_progress` #FFFFFF｜#1A1A1A；`seekbar_delay_track` #3A3A3A｜#D8D8D8 |
| 胎压 | 正常 #00D68F、警告 #FFB800、危险 #FF3333、灰 #808080（各有日间档） |
| Dock 图标 | `dock_icon_primary` #EBFFFFFF、`dock_icon_secondary` #99FFFFFF、`dock_text_tertiary` #70FFFFFF、`dock_divider` #14FFFFFF |
| 设置 | `settings_group_line` #33FFFFFF、`settings_tile_on_fill` #244A9BFF、`icon_settings_grid` #5E5E5E |
| 开关选中填充 | `play_btn_stroke` #FFFFFF｜#1A1A1A |

## 5. 页面切换与导航行为（可观察部分）

- 单 Activity 承载 5 个横向页面：scene / music / climate / drawer / floats，另有 settings 以覆盖层形式弹出
- `page_dots` 只画 3 个点 → 主可见页为 3 页，音乐/空调等为全屏子页
- `sceneWpDot0..8` 共 9 个点 → 壁纸可选 9 张
- 导航条可三种挂载：系统导航栏窗口（TYPE_NAVIGATION_BAR）、导航栏面板、覆盖层（canDrawOverlays 失败时降级）
- 槽位可横向滚动（`navBarSlotScroll`）且顺序可拖拽管理（`item_nav_slot_manage`）

## 6. 本项目不采纳的部分

- 付费 / 激活（`dialog_pay_qr`、`PayPricingManager`、Gitee 授权清单）→ 全部剔除，只保留本地自建名单比对
- 原车系统级隐藏 Dock / 状态栏、`StatusBarManager`、`policy_control`、`IWindowManager.setOverscan` 等依赖系统签名的路径 → 不实现
- HiCar 抑制、`forceStopPackage`、投屏 DimSupport → 不实现
- 加固壳（protector / shadowhook / integrity）→ 不实现
- 厂商私有 SDK（`ecarx.vehicleinfo.sdk.tpms`、`com.ecarx.sdk.weather`、adaptapi）→ 不实现，改用公开数据源或探测
