# 平台 Release APK 可再生重建 · 取证记录

> **基线 HEAD**：`6ee8d645343695be4ddd855dacbb9751fb637e10`（master，`docs: 收入复审记录与CRLF本机检出修复记录`，2026-12-22 17:30:47 +0800）
> **范围**：只做可再生构建与证据核对。未修改源码，未复制/移动/读取任何密钥内容，未上传，未更新 NOTICE / SHA256SUMS 发布材料。
> **证据原件**：`build-tmp/repro-head-6ee8d645/`（该目录被 `.gitignore:153` 拦截，不进库；本文件是它的可入库摘要）

---

## 1. 三项事实核对

### 1.1 真实 HEAD

| 检查 | 结果 |
|---|---|
| `git rev-parse HEAD` | `6ee8d645343695be4ddd855dacbb9751fb637e10` |
| `git rev-parse --abbrev-ref HEAD` | `master` |
| `git status --porcelain` | 空（工作区干净） |
| 远端 | 无 remote 配置 |

**与任务书口径的差异**：任务提到「APK revision 是否仍是 `bfbc7394`」。
`bfbc7394` 确实存在（`bfbc7394aca55b1bf6d424763a25c42f45ead1f0`，2026-12-22 15:47:51，
`loggate: adb 取值链补回归测试，取证文档改可移植描述`），但它**不是 HEAD**，是 HEAD 往回第 4 个提交：

```
6ee8d645  <- HEAD
d81cd398
3d42acaf
564c582f
bfbc7394  <- 任务书里提到的 revision
cda5e593
1d569666
3fc2ea79
```

### 1.2 `bfbc7394..HEAD` 是否改了代码

`git diff --name-only bfbc7394..HEAD` **全部 5 个文件都是 docs**：

```
docs/CRLF修复记录.md
docs/上传门禁复审 3d42acaf.md
docs/上传门禁复审 d81cd398.md
docs/原型功能差距分析.md
（另有 1 份验证记录已按大清理决策移出仓库，本地留档）
```

排除文档后（`-- ':!docs' ':!*.md'`）**零命中**。所以这 4 个提交是纯文档提交，
`bfbc7394` 与 `6ee8d645` 的**编译输入逐字节相同**，归档 revision 在功能上等价。

### 1.3 此前轮次的旧包状态（重建前）

| 项 | 值 |
|---|---|
| 路径 | `app/build/outputs/apk/release/app-release.apk` |
| 字节 | 11,101,836 B |
| sha256 | `84e0a4b26de7cd2967a0ecc232b5feed34b4ff372827bdbab3b9235acde1b897` |
| mtime | 2026-12-22 16:16:06 +0800 |

该旧包 mtime 早于 HEAD 提交 17:30，按 `build-tmp/recompute-bfbc7394/REPORT.md` 的 B3 判据
属于「不对应 HEAD」的旧件；结合 1.2 的结论，其**编译输入**与 HEAD 一致，差异只在文档。

---

## 2. 签名输入可用性（阻断判定）

三项签名输入**本机均可用**，因此不构成阻断：

| 输入 | 状态 | 说明 |
|---|---|---|
| `signing/platform/platform.p12` | 存在，3,058 B，mtime 2026-11-04 12:41 | PKCS12，别名 `lynkco-platform`；`signing/` 整目录已被 `.gitignore:86` 拦截 |
| `signing/platform/keystore.properties` | 存在，82 B | `storePassword` / `keyAlias` / `keyPassword` 三个键俱全（仅核对键存在与长度，未读取、未回显、未复制口令内容） |
| 环境变量覆盖 | 未设置 | 构建按 `app/build.gradle` 设计「环境变量优先、其次 properties」回落到 properties |

**未做的动作**（按任务约束）：没有复制、导出、打印或转存任何密钥与口令；
没有生成新的 release key（`-Pflavor=platform` 路径不触发 `ensureReleaseKey`）；
`signing/` 下各文件 mtime 仍为 11 月，构建后未被改写。

