# 氛围灯页面 · UI 视觉方向提案

> 日期：2026-12-19（2026-12-20 定稿）  
> 角色：界面设计（前端）  
> 基线：`ac0015f8`（ambient 领域/数据基线 `27214511` 已验收）  
> 状态：**用户已选定方向 B（左栏索引 · 右区详情工作台，触屏车机触摸优先、非依赖方控）；视觉规范已定稿并入 `界面规范.md` §18。仍待 PM 批准 UI 接入阶段及 G1–G3 架构裁决，本轮未修改源码、Manifest 或架构边界，亦不代表真车可用或功能验收**  
> 参照真源：`界面规范.md`（§1~§7、§8.9、§8.11、§11~§16、§18）、`docs/ARCHITECTURE.md`（§2.24 含 §2.24.5A）、`项目约定.md`（§1~§3）

---

## 0. 设备边界与真实性硬约束（以仓库证据为准，不假设）

### 0.1 目标设备与氛围灯现状（仓库已核实事实）
- **目标机型与屏幕**（`项目约定.md` §1）：CS11（API 19）、E01（API 22）、E03（API 28）、820A（API 28）；横屏 `1080×600` / `1024×600` / `1280×720`（160dpi 基准，`1dp = 1px`）；全触摸屏 + 方控方向键/确认/返回（无实体键盘）。
- **通道、契约与平台现状**（`docs/氛围灯跨平台证据与待采集清单.md` §一~§四、`ARCHITECTURE.md` §2.24.0 / §2.24.5A）：
  - 四平台氛围灯真实通道均未核实，当前唯一生产适配器 `PendingAmbientLightAdapter` 恒返回 `AdapterStatus.PENDING` 与 `AmbientCapabilities.EMPTY`，写入恒返 `CommandOutcome.NOT_IMPLEMENTED`，读取恒返不可用回执。
  - **控制器现行契约边界（不可过度承诺）**：
    1. `IAmbientLightController` 仅暴露 `capabilities()`、`snapshot()`、`request*`、`refreshFromVehicle()`、`onConnected()`、`onDisconnected()`、`release()`、`isReleased()`；**不暴露** `AdapterStatus`（`AdapterStatus` 仅在 `IAmbientLightAdapter` 上），也**没有**异步变更回调（仅拉取式 `snapshot()`）。
    2. `AmbientStateSnapshot.VehicleObserved` 当前**仅含全局 `masterPower` 与全局 `color` 两字段**，**不包含**分区级颜色/亮度/分区开关观测，也**不包含** `musicSync` 观测。
    3. `AmbientCapabilities` 仅描述 `zones()`、`availability(feature, op)` 与 `domainStatus(feature, zoneOrNull)`，**不携带**亮度上下界/步进、颜色编码范围/离散色板、音乐同步模式枚举等值域元信息。
    4. `AmbientLightController.refreshFromVehicle(long)` 当前恒返 `CommandOutcome.NOT_IMPLEMENTED`（已释放返 `DISCONNECTED`，deadline≤0 返 `TIMEOUT`），**不更新 `observed`**。
  - 分区数量与物理位置映射（如「前排/中部/后排」）**未确认**；颜色值域、亮度值域、音乐同步模式枚举及是否需 `RECORD_AUDIO` 权限均处于 `AmbientDomainStatus.UNKNOWN`。

