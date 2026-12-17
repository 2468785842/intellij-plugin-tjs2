# Tjs2 · IntelliJ IDEA 插件

吉里吉里 / TVP TJS2 脚本语言支持。插件提供语法高亮与 PSI 解析，并通过 Ciallang 的
`cial-lsp` 和 `cial-fmt` 提供补全、诊断、跳转与格式化，同时自动下载和更新官方 Ciallang SDK。

## 功能

- TJS2 语法高亮、解析器和编辑基础能力（原有功能）。
- **Ciallang Language Server**：打开 `.tjs` / `.d.tjs` 时自动启动 `cial-lsp`，提供
  编译诊断、补全、悬停、跳转定义、文档符号和工作区符号。
- **格式化**：通过 `cial-fmt` 接入 IntelliJ 的 Reformat Code，支持自定义空格缩进宽度。
- **自动下载与更新 SDK**：首次使用时从官方 GitHub Release 下载；之后每个 IDE 会话首次
  打开 TJS 文件时检查更新。下载后校验 SHA-256、检查归档内容，再原子安装。
- **设置页**：`Settings | Languages & Frameworks | Ciallang`。
- **操作入口**：`Tools | 下载/更新 Ciallang SDK`、
  `Tools | 重启 Ciallang Language Server`。

## 依赖与安装

- IntelliJ IDEA 2025.1 及以上；当前构建基于 IntelliJ IDEA Community 2025.2.2。
- 需要 **LSP4IJ 0.30.3**（JetBrains Marketplace 插件）。请先安装或启用 LSP4IJ；
  本插件在 `plugin.xml` 中声明了 `com.redhat.devtools.lsp4ij` 依赖。
- 使用 Gradle 构建插件 zip：

```powershell
.\gradlew.bat buildPlugin
```

产物位于 `build/distributions/tjs2-<version>.zip`，在 IDE 中通过
`Settings | Plugins | Install Plugin from Disk…` 安装。

## 首次使用

1. 确认已安装 LSP4IJ。
2. 安装并启用本插件，打开包含 `.tjs` 文件的项目。
3. 打开任意 TJS 文件。若没有可用 SDK，插件会在后台从 GitHub Release 下载当前通道的最新
   正式版（默认 `0.1.0`），显示进度并在校验、安装后启动语言服务。
4. 之后可以直接使用补全、跳转、悬停和诊断；`Code | Reformat Code` 会调用 `cial-fmt`。
5. 若已安装的 SDK 有更新，插件会下载并提示“重启语言服务器”，服务器重启后使用新版本。

无需手动配置声明目录：`cial-lsp` 会按安装布局读取
`share/ciallang/declarations/*.d.tjs`，并自动发现工作区中的声明文件。

## 设置

`Settings | Languages & Frameworks | Ciallang` 提供：

| 设置 | 行为 |
|---|---|
| SDK 路径 | 留空使用插件自动安装的 SDK；填写时优先使用该目录，且不再自动下载/更新 |
| 首次需要时自动下载 | 没有 SDK 时自动下载当前通道最新包 |
| 每个 IDE 会话首次打开 TJS 文件时检查并安装更新 | 已安装 SDK 时首次打开 TJS 文件触发一次更新检查 |
| 更新通道 | `正式版`（默认，跳过 prerelease）或 `预览版`（包含 prerelease） |
| 启用 cial-fmt 代码格式化 | 控制 Reformat Code 是否使用本插件 |
| 缩进宽度（空格） | 传给 `cial-fmt --indent-width`，范围 1–16 |

自定义 SDK 路径必须为绝对路径，并包含当前平台的 `bin/cial-lsp[.exe]`、`bin/cial-fmt[.exe]`、
`share/ciallang/declarations/` 和 `build-info.json`。使用自定义路径时，自动下载和自动更新
不会覆盖该目录；手动点击“下载/更新 SDK”会提示自动更新已停用。

自动安装目录位于 IDE 系统目录下：

```text
<IDE system path>/tjs2-sdk/
```

其中保留已安装版本目录与 `current.json` 标记。更新只切换标记，不覆盖正在运行的服务器目录，
因此正在使用的旧版本不会被删除或替换。

## 自动下载与更新流程

1. 查询 `https://api.github.com/repos/2468785842/Ciallang/releases`。
2. 按更新通道过滤，选择包含当前系统/架构附件的最高版本。
3. 下载同名 `.sha256` 与归档；归档限制 256 MiB，先校验 SHA-256。
4. 安全解压（限制条目数量/总大小，拒绝链接、特殊文件和路径穿越），检查
   `build-info.json` 的版本、平台、架构与必需文件。
5. 解压到同卷临时目录，完整校验后移动到版本目录并原子更新 `current.json`。
6. 更新已安装 SDK 时提示重启语言服务器；服务器下一次启动使用新版本。

当前发布平台矩阵以 Ciallang Release 为准（Windows x64、Linux x64、macOS ARM64）。
GitHub API 未认证请求有频率限制；如遇 403/429，可设置 `GITHUB_TOKEN` 或 `GH_TOKEN`
环境变量后重启 IDE。下载使用的归档地址只接受 GitHub 的 HTTPS 地址。

## 离线使用

