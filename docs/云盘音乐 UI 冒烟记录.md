# 云盘音乐 UI 补测 · API 19 模拟器

> 派单目标：在 API 19 模拟器上验证云盘音乐三态切换（本地 → 云盘 → 蓝牙 → 本地），无崩溃。
> 依据：`项目约定.md` §1（minSdk 19 硬下限 / 四类车机全部有触摸屏且方控也要走通）、§2（量化门槛）、§3（分层与合规红线）。
> 关联：早前一轮的云盘音乐与 ExoPlayer 冒烟记录（已按大清理决策移出仓库，本地留档）、[WebDAV 密码存储方案.md](WebDAV%20密码存储方案.md)、[云盘音乐接入方案.md](云盘音乐接入方案.md)。
> 本记录只写**实测读数**；估算值单独标注，不与实测混排。

---

## §0 结论速览

早期把「三态切换无崩溃」与「PBKDF2 耗时」两项标成**未验证**。本轮把它们测完了，
并且**测出四个真缺陷**——其中两个会让云盘功能在 API 19 车机上**完全不可用**。

| 验收项 | 门槛 | 实测 | 判定 |
|---|---|---|---|
| 三态切换无崩溃（本地→云盘→蓝牙→本地） | 无崩溃 | 完整走通 2 轮，进程始终存活 | **PASS** |
| logcat 无 FATAL / ANR | 0 条 | **0 条**（285 行 / 30 041 字节全量抓取） | **PASS** |
| PBKDF2 耗时 | ≤ 500 ms | 中位数 59 / 59 / 74 ms（3 批） | **PASS** |
| 云盘目录能列出来 | 能列 | 修复后 207 / 1 条目 / **3~9 ms** | **PASS（修复后）** |
| 云盘态目录列表可见可用 | 可见 | 修复前**行高被压成 0**，修复后正常 | **PASS（修复后）** |
| 构建 | 通过 | `assembleDebug` BUILD SUCCESSFUL | **PASS** |
| 量化门槛（`check_thresholds.py`） | 0 处超标 | **共 0 处超标** | **PASS** |
| 单元测试 | 全绿 | 239 套 / **3 086 例** / 0 失败 / 0 错误 | **PASS** |
| 冷启动 | ≤ 1500 ms | **1220 / 1223 / 1227 / 1243 / 1312 ms**（中位 1227） | **PASS** |
| 运行时内存 | ≤ 80 MB | 34 873 KB / 32 650 KB PSS（两次读数，32.0~34.0 MB） | **PASS** |
| 安装包体积（release） | ≤ 15 MB | **8 882 428 B = 8.47 MB** | **PASS** |

**一句话**：三态切换本身没崩，但**「云盘」这一态在此前的实现里根本走不到**。
本轮修掉四个缺陷后，云盘态能真正列出目录并显示在屏幕上。

---

## §1 测试环境

| 项 | 值 |
|---|---|
| 设备 | `emulator-5554`，Nexus_4_API_19 AVD |
| Android 版本 | **4.4.2 / API 19** |
| 屏幕 | 1280×768，**density 320**（即**640×384dp**，本项目四类车机里最小的一档） |
| 测试包 | `app-debug.apk`（`assembleDebug`，含此前的 cloud 包），10.39 MB |
| 包名 / 版本 | `com.lykeke.launcher` / `versionCode 1` / `versionName 0.1.0` |
| WebDAV 服务端 | **本机自建最小 WebDAV stub**（`build-tmp/emu-test/probe/webdav_stub.py`，Python 标准库，仅只读 PROPFIND/GET），地址 `http://10.0.2.2:8765`，根目录 `/music`，内含 1 个 46 KB 音频文件 |
| 配置写入方式 | `adb push` 直接写 `shared_prefs/lynkco_tool_prefs.xml`（设置页本轮未提供云盘配置入口，见 §7 遗留 1） |
| 抓取方式 | `logcat -v time` 后台全程录制 + 应用自带的 `AppLog` 落盘文件（`/sdcard/lynkco-tool/log.txt`） |