### 0.2 两方向共同遵守的视觉与诚实红线
1. **纯黑白日夜双档 + 区域化液态玻璃**：零新增颜色（仅用 `fa_*_day` / `fa_*_night` 与功能状态色 `fa_status_ok` / `fa_status_warn` / `fa_status_danger` / `fa_status_offline`）；卡片走 `GlassArea.MAIN`（`0x1A`~`0x40` 自适应玻璃 + 模糊折射 + `1dp` 发丝边），页底走 `PageGlassBinder` / 规范底；圆角 `card_radius`（`20dp` @w900）；间距 `4dp` 栅格；字号三档（`text_card_title` `20sp` / `text_card_body` `16sp` / `text_number_main` `28sp` @w900）；焦点框 `2dp` `fa_focus_ring_*` + `2dp` `fa_focus_halo_*` + `FocusBreathMotion`；可交互热区 `≥ 48dp`。
2. **无通道/能力未就绪时明确不可用且禁控（含禁旋钮/方控执行）**：当 `capabilities()` 中对应 `(feature × WRITE)` 非 `AVAILABLE` 或 `domainStatus != VERIFIED`（如当前 `AmbientCapabilities.EMPTY`）时，明确提示「通道未接入 / 该项不可用」，对应控件一律置灰禁用（`enabled=false`、`clickable=false`）。**禁用控件不仅不可触控点击，也严禁被方控方向键/旋钮确认键（`DPAD_CENTER` / `ENTER`）执行**（跳过焦点，或仅允许只读焦点停留在不可用说明容器上且按确认键严格无操作，绝不触发 `request*`）。若后续存在「读可用写不可用」且 `VehicleObserved` 有对应字段，仅展示该字段的只读观测，写入控件仍禁用。
3. **不虚构物理分区名**：严格按 `capabilities.zones()` 动态渲染；`zones()` 为空时不生成任何「区域 1/2/3」「前排/后排」占位。在 §2.24.5 R3（真车 C7 映射核实并经界面设计与用户确认物理名称）完成前，若显示已验证分区，**仅可原样显示原始 `AmbientZoneId.key`**（按 `key` 排序保证展示稳定），**严禁虚构任何物理位置名称**（如「前排」「中部」「后排」「主驾」「副驾」等）。
4. **不把 `preferences` 当 `observed`，不越界渲染未定义观测字段**：`AmbientStateSnapshot.observed`（车端读回）与 `preferences`（上次记录意图）在界面上分栏/分标签展示；未读回或 `unknown()` 一律显示「未读回 / —」，绝不拿偏好或 `0` 冒充车端现状。且按当前真实契约，`VehicleObserved` **仅能提供全局 `masterPower` 与全局 `color`**；分区级与 `musicSync` 车端观测须等架构扩展 `VehicleObserved` 后才可展示，当前不得虚构。
5. **严格遵守 `CommandOutcome.ACCEPTED` 真实契约语义**：`ACCEPTED` 仅表示「适配器同步受理了命令且控制器原子保存偏好意图成功」，**不保证最终一定能收到车端读回（在场 ticket 仍可能超时 `TIMEOUT`），也不保证车辆实际生效**。文案仅可提示「命令已受理（待读回确认，不代表已生效）」，禁止出现「已开启 / 已生效 / 设置成功」等误导文案；仅当同 `ticket` 关联读回出现且 `ReadbackMatch.MATCHES` 时提示「读回一致（观测匹配，不证明因果）」。若适配器已受理但偏好原子保存失败（`CommandEnd.outcome == FAILED` 且 `adapterAccepted == true`），须如实提示「偏好保存失败（适配器已受理）」，不得宣称车端已回滚。
6. **异步阻塞与资源释放约束**（供后续实现遵守）：`IAmbientLightController.request*` 会在调用线程阻塞等待至 `timeoutMsDeadline`，`request*` 与 `refreshFromVehicle` **均须在后台线程调用**，并在后台返回后主动重拉 `snapshot()` 刷新 UI；关页 / `onDetachedFromWindow` 时**必须调用 `controller.release()`**。

---

## 1. 入口口径（定案）

采用**工具箱磁贴作为本期唯一建议主入口**（走 `PageOverlay` 全屏承载，支持顶栏「返回」钮直接触摸关闭或系统 `BACK` 键收起，退出时调用 `controller.release()`）：

