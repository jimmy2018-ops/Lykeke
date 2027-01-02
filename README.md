# Lykeke · 领克 / 吉利老车机桌面 & 工具箱

<p align="center">
  <img src="docs/screenshots/readme/logo.png" alt="Lykeke Logo" width="200">
</p>


给领克 / 吉利那批老安卓车机用的第三方桌面/工具：既能当桌面，把导航、音乐、天气、车控做成常驻卡片摆在眼前；也是个工具箱，做车辆信号探测、歌词检索、HUD 出图、文件装包。

> 本项目与吉利、领克、亿咖通（ECARX）没有任何隶属或授权关系，是独立实现：界面全部自绘，代码从头写。

## 如果没有能安装第三方工具，可以使用lythro文件管理器
**路径一**：（E01领克06老版、E03老款车机）车机已开启 USB 调试或工程模式里的无线 ADB（端口通常为 5555），下载lythro+脚本，同一wifi热点或者USB相连，双击运行install-lythro脚本自动安装。

**路径二**：（820A车机）准备U盘（建议FAT32），把lythro放在U盘根目录。进入车机“设置”，完成重置操作，重启后停留在初始页面。依次点击屏幕四个角进入隐藏菜单，不要随意操作ADB等无关选项。找到第八个选项，点击进入“安装应用”功能。

**路径三**：（E01领克06车机20-22款）准备U盘（建议FAT32），把E01压缩文件包+lythro下载，解压后放在U盘根目录（三个文件），插入车机下方的USB口，车机会提示USB1插入，什么都不操作等待1-3分钟，再关闭“USB插入”弹窗提示，然后看下应用列表就有安装好的软件了。

https://wwayu.lanzouv.com/b0kpjj4ad
密码:6b3j

![lythro](docs/screenshots/readme/lythro.png) 


## 截图

| | |
|---|---|
| ![桌面 · 壁纸模式 · 日间](docs/screenshots/readme/desktop_wallpaper_day.png) | ![桌面 · 车辆模式 · 日间](docs/screenshots/readme/desktop_vehicle_day.png) |
| 壁纸模式 · 日间：胶囊车控入口 + 天气卡，液态玻璃真折射。快捷方式行默认隐藏，可在「日夜设置」里打开 | 车辆模式 · 日间：车舱气流图 + 胎压 / 车辆状态只读卡 |
| ![桌面 · 地图模式 · 日间](docs/screenshots/readme/desktop_map_day.png) | ![桌面 · 夜间](docs/screenshots/readme/desktop_night.png) |
| 地图模式 · 日间：车道指引 + 剩余里程，等导航联动后自动出路线 | 同一布局的夜档配色，壁纸亮度同步压低 |
| ![导航画中画小窗](docs/screenshots/readme/pip_mini_day.png) | ![悬浮 DockBar](docs/screenshots/readme/dock_overlay_day.png) |
| 高德广播触发的飞屏小窗，无黑块、圆角焦点环不裁 | 盖在后台应用上的快捷栏，展开带车控读数与媒体键 |
| ![HUD 车道条带输出图](docs/screenshots/readme/hud_lane_strip.jpg) | ![仪表副屏歌词面板](docs/screenshots/readme/cluster_lyric_aux_day.png) |
| HUD 车道条带输出图：多车道纵向拼接缩放到 240px，按 48KB 上限压缩 JPEG（实出 7.8KB） | 副屏窗口实拍：有词才有底、带擦除高亮与进度条 |
| ![座椅记忆面板](docs/screenshots/readme/seat_memory_day.png) | ![驾驶模式卡片](docs/screenshots/readme/drive_mode_day.png) |
| 车控写入口，场景车控之一 | 场景车控入口之一，日间玻璃底 |
| ![音乐页 · 有歌词](docs/screenshots/readme/music_day.png) | ![音乐页 · 无歌词](docs/screenshots/readme/music_day_no_lyric.png) |
| 左右分栏：封面在左，歌词逐字高亮 + 进度条在右 | 无歌词时右区显示无歌词提示，分栏布局不变 |
| ![在线音乐页 · 音乐搜索](docs/screenshots/readme/lyric_panel2.png) | ![音乐服务器页 · 第三方音乐源](docs/screenshots/readme/music_source_thirdparty_day.png) |
| 在线音乐：内置 QQ 音乐 / 网易云 / 酷狗三源并发 | 第三方音乐源：在「音乐服务器」页粘贴 JSON 配置或 .js 脚本地址即可接入 |
| ![壁纸选择 · 日间](docs/screenshots/readme/wallpaper_pick_day.png) | ![壁纸选择 · 夜间](docs/screenshots/readme/wallpaper_pick_night.png) |
| 主题与壁纸选择页：静态 / 视频 / 动态 / 自选图四类，玻璃底卡片 | 夜间配色，选中态高亮不变 |
| ![三带式仪表皮肤 · 副屏显示合成 · 日间](docs/screenshots/readme/cluster_skin_aux_day.png) | ![三带式仪表皮肤 · 副屏显示合成 · 夜间](docs/screenshots/readme/cluster_skin_aux_night.png) |
| 副屏 1920×720 显示合成实拍 · 日间：局部浅色薄托底 + 深墨，透明层叠白底预览 | 副屏 1920×720 显示合成实拍 · 夜间：叠在黑底上的效果（夜间本身纯透明、无托底板），浅墨配色 |
| ![三带式仪表皮肤 · 副屏显示合成 · 日间导航投屏让位](docs/screenshots/readme/cluster_skin_cast_day.png) | |
| 副屏 1920×720 显示合成实拍 · 日间导航投屏让位态（叠白底预览）：中央车模 / 光晕 / 柔影 / 能量波浪让位隐藏，右侧四胎压保留 |

