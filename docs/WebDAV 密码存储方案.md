# WebDAV 密码存储方案

> 适用对象：`cloud/` 包下 WebDAV 只读客户端的用户名 / 密码 / 令牌落盘。
> 平台约束：`minSdk 19`（Android 4.4.2，NXP IMX6 车机）~ API 34。
> 依据：`项目约定.md` §1 / §2 / §3（分层与合规红线）、`docs/ARCHITECTURE.md` §1（三层隔离）、`docs/云盘音乐接入方案.md` §6 决策点 3、§8 风险 3。
> **本文档给三选项逐一评估并给出裁决**，裁决结论写在 §0，理由写在 §1~§5。

---

## §0 结论速览

| 问题 | 裁决 |
|---|---|
| 选哪个方案 | **方案 B：设备指纹绑定 + AES-256-GCM 加密落盘**，密钥材料由「随机盐（落盘）+ 设备指纹（不落盘）」经 PBKDF2 派生 |
| 为什么不选 A（每次输入） | 车机是**触屏 + 旋钮两套输入**，但 20+ 位的强密码靠旋钮逐个字符敲进去等于不可用；而且 WebDAV 实例的连接要在开机后自动恢复，每次输入会把"打开音乐页听歌"变成"先输一次密码" |
| 为什么不选 C（AndroidKeyStore） | `AndroidKeyStore` **API 18 就有了**没错，但 `KeyGenParameterSpec`（能指定 AES-GCM 与用途）**API 23 才有**；API 19~22 只能生成 RSA 密钥对，用它包一个 AES 密钥就要自己实现 RSA-OAEP 分块混合加密——代码量比方案 B 更大、可测性更差，而在 API 23+ 上方案 B 已经足够。**不采用，但在 §4 记录它的可行边界** |
| 安全上限在哪 | 方案 B 的威胁模型是「**离线拿到整份 `/data/data` 的窃贼**」与「**同一台机器上另一个应用**」；它**挡不住** root 后直接读内存的实时攻击。这条必须如实写进用户可见文案，不许暗示"军事级加密" |
| 开源风险 | **零**。不引第三方加密库，`javax.crypto` + `java.security` 全是 JDK 自带（Android 平台 API）；不复制任何第三方实现代码 |
| 存储位置 | `SharedPreferences` 的 `lynkco_tool_prefs`，**只存密文与盐**，明文密码**不进任何持久化介质**（不落盘、不写日志、不进崩溃报告） |

---

## §1 三个候选方案对照

### 1.1 方案 A：用户每次输入（不落盘）

| 维度 | 评估 |
|---|---|
| 做法 | 密码只存在于内存，进程退出即消失；每次进音乐页/云盘页都弹输入 |
| 安全性 | **最高**。磁盘上零凭证，被拷走 `/data/data` 也拿不到任何东西 |
| 性能 | **最差**。对用户是每次操作多一条路径；对车机（弱 CPU + 弱键盘）是每首歌前一次痛苦输入 |
| 车机可用性 | **不可接受**。目标机型「旋钮 + 方向盘键」是主通路，20 位随机密码用方向键敲 = 无法用 |
| 开源合规 | 无影响 |
| 判定 | **不采用**。它把安全性做到了极致，但把可用性做到了零——车机上"每次都要输"的功能等于没有这个功能 |

### 1.2 方案 B：设备指纹绑定 + AES 加密落盘（**采用**）

