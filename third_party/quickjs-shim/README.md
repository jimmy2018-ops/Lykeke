# QuickJS 音源脚本支持（third_party/quickjs-shim）

让「第三方音乐源」除 JSON 配置之外，也能粘贴一份 **JS 音源脚本地址**取流播放。

本目录里的东西都是**可离线重建**的：只要有一份 Android NDK 21.4.7075529，
下面的脚本不需要网络就能重新产出与仓库中逐字节一致的 `libquickjs-android-wrapper.so`。

---

## 1. 为什么需要这一层（问题在哪）

上游封装 `com.whl.quickjs:wrapper-android:3.2.0`（作者 HarlonWang，Apache-2.0）
自带的 native 库是**按 API 21 编的**。本工程 `minSdk` 是 **19**，直接装到车机上会在
`System.loadLibrary` 阶段就失败，原因不是缺库，而是**符号缺失**：

API 19 的 bionic libc 里没有下面这些符号（它们是 API 21+ 才补进来的），
而 API 21 编出来的 `.so` 在动态链接阶段就要求它们存在：

```
strtof   strtold   wcstof   wcstold   wcstoll   wcstoull
android_set_abort_message
```

另外 libc++ 的 ABI 也不兼容：上游用 `libc++_shared.so`，本工程不引它，
于是又多一条 `DT_NEEDED` 落不到实处。

**做法**（两条，都做）：

1. 用 NDK 21.4.7075529 在 **API 19** 下把 QuickJS + JNI 胶水重新编一遍；
2. 仍然缺的几个符号，由本目录的 `strtof_shim.c` 编成 `libstrtofshim.so` 补上，
   并让重链后的 wrapper 通过 `DT_NEEDED` 依赖它。

于是 `libquickjs-android-wrapper.so` 的依赖表干净到只剩系统库 + 一个自带的 shim：

```
DT_NEEDED: libc.so  libdl.so  liblog.so  libm.so  libstrtofshim.so
```

APK 里两个 `.so` 都在 `jniLibs/<abi>/` 下，加载顺序由动态链接器保证——
**代码里不需要（也不应该）手动 `loadLibrary("strtofshim")`**。

---

## 2. 产物

| ABI | 字节数 | `.note.android.ident` API |
|---|---|---|
| `armeabi-v7a` | 1,148,536 | 19 |
| `arm64-v8a` | 1,173,560 | 21（该 ABI 的最低要求，不是我们的选择） |
| `x86` | 1,296,008 | 19 |
| `x86_64` | 1,395,016 | 21（同上） |

`arm64-v8a` / `x86_64` 的最低 API 本来就是 21（Android 官方没有更低的 64 位系统），
所以这两个 ABI 上标 21 是正确结果，不是遗漏。

目录布局：

```
third_party/quickjs-shim/
├── build.sh                 # 单独编 libstrtofshim.so（4 个 ABI）
├── build-relink.sh          # 重新编译并链接 libquickjs-android-wrapper.so（4 个 ABI）
├── strtof_shim.c            # 补 API 19 缺失符号的实现
├── java/                    # 上游 Java 封装的源码副本（Apache-2.0，见 §6）
├── LICENSE-harlon-wrapper-Apache-2.0.txt
└── README.md                # 本文件
```

---

## 3. 来源与版本（可复现的前提）

| 项目 | 版本 / 标识 |
|---|---|
| QuickJS 封装 | `com.whl.quickjs:wrapper-android:3.2.0`（AAR，Apache-2.0） |
| QuickJS 本体 | 上游 submodule `native/quickjs`，`VERSION` = **2024-02-14** |
| QuickJS 本体仓库 | `https://github.com/HarlonWang/quickjs.git` |
| QuickJS 本体许可 | MIT（`third_party/quickjs-LICENSE.txt`） |
| 封装许可 | Apache-2.0（`LICENSE-harlon-wrapper-Apache-2.0.txt`） |
| NDK | **21.4.7075529** |

> **关于 QuickJS 本体的精确提交**：封装仓库把它作为 submodule 引入，
> 但 AAR 的源码包里不带 git 元数据，无法回读 commit hash。
> 这里用**内容标识**代替：`quickjs.c` 的 MD5 为
> `46777660d20f3302f32d0f1cbe357dbe`，目录内 `VERSION` 内容为 `2024-02-14`。
> 重建时先用这两项核对拿到的源码，一致才继续——比一个可能早已被强推改写的短 hash 更可靠。

**源码清单**（全部参与编译）：

- QuickJS 本体：`quickjs.c` `libregexp.c` `libunicode.c` `cutils.c` `quickjs-libc.c`
  （`.h` 头文件随源码编译，不单独列出）