## 主要能力

分桌面 / 车控 / 音乐 / 系统工具四组。

**桌面**：液态玻璃桌面（壁纸 / 车辆 / 地图三模式，6 枚胶囊车控入口，卡片可拖拽排序）；天气时钟、胎压 / 车门 / 能量 / 里程 / 灯光只读卡、正在播放卡；应用抽屉 + 底栏 Dock + 桌面快捷方式，排列即时落盘；悬浮 DockBar、悬浮球（含可选桌宠，自绘形象，无素材依赖）、画中画小窗、飞屏（副屏投影）；日夜模式（手动 / 定时 / 光感）、主题与壁纸（静态 / 视频 / 动态 / 自选图）。

**仪表皮肤**：三带式仪表皮肤是挂在 1920×720 仪表副屏最上层的透明覆盖窗（无整屏底色、无三带卡片框）。布局：左上 `HH:mm` 时钟；左侧大字车速（`km/h`）与功率读数（细轨道），竖分隔线隔开中央；左下电量、油量两项（图标 + 读数 + 细轨道）；中央车模 + 暖光晕 + 地影 + 底部能量波浪；右侧四轮胎压读数（数值 + `bar` 单位）+ 俯视图小车模（四轮色块随各自胎压等级变色）；顶部中央导航引导窄带仅在 `hasNav` 为真时显示；底部左右发丝线；右下 `READY` 与 `P R N D` 挡位常显，当前挡位套红块 `#E5484D` 白字（无挡位时不点红块）。入口在工具箱 →「仪表显示位置」页，「三带式仪表皮肤」开关负责上屏，「预览样式」在主屏演示日间 / 夜间两档、不动副屏；要真实或虚拟副屏才上屏。

日夜配色与薄托底：日间只在局部铺半透明浅色薄托底（`#B3FFFFFF`，内芯 alpha 179、外缘羽化，覆盖左侧时钟 / 车速 / 功率区、左下电量 / 油量区、右下 READY / 挡位区，以及有导航时的顶部窄带、胎压可见时的四个胎压读数处，薄底板总面积占比小于 40%），配深墨 `#11161D`（实测日间薄底板在参考底色上对比度 8.66:1）；夜间底板 alpha 恒为 0、完全不画托底板，整层纯透明叠底，配浅墨 `#F3F6FA`（叠黑底对比度 19.37:1）。日夜跟随真实日夜广播切换（日间桥接模式 0 / 夜间 1），实测系统时钟显示与 `HH:mm` 一致。