| 维度 | 评估 |
|---|---|
| 做法 | ① 首次保存时生成 16 字节随机盐，与密文一起落盘；② 设备指纹（`Build` 七字段 + 应用签名摘要）与盐经 PBKDF2-HMAC-**SHA1** 迭代 10 000 次派生 **512** 位密钥；③ `AES/GCM/NoPadding` 加密，12 字节随机 IV，128 位 tag；④ 密文格式 `v1:<base64(iv||salt||ct)>` 一行字符串 |
| 安全性 | **中**。挡得住：整份应用数据被拷到另一台机器（指纹不匹配，解不开）、同一台机器上无 root 的其他应用（沙箱隔离 + 密文）、adb backup 到另一台设备（同左）。挡不住：root 后的实时内存读取、同设备 root 后 dump `/data/data` 再在同一设备上解密。**如实登记，不夸大** |
| 性能 | **可忽略**。API 19 实测（§5.3）：10 000 轮 PBKDF2 三批中位数 **59 / 59 / 74 ms**，`encrypt` / `decrypt` 三批中位数均落在 **60~68 ms**、21 个读数最坏 **70 ms**（门槛 500 ms，余量 ≈7 倍）。且**只在「保存密码」与「实际连接」时各跑一次**，不在 UI 线程、不在每次进页面时跑 |
| 车机可用性 | **好**。保存一次，之后开机自动连 |
| 开源合规 | **零风险**。只用 `javax.crypto.Cipher` / `SecretKeyFactory` / `SecureRandom` / `android.util.Base64`，全是平台 API |
| 判定 | **采用** |

### 1.3 方案 C：AndroidKeyStore

| 维度 | 评估 |
|---|---|
| 做法 | 用 `AndroidKeyStore` 生成不可导出的 AES 密钥，密码用该密钥加密后落盘 |
| 安全性 | **高**（在支持 AES 的硬件 keystore 上，密钥永不出 TEE/StrongBox） |
| API 19~22 的实情 | `AndroidKeyStore` 本身 API 18 起可用，但**只有 RSA**（`KeyPairGenerator` + `KeyPairGeneratorSpec`，API 18）。AES 需要的 `KeyGenerator` + `KeyGenParameterSpec` 是 **API 23** 才有的。要在 API 19 上用 keystore，只能：①生成 RSA 密钥对 → ②生成随机 AES 密钥 → ③用 RSA 公钥加密 AES 密钥落盘 → ④每次用时用 RSA 私钥解出 AES 密钥。RSA 只能加密 ~245 字节，包一个 32 字节 AES key 没问题，可行 |
| 代价 | ①**代码量翻倍**（RSA 密钥对生成、`KeyStore` 存取、别名管理、密钥失效重建）；②**可测性差**：`AndroidKeyStore` 是 Provider，JVM 单测里没有，这条路径**无法写 JVM 单测**（本项目红线：禁止假单测）；③**硬件 keystore 不可靠**：低端车机的 SoC 上 `AndroidKeyStore` 可能退化为软件实现，安全性并不比方案 B 高，而复杂度确实更高 |
| 开源合规 | 无影响（同为平台 API） |
| 判定 | **不采用**。理由不是"不安全"，而是「在 API 19 上要自己拼一套混合加密、且这部分完全无法 JVM 单测」——对一辆随时可能断电的老车机，**测不到的加密路径比测得到的简单加密更危险** |

---

## §2 方案 B 的技术细节

### 2.1 密钥派生

```
fingerprint = SHA-256(
    "lynkco-cloud-v1" + '\u001f' +
    Build.BOARD + '\u001f' + Build.BRAND + '\u001f' + Build.DEVICE + '\u001f' +
    Build.HARDWARE + '\u001f' + Build.MANUFACTURER + '\u001f' + Build.MODEL + '\u001f' +
    Build.PRODUCT + '\u001f' + Build.SERIAL(不可用时用 "no-serial") + '\u001f' +
    signingCertSha256                          // 见 2.2
)

key = PBKDF2WithHmacSHA1(                     // API 19 上唯一保证存在的 PBKDF2 变体
          password  = fingerprint,             // 32 字节，本身就是高熵输入
          salt      = salt(16B, 落盘),
          iterations= 10000,
          keyLength = 256)
```

