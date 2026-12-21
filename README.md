# 沿途采集 · RoadLens 0.1.0

一款离线 Android 道路视频采集工具。拍完一条路，可以查到当前哪些方向缺少可用画面，回到同一条路补拍，再比较前后证据。目标是采集可供电脑处理的素材。它无法给出实际三维表面覆盖率，也没有校园重建精度数据。

## 安装与下载

[RoadLens-0.1.0.apk](https://github.com/creeper-QAQ/1/actions/runs/50767887549/artifacts/17422673000) · [签名、清单及测试结果包](https://github.com/creeper-QAQ/1/actions/runs/50767887549/artifacts/17421974519) · [构建日志](https://github.com/creeper-QAQ/1/actions/runs/50767887549)

Android 11 模拟器 2 项通过，真机待验证。下载时请在浏览器登录 GitHub，再点上方 APK 链接。制品预计保留至 2027-03-21，以 GitHub 实际状态为准。

SHA-256 为 `df8c09234121515177ee52bf1b4def3646d8befb8709f3513a278ef2f4443758`。

最低 Android 8.0。下载 APK 后，使用系统文件管理器打开并按系统提示安装。首次拍摄需要相机权限，建议授予使用期间精确位置并在室外开启系统定位。没有精确位置仍可录制并留时间标记。应用无网络权限，使用默认后摄，默认 1080p、30 fps 请求，静音录制。模拟器两段录像只有约 3 fps，实际设备的 1080p 和 4K 稳定性仍要现场验证。已知限制见[问题清单](docs/KNOWN_ISSUES.md)。

**这是现场测试版。** 目前 CI 使用临时调试签名，下一次构建可能无法覆盖安装。请保留本次 APK，卸载前导出影像和数据。不能从导出包恢复为可编辑项目。

## 试拍一条路

1. 新建项目，添加一条道路，填写起终点地标。默认目标为前、左、右，最多选择八个方向。双侧的左右均以首遍起点向终点为准。
2. 点「开始首遍采集」。建议先选有建筑和树木的 30–100 米直路，等待定位精度稳定到 8 米以内，点击录制并等待出现已写入 MB，再单向走到终点。取景时让稳定纹理入画，遇到路口可点「标记路段」。只在允许通行的范围内移动。
3. 点「结束」，回看方向矩阵。格子内数字是有效采样数。点格子看原因、位置分散程度和参考图。若没有参考线，可在录像记录中选择一段完整的单向行走视频重新建线。
4. 打开「补拍与复核」，用参考画面找到路段，点「去补拍」。返程时原路右侧会在行进方向左边。保持目标入镜，沿路缓慢换位置。结束后查看最近一段录像前后通过的格数。原地转圈、失焦、拍错方向都不应自动关掉任务。
5. 无法进入的区域可人工豁免。豁免不会转成通过，可从格子重新打开。无可靠位置时按时间复核，手动校准只提供当前录制时的相对提示。
6. 「导出数据」选择原片、结构化数据和参考图，目标选本机新文件夹。只需一个大视频时到「录像记录」另存原片。请保持前台直到完成校验。

| 符号 | 如何处理 |
| --- | --- |
| ✓ | 已满足道路级多位置规则，仍应检查原片 |
| △ | 清晰帧、位置差异或视角变化不足，沿路换位置补拍 |
| ! | 对焦、曝光、运动等画面风险，查看具体原因 |
| × | 当前参考路段未见该方向的采集证据 |
| ? | 定位、朝向、路口归属或画面关联不可信，需要人工复核 |
| — | 人工豁免，必要时可以重开 |

## 源码构建

Android Studio 打开仓库根目录，使用 JDK 17、SDK Platform 35 和 Android Build Tools。等待 Gradle 首次下载依赖。也可在 Windows PowerShell 执行以下命令。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

输出在 `app/build/outputs/apk/debug/app-debug.apk`。Linux 可用 `./gradlew :app:testDebugUnitTest :app:assembleDebug`。摄像头仪器测试使用独立测试目录，运行前请关闭其他相机应用。连接专用测试设备后执行 `./gradlew connectedDebugAndroidTest`。PC 校验工具测试使用 `python tools/test_verify_export.py`。本机复现构建与运行结果请分别记录。

## 实现与验证

- [测试报告与证据](docs/TEST_REPORT.md) · [手机现场验收清单](docs/FIELD_TEST.md) · [已知问题](docs/KNOWN_ISSUES.md)
- [技术选型与开源项目审查](docs/TECHNICAL.md) · [依赖及许可](docs/DEPENDENCIES.md)
- [导出目录与各时间基准](docs/EXPORT.md) · [电脑端文件完整性校验](tools/verify_export.py)
- [应用实现](app/src/main/java/cn/roadlens) · [JVM 单元测试](app/src/test/java/cn/roadlens) · [安卓仪器测试](app/src/androidTest/java/cn/roadlens)

测试夹具只在独立测试源集和临时目录使用。应用运行时不会预填演示路线、自动补位置或显示虚构完成率。