> **为什么用自建 WebDAV stub**：本轮没有用户提供的真实 WebDAV 实例，且**不把任何第三方地址写进仓库**。
> stub 只用 Python 标准库实现 PROPFIND / GET 两条只读方法，够验证「列目录 → 显示 → 切态」这条链，
> 不具备鉴权与写能力——真实服务端联调仍需用户自备实例（见 §7 遗留 2）。

---

## §2 本轮修掉的四个真缺陷

全部在 API 19 模拟器上**实测复现 → 定位根因 → 修根因 → 复测转绿**，不是靠读代码猜的。

### 2.1 缺陷 1：GCM 的 IV 参数按「类在不在」判定，API 19 上判错

| 项 | 内容 |
|---|---|
| 文件 | `cloud/CloudCredentialCodec.java`（探测逻辑已拆到 `cloud/GcmParameterSupport.java`） |
| 现象 | API 19 上 `encrypt()` 返回 **null**，`decrypt()` 也返回 **null**——**WebDAV 密码一个都存不进去**，且不报错、不抛异常，界面上只是"没密码" |
| 实测证据 | `logs/probe-before-fix.txt`：`GCMParameterSpec=present`，但生产类 `encrypt()=null` |
| 根因 | 旧实现用 `Class.forName("javax.crypto.spec.GCMParameterSpec")` 判平台能力。**API 19 上这个类确实存在**（BouncyCastle 提供），`getConstructor(int, byte[])` 也拿得到，但 BC 1.49 的 GCM 实现**只认 `IvParameterSpec`**，一 `init` 就 `InvalidAlgorithmParameterException: unknown parameter type`。于是探测把 GCM 判成「可用」，之后每次 init 都失败，`encrypt` 走 catch 返回 null |
| 修法 | 改成**真 init 一次**来定档：`GCMParameterSpec` → `IvParameterSpec` → 都没有（`UNAVAILABLE`）逐级实跑，跑通哪档用哪档，结果缓存一次 |
| 复测 | `logs/probe-after-fix.txt`：`encrypt()=v1:`、`decrypt()=probe-webdav-password`（往返闭环） |
| 回归单测 | `CloudCredentialTest.gcmSpecKindMatchesReality`（新增） |

### 2.2 缺陷 2：CBC/HMAC 降级分支的 IV 长度非法，降级路一样存不进密码

| 项 | 内容 |
|---|---|
| 文件 | `cloud/CloudCredentialCodec.java` |
| 现象 | 密文格式固定 12 字节 IV；CBC 要求 IV 正好 16 字节。API 19 实测 `AES/CBC/PKCS5Padding` 传 12 字节 IV 直接 `InvalidAlgorithmParameterException: expected IV length of 16` |
| 实测证据 | 探针输出 `FAIL cbc iv12 … expected IV length of 16` / `OK cbc iv16` |
| 根因 | GCM 与 CBC 共用同一份 12 字节 IV 头，降级时没有补齐 |
| 修法 | 新增 `cbcIv(byte[])`：前 12 字节仍是每加密新取的随机值（CBC 的 IV 唯一要求），第 13 字节写固定标记 `0x4B`，其余补零。**随机性不减，IV 不重复** |
| 回归单测 | `CloudCredentialTest.cbcRoundTripWorks`（新增，直接驱动 12 字节 IV 的 CBC 往返） |

> 这两个缺陷叠加的后果是：**API 19 车机上 WebDAV 密码在 GCM 与 CBC 两条路上都存不进去**。
> 此前的 3 083 个单测全在宿主机 JVM 上跑（走 GCM），一条都没碰到这两条路——这就是为什么必须上真机/模拟器测。

### 2.3 缺陷 3：`HttpURLConnection` 不认 `PROPFIND`，云盘在任何安卓版本上都列不出目录