**为什么 PBKDF2 的 password 是指纹而不是"用户密码"**：方案 B 保护的是"**这份数据只能在生它的这台机器上解开**"，不是"防暴力破解用户口令"。指纹是 32 字节随机性输入，PBKDF2 在这里的作用是**拉伸**（让"猜指纹"变得不划算），不是替代随机性。

**为什么 `PBKDF2WithHmacSHA256` 不用**：Android 4.4 的 `SecretKeyFactory` 只保证 `PBKDF2WithHmacSHA1`（`PBKDF2WithHmacSHA256` 是 API 26 才进 `SecretKeyFactory` 保证列表）。用 `SHA1` 作为**派生函数**的安全性争议不影响这里——HMAC-SHA1 作为 PRF 在 PBKDF2 里没有已知的实用弱点，弱的是裸 SHA1 的碰撞性，与 PRF 用途无关。

**降级链**：`SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")` 若抛 `NoSuchAlgorithmException`（理论上不该发生），退化为 `SHA-256(fingerprint || salt)` 单轮。降级路径在代码里**显式记录版本前缀**（`v1:` = PBKDF2 / `v1s:` = 单轮 SHA-256 降级），保证解密时按同一算法还原。

### 2.2 签名摘要为什么进指纹

应用被升级换签名（自签 → 平台签）后，旧密文必然解不开——**这是有意为之**：能读到旧的 `/data/data` 并换一个同包名应用的人，拿不到原签名，也就解不开。做法：

- API 28+：`PackageManager.getPackageInfo(GET_SIGNING_CERTIFICATES)` → `signingInfo.getApkContentsSigners()`
- API 19~27：`getPackageInfo(GET_SIGNATURES)` → `signature.toByteArray()`
- 拿不到时（异常 / 无签名）：用常量 `"no-signature"`，**不抛异常、不阻断保存**（老车机上 `PackageManager` 抛异常不是没有先例，不能因为取签名失败就让用户存不了密码）

### 2.3 密文格式

```
v1:<Base64( iv(12B) || salt(16B) || ciphertext+tag )>
```

- 一行字符串，落 `SharedPreferences` 的 `cloud_webdav_secret` 键。
- 代码里共有 **4 个**算法版本前缀（`CloudCredentialCodec.java:53-62`），组合关系是「加密算法 × 密钥派生」两维：

  | 前缀 | 加密 | 密钥派生 | 何时出现 |
  |---|---|---|---|
  | `v1` | AES/GCM | PBKDF2-HMAC-SHA1 | 常态（首选） |
  | `v1c` | AES-256-CBC + HMAC-SHA256 | PBKDF2-HMAC-SHA1 | GCM 不可用时降级 |
  | `v1s` | AES/GCM | 单轮 SHA-256 | PBKDF2 不可用时降级 |
  | `v1cs` | AES-256-CBC + HMAC-SHA256 | 单轮 SHA-256 | 两者都不可用时降级 |

- **读到不认识的前缀一律当作"没有密码"**（返回空），不猜、不崩。
- Base64 用 `android.util.Base64.NO_WRAP`（不换行，避免 SharedPreferences 里出现 `\n`）。
- **不存明文、不存用户名以外的任何标识**；用户名本身不是秘密，但也不与密码同键。

### 2.4 明文生命周期

| 阶段 | 明文出现在哪 | 何时消失 |
|---|---|---|
| 用户在设置页输入 | `EditText` 的 `Editable` | 保存流程结束立即 `setText("")` |
| 加密 | 局部 `char[]` / `String` 栈上变量 | 方法返回即出作用域 |
| 使用（发 HTTP） | 拼进 `Authorization: Basic` 头的 `String` | 请求结束；**不缓存成字段** |
| 日志 | **任何情况下都不出现** | 日志侧对 `password=` / `Authorization` 前缀做统一打码 |

**要求**：`cloud/` 包内**禁止**把明文密码赋给任何字段；只在 `CloudCredentialCodec.encrypt(char[])` 与 `WebDavAuth.header(...)` 两个方法的**局部变量**里出现。

