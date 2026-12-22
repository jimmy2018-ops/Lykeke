# API 22 / API 28 模拟器镜像安装与开机验证记录

日期：2026-11-27
执行角色：软件工程师 A
工程目录：`F:\chaijie\lynkco-tool\lynkco-android`

---

## 结论先说

**根因不是网络。** `sdkmanager --list` 报的
`Failed to download any source lists!` / `IO exception while downloading manifest`
是一句**误导性错误信息**。真实原因在 `--verbose` 的第 64 / 85 行：

```
java.nio.file.AccessDeniedException: C:\Users\LI\.android\cache\sdkbin-1_b743781d-repository2-2_xml
java.nio.file.AccessDeniedException: C:\Users\LI\.android\cache\sdkbin-1_b7518f9e-repository2-3_xml
```

`sdkmanager` **已经成功把清单下载下来了**，卡在写本地磁盘缓存那一步。
本会话的文件沙箱是 workspace-write（可写范围仅 `F:\chaijie\lynkco-tool`），
所以 `C:\Users\LI\.android\cache`、`C:\Users\LI\AppData\Local\Android\Sdk` 一律不可写。
这句 IOException 被包装成「IO exception while downloading manifest」，中文语境下极易被读成「网络不通」。

**结果：API 22 与 API 28 两个镜像都装上了，两个 AVD 都真开机验证通过。**

| AVD | 镜像 | `ro.build.version.sdk` | `ro.build.version.release` | 开机耗时 |
|---|---|---|---|---|
| `Nexus_5_API_22` | `system-images;android-22;default;x86` | **22** | 5.1.1 | 约 13 s |
| `Pixel_API_28` | `system-images;android-28;google_apis;x86` | **28** | 9 | 约 38 s |

---

## 办法 1 — 判断「网络不通」还是「代理 / 证书 / 镜像源」

### 1.1 TCP 连通性

```
Test-NetConnection dl.google.com -Port 443
Test-NetConnection dl.google.com -Port 80
```

两条都是 `TcpTestSucceeded : True`，解析到 `114.250.69.33`。
**TCP 层面通的，不是 DNS 不通也不是 TCP 不通。**

### 1.2 环境变量

```
HTTP_PROXY  = http://127.0.0.1:7897
HTTPS_PROXY = http://127.0.0.1:7897
NO_PROXY    = localhost,127.0.0.1,::1
```

`Test-NetConnection 127.0.0.1 -Port 7897` 同样是 `True`（代理端口在监听）。

### 1.3 HTTPS 取清单（这里出现了真正的信号）

```
Invoke-WebRequest https://dl.google.com/android/repository/repository2-3.xml -UseBasicParsing -TimeoutSec 30
  -> FAIL: The SSL connection could not be established, see inner exception.

curl.exe -v --noproxy '*' https://dl.google.com/android/repository/repository2-3.xml
  -> * Connected to dl.google.com (114.250.69.33) port 443
     * schannel: disabled automatic use of client certificate
     * schannel: AcquireCredentialsHandle failed: SEC_E_NO_CREDENTIALS (0x8009030E)
     curl: (35) schannel: AcquireCredentialsHandle failed
```

即：**PowerShell / curl 这两个客户端是被 TLS 凭证层挡住的**（`SEC_E_NO_CREDENTIALS`，
沙箱下 schannel 拿不到客户端凭证）。这是**客户端侧 TLS 问题，不是服务器拒绝、不是 403。**

### 1.4 同一个 URL 换 Node 的 TLS 栈

```
node -e "https.get('https://dl.google.com/android/repository/repository2-3.xml', ...)"
  -> OK status=200 bytes=435058
```

**裸 TLS 到 dl.google.com 完全正常，200 且拿到 435 KB 清单。**
所以网络是通的；PowerShell/curl 的失败纯属客户端 schannel 凭证问题。

### 1.5 sdkmanager 自己（关键一步）

```
sdkmanager --list --verbose
```

完整日志 178 行。逐行看：

- 6 个 `addons_list-*.xml` 全部先 `Info: IOException: https://dl.google.com/.../addons_list-N.xml`
- 紧跟一行 `Info: java.nio.file.AccessDeniedException: C:\Users\LI\.android\cache\sdkbin-1_...-addons_list-N_xml`
- `repository2-2_xml`、`repository2-3_xml` 同样模式
- 最后 `Warning: Still waiting for package manifests to be fetched remotely.`
- `sdkmanager --list`（非 verbose）只输出 42 行，可用包表**完全为空**，只列 Installed packages

写权限实探：

```
Set-Content C:\Users\LI\.android\cache\_probe.txt  -> UnauthorizedAccessException: Access is denied.
Set-Content C:\Users\LI\.android\_probe.txt        -> Access is denied.
Set-Content C:\...\Android\Sdk\_probe.txt          -> Access is denied.
Set-Content F:\chaijie\lynkco-tool\...\_probe.txt   -> OK
```

**根因锁定：不是网络，是缓存目录 / SDK 目录不可写。**