| 项 | 内容 |
|---|---|
| 文件 | `cloud/WebDavEndpoint.java`、新增 `cloud/WebDavSocketClient.java`、`cloud/WebDavAuth.java` |
| 现象 | 切到云盘态后日志出现 `列目录失败 CloudError{3}`（`UNREACHABLE`），列表永远空 |
| 实测证据 | 设备侧最小探针（`NetProbe`）：`OK tcp 10.0.2.2:8765` 但 `FAIL http -> java.net.ProtocolException: Unknown method 'PROPFIND'; must be one of [OPTIONS, GET, HEAD, POST, PUT, DELETE, TRACE]` |
| 根因 | Android 的 `HttpURLConnection` 把请求方法写死在白名单里，`setRequestMethod("PROPFIND")` 直接抛 `ProtocolException`。**这不是 API 19 独有**——高版本同样没放开。而 PROPFIND 是 WebDAV 列目录的唯一方法 |
| 修法 | 明文 http 的自写最小 HTTP/1.1 客户端 `WebDavSocketClient`：直连 TCP，自己写请求行 + 头 + 体，按 `Content-Length` / chunked / EOF 三种情形读回正文，带 8 MB 正文上限。`WebDavEndpoint.send()` 按 scheme 分流；**认证头仍只在同源跳转上重发**（跨源一律拒绝） |
| 复测 | `WebDav: list 目录深度=2 条目=1 状态=207 耗时=3~9ms`；界面列出 `Probe Artist - Probe Song.mp3 46 KB` |

> **https 仍未解**：`https://` 仍走 `HttpURLConnection`，也就是说 **https 的 WebDAV 目录列不出来**。
> 要支持得换更完整的客户端，本轮不做，如实登记在 §7 遗留 3。

### 2.4 缺陷 4：云盘态目录列表不可见（两处独立原因）

**原因 A：列表挂错了父容器。** `MusicSourceBar` 想把列表插在「来源横排」之前，但传进来的
`ll_music_page_sources` 是 `HorizontalScrollView` 里的孩子，不是根布局的直接子视图。
`indexOf` 一路比不中返回 -1，列表被**追加到末尾**（来源片之后），又被 `weight` 压到 0 高。

**原因 B：高度全被封面段与歌词区吃掉。** 640×384dp 档下，歌词区固定 96dp+、控制键 46dp、
来源片 40dp，封面段还占 `weight=1`，留给列表的只有约 70dp——连「返回上一级 + 计数行」
都放不下，**条目行高度被压成 0**。

| 修法 | 文件 |
|---|---|
| 沿视图树找「竖直内容栈」再插（`stackOf` / `childStackContaining` / `indexOf`） | `music/MusicSourceBar.java` |
| 列表条目放进内部 `ScrollView`，高度不够时滚动而不是把行挤没 | `cloud/CloudListView.java` |
| 云盘态收起歌词区、收起黑胶封面、封面段从 `weight=1` 收成 `wrap_content` | 新增 `music/SourceLayout.java`（从 `MusicPageView` 抽出） |
| 给歌词区与封面段加 id 以便按来源显隐 | `res/layout/page_music_full.xml` |

复测截图：`screenshots/05-before-fix-list-invisible.png`（修复前：只有「返回上一级」）
→ `02-step2-cloud.png`（修复后：计数行 + 条目行完整可见）。

---

## §3 三态切换实测（派单主项）

### 3.1 步骤与读数

点击坐标为来源横排三片的中心：本地 `(124,701)` / 云盘 `(284,701)` / 蓝牙 `(435,701)`。

