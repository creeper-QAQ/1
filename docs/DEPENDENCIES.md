# 工具链与许可

| 项目 | 版本与用途 | 许可或说明 |
| --- | --- | --- |
| Google ARCore SDK | `com.google.ar:core:1.49.0`，自由空间深度模式。普通模式无需 AR 运行服务 | [官方发布与示例](https://github.com/google-ar/arcore-android-sdk) · [服务条款](https://developers.google.com/ar/develop/terms) · [隐私要求](https://developers.google.com/ar/develop/privacy-requirements)。SDK 二进制和设备服务适用上游条款，示例代码许可另计 |
| Google Play Services for AR 模拟器版 | 1.49.0，独立仪器测试在临时模拟器内检查服务，不随应用分发 | [Google 官方发行物](https://github.com/google-ar/arcore-android-sdk/releases/tag/1.49.0)与[模拟器指南](https://developers.google.com/ar/develop/java/emulator) |
| Android EGL、GLES、MediaRecorder 和 MediaExtractor | 取景纹理、H.264 封装、三维回看、读取成片 PTS | 随系统提供，具体编码能力以设备为准 |
| OpenCV Android | 4.12.0，取景特征与回访匹配 | [OpenCV](https://github.com/opencv/opencv) · Apache-2.0，APK 含原生库 |
| 桌面 Python | Pillow、NumPy、Tk，版本范围在 tools/requirements.txt | [Pillow](https://github.com/python-pillow/Pillow) 与 [NumPy](https://github.com/numpy/numpy) 按上游各自许可安装 |
| glTF Validator | 2.0.0-dev.3.10，仅 CI 测试 | [Khronos](https://github.com/KhronosGroup/glTF-Validator) |
| AndroidX CameraX | camera-camera2、camera-video、camera-view、camera-lifecycle 1.4.2，视频、预览、帧分析、相机结果 | [AndroidX](https://github.com/androidx/androidx) · Apache-2.0 |
| AndroidX Activity | 1.9.3，生命周期和返回事件 | Apache-2.0 |
| AndroidX DocumentFile | 1.1.0，系统目录导出 | Apache-2.0 |
| Android SDK | API 35，应用最低 API 26 | 编译平台与设备系统能力，不在本仓库分发 SDK |
| Gradle 与 Android Gradle Plugin | Gradle 8.9、AGP 8.7.3、JDK 17 | Wrapper 脚本和 JAR 源自 [Gradle v8.9.0](https://github.com/gradle/gradle/tree/v8.9.0)，附 [许可](../gradle/LICENSE.txt) |
| JUnit | 4.13.2，测试使用 | EPL-1.0 |
| JSON-java | 20240303，JVM 测试使用，APK 使用 Android 自带 org.json | [上游许可](https://github.com/stleary/JSON-java/blob/20240303/LICENSE) |
| AndroidX Test | runner 1.6.2、rules/core 1.6.1、ext:junit 1.2.1 | Android 测试 APK 专用，Apache-2.0 |

应用带有 [AndroidX 声明](../app/src/main/assets/NOTICE.txt) 与 [Apache-2.0 文本](../app/src/main/assets/Apache-2.0.txt)。列出的是直接依赖，完整解析树可运行 `gradlew.bat :app:dependencies --configuration debugRuntimeClasspath`。工具链和第三方依赖各自保留其原有许可。

未复制 OpenCamera Sensors、MARS Logger、OpenVINS 的源码到应用。OpenCV 使用 Maven 上游二进制包。上游编译基线在独立 runner 内运行。此目录的第三方声明不代表对新增应用源码授予某种开源许可。

## 可选在线数据

- [OpenStreetMap](https://www.openstreetmap.org/copyright) 由贡献者提供，数据库采用 ODbL 1.0。圈选使用显示瓦片，生成路网与建筑另向 [Overpass](https://dev.overpass-api.de/overpass-doc/en/preface/commons.html) 发起按需查询。
- [天地图](https://lbs.tianditu.gov.cn/server/MapService.html) 用户授权影像仅用于圈选显示。
- [Mapzen Terrain Tiles](https://registry.opendata.aws/terrain-tiles/) 来自 AWS Open Data。全球及地区数据许可见[上游署名说明](https://github.com/tilezen/joerd/blob/master/docs/attribution.md)。应用与导出中保留相关署名。