---

## 办法 2 — 换镜像源（本次没走这条，因为不需要）

在确认根因之前先探了国内镜像的可达性，结果全是 curl 的 schannel 同一个错：

```
https://mirrors.tuna.tsinghua.edu.cn/android/repository/repository2-3.xml   -> curl (35)
https://mirrors.aliyun.com/android/repository/repository2-3.xml            -> curl (35)
https://mirrors.ustc.edu.cn/android/repository/repository2-3.xml           -> curl (35)
https://mirrors.cloud.tencent.com/AndroidSDK/repository2-3.xml             -> curl (35)
https://dl-ssl.google.com/android/repository/repository2-3.xml             -> curl (28) 超时
```

这批 35 是**同一个客户端 schannel 问题**，不能据此判定「国内源也不通」。
定位到真实根因后，换源这条路就不必走了 —— 官方源本来就能拿到 435 KB 清单。
（没有改任何全局 git / npm 配置，也没动 `repositories.cfg`。）

---

## 实际采用的方案 — 把 SDK 根搬到可写的工作区

不做手工解包（办法 3），也不换源（办法 2）。做法是给 `sdkmanager` 一个**可写的 SDK 根**，
其余只读组件用 junction 指回机器级 SDK，避免重复占盘。

```
$sdk  = C:\Users\LI\AppData\Local\Android\Sdk      (只读)
$root = F:\chaijie\lynkco-tool\lynkco-android\.android-sdk   (可写)

mklink /J  $root\emulator       $sdk\emulator
mklink /J  $root\platform-tools $sdk\platform-tools
mklink /J  $root\build-tools    $sdk\build-tools
mklink /J  $root\platforms      $sdk\platforms
mklink /J  $root\cmdline-tools  $sdk\cmdline-tools
mklink /J  $root\extras         $sdk\extras
mklink /J  $root\skins          $sdk\skins
robocopy   $sdk\system-images   $root\system-images /E      # 已有 18/19/35 拷过来
# licenses 不能 junction，sdkmanager 要往里写 -> 改成真实可写目录 + 拷贝
rmdir $root\licenses ; mkdir $root\licenses ; copy $sdk\licenses\* $root\licenses\
```

关键环境变量（**每次调用都要带**，未设置就会退回不可写的机器级目录）：

```powershell
$env:JAVA_HOME            = 'C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME         = 'F:\chaijie\lynkco-tool\lynkco-android\.android-sdk'
$env:ANDROID_SDK_ROOT     = $env:ANDROID_HOME
$env:ANDROID_USER_HOME    = 'F:\chaijie\lynkco-tool\lynkco-android\.emuhome\.android'
```

验证根因成立的直接证据 —— 换到可写根后同一条命令：

```
sdkmanager --list          -> 678 行，0 个 Warning，Available Packages 完整列出
```

从 42 行 / 全空 / 6 条 IOException，变成 678 行 / 0 警告。

---

## 办法 3 — 直接用 sdkmanager 装（比手工解包更干净）

清单能拉到之后，`sdkmanager` 就正常干活了，不需要手工下载 zip 再拼 `package.xml`。

```
sdkmanager "system-images;android-22;default;x86"
  -> EXIT=0
  -> x86\system.img / userdata.img / ramdisk.img / kernel-ranchu / package.xml 全部就位

sdkmanager "system-images;android-28;google_apis;x86"
  -> 第一次失败：
     The following packages can not be installed since their licenses or those of
     the packages they depend on were not accepted:
       system-images;android-28;google_apis;x86
```

API 28 这个包在 `licenses\` 里缺对应的 license 文件（只有 android-sdk-license /
android-sdk-preview-license / intel-android-extra-license 三份）。
因为 `licenses` 已改成可写真实目录，直接喂 `y` 走互动接受即可：

```
'y' | sdkmanager "system-images;android-28;google_apis;x86"
  -> 100% Unzipping... x86/VerifiedBootParameters
  -> 落地：system.img(2.69 GB) / vendor.img / ramdisk.img / kernel-ranchu-64 / package.xml / data\