- JNI 胶水：封装仓库 `native/` 下的 C/C++ 源
- 符号补丁：`strtof_shim.c`（本仓库新增）

---

## 4. 怎么重建

```bash
export ANDROID_NDK_HOME="C:/Users/LI/AppData/Local/Android/Sdk/ndk/21.4.7075529"

# 1) 先编 shim（wrapper 链接时要 -lstrtofshim）
bash third_party/quickjs-shim/build.sh

# 2) 再重链 wrapper（产出直接写进 app/src/main/jniLibs/<abi>/）
bash third_party/quickjs-shim/build-relink.sh
```

`build-relink.sh` 的参数口径（这些是踩过坑才定下来的，别随手改）：

- **用带 API 后缀的 NDK wrapper**（`armv7a-linux-androideabi19-clang` 这类），
  不用 `--target=`。后者会把 sysroot 换掉，导致找不到 `crtbegin_so.o`、`-llog` 链接失败。
- **C 源用 `clang`、C++ 源用 `clang++`**，分开调；混用会在 QuickJS 的 C 代码上炸 C++ 语义。
- `-static-libstdc++`：避免再引入一条 `libc++_shared.so` 依赖。
- `-lstrtofshim -llog -lm -ldl`：shim 必须在这里链上，否则 `DT_NEEDED` 就没有它。
- `-Wl,-z,max-page-size=16384`：16 KB 页；新机型上页大小大于 4 KB 时，
  4 KB 对齐的段会直接拒绝装载。
- `-Wl,-rpath-link`：让链接器能在 sysroot 之外找到刚才编好的 `libstrtofshim.so`。
- **strip 用 `llvm-strip`**（universal 二进制），不用 `<target>-strip`：交叉前缀的 strip
  在部分 NDK 版本里缺失。
- `native/quickjs/VERSION` 被重命名为 `VERSION.qjsbuild`：Windows 上有个 `<version>` 头文件
  大小写不敏感地撞名，保留原名会让编译报找不到头文件。这不是我们改上游语义，只是绕开文件系统。

### 自检

重建后务必核对（这是验收口径）：

```bash
# 依赖表里应该只有系统库 + libstrtofshim.so，且没有 libc++_shared.so
llvm-readelf -d app/src/main/jniLibs/armeabi-v7a/libquickjs-android-wrapper.so | grep NEEDED

# 未定义符号应全部落在 shim 或系统库里（不应有“谁都不认领”的符号）
llvm-readelf --dyn-syms --wide <so> | grep ' UND '

# 编出来的 API 标记
llvm-readelf -n <so> | grep -A2 'Android'
```

---

## 5. Java 封装为什么是源码副本

上游**只发 AAR**，不在 Maven Central；JitPack 的构建当前是失败的（`build failed`）。
而本工程要求**离线可构建**，所以：

- `java/` 下是 `wrapper-java` + `wrapper-android` 两个模块 `src/main/java` 的**原样副本**
  （`com/whl/quickjs/wrapper/*` 与 `com/whl/quickjs/android/QuickJSLoader.java`）；
- `app/build.gradle` 把 `third_party/quickjs-shim/java` 加进 `main` 源集；
- **不使用 AAR 里的 `jni/` 目录**——native 一律以 `app/src/main/jniLibs/` 下重链后的
  那一份为准，避免同一个库名有两份不同实现的可能。

`QuickJSLoader.init()` 里 `System.loadLibrary("quickjs-android-wrapper")` 是唯一入口；
`libstrtofshim.so` 由那条 `DT_NEEDED` 自动带进来。

---

## 6. 许可

| 组件 | 许可 | 文件 |
|---|---|---|
| QuickJS 本体 | MIT | `third_party/quickjs-LICENSE.txt` |
| HarlonWang `quickjs-wrapper` | Apache-2.0 | `LICENSE-harlon-wrapper-Apache-2.0.txt` |
| `strtof_shim.c`（本仓库新增） | 跟随本仓库 | — |

两份许可都允许随二进制再分发；MIT 要求在副本中保留版权与许可声明，Apache-2.0 要求保留
`LICENSE` 与 `NOTICE`（上游无 `NOTICE` 文件）。所以上面两个文本都必须随仓库与 APK 一起走。

Java 封装的源码副本**保留了上游文件头**，未做改写；如需修改行为，
请在 `app/src/main/java/com/lykeke/launcher/music/source/js/` 下包一层，而不是直接改 `java/` 里的副本——
这样下次升上游时替换目录即可，不会把本地改动弄丢。