| 入口位置 | 形态与定位 | 本期裁决 | 说明 |
|---|---|---|---|
| **工具箱网格**（`ToolboxTiles` + `PageEntries`） | 新增独立磁贴「氛围灯」+ 短状态摘要（当前「未接入」） | **本期建议主入口** | 与「空调面板」「驾驶模式」「胎压设置」同级，触摸直达、状态诚实外显 |
| **桌面车控条 / 快捷菜单**（`VehicleControlStripView` / `QuickMenuView`） | 未经单独确认的快捷入口 | **本期不纳入（不扩大范围）** | 快捷菜单与桌面车控条未经单独确认不扩大范围；后续如需扩展须另行立项审批 |

---

## 2. 共同信息结构（两方向完全一致，严格区分当前态与未来态）

两个视觉方向承载完全相同的 5 组信息结构，仅版式骨架与交互焦点流不同；且两方向均按**当前真实契约**把能力拆分为两层：
- **【当前可实现：PENDING / 通道不可用页面】**（仍需用户选定方向 + PM 批准 UI 接入阶段及 G1/G2 裁决后才可编码）：完全依据现行 `AmbientCapabilities.EMPTY` 与 `AmbientStateSnapshot(preferences, observed(masterPower, color), inFlight, recentEnds)` 渲染，不依赖任何尚未批准的接口扩展。
- **【未来扩展：真实控制展示】**（须先补齐真车证据 + PM 立项审批 + 架构完成 G3 契约扩展后才可展示与启用）：具体数值步进/滑块、色块矩阵、音乐同步模式选择、分区级 `observed` 对照。

5 组信息结构如下：

1. **顶栏区**：页面标题「氛围灯」+ 基于 `capabilities()` 的通道状态徽章（当前恒显示「通道未接入 · 能力未知」，不假定控制器暴露 `AdapterStatus`）+「刷新」按钮（触发 `refreshFromVehicle`）+「返回」按钮。
2. **全局总控与音乐同步**：总开关（`MASTER_POWER`，当前 `WRITE != AVAILABLE` 故置灰禁用）+ 音乐同步（`MUSIC_SYNC`，当前域 `UNKNOWN` 故仅作「未核实 · 禁用」状态行；具体模式选择控件须待 G3 补充模式枚举并 `VERIFIED` 后才可渲染）。
3. **动态分区控制区**：遍历 `capabilities.zones()` 动态渲染分区项；**当前 `zones()` 为空，仅显示空态说明**，不预设分区数。仅当未来真实适配器给出 `zones()` 且 G3 补充了值域元信息后，才按**原始 `AmbientZoneId.key`**（不虚构物理名）渲染分区开关（`ZONE_POWER`）、亮度（`BRIGHTNESS`）与颜色（`COLOR`）控制。
4. **观测与偏好对照区**：显式分栏展示「车端观测（`observed`）」与「偏好意图（`preferences`）」。**按现行契约，`VehicleObserved` 仅含全局 `masterPower` 与全局 `color`**（当前均显示「未读回 / —」）；`preferences` 展示当前快照已有偏好（无则为「未设置」）。分区级与 `musicSync` 的车端观测留待 G3 扩展 `VehicleObserved` 后补齐，当前不虚构对应读回栏。
5. **底部状态与命令回执带**：展示在途命令（`inFlight`）与末次终态回执（`recentEnds`，如 `NOT_IMPLEMENTED` / `NO_INTERFACE_EVIDENCE` / `DOMAIN_UNKNOWN` / `TIMEOUT` / `DISCONNECTED`；若 `ACCEPTED` 仅示「已受理，待读回（不保证读回或生效）」；若 `FAILED` 且 `adapterAccepted=true` 提示「偏好保存失败（适配器已受理）」）。

---

## 3. 两个视觉方向（请用户二选一）

### 方向 A：「纵向分段全览页」（设置页同系 · 单列卡片流）

- **视觉路线**：沿用「驾驶模式页 / 胎压设置页」全屏分段卡风格（`PageGlassBinder` + `FrostedPageChrome`），所有分段自上而下铺成通栏玻璃段卡，停车状态下无需切换视角即可一屏纵览全部状态与禁用原因。
- **当前可实现视图（`PENDING` / 通道不可用页面，1280×720 @160dpi 示意）**：