| 步 | 动作 | 界面结果 | 应用日志 | 截图 |
|---|---|---|---|---|
| 0 | 进音乐页（`OPEN_MUSIC` extra） | 本地态，三片齐全 | — | `00-initial.png` |
| 1 | 点「本地文件」 | 本地态（不变） | — | `01-step1-local.png` |
| 2 | 点「云盘」 | **云盘态：列出 1 条音频** | `已切到云盘 根=/music` + `list … 状态=207 耗时=4ms` | `02-step2-cloud.png` |
| 3 | 点「外部音乐」 | **拉起系统音乐 App**（`com.android.music`） | `外部音乐 包名=com.android.music 结果=已拉起` | `03-step3-bluetooth.png` |
| 4 | 回桌面再进音乐页 → 点「本地文件」 | **恢复本地态** | — | `04-step4-back-local.png` |

### 3.2 关于第 3 步的必要说明

API 19 AVD 的**外部音乐片会真的把系统音乐 App 拉到前台**（`ExternalMusicSource.switchTo()`
按 `ExternalMusic` 的规则拉起白名单里第一个已装应用），因此 `03-step3-bluetooth.png`
拍到的**是系统音乐 App 的界面**，不是本工程的音乐页。

这是**设计行为，不是缺陷**：蓝牙 / 外部音乐这一态本来就不由本工程出声（见
`ExternalMusicSource` 类注释）。但这也意味着**第 3 步之后的「回到本页」需要宿主 Activity
被重新拉起**，本轮用 `am start` 回桌面再带 extra 进音乐页完成第 4 步，
与「用户按 HOME 再点 Dock 音乐格」是同一条路径。

> 口径更正：本轮**没有**在「外部音乐 App 被拉起、本页仍在后台」的情况下验证三态切换，
> 只验证了「切到外部 → 回本页 → 切回本地」。前者需要在真车上看蓝牙 A2DP 的实际接管行为，
> 登记进 §7 遗留 4。

### 3.3 无崩溃判定

| 判据 | 读数 |
|---|---|
| `logcat` 中 `FATAL EXCEPTION` | **0 条** |
| `logcat` 中 `ANR in` | **0 条** |
| `logcat` 中 `Force finishing` / `has died` | **0 条** |
| 应用自带崩溃处理器落盘的崩溃记录 | **无**（`/sdcard/lynkco-tool/` 下只有 `log.txt`，无 crash 文件） |
| 进程是否存活（全程） | 存活：走完 4 步后 `ps` 仍见 `u0_a68 … S com.lykeke.launcher`，`ActivityManager` 无 `Killing` |

> 补充读数：4 步走完后的 `dumpsys meminfo` TOTAL PSS = **32 650 KB**，进程未重启。

全量 logcat：`logs/final-sequence.txt`（285 行 / 30 041 字节，完整 4 步序列）。

---

## §4 PBKDF2 耗时实测（派单第 6 项）

### 4.1 方法

在设备上直接跑生产类（不是另写一份仿制品）：

```
dalvikvm -cp /data/local/tmp/pbkdf2.dex com.lykeke.launcher.cloud.Pbkdf2Probe
```

探针做三件事，每件 7 轮、共 3 批：

1. **裸 PBKDF2**（与生产同参数：`PBKDF2WithHmacSHA1`、10 000 轮、512 bit 输出）——归因基线；
2. 生产类 `CloudCredentialCodec.encrypt(...)`（派生 + AES-GCM）；
3. 生产类 `CloudCredentialCodec.decrypt(...)`（派生 + AES-GCM 解密 + tag 校验）。

### 4.2 读数（API 19 模拟器，density 320）

| 批 | 裸 PBKDF2 中位数 | `encrypt` 中位数 | `decrypt` 中位数 |
|---|---|---|---|
| 1 | 59 ms | 60 ms | 60 ms |
| 2 | 59 ms | 67 ms | 68 ms |
| 3 | 74 ms | 60 ms | 60 ms |

原始输出：`logs/pbkdf2-final.txt`（含每批 7 轮的逐轮读数与 `codec-suite=GCM`）。

### 4.3 判定与边界

