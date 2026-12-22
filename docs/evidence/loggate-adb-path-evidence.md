# loggate：adb 位置的取值证据

## 改动前状态
- 工作区：`git status --porcelain` 空表；改动前 commit `3fc2ea79`（3fc2ea79c17a0cbe2c101ea8e15d21d8e8a042d6）。
- 问题点在 `buildSrc/src/main/java/com/lykeke/launcher/loggate/LogCollector.java`：
  `DEFAULT_ADB` 是写死的本机绝对路径（Android SDK 的 platform-tools 目录下的 `adb.exe`，
  前缀是某台构建机的用户主目录）。
  `LogCollectTask` 的兜底值取自它，换机器或换用户名即找不到 adb；该路径也会进公开仓库。

## 改动后取值链（单一来源，按优先级）
1. `-PlynkcoAdb`（Gradle 属性）—— 已有，未改。
2. 环境变量 `LYNKCO_LOG_ADB` —— 新增常量 `LogCollector.ADB_ENV`，由 `LogCollector.defaultAdbPath()` 读取。
3. 兜底 `DEFAULT_ADB = "adb"` —— 命令名，由 `PATH` 解析，不含任何机器相关路径。
4. 三步都取不到可用 adb 时明确失败：`adbMissingMessage()` 抛 `LogGateException`，
   文案指名 `LYNKCO_LOG_ADB` 与 PATH 两条出路，不静默降级为「没崩」。

## 静态检查与构建
- `gradle --offline compileJava`（buildSrc，Java 8 target）：成功，仅 JDK 关于源/目标值 8 的过时警告。
- `gradle --offline test`（buildSrc，含 `LogCollectorParseTest` / `LogGateTest`）：BUILD SUCCESSFUL。
- 机器路径扫描：按「用户主目录前缀 + 平台工具目录名」两类模式扫 `buildSrc/src/` → 零命中。
- 改动文件：仅 `LogCollector.java`（`git diff --stat`：1 file changed，+35 / -7）。

## 取值链的回归测试
- `buildSrc/src/test/java/com/lykeke/launcher/loggate/LogCollectorAdbTest.java`（12 个用例）钉住三步优先级：
  - 环境变量非空时原样生效（含首尾空白被 trim）；
  - 环境变量未设 / 空串 / 纯空白 → 回落到 `DEFAULT_ADB`；
  - 兜底值是裸命令名（不含 `/` `\` `:`，非绝对路径），由 PATH 解析；
  - 选中值真的成为命令行第一个元素（`ProcessRunner.command` 的入口）；
  - 取不到 adb 的文案同时指名 `LYNKCO_LOG_ADB` 与 PATH 两条出路。
- 为了可测，优先级判定抽成纯函数 `LogCollector.pickAdb(String)`；
  `defaultAdbPath()` 改为取环境变量后转调它，对外行为不变（`LogCollectTask` 的 `str(...)` 接法零改动）。
- 同一套测试在设了 `LYNKCO_LOG_ADB` 与没设两种环境变量下各跑一次，均绿。

## 范围说明
- 后续轮次把 adb 未找到的提示接成了统一出口（`exec()` 包装 `ProcessRunner.exec`），
  `resolveSerial` / `adbOn` / `shellText` 三处调用点全部走这条出口，异常链保留原始 `IOException` 原因。
- 未改分层、未改接口契约、未改 UI 层；`LogCollectTask` 无需改动（其兜底常量语义未变，值变为可移植）。