```
┌─ 氛围灯（方向 A · 纵向分段全览 · PageOverlay 全屏弹层）──────────────────────┐
│  氛围灯   [通道未接入 · 能力未知]                        [刷新]      [返回]  │
│  ──────────────────────────────────────────────────────────────────────────  │
│  ┌─ 全局状态与禁用说明（MAIN 玻璃段卡 · 圆角 20dp）────────────────────────┐ │
│  │  总开关         [ 不可用 · 禁用 ]    不可触控 / 不可方控执行            │ │
│  │  音乐同步       [ 未核实 · 禁用 ]    说明：模式与值域尚未核实           │ │
│  └─────────────────────────────────────────────────────────────────────────┘ │
│  ┌─ 车端观测与偏好对照（现行契约仅含全局 masterPower / color）─────────────┐ │
│  │  车端观测：总开关 未读回(—)  |  颜色 未读回(—)                          │ │
│  │  偏好意图：总开关 未设置     |  颜色/亮度/分区/音乐同步 未设置          │ │
│  └─────────────────────────────────────────────────────────────────────────┘ │
│  ┌─ 动态分区区（按 capabilities.zones() 渲染；当前为空态）─────────────────┐ │
│  │  ○ 未检测到已验证的氛围灯分区（zones 为空，不预设分区数与物理名称）     │ │
│  └─────────────────────────────────────────────────────────────────────────┘ │
│  ┌─ 底部状态与末次命令回执带（NAV 玻璃条 · 常驻）──────────────────────────┐ │
│  │  状态：通道未接入（默认拒绝写入）；点击「刷新」返回 NOT_IMPLEMENTED      │ │
│  └─────────────────────────────────────────────────────────────────────────┘ │
└──────────────────────────────────────────────────────────────────────────────┘
```

- **未来扩展控制展示（须另经真车证据 + PM 立项 + G3 契约扩展后才可显示）**：
  - 当真实适配器就绪、`capabilities.zones()` 非空且 G3 补充了亮度范围/色板编码/音乐模式枚举与分区观测字段后，在「动态分区区」按**原始 `AmbientZoneId.key`**（排序后逐行，无物理名占位）展开各区控件：`[zoneKey]  分区开关  |  亮度调节  |  颜色选择`，并扩展分区级 `observed` 与 `preferences` 左右对照；仅对 `WRITE == AVAILABLE` 且 `domainStatus == VERIFIED` 的单项解锁操作。
- **四态表达**：
  - **空态 / 未接入态（当前阶段唯一生效主态）**：`capabilities()` 全 `UNKNOWN` 且 `zones()` 为空时，总控与音乐同步呈禁用态（`alpha=0.45f`，`enabled=false`，`clickable=false`），分区区收起为单张描边空态卡（零假分区、零假滑块/色块）；观测区仅展示现行 `VehicleObserved(masterPower, color)` 的「未读回 / —」。
  - **正常态（仅未来扩展阶段可用）**：对应 `(feature × WRITE)` 为 `AVAILABLE` 且 `domainStatus == VERIFIED` 时控件恢复 `alpha=1.0f`（热区 `≥48dp`）；仅在 G3 扩展完成后展示步进/色块/模式选择及分区观测。
  - **错误态**：命令返回 `FAILED / NO_PERMISSION / TIMEOUT / DISCONNECTED / NOT_IMPLEMENTED / NO_INTERFACE_EVIDENCE` 时，底部回执带显示 `4dp` `fa_status_danger`（或 `fa_status_warn`）圆点 + 精确原因；若 `CommandEnd.adapterAccepted == true` 且 `outcome == FAILED`，明确提示「偏好保存失败（适配器已受理）」，不宣称车端已回滚。
  - **加载 / 在途态**：后台执行 `refreshFromVehicle` 或 `request*`（`inFlight` 非空）时，对应动作展示「受理等待中…」并防重入；若返回 `ACCEPTED`，仅提示「命令已受理，等待读回确认（不保证读回或生效）」，不切为成功绿态。