---

## 3. 构建链（与 `.github/workflows/android-build.yml` 对齐）

| 项 | 取值 |
|---|---|
| 命令 | `./gradlew assembleRelease -Pflavor=platform --console=plain --no-daemon` |
| Gradle | 8.9（`gradle-env.local.sh` 指向的 wrapper dist） |
| Launcher JVM | 21.0.3 |
| Android SDK | `C:/Users/LI/AppData/Local/Android/Sdk`，`platforms/android-34` + `build-tools/34.0.0` |
| compileSdk / minSdk / targetSdk | 34 / 19 / 28 |
| 环境装配 | `source gradle-env.sh`（读 gitignored 的 `gradle-env.local.sh`） |

### 3.1 两次构建都通过，且产物验签门禁放行

| 构建 | 命令 | 结果 | 日志 |
|---|---|---|---|
| 增量 | `assembleRelease -Pflavor=platform` | `BUILD SUCCESSFUL in 23s` | `build-tmp/repro-head-6ee8d645/build.log` |
| **全清后重建** | `clean` → 同上 | `BUILD SUCCESSFUL in 41s`，`47 actionable tasks: 44 executed` | `build-tmp/repro-head-6ee8d645/build-clean.log`、`clean.log` |

两次构建的 `:app:verifyReleaseApkSignature` 均输出：

```
[产物验签] 档位 platform（平台公签 / AOSP 公开测试密钥）
[产物验签] PASS app-release.apk
[产物验签]   证书 DN：EMAILADDRESS=android@android.com, CN=Android, OU=Android, O=Android, L=Mountain View, ST=California, C=US
[产物验签]   SHA-256：C8A2E9BCCF597C2FB6DC66BEE293FC13F2FC47EC77BC6B2B0D52C11F51192AB8
```

字段与 CI 门禁的 `grep -q '产物验签.*PASS'` 判据一致。

---

## 4. 重建产物

**路径**：`app/build/outputs/apk/release/app-release.apk`

| 项 | 值 |
|---|---|
| 字节 | **11,101,832 B** |
| **sha256** | **`bd811176aef5b150c2d7028205f1003ecac342c38642aa7e55fe136768234007`** |
| mtime | 2026-12-22 17:34:45 +0800 |
| package | `com.lykeke.launcher` |
| versionCode / versionName | **1** / **0.1.0**（来自 `android/VERSION_CODE`、`android/VERSION_NAME`） |
| SDK | min 19 / target 28 / compile 34（`platformBuildVersionName=14`） |
| dex | 2 个：`classes.dex` 8,246,832 B + `classes2.dex` 5,308,312 B |
| 签名方案 | v1 **true**、v2 **true**、v3 / v3.1 / v4 **false**，单签名者 |
| 证书 DN | `EMAILADDRESS=android@android.com, CN=Android, OU=Android, O=Android, L=Mountain View, ST=California, C=US` |
| 证书 SHA-256 | `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8` |
| 证书 SHA-1 / MD5 | `27196e386b875e76adf700e7ea84e4c6eee33dfa` / `8ddb342f2da5408402d7568af21e29f9` |
| 密钥 | RSA 2048，单 signer |
| 验签工具 | `apksigner`（build-tools 34.0.0） |
| 验签结论 | `Verifies` |

证书 SHA-256 与 `build-tmp/recompute-bfbc7394/apk-verify-before-rebuild.txt` 记录的旧包证书**逐位相同**，
即重建后仍是同一把 AOSP 平台公签，门禁 B3「按 HEAD 重出包」在签名身份上没有漂移。

---

## 5. 可重现性判定（关键结论）

**有效载荷可重现，整包哈希不可重现。**

两次构建（增量 + 全清）逐项比对：