```

占用（镜像本体，已 gitignore 不入库）：

```
.android-sdk\system-images\android-22 : 2.84 GB
.android-sdk\system-images\android-28 : 2.61 GB
```

---

## 办法 4 — 建 AVD 并真开机

设备定义从 `avdmanager list device` 实查（不是猜）：

```
id: 14 or "Nexus 5"     Name: Nexus 5   (Google)
id: 23 or "pixel"       Name: Pixel     (Google)
```

```
avdmanager create avd -n Nexus_5_API_22 -k "system-images;android-22;default;x86" -d "Nexus 5"  --force
avdmanager create avd -n Pixel_API_28   -k "system-images;android-28;google_apis;x86" -d "pixel" --force
```

`avdmanager list avd` 确认：

```
Name: Nexus_5_API_22   Device: Nexus 5 (Google)   Based on: Android 5.1 ("Lollipop") Tag/ABI: default/x86
Name: Pixel_API_28     Device: pixel (Google)     Based on: Android 9.0 ("Pie")      Tag/ABI: google_apis/x86
```

### 开机验证脚本

`scripts/emu_verify_api22_api28.ps1` —— emulator 与 adb 轮询在同一个脚本进程里跑。
两个坑写在脚本注释里：

1. **`emulator.exe` 只是 launcher**，真正跑的是 `qemu-system-i386-headless.exe` /
   `qemu-system-x86_64-headless.exe`。用 launcher 的 `HasExited` 判存活会立刻误判成「提前退出」。
   改判据：看 adb `get-state` + 总超时。
2. 脚本内参数变量不要叫 `$args`（PowerShell 自动变量，赋值会被吞）。

### 实测输出

**Nexus_5_API_22**

```
[09:18:33] state=error: device offline
[09:18:38] state=device  sys.boot_completed=     init.svc.bootanim=stopped
[09:18:43] state=device  sys.boot_completed=1    init.svc.bootanim=stopped
[09:18:43] ro.build.version.sdk = 22
[09:18:43] ro.build.version.release = 5.1.1
[09:18:43] ro.build.version.security_patch = 2015-11-01
[09:18:43] ro.product.cpu.abi = x86
[09:18:43] ro.build.fingerprint = Android/sdk_phone_x86/generic_x86:5.1.1/LMY48X/4174727:userdebug/test-keys
[09:18:43] VERIFY PASS
```

**Pixel_API_28**

```
[09:29:17] state=device  sys.boot_completed=1    init.svc.bootanim=stopped
[09:29:17] ro.build.version.sdk = 28
[09:29:17] ro.build.version.release = 9
[09:29:17] ro.build.version.security_patch = 2019-08-05
[09:29:17] ro.product.cpu.abi = x86
[09:29:17] ro.build.fingerprint = google/sdk_gphone_x86_arm/generic_x86_arm:9/PSR1.180720.122/6736742:userdebug/dev-keys
[09:29:18] installed_package_count = 108
[09:29:18] VERIFY PASS
```

API 22 上 `pm list packages | wc -l` 回 `wc: not found`（5.1 的 toolbox 没有 wc），
不是故障；API 28 用同一条命令拿到 108，说明镜像确实装全了系统应用。

硬件加速：`emulator -accel-check` -> `WHPX(10.0.19045) is installed and usable.`

---

## 复跑方法

```powershell
# 1) 装（仅首次）
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME='F:\chaijie\lynkco-tool\lynkco-android\.android-sdk'
$env:ANDROID_SDK_ROOT=$env:ANDROID_HOME
$env:ANDROID_USER_HOME='F:\chaijie\lynkco-tool\lynkco-android\.emuhome\.android'
$sm="$env:ANDROID_HOME\cmdline-tools\latest\bin\sdkmanager.bat"
'y' | & $sm 'system-images;android-22;default;x86'
'y' | & $sm 'system-images;android-28;google_apis;x86'

# 2) 开机验证
pwsh -NonInteractive -NoProfile -File scripts\emu_verify_api22_api28.ps1 -Avd Nexus_5_API_22 -Port 5554
pwsh -NonInteractive -NoProfile -File scripts\emu_verify_api22_api28.ps1 -Avd Pixel_API_28   -Port 5556
```

产物落点（全部已 gitignore，不入库）：

```
.android-sdk\system-images\android-22\default\x86\
.android-sdk\system-images\android-28\google_apis\x86\
.emuhome\.android\avd\Nexus_5_API_22.avd\
.emuhome\.android\avd\Pixel_API_28.avd\
build-tmp\verify_Nexus_5_API_22_*.txt
build-tmp\verify_Pixel_API_28_*.txt
build-tmp\emu_*_*.log
build-tmp\sm_list_ws_home.txt        # 678 行、0 警告的对照证据
build-tmp\sdkmanager_list_verbose.txt # 含 AccessDeniedException 的根因证据
```

新增 `.gitignore` 条目：`.android-sdk/`（5.4 GB 镜像，`git check-ignore` 已确认生效）。

---

## 遗留与注意

- `.android-sdk\licenses` 现在是**工作区内真实目录**，不是 junction。若重跑安装出现
  「licenses ... were not accepted」，就是在这一步被覆盖，重新喂 `y` 即可。
- `C:\Users\LI\.android\cache` 不可写这件事**没有修**（那是沙箱边界，不该由我改）。
  任何不带 `ANDROID_USER_HOME` / `ANDROID_HOME` 的 `sdkmanager` 调用都会退回旧症状。
  凡脚本调用一律显式带这两个变量。
- 机器级 SDK 目录仍只有 18 / 19 / 35 三套镜像；22 / 28 落在工作区那份 SDK 根里。
  如果后续要在 Android Studio 里直接看到这两个 AVD，需要把 Studio 的 SDK 指向
  `.android-sdk`，或在有写权限的环境里把镜像拷回机器级目录。
