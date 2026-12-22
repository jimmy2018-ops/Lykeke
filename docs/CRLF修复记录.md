# CRLF 本机检出修复记录

> **基线 HEAD**：`d81cd39833317c29faf5899f5d03a3dc96c4b306`（master）
> **目标文件**：`app/src/debug/AndroidManifest.xml`（仓库属性 `*.xml text eol=lf`）
> **改动范围**：仅该文件的工作区字节；未改任何源码内容、发布资产、许可或合规结论。

## 一、修复前取证（HEAD `d81cd398`）

| 检查 | 结果 |
|---|---|
| `git rev-parse HEAD` | `d81cd39833317c29faf5899f5d03a3dc96c4b306` |
| `git status --porcelain` | 仅 `?? docs/上传门禁复审 d81cd398.md`（复审记录待入库，无其他改动） |
| 文件实际字节 | `size=14044 CR=253 LF=253`（整文件 CRLF） |
| `git ls-files --eol` | `i/lf w/crlf attr/text eol=lf` —— 库内 LF、工作区 CRLF |
| `git diff --name-only` | 空（git 比对前做了行尾规范化，静默不可见） |
| `python scripts/check_crlf.py` | **FAIL**：`app/src/debug/AndroidManifest.xml` 第 1–253 行 CRLF，扫描 3401 个文本文件，1 个命中 |

对照同目录清单：`main`、`system` 两份 AndroidManifest 工作区均为 LF，仅 debug 这份被本机检出成 CRLF。

## 二、修复动作

`core.autocrlf`：本仓库 `.git/config` 已是 `false`（全局曾为 `true`，被本地覆盖，无需再改）。
直接采用脚本建议的「删除重检出」路径，且只作用于目标单文件（不触碰目录级回滚）：

```bash
rm app/src/debug/AndroidManifest.xml
git checkout -- app/src/debug/AndroidManifest.xml
```

## 三、修复后验证

| 检查 | 结果 |
|---|---|
| 文件实际字节 | `size=13791 CR=0 LF=253`（体积差 253 字节 = 移除的 CR 数，行数不变） |
| `git ls-files --eol` | `i/lf w/lf attr/text eol=lf` |
| `python scripts/check_crlf.py` | **PASS**：`[PASS] 工作区 3401 个待入库文本文件全部 LF` |
| `git diff --name-only` | 空 —— 无非预期内容进入 diff |
| `git status --porcelain` | 仅剩复审记录待入库，无其他改动 |

## 四、结论

- 工作区实际字节已与仓库属性（LF）一致，`check_crlf` 静态门禁由 FAIL 转 PASS。
- 本次未改任何文件内容（git 无内容级 diff）、未重建发布资产、未触碰 `publish` / 远端，
  发布许可与合规结论维持复审报告原判，不在本记录范围内改动。
