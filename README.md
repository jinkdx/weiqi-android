# 围棋 · 离线纯净原生 Android

> 一款零权限、全离线的原生 Android 围棋。纯 Java + 自定义 View，无 Gradle、无第三方依赖、无网络请求。

**下载 APK**：[GitHub Releases · v2.2](https://github.com/jinkdx/weiqi-android/releases/tag/v2.2) · [在线下载页](https://a434d3eb11dfbde11.app.workbuddy.host/?sharecode=JTXIN7GGUG)

| 项 | 值 |
| --- | --- |
| 包名 | `com.pure.weiqi` |
| 当前版本 | 2.2（versionCode 4） |
| 最低系统 | Android 5.0（minSdk 21）· targetSdk 34 |
| APK | `weiqi-pure.apk` · 140,245 字节 · MD5 `39132313dbd8db1fb75ce543ffaeda76` |
| 权限 | **零权限** |
| 签名 | v1 + v2 + v3，同签名可直接覆盖安装 |

## 特性

- **9 / 13 / 19 路**棋盘，切换路数后自动重排格距与预渲染纹理
- 完整规则：气、提子、打劫（ko）、禁自杀、数子计分；**提子计分经 7 项单测 + 300 局随机不变量验证，无重复 / 漏计**
- 形势判断、认输、对局信息面板
- **SGF 棋谱**：导出 / 复制到剪贴板 / 导入（已修变体右括号解析，兄弟变体不再误入主线）
- 实战练习让子：2 / 4 / 6 / 9 子
- **提示**：文字给出建议落点，同时在棋盘上用闪烁残影 + 呼吸圈标出具体位置
- 内置九节「围棋教程」，从规则、死活到官子
- 落子淡入动画、木质拟声音效、悔棋、人机 / 双人

## 源码结构

```text
AndroidManifest.xml        清单（minSdk 21 / targetSdk 34 / 零权限）
src/com/pure/weiqi/        全部 Java 源码（纯代码 UI）
res/mipmap-*/              ic_launcher 图标（含自适应前景）
res/values/                strings.xml / styles.xml
assets/kai.ttf             楷体字形子集（棋子文字）
build.sh                   手工构建脚本
.gitignore                 排除 build/ 产物与密钥
```

| 类 | 职责 |
| --- | --- |
| `Board.java` | 棋盘状态、气与提子、打劫、数子计分、局面克隆 |
| `Engine.java` | 轻量 AI、形势判断与提示着法 |
| `BoardView.java` | 多路面自适应、落子淡入动画、提示残影渲染 |
| `MainActivity.java` | 对局流程、SGF 导入导出、围棋教程、选项与信息面板 |
| `Snd.java` | 程序化落子音效 |
| `Crash.java` / `CrashActivity.java` | 崩溃步骤日志与离线诊断页 |

## 从源码构建

本工程**不使用 Gradle**，直接调用 Android SDK 命令行工具手工构建。

### 环境要求

- JDK 11+（`javac --release 11`）
- Android SDK：`build-tools 34.0.0` + `platforms/android-34`
- `zip` / `jar`（JDK 自带）、`keytool`
- 一个签名 keystore

### 步骤

```bash
# 1) 生成调试签名库（一次性）
keytool -genkeypair -v -keystore /tmp/xiangqi.keystore -alias chess \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass '<你的口令>' -keypass '<你的口令>'

# 2) 修改 build.sh 顶部的 SDK 路径、工程路径和 apksigner 口令，使其匹配本机
# 3) 构建
bash build.sh
```

产物为 `weiqi-pure.apk`（已 zipalign 对齐、v1+v2+v3 签名）。

> **关于 `build.sh`**：脚本内保留了原开发机的绝对路径（`/root/proj/...`、`/opt/android-sdk`）和一个**本地调试用的示例口令**；`keystore` 文件本身**未随仓库分发**。公开仓库里该口令只是示例值，clone 后请改成自己的路径与口令，**切勿把真实发布密钥的口令写进版本库**。

### 构建链

```text
aapt2 compile --dir res                  -> res.zip
aapt2 link -A assets -I android.jar      -> base.apk
javac --release 11 -cp android.jar       -> *.class
jar cf classes.jar
d8 --min-api 21 --lib android.jar        -> classes.dex
zip -j base.apk classes.dex
zipalign -f 4                            -> aligned.apk
apksigner sign --v1/v2/v3                -> 最终 APK
```

## 版本历史

- **v1.0**：首版，9/13/19 路围棋、基础 AI、木质棋盘。
- **v2.0**：移植网页版功能——SGF 棋谱、形势判断、认输、对局信息面板；更换围棋专属图标。
- **v2.1**：修复 9 / 13 路切换后棋盘不自适应；新增详细「围棋教程」。
- **v2.2（当前）**：提示改为文字 + 闪烁残影双通道；新增 2/4/6/9 子让子实战练习；复核提子计分无重复 / 漏计。见 [Release v2.2](https://github.com/jinkdx/weiqi-android/releases/tag/v2.2)。

## 隐私与承诺

- **零权限**：`AndroidManifest.xml` 不申请任何权限
- 无广告、无登录、无统计 SDK、无网络请求、不收集任何信息
- 字体与音效全部随包内置，**完全离线运行**
- 界面为纯代码绘制的自定义 View，无 XML 布局、无第三方依赖

## 许可

本项目采用 [MIT License](LICENSE) 开源，可自由使用、修改与再分发（包括商用），只需保留版权与许可声明。
棋类规则与通用棋谱格式属公有领域常识。