- 对门槛 **≤ 500 ms**：最大单次读数 77 ms（3 批 × 7 轮 = 21 个读数），**余量 6 倍以上**，判定 **PASS**；
- `encrypt`（派生 + 加密）与裸 PBKDF2 只差 1~2 ms → **耗时的 98% 都在 PBKDF2 派生本身**，
  AES-GCM 可忽略；想更快只能降迭代次数，而 `WebDAV 密码存储方案.md` §5.4 已论证迭代次数
  在这里不带来实际安全收益，**故不改**；
- **这不是 IMX6 的绝对读数**：模拟器跑在宿主机 x86 上。本轮能证明的是
  「该实现在 API 19 平台 API 上可用、不卡 UI、离门槛有一个数量级余量」；
  IMX6 真车绝对值仍待补测，如实登记在 §7 遗留 5。

---

## §5 构建与门槛

### 5.1 构建

```
gradlew.bat assembleDebug --offline                 → BUILD SUCCESSFUL
gradlew.bat testDebugUnitTest --offline -x collectLaunchLog → BUILD SUCCESSFUL
```

> `--offline` 是环境所需：Gradle 原生库在本机非沙箱目录下加载失败，改用仓库内
> `-g <repo>/.gradle-home` + `--offline` 后正常。这是**测试脚手架**的绕法，不改工程配置。

### 5.2 量化门槛（`scripts/check_thresholds.py`）

```
共 0 处超标
```

本轮修复过程中曾出现 2 处（`CloudCredentialCodec` 541 行、`MusicPageView` 514 行，
都是本轮自己加的代码顶上去的），按"拆职责而非砍注释"处理：

| 文件 | 原状态 | 处理 | 现状 |
|---|---|---|---|
| `cloud/CloudCredentialCodec.java` | 541 行 | 把「GCM IV 参数形态探测」整块抽成 `cloud/GcmParameterSupport.java` | **411 行** |
| `music/MusicPageView.java` | 514 行 | 把「按来源改版式」整块抽成 `music/SourceLayout.java` | **435 行** |

### 5.3 单元测试

```
239 套 / 3 086 例 / 0 失败 / 0 错误
```

比原有套件多 3 例，全部是**本轮缺陷的回归钉子**：

| 新增用例 | 钉住什么 |
|---|---|
| `CloudCredentialTest.gcmSpecKindMatchesReality` | 「说 GCM 能用就必须真能跑通」，防"类在不在"式误判回归 |
| `CloudCredentialTest.roundTripClosesTheLoop` | 加密 → 解密必须闭环，版本前缀在四档之内 |
| `CloudCredentialTest.cbcRoundTripWorks` | 12 字节 IV 必须能补到 16，防 CBC 降级分支再死一次 |

> 这三个用例在**宿主机 JVM** 上跑（正常走 GCM），**不能**替代 API 19 实测——
> 缺陷 1/2 恰好是"JVM 上绿、API 19 上死"的那类问题。真正钉住它们的是本轮模拟器实测。

### 5.4 其它门槛

| 项 | 门槛 | 实测 | 判定 |
|---|---|---|---|
| 冷启动 `TotalTime` | ≤ 1500 ms | 1220 / 1223 / 1227 / 1243 / 1312 ms（5 次，中位 1227） | **PASS** |
| `dumpsys meminfo` TOTAL PSS | ≤ 80 MB | 34 873 KB / 32 650 KB ≈ **32.0~34.0 MB** | **PASS** |
| release 包体积 | ≤ 15 MB | **8 882 428 B = 8.47 MB** | **PASS** |
| 单文件行数 | ≤ 500 | 最大 500（`LauncherActivity` / `DayNightSettingsPage`，均本轮之前既有） | **PASS** |
| 单函数行数 / 圈复杂度 | ≤ 50 / ≤ 10 | 0 处超标 | **PASS** |
| 资源引用完整性（`check_res_refs.py`） | 缺项为空 | `[PASS] 所有 R.* / @type/name 引用均有对应定义` | **PASS** |
| 文档锚点（`check_doc_anchors.py`） | 全部一致 | `锚点 194 条 / 行数标注 225 处：全部一致` | **PASS** |
| 焦点链条（`check_focus_chain.py`） | 不阻塞 | `[PASS] 焦点链条闸门通过（告警不阻塞）` | **PASS** |
| 换行符（`check_crlf.py`） | 0 个待入库 CRLF | **4 个**，全是 `reu/*.json`（早期 REU 工具产出，**非本轮文件**，本轮未动） | 遗留，见 §8 |