| 比对维度 | 结果 |
|---|---|
| 文件字节数 | 11,101,832 = 11,101,832 ✔ |
| zip 条目数 / 条目名 / 顺序 | 863 = 863，条目名与顺序完全一致 ✔ |
| **逐条目内容 sha256** | **863 / 863 全部相同，0 条差异** ✔ |
| zip 条目元数据（`date_time`/`CRC`/`file_size`/`compress_size`） | 0 条差异 ✔ |
| **整包 sha256** | `2b4359cd…349f` ≠ `bd811176…d4007` ✘ |
| 首个差异字节位置 | 偏移 **11,043,982**（占文件 99.5%） |
| APK Signing Block 起始 | 偏移 11,042,105（两次相同） |
| **签名块之前的全部字节** | **完全相同**（`ba[:start] == bb[:start]`，11,042,105 B）✔ |

### 5.1 差异定位到 APK Signing Block 内的单一块

Signing Block 内三个 id-value 对逐块比对：

| block id | 长度 | 两次构建是否相同 |
|---|---|---|
| `0x1a870971`（APK Signature Scheme v2） | 1,844 | **相同** |
| `SDKP`（Source Stamp / 依赖元数据块） | 3,533 | **不同**（首个差异在其第 5 字节） |
| `werB`（JAR / v1 签名块） | 2,759 | **相同** |

**结论**：v1 与 v2 签名块逐字节相同（证书与签名身份稳定），唯一发散的 `SDKP`
是构建期注入的随机 salt/时间相关信息，不是源码或资源差异。

### 5.2 对发布门禁的含义

- 只要 `app/src`、资源、依赖、编译参数不变，**解包后的 863 个条目内容逐字节可复算**。
- **整包 sha256 每次构建都会变**，因此 `SHA256SUMS` 里的 APK 行**不能当作跨机构独立复现的校验值**，
  只能当作"这一次这一份文件的指纹"。
- 若要让整包哈希稳定，需要关闭 source stamp（`android.experimental.enableSourceStamp` /
  `-Pandroid.experimental.enableSourceStamp=false` 一类开关）或对 `SDKP` 做后处理；
  **本轮按任务约束不修改构建配置**，只把差异事实登记在此，供发布侧决定是否值得为可复现哈希改配置。

---

## 6. 本轮动作边界核对

| 约束 | 核对结果 |
|---|---|
| 不修改源码 | `git status --porcelain` 构建前后均为空；HEAD 未变（`git rev-parse HEAD` 仍为 `6ee8d645…`） |
| 不触及 signing 私密文件 | 未复制/读取口令内容；`signing/platform/*`、`signing/release/*` mtime 仍为 11 月，未被改写 |
| 不上传 | 仓库无 remote，无任何 push / 网络发布动作 |
| 不更新 NOTICE / SHA256SUMS | 未触碰 `release-assets/` 下任何材料 |
| 证据落盘 | `build-tmp/repro-head-6ee8d645/`（gitignored）+ 本文件（入库） |

---

## 7. 遗留与交接口径

1. **归档 revision 用哪个**：编译输入层面 `bfbc7394` 与 `6ee8d645` 等价（1.2），
   但 `设备侧/文档侧` 引用 revision 时应写真实 HEAD `6ee8d645`，避免出现"报告写的 revision 不是 HEAD"这类不一致。
2. **旧 APK `84e0a4b2…` 应视为作废**：它早于 HEAD，且是本轮重建前的产物；
   发布材料若已引用它，需按本文件 §4 的新哈希替换（本轮按约束未动发布材料）。
3. **可复现哈希问题**（§5）需发布侧裁定是否值得改构建配置。
4. **旧报告 B3 已可关闭**：本轮已在 HEAD 上完成 `assembleRelease -Pflavor=platform` 全清重建并通过验签门禁；
   旧报告 B6「未跑构建、未跑测试」中的**构建**部分已补齐，**` :app:test` 与 lint 非本轮范围**，仍为未验证项。