- **焦点与返回路径**：
  - 纯纵向线性流：`刷新` → `返回` →（未来可用控件：`总开关` → `音乐同步` → `各可用分区原始 zoneKey 控件`）。
  - **禁用保护（硬约束）**：禁用态的总开关/音乐同步/分区控件不接收写入事件，**方控方向键与旋钮确认键（`DPAD_CENTER` / `ENTER`）严禁执行任何禁用控件**（禁用项设 `focusable=false` 直接跳过，或仅由只读说明卡承载焦点查看不可用原因且按确认键严格无操作），焦点不卡死、`ScrollView` 跟随可见焦点滚动。
  - 返回：`BACK` 键或右上角「返回」→ 触发 `controller.release()` → 关闭 `PageOverlay` 回宿主页。

---

### 方向 B：「左栏索引 · 右区详情工作台」（**用户已选定 · 触摸优先 · 定稿见 `界面规范.md` §18**）

- **视觉路线**：对齐「音乐全屏页 / 曲库页」左右双栏车规骨架——左侧索引轨（`34%` 宽，最小保护宽 `180dp`，索引项 `56dp` 高，列出「全局总控」「音乐同步」及动态 `zones()`），右侧详情工作区（`66%` 宽）聚焦展示当前选中对象与「车端观测 / 偏好意图」对照，减少同屏控件数并避让冗余说明文字。
- **交互定案（触屏车机 · 触摸为主 · 非依赖方控）**：所有交互优先围绕直接触摸点选与单指滚动设计（左栏点选即切右区、顶栏钮直接触摸触发、热区均 `≥ 48dp`），**不依赖方控/旋钮**；标准 `BACK` 键与基础焦点安全性仍保留，但**当前 `PENDING` 禁用态控件对任何输入（触摸点击、长按、方控确认键）均严格不可执行**。
- **当前可实现视图（`PENDING` / 通道不可用页面，方角满屏，适配 1024×600 / 1080×600 / 1280×720）**：

```
┌─ 氛围灯（方向 B · 左栏索引 + 右区详情 · PageOverlay 满屏）─────────────────┐
│  氛围灯   [通道未接入]                                      [刷新]   [返回] │
│  ┌─ 左侧索引轨（34%）──────────┐  ┌─ 右侧详情工作区（66% · MAIN 玻璃卡）─────┐ │
│  │ ▌ 全局总控       [不可用]   │  │  全局总控                                │ │
│  │   音乐同步       [未核实]   │  │  ──────────────────────────────────────  │ │
│  │                             │  │  [ 总开关 · 不可用 ]                     │ │
│  │   ── 分区 ──                │  │                                          │ │
│  │   暂无已验证分区            │  │  ┌─ 车端观测 ───────┐ ┌─ 偏好意图 ─────┐ │ │
│  │                             │  │  │ 总开关：—         │ │ 总开关：未设置 │ │ │
│  │                             │  │  │ 颜色：  —         │ │                │ │ │
│  │                             │  │  └───────────────────┘ └────────────────┘ │ │
│  └─────────────────────────────┘  └──────────────────────────────────────────┘ │
│  ┌─ 底部状态与回执带（NAV 玻璃条 · 常驻 ≥48dp）──────────────────────────────┐ │
│  │  ● 通道未接入                                                            │ │
│  └──────────────────────────────────────────────────────────────────────────┘ │
└──────────────────────────────────────────────────────────────────────────────┘
```

- **未来扩展控制展示（本阶段未批准，须另经真车证据 + PM 立项 + G1–G3 契约扩展后才可实现与显示）**：
  - 当真实适配器接入且 `capabilities.zones()` 非空后，左轨动态追加原始 `AmbientZoneId.key` 列表项（**仅显示原始 `zoneKey`，严禁虚构物理名称**）；切至「音乐同步」或某 `zoneKey` 且 G3 已扩展对应值域元信息与分区 `VehicleObserved` 字段后，右侧再切换渲染该对象的开关、步进亮度格、色块矩阵或模式选择，以及对应的观测/偏好对照（在 G3 扩展 `VehicleObserved` 前，分区与音乐同步右侧仅展示偏好意图并保持简洁占位）。
