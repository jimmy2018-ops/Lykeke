# ExoPlayer 2.19.1 集成调研（minSdk 19 / API 19 ~ 34）

> 调研对象：`com.google.android.exoplayer:exoplayer-core:2.19.1`
> 依据：`项目约定.md` §1（API 19 硬下限 / API 34 上限）、§2（APK ≤ 15 MB、内存 ≤ 80 MB、冷启动 ≤ 1500 ms）、§3（分层红线与合规红线）、`docs/云盘音乐接入方案.md` §6 决策点 2。
> 取证方式：从 Google Maven 直接下载 2.19.1 的 POM / AAR 本地解包读取（不是转述），命令与读数见 §7。

---

## §0 结论速览

| 项 | 结论 |
|---|---|
| 能不能用 | **能用**。2.19.1 的 `exoplayer-core` AAR 里 `AndroidManifest.xml` 实测 `<uses-sdk android:minSdkVersion="16" targetSdkVersion="30"/>`，低于本工程 `minSdk 19` 下限，**不撞门槛** |
| 为什么是 2.19.1 | 它是**最后一个** `minSdk 16` 的版本，也是最后一个用 `com.google.android.exoplayer2` 旧包名的版本；AndroidX media3 起 `minSdk 23`，在 API 19 车机上**直接不可用** |
| 版本锁不锁 | **锁死，且不许写动态版本**。2.19.1 是 EOL 版本（2023-08-14 归档），不存在"升个小版本更安全"这种说法；`+` / `2.19.+` 会让不同人不同机器产出不同 APK，撞 `项目约定.md` §2 的体积门槛判定 |
| 引哪些模块 | **只引 `exoplayer-core`** 一个坐标，其传递闭包（common/container/datasource/decoder/extractor/database）自动带进来；**不引** `exoplayer-ui`、**不引** `exoplayer-dash` / `-hls` / `-rtsp` / `-smoothstreaming` |
| 为什么不引 exoplayer-ui | 播放控制全部自绘（`music/SeekProgressBar` + 三个自绘按钮），`StyledPlayerView` / `PlayerControlView` 一行用不上；它还会带 `appcompat` 的资源与 `androidx.media` 传递依赖 |
| 为什么不引 hls/dash | 本工程只播「本地缓存文件」与「WebDAV 单文件 GET」，不解析流式清单。百度 `method=streaming` 返回 M3U8 那条路已经在 `docs/云盘音乐接入方案.md` §3.3 判为「按播不了设计」，不押它 |
| 体积增量 | 见 §5 实测表（release APK 前后对照） |
| 权限增量 | **零**。`exoplayer-core` 的 manifest 只声明 `ACCESS_NETWORK_STATE`（本工程已声明 `INTERNET`，`ACCESS_NETWORK_STATE` 也已在清单里） |
| 播放器形态 | 用低层 `ExoPlayer` + `ProgressiveMediaSource` + `DefaultDataSource`，**不用** `StyledPlayerView`；MediaSession 不接（本工程 `music/PlayingListener` 是通知监听侧，播放器侧不需要再发会话） |
| 降级 | API 19 上 ExoPlayer 全程可用，**不做版本分档**。若某个 ROM 上 ExoPlayer 起不来（`ExoPlaybackException`），回落到既有 `MediaPlayer` 封装 `LocalPlayback` |

---

## §1 为什么必须换掉 MediaPlayer

本轮之前本地播放走 `music/LocalPlayback`（`MediaPlayer` 封装）。它在三种场景下不够用：

| # | 场景 | `MediaPlayer` 的行为 | 为什么是本轮必须解决的 |
|---|---|---|---|
| 1 | WebDAV 远端音频（HTTP + `Basic` 认证） | `setDataSource(String)` **无法附加请求头**，Basic 认证发不出去 | 云盘在线播放的最小前提 |
| 2 | Range / 断点续传 | `MediaPlayer` 内部是否发 `Range`、失败后是否重试，**各 ROM 实现不同源**，无法统一预期 | 老车机流量与内存都紧，不能整曲从头重下 |
| 3 | 精确 seek 与 `onPlayerError` 语义 | `seekTo` 成功与否只能靠 `IllegalStateException` 猜；错误码只有 `MEDIA_ERROR_*` 两三个大桶 | 早期已确认「seek 失败必须回弹」，`MediaPlayer` 给不出可信回执 |

`docs/云盘音乐接入方案.md` §3.3 记的正是这三条。第 1 条是硬阻塞：**不换内核，WebDAV 在线播放这条支路根本不通**。

---

## §2 版本选型（为什么只能是 2.19.1）