信号与无信号降级（真值优先，不造假读数）：胎压走 `TireModel` 读数链，有值立即刷新（`bar` 单位），普通值用主墨色、低压进警示色、危险进危险色（实测阈值低压警示 2.0 bar、低压危险 1.8 bar，因此 `2.1` bar 仍是普通色、`1.9` bar 进警示色）；挡位由挡位广播写入车辆停车状态后即时刷新。无车速信号时车速归 0 显示 `0`；电量无信号或未知（`<0`）显示 `--%` 且轨道填充为 0；油量不可读或读数为负（如 `-1`）时同样显示 `--%`、轨道填充为 0（车控能力门未放行时读不到里程/油量快照，绑定层保持 `-1` 未知值）；功率无源（未知值）显示 `-- kW` 且不画蓝色功率条（只画细轨道与中位刻度）；胎压无读数显示 `--`。

投屏让位与即时恢复（歌词/投屏叠层在 `applyLayerOrder` 调整层序时会主动调用皮肤的 `refreshSignals()` 立即重取信号，不等下一轮车况轮询）：导航投屏开启（`naviCasting`）时立即隐藏中央车模、光晕、地影与底部能量波浪（`isCenterCarVisible=false`）给地图让位，右侧四胎压与其余读数保留，结束导航投屏后立即恢复；音乐 / 歌词让位只看 `musicCasting`（歌词窗正在显示，或 `lyricText` 非空），为真时 `isTpmsVisible=false` 让出右侧胎压、中央车模不隐藏；歌词窗关闭后按 `lyricText` 是否为空判定：实测歌词窗关闭且 `lyricText` 为空（长度 0）时 `musicCasting=false`、胎压立即恢复；歌词窗已关但经歌词回调写入非空 `lyricText` 期间 `musicCasting` 仍为真、胎压继续保持让位，清空歌词文本后恢复。

**车控**：360 环视（倒挡唤起，300 ms 防抖）；空调写车控（调温 / 风量 / 座椅加热下发）；座椅记忆（存储 / 还原）；胎压真值（TPMS 信号）；场景空调（根据车况联动）；车辆信号探测（装车前先摸清这台车机开放了什么，只读）；方控硬键接管（默认关，只接管被改派的键）。

> **氛围灯**：契约骨架已落地，**当前不能控制车机氛围灯**。真实厂商适配器需要真车证据与另行审批后才会建文件，在此之前氛围灯页面不产生任何车端写入。见 `docs/ARCHITECTURE.md` §2.24。

**音乐**：正在播放自动跟随（监听音乐 App 前台通知自动取词）；音乐四源（本地文件、云盘 WebDAV、蓝牙音乐拉起、收音机），支持Emby/Subsonic音乐；第三方在线音源（同一个输入框粘贴 JSON 配置地址，或以 `.js` 结尾的脚本地址；脚本在本地 QuickJS 引擎里运行，仅用到时初始化，不影响冷启动）；在线三源歌词检索（QQ音乐 / 网易云 / 酷狗并发，按标题 / 歌手 / 时长归一化打分）；歌词解析（LRC 多时间戳、KRC 逐字跨度、占位行清洗）；HUD 车道图下发（本机目录 / 经典蓝牙 SPP / BLE 三条）。

**系统工具**：工具箱（探测 / 歌词 / HUD / 封面服务 / 文件装包 / 方控诊断）；方控诊断（抓方向盘按键码值，只读）；文件管理装第三方 App（扫下载目录 / 局域网落盘目录 / U 盘一层）；局域网文件传输（一次性口令）；应用自更新（GitHub Releases 查版本 + 三道校验）；定时任务、进程保活、日志导出。

## 兼容与限制

单 APK 覆盖四个车机平台，`minSdk` 固定 19，运行时按 `Build.VERSION.SDK_INT` 自动分档。

| 平台 | Android（API） | 适用车型 |
|---|---|---|
| **CS11** | 4.4（API 19） | 领克 01（19–20 款中高配）、领克 02（18–21 款中高配）、领克 03 / 03+（18–21 款中高配）、领克混动（18–21 款） |
| **E01** | 5.1（API 22） | 领克 06（19–22 款所有配置）、吉利星瑞 |
| **E03** | 10（API 29） | 领克 03（22 款所有配置，不含纯燃油版）、领克 02 / 02 HB（21–22 款）；后装 E03 主机同样适用 |
| **820A** | 9（API 28） | 领克 01（21–22 款所有配置）、领克 05（19–22 款所有配置） |