- **四态表达**：
  - **空态 / 未接入态（当前阶段唯一生效主态）**：左轨仅显示「全局总控」「音乐同步」及单行「暂无已验证分区」（零占位假分区）；右区禁用态控制位呈 `alpha=0.45f`、`enabled=false`、`clickable=false`、`focusable=false` 且无按下反馈；观测子卡仅展示现行 `VehicleObserved(masterPower, color)` 的 `—`。
  - **正常态（仅未来扩展阶段可用）**：左侧选中项挂 `3dp` 墨色竖条（`music_nav_bar_width`）与 `bg_music_sources_selected_*` 高亮底；右侧在对应项 `AVAILABLE + VERIFIED` 且 G3 元信息就绪时，集中渲染 `≥ 48dp` 触控控件；可交互项按下给 `alpha=0.70f` / `CardPressFeedback` 反馈。
  - **错误态**：若最近一次指令失败（`recentEnds`）或通道异常，底部状态回执带展示 `4dp` `fa_status_danger` / `fa_status_warn` 圆点 + 精简回执文案（含 `adapterAccepted=true` 但保存失败时示「偏好保存失败（适配器已受理）」，不声称车端回滚）。
  - **加载 / 在途态**：后台执行 `refreshFromVehicle` / `request*` 时，触发按钮切至「刷新中…」/「等待受理…」并防重入禁用（`alpha=0.45f`）；返回 `ACCEPTED` 时仅示「已受理（待读回）」，不切为成功绿态。
- **返回与禁用保护**：
  - **返回**：触摸顶栏「返回」钮或系统 `BACK` 键 → 触发 `controller.release()` → 关闭 `PageOverlay` 回工具箱宿主页。
  - **禁用保护（硬约束）**：当前 `PENDING` 阶段所有写控制均禁用，`focusable=false`、`clickable=false`，**触摸点击、长按、滑动及方控确认键（`DPAD_CENTER` / `ENTER`）严禁执行任何写入或状态切换**。

---

### 3.3 两方向核心差异对比

| 对比维度 | 方向 A：纵向分段全览 | 方向 B：左栏索引 + 右区工作台 |
|---|---|---|
| **空间结构** | 通栏纵向分段卡流（1 栏） | 左索引轨 34% + 右工作区 66%（2 栏） |
| **多分区扩展性（未来）** | 分区增多时依赖整页纵向滚动 | 左轨增行、右区恒定一屏，零纵向主区滚动 |
| **同屏聚焦密度** | 高（全局 + 音乐 + 分区同屏展开） | 低（右区每次只聚焦当前选中对象，大字大触区） |
| **旋钮/方向键流** | 纯上下流，心智简单 | 左选右调，多分区切控效率高（禁用态右区不进焦） |
| **复用既定页面范式** | 对齐 `drive/DriveModePageView` / `ui/TireSettingsPage` | 对齐 `music/MusicPageView` / `music/MusicSourcesPageView` |

---

## 4. 工程依据与后续推进清单（不改源码，仅备查）

### 4.1 现有依据文件与精确行号（本轮已核实）
- **架构与阶段边界**：
  - `docs/ARCHITECTURE.md:1346–1555`（§2.24 最小阶段边界、§2.24.2 动态分区、§2.24.4 命令回执六条硬约束、§2.24.5 R1–R7、§2.24.5A 后台 `request*`/锁/原子偏好/`refreshFromVehicle` 不更新 `observed`）
  - `docs/氛围灯跨平台证据与待采集清单.md:13–185`（四平台均未核实、未归属样本证据等级、物理分区未确认、缺口清单）