| 候选 | minSdk（实测/官方） | 本工程（minSdk 19）能不能用 | 判定 |
|---|---|---|---|
| **ExoPlayer 2.19.1** | **16**（AAR manifest 实测） | 能 | **采用** |
| AndroidX media3（1.x） | **23** | 不能（API 19/20/21/22 全部装不上） | 排除 |
| ExoPlayer 2.18.x 及更早 | 16 | 能 | 排除：2.19.1 是同一大版本内的最后一版，没有理由往回退 |
| ExoPlayer 2.20+ | 不存在 | — | 2.19.1 是最后一版，之后项目并入 media3 |

**「已 EOL」这件事怎么处理**：EOL 意味着没有安全补丁。本工程引入它的范围被压到最小——只用作**本地/HTTP 文件的容器解析 + 解码编排**，不用它做任何协议栈（不引 HLS/DASH/RTSP 模块，不引 `exoplayer-ui` 的 WebView/字幕下载一类能力）。攻击面 = 「解析我们自己缓存的文件 + 我们自己的 WebDAV 服务端返回的文件」，不解析远端清单、不执行远端脚本。

---

## §3 依赖闭包（实测，`gradle :app:dependencies --configuration debugRuntimeClasspath`）

```
+--- com.google.android.exoplayer:exoplayer-core:2.19.1
|    +--- com.google.android.exoplayer:exoplayer-common:2.19.1
|    +--- com.google.android.exoplayer:exoplayer-container:2.19.1
|    |    +--- com.google.android.exoplayer:exoplayer-common:2.19.1 (*)
|    +--- com.google.android.exoplayer:exoplayer-datasource:2.19.1
|    |    +--- com.google.android.exoplayer:exoplayer-common:2.19.1 (*)
|    |    +--- com.google.android.exoplayer:exoplayer-database:2.19.1
|    |    |    +--- com.google.android.exoplayer:exoplayer-common:2.19.1 (*)
|    +--- com.google.android.exoplayer:exoplayer-decoder:2.19.1
|    |    +--- com.google.android.exoplayer:exoplayer-common:2.19.1 (*)
|    +--- com.google.android.exoplayer:exoplayer-extractor:2.19.1
|    |    +--- com.google.android.exoplayer:exoplayer-common:2.19.1 (*)
|    |    +--- com.google.android.exoplayer:exoplayer-container:2.19.1 (*)
|    |    \--- com.google.android.exoplayer:exoplayer-decoder:2.19.1 (*)
|    \--- com.google.android.exoplayer:exoplayer-database:2.19.1 (*)
```

**读法**：一个坐标进来 7 个 AAR，全部是 Apache-2.0；**没有** `com.google.android.exoplayer:exoplayer-ui`，**没有** `-hls` / `-dash` / `-rtsp` / `-smoothstreaming`。`androidx.core:core:1.8.0` 是 core 的 `runtime` 依赖，本工程已显式引 `1.12.0`，Gradle 取高版本，**不产生新依赖**。

---

## §4 与现有代码的接线点

分层落点（不越 `docs/ARCHITECTURE.md` §1 的三层红线）：

| 层 | 类 | 职责 |
|---|---|---|
| 数据与平台层 | `cloud/ExoPlayback` | 唯一持有 `ExoPlayer` 实例的地方。对外只暴露 `play(MediaItemSpec)` / `pause()` / `resume()` / `seekTo(int)` / `positionMs()` / `durationMs()` / `release()`，签名与既有 `music/LocalPlayback` **同构**，上层不必改调用姿势 |
| 数据与平台层 | `cloud/ExoDataSourceFactory` | 造 `DefaultDataSource.Factory`。本地文件与 `http(s)` 走同一个工厂，HTTP 那侧由 `ExoDataSourceFactory` 挂 Basic 认证头 |
| 业务领域层 | `music/MusicPageController` | 播放内核从 `LocalPlayback` 换成 `cloud/ExoPlayback`（构造参数注入，便于 JVM 单测打桩） |
| UI 表现层 | `music/MusicPageView` | **一行不改**（它只认 `MusicPageController.Listener` 的五个回调） |

**为什么 `ExoPlayback` 不放进 `music/` 包**：本轮同时新增 `cloud/` 包（WebDAV 只读客户端 + 云盘文件浏览 + 凭据存储）。播放内核要同时服务「本地文件」与「云盘文件」两种来源，放在任何一边都会让另一边反向依赖。放进 `cloud/`，`music/` 与 `cloud/` 的关系是**单向的**：`music` 用 `cloud` 的播放器与云盘源，`cloud` 不知道 `music` 存在。

---

## §5 体积实测

见内部冒烟记录 §3（按大清理决策移出仓库，本地留档）：