> 车型与平台对应依据公开论坛帖与一手口径整理，查不到确切版本的统一标「未确认」。**仅适用安卓车机**：CS11 早期有一批 Linux 版（恩智浦 IMX6），那批装不了 APK，不在支持范围内。

**操作方式**：以触摸为主，方向盘方控键（方向 / 确认 / 返回）作为辅助。纯按键能走基本操作，拖拽排序、取色等依赖触摸的交互不保证。

**关于平台签名（装车前先看）**：默认构建档用 AOSP 公开测试密钥签名——任何人都能签出同证书的包，不是秘密，也不能当正版凭证。它只在「ROM 确实用这把测试密钥构建」的车机上生效，授予 signature 级权限，且只对本来就是 signature 保护级别的权限有效。

- 它不会自动授予所有特权：privileged 级权限还要进 `/system/priv-app`。
- 它不会覆盖原车桌面：本应用包名 `com.lykeke.launcher`，平台签名只允许覆盖**同包名**的系统应用。
- 厂商自签的量产车机上，这把测试密钥无效，只能装 debug 包（无平台特权）。

## OTA 与签名连续性

更新包必须与车上现有包签名一致，否则系统拒绝安装（`INSTALL_FAILED_UPDATE_INCOMPATIBLE`）；换签名后唯一出路是卸载重装，会丢失全部配置。详见 `docs/签名方案.md`。

## 安装使用

**装包**：预编译 APK 见 Releases 页面（若暂无，按下方「开发构建」自己出包）。车机开一次 ADB 调试后：

```bash
adb connect <车机IP>:5555
adb install -r app-release.apk
```

装到指定用户空间：`adb shell pm install-existing --user <空间号> com.lykeke.launcher`。

**设为桌面**：装上后长按 Home 键，在桌面选择里选本应用。只想当工具箱用也行，卡片功能照常——本包不会覆盖原车桌面。

**日常用法**：

- **桌面**：卡片、Dock、应用抽屉都能拖拽排序，排列即时落盘，熄火重启不丢。
- **方控键**：方向键移动焦点、确认键进入、返回键退出。默认：静音键切静音、上一曲 / 下一曲切歌、相机键开合 360 环视，可改可存。
- **方控诊断**：工具箱 → 座舱 →「方控诊断」。按一下方向盘按键，列表多一行（键码 / 键名 / 时刻 / 当前映射）。按了没反应先来这里确认有没有码值发出；点「复制」整份记录进剪贴板。
- **文件传到车机**：工具箱 →「系统设置」→「局域网文件传输」，一次性口令；传完到「文件管理」装包。

## 开发构建

需要 JDK 17+、Android SDK Platform 34 与 Build-Tools、能拉到 Maven 中央仓库的网络。普通开发构建无需厂商 SDK、私有接口文档或平台签名材料。

刚 clone 下来没有 `signing/platform/` 材料时，release 构建会当场失败（这是刻意的：缺材料绝不静默换钥匙），先用 debug 档出包：