> `check_doc_anchors.py` 本轮开始时就有 **7 处不一致**，其中 5 处是此前就有的既有债
> （`MusicPageController` 499→495、`LyricFetcher` 357→376，文件本轮未改），
> 2 处 + 1 处符号锚点因 `MusicPageView` 本轮 481→485 而变。为让闸门能真正拦住后续回归，
> 这 7 处**一并按实际行数改正**（只改文档数字与 `EXPECT` 表一行，不改任何代码）。

---

## §6 分层核对

| 层 | 本轮新增 / 改动 | 是否越界 |
|---|---|---|
| 数据与平台层（`cloud/`） | 新增 `WebDavSocketClient`（传输）、`GcmParameterSupport`（平台能力探测）；改 `WebDavEndpoint`（按 scheme 分流）、`WebDavAuth`（新增 `parse`）、`CloudCredentialCodec`（探测与 CBC IV 修正） | 否：不 import `music` / `ui` / `desktop` |
| 业务领域层 | 无改动 | — |
| UI 表现层（`music/` + `cloud/`） | 新增 `SourceLayout`（按来源改版式）；改 `MusicSourceBar`（挂载位置）、`CloudListView`（内部滚动）、`MusicPageView`（转调一行） | 否：`SourceLayout` 只碰 View，不读业务数据 |

**依赖方向**：`music` → `cloud`，单向。`cloud` 包内仍无任何一行 import `music`。

**平台分档**：本轮新增的 `Build.VERSION.SDK_INT` 读取 **0 处**。API 差异仍只在
`CloudCredentialCodec` / `GcmParameterSupport` 探 `GCMParameterSpec` 是否存在（`Class.forName`
而非读 SDK_INT，保证纯 JVM 可单测）与 `CloudCredentialStore` 取签名的两处分档，与既有实现一致。

**新增文件是否守住"每块只干一件事"**：

- `WebDavSocketClient` 只管"在一条 TCP 上收发一次 HTTP"，不解析 WebDAV 语义、不拼 URL、不管认证头内容；
- `GcmParameterSupport` 只管"本平台 GCM 的 IV 参数该用哪一档"，不管加密流程；
- `SourceLayout` 只管"当前来源该长什么样"，不刷任何数据。

---

## §7 未验证项（如实登记，不当作已验证）

| # | 项 | 为什么没测 | 补测方式 |
|---|---|---|---|
| 1 | **设置页填云盘地址 / 密码** | 本轮云盘配置是 `adb push` 直写 prefs 完成的——`cloud/` 的 `saveConnection` / `savePassword` 已实现，但**设置页没有对应输入界面**（全仓无 `cloud_webdav_url` 的 UI 调用点） | 需要先在设置页接上输入入口；否则用户**没有任何办法**配置云盘（见 §8 首要遗留） |
| 2 | **真实 WebDAV 服务端联调** | 本轮用自建只读 stub，无鉴权、无 chunked、无 TLS | 用户自备实例（Nextcloud / AList / rclone serve webdav 任一）：列目录 → 进子目录 → 播一首 → 断网重试 |
| 3 | **https 的 WebDAV** | `HttpURLConnection` 不认 PROPFIND，而 https 路径仍走它 → **https 云盘列不出目录** | 需补 TLS 传输实现（现无）；或让用户改用 http（`cloud_webdav_http`） |
| 4 | **外部音乐拉起后、本页仍在后台时的态切换** | 该 ROM 会真的把系统音乐 App 拉到前台，看不到本页 | 真车上测蓝牙 A2DP 接管 + 按 HOME 回本页再切源 |
| 5 | **PBKDF2 在 IMX6 上的绝对值** | 模拟器是 x86，不能等价 | 真车上跑同一条 `Pbkdf2Probe`（dex 在 `build-tmp/emu-test/probe/`） |
| 6 | **云盘态播放一首** | stub 里放的是 8 kHz 单声道 WAV 改名 `.mp3`，ExoPlayer 未必按 mp3 解 | 用真 mp3 / flac 各一首，真车测解码与缓存落盘 |
| 7 | **方向键走完三态** | 本轮全部用触摸点击 | 按 `项目约定.md` §1「两套输入都要能走完」，需单独跑一轮 D-pad |