- **已落地 ambient 契约与实现**：
  - `app/src/main/java/com/lykeke/launcher/domain/ambient/IAmbientLightController.java:27–115`（`capabilities()`、`snapshot()`、`requestColor/Brightness/ZonePower/MasterPower/MusicSync`、`refreshFromVehicle`、`release()`）
  - `app/src/main/java/com/lykeke/launcher/domain/ambient/AmbientLightController.java:41–99, 199–209, 377–402, 499–564`（单线程队列 16/在场上限 17、`refreshFromVehicle` 恒返 `NOT_IMPLEMENTED`、同步阻塞 `awaitCompletion`）
  - `app/src/main/java/com/lykeke/launcher/domain/ambient/AmbientCapabilities.java:18–151`（`EMPTY`、`zones()`、`availability(feature, op)`、`domainStatus(feature, zoneOrNull)`）
  - `app/src/main/java/com/lykeke/launcher/domain/ambient/AmbientStateSnapshot.java:13–181`（`preferences`、`observed`、`inFlight`、`recentEnds`、`VehicleObserved` 仅含全局 `masterPower`/`color`）
  - `app/src/main/java/com/lykeke/launcher/domain/ambient/AmbientZoneId.java:13–47`（无物理名称）、`DomainIntValue.java:10–77`（非 `VERIFIED` 不可写）、`CommandOutcome.java:9–27`、`AdapterStatus.java:10–21`
  - `app/src/main/java/com/lykeke/launcher/data/ambient/PendingAmbientLightAdapter.java:28–103`（恒 `PENDING`/`EMPTY`、写入返 `NOT_IMPLEMENTED`、读返 `unavailable`）
- **UI 规范与既有界面范式**：
  - `界面规范.md:74–399`（纯黑白双档、三档字阶、4dp 栅格、两档圆角、控件最小尺寸）、`410–900`（焦点框、四区玻璃）、`3087–3360`（四态与双通道）
  - `app/src/main/res/values/colors.xml:387–559`（`fa_page_bg_*`、`fa_main_glass_*`、`fa_nav_glass_*`、`fa_focus_ring_*`、`fa_focus_halo_*`、`fa_status_*`）
  - `app/src/main/res/values-w900dp/dimens.xml:15–176, 355–385` / `values-w700dp/dimens.xml:328–360` / `values/dimens.xml:255–275`
  - `app/src/main/java/com/lykeke/launcher/ui/PageOverlay.java:39–196`、`FrostedPageChrome.java:21–170`、`PageGlassBinder.java:43–95`、`drive/DriveModePageView.java`、`ui/ToolboxWiring.java:42–110`、`PageEntries.java:69–195`、`domain/FeatureFlags.java:450–741`

### 4.2 视觉规范定稿落点与后续 PM 批准后拟改范围（本轮仍未写源码）
> 视觉规范已定稿至 `界面规范.md` §18（对应用户拍板方向 B · 触摸优先）。**以下源码/资源文件本轮均未修改**，仅作后续 PM 批准新阶段及 G1–G3 架构裁决后的实现范围清单；UI 层严禁 import `data/*`、`storage/*` 或 `android.os.Build`，且本定稿不构成真车可用或功能验收承诺。

1. **视觉真源文档（本轮已定稿）**：`界面规范.md` §18（登记方向 B 触摸优先、尺寸间距复用与缺口数值、日夜及全状态矩阵、`PENDING` 禁控与未来扩展边界）。
2. **UI 页面与视图（待后续批准后新增）**：
   - `app/src/main/java/com/lykeke/launcher/ui/AmbientLightPage.java`（承载方向 B 的纯 UI 视图，负责后台调用调度、状态渲染、关闭 `release()`）
   - 可按需拆出纯 UI 子视图（如 `ui/AmbientZoneListPanel.java` 等，守 `项目约定.md` §2 纯代码 ≤500 行门槛）
   - `app/src/main/res/layout/page_ambient_light.xml`（及方向 B 所需的项布局，不写硬编码颜色）
   - `app/src/main/res/drawable/ic_toolbox_ambient_light.xml`（纯矢量自绘线性图标）