```bash
cd lynkco-android
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

默认档（不带 `-P`）出的是 AOSP 平台公签包，缺材料会明确报错，不悄悄退成别的签名：

```bash
./gradlew assembleRelease            # 平台公签档
./gradlew assembleDebug              # 产物：app/build/outputs/apk/debug/app-debug.apk
```

`local.properties` 里 `sdk.dir` 用正斜杠：`sdk.dir=C:/Users/<你>/AppData/Local/Android/Sdk`。

**测试**：`./gradlew test` 跑单元测试，跑完自动接「装 debug 包 → 起桌面 → 抓 logcat → 判崩溃」（任务 `collectLaunchLog`），需要在线 adb 设备或模拟器；崩溃报告落 `build-tmp/logs/crash_report.txt`。只跑纯单测用 `./gradlew testDebugUnitTest`。

签名档速查：默认 `assembleRelease` = 平台公签（AOSP 公开测试密钥，指纹 `c8a2e9bc…92ab8`）；`-Pflavor=system` = 平台公签 + `sharedUserId=android.uid.system`，产物改名 `app-release-system.apk`，只能装在确认用这把钥签的系统上。详见 `docs/签名方案.md`。

## 贡献反馈

有问题、想提需求，优先走 [Issues](../../issues)，这样别人也能搜到答案。想聊装车遇到的实际情况，见文末赞赏 / 交流群。

提 bug 时带上：车机平台（CS11 / E01 / E03 / 820A）、Android 版本、复现步骤、工具箱里导出的日志（已脱敏，不含定位 / 车架号 / 账号）。

## 许可证

本仓库**源码公开可见（source-available）**，按 **PolyForm Noncommercial License 1.0.0 + 附加署名要求**授权，许可证全文见仓库根目录 `LICENSE`。PolyForm Noncommercial 是非商业许可证，不是 OSI 认可的开源许可证。

| 场景 | 是否允许 |
|---|---|
| 个人使用 / 学习 / 研究 / 改装自己的车机 / 非商业用途 | ✅ 免费，可任意使用、修改、分发 |
| 学校、公益、政府、公共研究机构等非商业组织 | ✅ 免费 |
| 商业产品、商业服务、以营利为目的分发 | ❌ 需作者书面授权（仓库 Issue 联系） |

分发本软件或衍生作品时，保留版权声明与 `Required Notice:` 行，并在文档里声明来源。

第三方组件各自的许可（Apache-2.0 / EPL / MIT）不受本仓库许可影响，仍按各自条款执行。

## 致谢

| 组件 | 版本 | 许可证 | 用途 |
|---|---|---|---|
| [ExoPlayer](https://github.com/google/ExoPlayer) | 2.19.1 | Apache-2.0 | 本地与 WebDAV 单文件播放内核；API 19 下限下唯一可用的现代播放器，已 EOL，版本锁死 |
| [Gson](https://github.com/google/gson) | 2.10.1 | Apache-2.0 | JSON 解析 |
| AndroidX Core / AppCompat | 1.12.0 / 1.6.1 | Apache-2.0 | 兼容层与主题 |
| [JUnit 4](https://github.com/junit-team/junit4) | 4.13.2 | EPL-1.0 | 单元测试 |
| [CarHelper](https://github.com/jessehoo89/carhelper) | — | MIT（副本见 `third_party/`） | 车机多用户空间免平台签名安装思路 |
| [QuickJS](https://github.com/HarlonWang/quickjs)（wrapper-android 封装） | 3.2.0 | MIT / Apache-2.0（副本见 `third_party/`，重链说明见 `third_party/quickjs-shim/README.md`） | 在线 JS 音源脚本引擎 |

上表是当前构建实际声明的直接依赖（以 `app/build.gradle` 为准），CarHelper 不含构建依赖代码、只作思路归属保留；QuickJS 的 Java 封装以源码形式纳入构建，原生库按 API 19 自行重链。第三方在线音源的脚本与曲库内容由用户自行选择并提供，本项目不存储、不转发。

另用到的公开服务：[Open-Meteo](https://open-meteo.com)（天气与空气质量，无需 key）、Nominatim / BigDataCloud（逆地理取城市名）、高德地图车机版开放广播协议（导航引导与日夜模式数据）、GitHub Releases API（自更新查版本，只读、无 token）。本项目不存储、不转发任何曲库内容。

感谢上述项目与公开协议的维护者。

## 赞赏 / 交流群

这个项目不收钱、没有广告，装到车上就能用。如果它帮你省了点事，可以请作者喝杯咖啡。

<table>
<tr>
<td align="center" width="50%">
<img src="docs/donate/wechat.png" alt="微信赞赏码" width="320">
<br><b>微信</b>
</td>
<td align="center" width="50%">
<img src="docs/donate/alipay.png" alt="支付宝赞赏码" width="320">
<br><b>支付宝</b>
</td>
</tr>
</table>

想聊装车、提需求、看别人怎么配的，扫码进群：

<table>
<tr>
<td align="center">
<img src="docs/donate/qq-group.png" alt="Lykeke 共助群二维码" width="320">
<br><b>Lykeke 共助①群</b>（群号 1092322375）
</td>
</tr>
</table>