### 2.5 视觉遮挡

设置页里密码框 `android:inputType="textPassword"`；**不做「显示密码」开关**（车机是公共空间，肩窥风险高于便利性收益）。

---

## §3 安全性评估

### 3.1 威胁模型与结论

| # | 威胁 | 方案 B 的表现 | 说明 |
|---|---|---|---|
| T1 | 应用数据被拷到另一台机器 | **防住** | 指纹不匹配 → 派生出的 key 不对 → GCM tag 校验失败 → 按"没有密码"处理 |
| T2 | 同机另一个无 root 应用读本应用私有目录 | **防住** | Android 沙箱本身挡死；即便沙箱被绕过，拿到的也只是密文 |
| T3 | `adb backup` 整包导出后在别的设备恢复 | **防住** | 同 T1 |
| T4 | 车机被 root，攻击者 dump `/data/data` **并在同一台车机上**解密 | **防不住** | 指纹是同样的，key 派得出来。**如实登记** |
| T5 | 车机被 root，攻击者实时读进程内存 | **防不住** | 任何不依赖 TEE 的方案都防不住；方案 C 在有硬件 keystore 的机器上能防住一部分 |
| T6 | 内存/闪存被物理拔取（芯片级取证） | **防不住** | 同上，超出本工程范围 |
| T7 | 用户复用设备主密码 | **不涉及** | 本方案只存 WebDAV 密码，不需要也不引导用户复用其他密码 |
| T8 | 降级攻击（把密文前缀改成 `v1s:` 或 `v1cs:`） | **防住** | 前缀是**算法选择器**不是安全断言。两条降级路径都试过：①`v1` → `v1s`：改用单轮 SHA-256 派生，key 不对 → GCM tag 失败；②`v1c` → `v1cs`：同样改用单轮派生，key 不对 → HMAC-SHA256 校验失败。两条都按"没有密码"处理，**不会**因此泄露明文。前提是攻击者能改落盘文件，而那已等价于 T4（同机 root） |
| T9 | 中间人截获 WebDAV 请求 | **部分防住** | 只允许 `https://`（§6.2）；`http://` 需用户在设置页显式勾选"允许明文连接（不推荐）"，勾选时界面常驻一条红字提示。Basic 认证在明文 HTTP 上等于把密码交给链路上任何人 |

### 3.2 与"零存储"的差距（诚实表述）

方案 A（每次输入）在 T4/T5 上也是"防不住实时内存读取"，但它**不落盘**，所以 T4 的 dump 攻击对它无效。方案 B 为了可用性接受了 T4 这条缺口。**这条差距必须写进设置页文案**，措辞用「密码加密保存在本机，仅这台车机能解开；车机被 root 的情况下无法保证安全」，不写"军用级"、不写"绝对安全"。

---

## §4 AndroidKeyStore 的可行边界（记录，不采用）

如果将来要升级到方案 C，边界如下（供后续轮次参考，本轮不实现）：

| API | 能做什么 | 不能做什么 |
|---|---|---|
| 18~22 | `KeyPairGenerator` + `KeyPairGeneratorSpec` 生成 RSA 密钥对，私钥不出 keystore | 不能生成 AES 密钥；`KeyGenParameterSpec` 不存在 |
| 23~27 | `KeyGenerator` + `KeyGenParameterSpec` 生成 AES-GCM 密钥；`setUserAuthenticationRequired` 可用 | 部分设备无硬件 backing（`KeyInfo.isInsideSecureHardware()` 返回 false） |
| 28+ | 强盒（StrongBox）可选；`setIsStrongBoxBacked(true)` | 强盒不可用时抛 `StrongBoxUnavailableException`，需回落 |

**结论**：这条路在 API 23+ 上是更优解，在 API 19~22 上要自拼 RSA+AES 混合加密且无法 JVM 单测。本轮不采用，登记为后续可选升级项。

---

## §5 性能影响

### 5.1 什么时候会跑