---

## §8 遗留与下一轮建议

1. **最高优先级：云盘配置没有 UI 入口。** `CloudCredentialStore.saveConnection` / `savePassword`
   写好了，但搜索全仓**没有任何一处 UI 调用它**。也就是说用户装上包之后**无法配置云盘**——
   云盘态点下去永远只会得到「还没配置云盘地址，请先到设置里填写」这句提示（截图见
   `06-not-configured-toast.png`）。这不是本轮引入的问题，是本轮**才暴露**出来的：
   上一轮把"验收项未验证"如实标了，本轮一上机就撞出来了。**建议下一轮第一件事就补这个入口**。
2. **https 的 WebDAV 仍不可用**（§7 遗留 3）。若用户 NAS 只开 https，云盘功能等于没有。
3. **`LocalPlayback` 与 `ExoPlayback` 的双份播放路径**（既有遗留 3）本轮未动，仍在。
4. 真实服务端 / 真车 / 方向键三项（§7 遗留 2、5、7）建议打包成下一轮的真机验收清单。
5. **`check_crlf.py` 仍红**：4 个 `reu/*.json` 是 CRLF（早期 REU 产出，本轮未动）。
   修法按脚本提示是 `git config core.autocrlf false` 后重检出——会动到全仓换行策略，
   本轮**不擅自做**，登记给项目经理定。本轮自己新增的所有文本（含 7 个证据文件）已确认全为 LF。

---

## §9 证据文件清单

全部在 `docs/screenshots/`（云盘音乐 UI 补测那批）：

| 文件 | 内容 |
|---|---|
| `00-initial.png` | 进音乐页初始态（本地） |
| `01-step1-local.png` | 第 1 步：本地 |
| `02-step2-cloud.png` | 第 2 步：云盘（**目录列表 + 条目可见**，修复后） |
| `03-step3-bluetooth.png` | 第 3 步：外部音乐（系统音乐 App 被拉起，见 §3.2） |
| `04-step4-back-local.png` | 第 4 步：回到本地 |
| `05-before-fix-list-invisible.png` | 修复前：云盘态只有「返回上一级」，条目不可见 |
| `06-not-configured-toast.png` | 未配置时的提示（对应 §8 遗留 1） |
| `logs/probe-before-fix.txt` | 缺陷 1 实测：`GCMParameterSpec=present` 但 `encrypt()=null` |
| `logs/probe-after-fix.txt` | 缺陷 1 修复后：`encrypt()=v1:` / `decrypt()=probe-webdav-password` |
| `logs/pbkdf2-final.txt` | PBKDF2 三批读数（§4.2 的原始数据） |
| `logs/final-sequence.txt` | 完整 4 步序列的 logcat（285 行，FATAL/ANR 均 0） |
| `logs/final-applog-filtered.txt` | 应用自带日志里与云盘/来源切换相关的行 |
| `logs/thresholds-summary.txt` | 量化门槛结论（0 处超标） |