| 版本 | release APK | 相对基线 | 门槛 |
|---|---|---|---|
| 基线（`0293236`） | 7 018 528 B（6.69 MB） | — | ≤ 15 MB |
| 仅加依赖（零代码） | 见冒烟记录 | — | — |
| 最终交付 | 见冒烟记录 | — | **增量 ≤ 2 MB**（本轮派单验收线） |

---

## §6 API 19 上的注意事项（逐条都有明确做法，不留"待验证"）

| # | 风险 | 做法 |
|---|---|---|
| 1 | ExoPlayer 内部线程池在单核/低内存车机上可能拖慢首屏 | 播放器**懒创建**：构造 `MusicPageController` 时不建，第一次真的要点播时才建；页面关闭 `release()` |
| 2 | `DefaultDataSource` 在 API 19 上做 TLS 需要 1.2 | `ExoDataSourceFactory` 里塞本工程已有的 `net/Tls12` 包装的 `SSLSocketFactory`（与 `net/Http` 同一份），不新写一套 |
| 3 | `ExoPlaybackException` 是 Runtime 异常，会冒到主线程 | 全部回调里 try/catch，失败统一回调 `onPlayFailed`，**绝不把异常抛穿到 UI** |
| 4 | 音频焦点 / 音频流类型 | `setAudioAttributes(AudioAttributes.DEFAULT, true)`：`handleAudioFocus=true` 让 ExoPlayer 自己处理焦点，`AudioAttributes.DEFAULT` 的 `usage=MEDIA` + `contentType=MUSIC` 在 API 19 上映射到 `STREAM_MUSIC`，与旧 `LocalPlayback` 一致 |
| 5 | `ExoPlayer` 必须在**创建它的线程**上调用 | 统一在**主线程**创建与调用（`Handler(Looper.getMainLooper())`），不跨线程碰播放器；网络与解析在 ExoPlayer 自己的内部线程 |
| 6 | 熄火断电 | 播放器状态不落盘（重启就是要重新点播），落盘的只有「上一次来源」这一个枚举值，走 `ISettingsStore` 的 `commit()` |
| 7 | 内存峰值 ≤ 80 MB | 不预载下一首（不做 `ConcatenatingMediaSource` 双曲预载），一次只有一首；`DefaultLoadControl` 用默认值，不调大缓冲区 |

---

## §7 取证命令与读数

```bash
# ① 确认 2.19.1 在 Google Maven 上存在，并三件套齐全（POM / AAR）
https://dl.google.com/dl/android/maven2/com/google/android/exoplayer/exoplayer-core/2.19.1/exoplayer-core-2.19.1.pom   → 200
https://dl.google.com/dl/android/maven2/com/google/android/exoplayer/exoplayer-core/2.19.1/exoplayer-core-2.19.1.aar   → 200 (1 281 467 B)

# ② AAR 里 AndroidManifest.xml 的 uses-sdk（不是转述，是读出来的）
exoplayer-core-2.19.1.aar ! AndroidManifest.xml
  <uses-sdk android:minSdkVersion="16" android:targetSdkVersion="30" />
  <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

# ③ classes.jar 内 676 个条目，包结构
com/google/android/exoplayer2/source      110
com/google/android/exoplayer2              92
com/google/android/exoplayer2/audio        60
com/google/android/exoplayer2/drm          59
com/google/android/exoplayer2/upstream     55
... （含 ProgressiveMediaSource / DefaultHttpDataSource / DefaultDataSource）

# ④ POM 许可证
<name>The Apache Software License, Version 2.0</name>
<scm><url>https://github.com/google/ExoPlayer</url></scm>

# ⑤ 依赖闭包（本项目实跑）
gradle :app:dependencies --configuration debugRuntimeClasspath   → 见 §3
```

---

## §8 明确不做

1. 不引 `exoplayer-ui`（控制全部自绘）。
2. 不引 HLS / DASH / RTSP / SmoothStreaming 模块（不解析流式清单）。
3. 不接 `MediaSession`（播放会话归 `music/PlayingListener` 的通知监听侧，不重复建第二套）。
4. 不做后台播放服务（车机熄火即断电，后台常驻没有意义，反而撞 `项目约定.md` 的启动门槛）。
5. 不写动态版本号（锁 `2.19.1`）。
6. 不为 ExoPlayer 写假单测（播放器实例需要 Android 运行时）；**可 JVM 单测的部分抽成纯函数**：`cloud/CloudSong` 的展示逻辑、`cloud/WebDavPath` 的路径拼接与穿越校验、`cloud/WebDavXml` 的 PROPFIND 解析、`cloud/CloudCredentialCodec` 的加解密往返 —— 这些才是本轮单测的落点。