| 时机 | 频率 | 是否在主线程 |
|---|---|---|
| 保存密码 | 用户点一次保存 = 一次 | **否**（切到 `cloud` 的单线程 executor，完成后回主线程更新 UI） |
| 读取密码去连接 WebDAV | 每次真正发起连接 | **否**（同上） |
| 解密失败判定 | 与读取同一次 | 否 |

**关键**：派生 + 加解密**不缓存**，也不在每帧/每次列表滚动时跑。一次页面生命周期里最多跑 1~2 次。

### 5.2 内存影响

- 一次派生占用的临时内存：指纹 32 B + salt 16 B + key 32 B + 密文（密码通常 < 64 B）= **不到 1 KB**。
- 对比：ExoPlayer 的默认缓冲区是 64 KB 级，两者不在一个量级。相对 `项目约定.md` §2 的 80 MB 内存门槛，**可忽略**。

### 5.3 PBKDF2 耗时实测（API 19）

#### 5.3.1 测法与口径

| 项 | 值 |
|---|---|
| 宿主 | `emulator-5554`，**Android 4.4.2 / API 19**，1280×768 / 320dpi，Dalvik（非 ART） |
| 被测对象 | **生产类本体** `CloudCredentialCodec.encrypt(char[], byte[])` / `decrypt(String, byte[])`，不是另写一份仿制品 |
| 跑法 | `dalvikvm -cp /data/local/tmp/pbkdf2.dex com.lykeke.launcher.cloud.Pbkdf2Probe`（探针源码在 `build-tmp/emu-test/probe/src/…/Pbkdf2Probe.java`，不进产品代码） |
| 三路计时 | ①裸 PBKDF2（`PBKDF2WithHmacSHA1` / **10 000 轮** / **512 bit**，与生产同参）作归因基线；②`encrypt`（派生 + AES-GCM）；③`decrypt`（派生 + 解密 + tag 校验） |
| 采样 | 探针每次跑 **7 轮**（`Pbkdf2Probe.ROUNDS = 7`），早期验证跑了 **3 次** ⇒ 每路共 21 个单轮读数；正式计时前先跑一次预热，把 JIT 与类加载成本排除在读数之外。入库的日志只留了每批的 min / median / max 汇总行（见 §5.3.5），本节表格里三批的 min/中位/max 即逐字来自那 9 行 `SUMMARY` |
| 明文与密钥 | 固定 32 字节设备指纹 + 16 字节盐 + 探针口令 `probe-webdav-password`；三批均打印 `codec-suite=GCM`（首选加密档，未落到 CBC 降级） |

#### 5.3.2 读数

| 批 | 裸 PBKDF2（min / 中位 / max） | `encrypt`（min / 中位 / max） | `decrypt`（min / 中位 / max） |
|---|---|---|---|
| 1 | 58 / **59** / 62 ms | 59 / **60** / 63 ms | 59 / **60** / 60 ms |
| 2 | 72 / **74** / 77 ms | 67 / **67** / 70 ms | 66 / **68** / 70 ms |
| 3 | 58 / **59** / 60 ms | 58 / **60** / 61 ms | 59 / **60** / 61 ms |
| 三批中位数 | **59 ms** | **60 ms** | **60 ms** |
| 全部 21 个读数的最坏值 | 77 ms | 70 ms | 70 ms |

#### 5.3.3 判定

| 项 | 门槛 | 实测 | 余量 | 判定 |
|---|---|---|---|---|
| 单次派生 + 加密（`encrypt`） | ≤ 500 ms | 中位 **60 ms**，最坏 **70 ms** | **≈ 7 倍** | **PASS** |
| 单次派生 + 解密（`decrypt`） | ≤ 500 ms | 中位 **60 ms**，最坏 **70 ms** | **≈ 7 倍** | **PASS** |
| 裸 PBKDF2（归因基线） | — | 中位 **59 ms**，最坏 **77 ms** | — | — |

