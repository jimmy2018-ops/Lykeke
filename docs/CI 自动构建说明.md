# CI 自动构建说明

GitHub 仓库 `Lykeke`（先私有）的 Actions 自动构建，工作流文件：
`.github/workflows/android-build.yml`。

## 触发

- push 到默认分支 `master`
- 手动 `workflow_dispatch`

不监听 `pull_request`——外部 PR 拉不起这条构建，也接触不到 secrets。

## 构建路线（唯一一条）

`./gradlew assembleRelease -Pflavor=platform --console=plain --no-daemon`

即 app/build.gradle 的**平台公签默认档**（AOSP 公开测试密钥，见 docs/签名方案.md）。
CI 不构建 release / system 档、不出 debug 包、不改业务与 UI。构建环境事实：

- Gradle 8.9（仓库自带 wrapper，`gradle/wrapper/gradle-wrapper.properties`）
- AGP 8.7.2（根 build.gradle），要求 JDK 17（temurin）
- compileSdk 34 → 安装 `platforms;android-34`；AGP 8.7 对应 `build-tools;34.0.0`
  （Build-Tools 同时提供验签要用的 apksigner.jar）

## 签名材料（只从 Actions secrets 注入）

仓库不提交任何签名材料（`signing/` 整目录被 .gitignore 拦截，公开 AOSP 测试密钥也不例外）。
CI 运行时把材料写进该忽略目录，用完即随 runner 销毁：

| Secret | 内容 |
|---|---|
| `LYNKCO_PLATFORM_KEYSTORE_B64` | `signing/platform/platform.p12` 的 base64（别名须为 `lynkco-platform`） |
| `LYNKCO_PLATFORM_STORE_PASSWORD` | 平台密钥库口令（keyPassword 缺省沿用该值） |

缺任一 secret 时注入步骤**当场失败**并点名缺失项；构建脚本自身的门禁（缺材料即终止、绝不回落 debug key、绝不自动生成 release key）作为第二道防线仍然生效。任何步骤都不回显密钥、口令或 base64 内容。

## 产物与验签

- assembleRelease 完成后，app/build.gradle 既有的验签门禁自动执行
  （finalizedBy `verifyReleaseApkSignature`）：apksigner verify + 证书 SHA-256 与
  本档 keystore 现读指纹逐位核对，不过则整个构建红。
- 工作流再核对 release 目录**恰好一个 APK**（platform 单一产物路线），生成：
  - `<apk>.sha256`：产物 SHA-256
  - `<apk>.verify.txt`：构建日志里的验签摘要行（档位 / 证书 DN / SHA-256）
- 三件一并上传 artifact `Lykeke-platform-apk`，保留 14 天；构建超时 45 分钟。

## 本地验证

```bash
python scripts/check_ci_workflow.py
```

静态契约检查：YAML 可解析、触发方式仅 push(master)+workflow_dispatch、
权限 `contents: read`、动作全部钉版本、构建路线只允许 `-Pflavor=platform` 的
assembleRelease、secret 只允许上述两个具名、无密钥回显、artifact 保留期与超时在位。
本机无法跑 GitHub Actions 本身，「能构建则验证」一项以本仓库既有本地构建为准，
CI 首跑结果由上传员在 Actions 页面核对后回填。