从 [Ciallang Releases](https://github.com/2468785842/Ciallang/releases) 下载对应平台的
SDK 归档及 `.sha256`，校验后解压到任意目录，再把该 SDK 根目录填入“SDK 路径”。
这样即使关闭联网也可以使用补全、诊断和格式化。

## 格式化说明

`cial-fmt` 只支持整文件格式化和空格缩进；当前不提供选区/片段格式化，也不支持 Tab 缩进。
格式化通过标准输入/输出调用，不会在磁盘上生成临时源码文件。`cial-fmt` 返回非零退出码时，
其 stderr 诊断会显示在 IDE 通知中，且不会改坏当前文档。

## 已知限制

- Ciallang 语言服务器目前不提供重命名、引用搜索、语义着色等能力，因此 IDE 中对应功能不可用。
- 格式化仅支持整文件；`cial-fmt` 的缩进参数只接受空格宽度 1–16。
- 自动下载依赖 GitHub Release 和网络；不支持的系统/架构需要手动构建并配置 SDK 路径。
- 更新检查不是常驻轮询：每个 IDE 会话只在首次打开 TJS 文件时自动检查一次，也可随时从
  `Tools` 菜单手动检查。
- 当前插件将 LSP4IJ 作为必需依赖；离线安装插件时也需要同时安装 LSP4IJ。

## 发布与 CI

`.github/workflows/release.yml` 在推送 `v*` tag 时运行，会自动：

1. 校验 tag 与 `build.gradle.kts` 中的插件版本一致；
2. 运行单元测试并构建插件 zip；
3. 创建（或更新）对应 tag 的 GitHub Release 并上传插件 zip；
4. 使用 `publishPlugin` 签名并发布到 JetBrains Marketplace。

### 需要手动配置的 GitHub Actions secrets

仓库中不保存任何 token、私钥或证书；请到 GitHub 仓库的
`Settings | Secrets and variables | Actions` 中添加：

| Secret | 用途 |
|---|---|
| `PUBLISH_TOKEN` | JetBrains Marketplace 的永久个人访问 token |
| `CERTIFICATE_CHAIN` | 插件签名证书链 |
| `PRIVATE_KEY` | 插件签名私钥 |
| `PRIVATE_KEY_PASSWORD` | 私钥密码 |

签名需要 `CERTIFICATE_CHAIN`、`PRIVATE_KEY`、`PRIVATE_KEY_PASSWORD`，因为
`publishPlugin` 依赖 `signPlugin`。token 可在
[JetBrains Marketplace 的 My Tokens](https://plugins.jetbrains.com/author/me/tokens) 生成。

> **首次发布**：JetBrains Marketplace 要求第一次上传必须手动完成。请先在
> [JetBrains Marketplace](https://plugins.jetbrains.com) 创建插件条目并手动上传首次构建的
> `build/distributions/tjs2-<version>.zip`。之后推送同版本 tag 时 CI 才能通过
> `publishPlugin` 自动发布后续版本。

发布新版本时，先更新 `build.gradle.kts` 中的 `version` 并提交，然后：

```powershell
git tag v1.1.0
git push origin v1.1.0
```

tag 版本必须与 `version` 完全一致（例如 `v1.1.0` 对应 `version = "1.1.0"`）。

## 图标

插件图标取自 [krkr2](https://github.com/2468785842/krkr2/tree/dev/branding) 的
`branding/kk-small.svg`（粉蓝交叠双 k 小尺寸版），按 IntelliJ 插件图标规格
`40×40` 内嵌在 `src/main/resources/META-INF/pluginIcon.svg`。

## 开发与验证

```powershell
# 编译并运行单元测试
.\gradlew.bat test

# 构建插件 zip
.\gradlew.bat buildPlugin

# 可选：真实下载当前平台正式版 SDK 并运行 cial-fmt / cial-lsp 握手
$env:CIAL_INTEGRATION = '1'
.\gradlew.bat test --tests 'org.github.tjs2.sdk.CiallangSdkIntegrationTest'
Remove-Item Env:CIAL_INTEGRATION
```

核心代码按职责划分：

- `org.github.tjs2.sdk`：Release 查询、下载校验、归档解压、SDK 安装/更新、设置与操作。
- `org.github.tjs2.lsp`：LSP4IJ 的 `LanguageServerFactory`、进程连接提供者和服务器重启。
- `org.github.tjs2.format`：`AsyncDocumentFormattingService` 实现，调用 `cial-fmt`。

### 构建环境注意事项

项目使用 Gradle wrapper 8.14.3。某些网络环境需要清除 Gradle 代理系统属性或改用可达的
HTTPS 代理才能下载新依赖：

```powershell
.\gradlew.bat test `
  "-Dhttps.proxyHost=" "-Dhttps.proxyPort=" "-Dhttp.proxyHost=" "-Dhttp.proxyPort="
```

### 屏幕截图

语法高亮、Ciallang LSP 悬停文档（`values.push`）与 Problems 面板中的编译诊断：

![Ciallang LSP 悬停文档与 Problems 诊断](pictures/screen-1.jpeg)

成员补全：输入 `values.pu` 后由 `cial-lsp` 给出 `push` 补全及签名：

![Ciallang LSP 成员补全](pictures/screen-2.jpeg)