**结论：在 API 19 上，派生 + 加解密单次耗时中位 60 ms、21 个读数最坏 70 ms，对 500 ms 门槛有约 7 倍余量。**

#### 5.3.4 读数怎么用（三条口径）

1. **门槛依据**：派单要求「PBKDF2 耗时 ≤ 500 ms（IMX6 性能参考）」。模拟器跑在宿主机 x86 上，
   比 IMX6 Cortex-A9 快，因此这里证明的是「**算法档位与实现方式在 API 19 上可用、不卡 UI、离门槛有稳定余量**」，
   **不是** IMX6 的绝对读数——真车绝对值见 §5.3.5。
2. **几乎全部耗时都在派生**：`encrypt`（派生 + 加密）与裸 PBKDF2 的中位数差值是 **+1 / −7 / +1 ms**（第 2 批 `encrypt` 甚至比裸派生还快 7 ms，属同一量级的测量抖动），
   说明 AES-GCM 本身可忽略、两者差异在噪声内。要压缩耗时只能降迭代次数，而 §5.4 已论证迭代次数在这里不带来实际安全收益，
   因此**不改迭代次数**（改了就只是把安全换成毫秒，而毫秒本来就不缺）。
3. **不在主线程**：调用点在 `CloudBrowser` 的单线程 executor 上（A8 判据），
   500 ms 门槛是给「用户点保存 / 连接后多久能看到结果」用的，不是阻塞 UI 的预算。

#### 5.3.5 证据与未覆盖项

| 项 | 说明 |
|---|---|
| 原始输出（**入库**） | `docs/screenshots/logs/pbkdf2-final.txt`——本次三批的原始行，每批 `codec-suite=GCM` + 三行 `SUMMARY`（`rawPbkdf2` / `encrypt` / `decrypt` 各自的 min / median / max）。**本节的数字逐个出自该文件**；该文件只保留了每批汇总，**早期验证未保留逐轮 `round=N` 行**（如实说明，不冒充有） |
| 逐轮读数（**不入库**） | `build-tmp/emu-test/logs/after-fix-pbkdf2.log`——同一支探针、同一参数、同一台 API 19 模拟器的**另一个批次**（GCM 修复后）的 7 轮逐行读数，用来核对「每轮波动在什么范围」。它**不是**那三批的逐轮数据；`build-tmp/` 已由 `.gitignore` 排除 |
| 复现方式 | 把探针重新编成 dex 推到 `/data/local/tmp/`，跑 `5.3.1` 那条 `dalvikvm` 命令；探针会打印 `codec-suite=GCM`（首选加密档）与 `cipher-version=v1`（首选派生档），据此可确认没落到 CBC 或单轮 SHA-256 降级 |
| **仍未覆盖** | **IMX6 真车绝对值**。模拟器读数不能外推到 Cortex-A9；这一项如实留空，补测方式见 `docs/云盘音乐 UI 冒烟记录.md` §7 遗留 5（真车上跑同一支探针 dex） |

### 5.4 迭代次数为什么是 10 000 而不是更高

PBKDF2 的迭代次数是用来对抗**离线暴力猜测低熵口令**的。本方案喂进去的是 32 字节设备指纹（高熵），攻击者无法"猜"它——他要么已经在这台机器上（T4，已经失守），要么解不开（T1）。因此这里增加迭代次数**不带来实际安全收益，只带来车机上的等待**。10 000 次是"让 T1 的失败足够确定、同时车机上不卡"的折中。

---

## §6 开源合规评估

### 6.1 依赖与代码来源