3. **入口与资源接线（待后续批准后修改，仅工具箱主入口）**：
   - `app/src/main/res/values/strings.xml`（氛围灯标题、诚实状态/禁用/回执提示文案，严禁误导成功文案）
   - `app/src/main/java/com/lykeke/launcher/domain/ToolboxTiles.java` + `app/src/main/res/layout/activity_main.xml` + `app/src/main/java/com/lykeke/launcher/ui/ToolboxWiring.java`（工具箱磁贴登记）
   - `app/src/main/java/com/lykeke/launcher/PageEntries.java`（仅工具箱 `PageOverlay` 入口；`QuickMenuView` / `VehicleControlStripView` 未经单独确认不扩大范围）

### 4.3 待项目经理（PM）与架构决定的契约缺口（阻塞生产接入前需裁决）

| # | 缺口类别 | 现状事实依据 | 待 PM / 架构裁决事项 |
|---|---|---|---|
| **G1** | **生产装配与控制器生命周期** | `ARCHITECTURE.md` §2.24.0 / §2.24.5A 明确禁止新增 `AmbientLightSources` 生产工厂和启动链接线；当前 `AmbientLightController` 仅在单测构造，生产代码零引用 | ① 是否批准新增阶段及 `domain/AmbientLightSources`（参考 `VehicleSignalSources` 注入 `PendingAmbientLightAdapter` + `AmbientLightPrefsImpl`）；② 控制器实例作用域（按页 `onCreate` 创建、关页 `release()` vs 宿主单例复用）及后台单线程执行器归属 |
| **G2** | **Feature 门与 `FeatureFlags` 登记** | `ICapabilityGate` 最高号 `119`（`ARCHITECTURE.md` §2.24.2 明确暂不申请新号）；`FeatureFlags` 最高号 `1047`（`domain/FeatureFlags.java:505`），尚无氛围灯号；而 `PageOverlay.open(...)` 强制校验 `FeatureAccess.canOpen(businessFeature, gate)`（`PageOverlay.java:91, 108`） | ① 若经 `PageOverlay` 打开，是否先新增 `FeatureFlags.FEATURE_AMBIENT_LIGHT` 映射到 `ICapabilityGate.FEATURE_BASE`（保证页面能打开以展示「通道未接入」四态，而不被 `view_feature_disabled` 整页拦截）；② 入口是否同时进 `QuickMenuView` / `VehicleControlStripView` |
| **G3** | **控制器状态暴露、快照监听与多区观测/值域元数据契约** | ① `IAmbientLightController` 不暴露 `AdapterStatus`（当前仅在 `IAmbientLightAdapter`），且仅有拉取式 `snapshot()`（`IAmbientLightController.java:41`），无异步变更回调；② `VehicleObserved` 仅有全局 `masterPower` 与全局 `color`（`AmbientStateSnapshot.java:122–135`），无分区的 `colors`/`brightnesses`/`zonePowers` 与 `musicSync` 观测字段；③ `AmbientCapabilities` 未携带亮度上下界、步进、颜色编码范围及音乐同步模式列表元信息；④ `AmbientLightController.refreshFromVehicle()`（`199–209`）恒返 `NOT_IMPLEMENTED` 且不更新 `observed` | ① 确认 UI 是仅在 `request*` / `refresh` 后台返回后重拉 `snapshot()`，还是在 `IAmbientLightController` 补充只读 `SnapshotListener` / `AdapterStatus` 暴露；② 仅在未来真实适配阶段且另行审批后，再扩展 `VehicleObserved` 多分区与音乐同步读回结构及 `AmbientCapabilities` 值域元信息（min/max/step/色板/模式枚举） |

> **实施门禁声明**：方向 B 已由用户拍板并完成视觉规范定稿（`界面规范.md` §18），但**本定稿不代表 UI 已接入、不代表 G1–G3 架构门禁已通过、亦不代表真车可用或功能验收**。在 PM 完成新阶段立项与 G1–G3 架构裁决前，严禁编写任何氛围灯页面源码或改动 Manifest/依赖/生产装配。