| 项 | 结论 |
|---|---|
| 第三方加密库 | **零**。`javax.crypto.*` / `java.security.*` / `android.util.Base64` 全部是 Android 平台 API 或 JDK 标准库 |
| 参考的第三方实现 | **零**。AES-GCM + PBKDF2 的拼装方式是按 JDK/Android 官方 API 文档写的，没有参考任何开源仓库的具体代码 |
| 与 `sardine-android` 的关系 | 只参考了"WebDAV 客户端在 minSdk 15 上可行"这一**能力事实**（能力事实，本地留档），未引入其库、未读其加密相关代码（它也没有加密存储功能） |
| 专利风险 | AES / GCM / PBKDF2 / HMAC-SHA1 均为公开标准，无已知专利主张 |

### 6.2 网络出口约束（与本方案配套的安全条款）

密码存得再好，如果发去了不该去的地方也白搭。`cloud/` 包的 WebDAV 客户端**强制**以下三条：

1. **只允许 `https://`（默认）**。用户填 `http://` 时设置页必须显式勾选"允许明文连接"，且连接期间界面常驻警示。
2. **拒绝 `file://` / `content://` / `javascript:` 等任何非 http(s) scheme**；重定向后 scheme 仍须是 http(s)（手写跟随，不依赖 `HttpURLConnection.setInstanceFollowRedirects` 的默认行为）。
3. **不跟随跨主机重定向的 `Authorization` 头**：换主机就丢掉认证头，避免把 Basic 凭证交给第三方主机。

### 6.3 日志与崩溃报告

- `cloud/` 包的所有日志只允许出现：主机名（脱敏到域名后缀级别可选）、HTTP 方法、状态码、条目数量、耗时。
- **禁止**出现：用户名、密码、`Authorization` 头的任何片段、完整 URL 的查询串（WebDAV 的查询串可能含 AList 的 token）。
- 崩溃报告（`log/CrashHandler`）同样适用；`cloud` 侧的异常在抛给上层前统一包装成只含错误码的 `CloudError`。

---

## §7 验收判据（本轮实现的硬指标）

| # | 判据 | 验证方式 |
|---|---|---|
| A1 | 密文里 **不含**明文密码的任何前缀（长度 ≥ 4 的子串） | JVM 单测：加密后断言密文中 `indexOf(pwd.substring(0,4)) < 0` |
| A2 | 同一密码 + 同一指纹 + 不同 salt → 两次密文**不同**（IV 不同） | JVM 单测 |
| A3 | 加密 → 解密往返一致 | JVM 单测（≥ 6 组：空串、1 字符、长串、含中文、含冒号、含换行） |
| A4 | **换指纹**（模拟"换车机"）解密失败，且返回"无密码"而**不抛异常** | JVM 单测 |
| A5 | 篡改密文任意一个字节 → GCM tag 失败 → 返回"无密码" | JVM 单测 |
| A6 | 未知版本前缀（如 `v9:`）→ 返回"无密码" | JVM 单测 |
| A7 | 明文密码不落任何持久化介质 | 代码审查：`cloud/` 内 `putString` 的 key 只有 `cloud_webdav_secret`（密文）与 `cloud_webdav_user` / `cloud_webdav_url` |
| A8 | 派生与加解密不在主线程 | 代码审查：调用点全部在 `cloud` 的 executor 上 |
| A9 | 密码为空时**不写** `cloud_webdav_secret`，而是删除该键 | JVM 单测 + 代码审查 |

---

## §8 明确不做

1. 不实现方案 C（`AndroidKeyStore` 混合加密），理由见 §1.3 / §4。
2. 不存「WebDAV 以外的任何凭证」（不存网盘 OAuth token，本工程不直连网盘 API）。
3. 不做密码强度校验 / 生成器（WebDAV 的密码是用户自己实例上的，本应用无权规定规则）。
4. 不做「云同步凭据」（那会把密码送到本工程的服务器，违反"不加多余外联"）。
5. 不把密码写进 `BuildConfig`、`strings.xml`、`assets` 或任何 APK 内资源。
6. 不为加密代码写"通过 JVM 反射调用 `Cipher`"的取巧测试——直接用 JVM 自带的 `javax.crypto` 跑真加密，本项目单测运行在 JVM 上，这套 API 天然可用。
