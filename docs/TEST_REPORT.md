# 沿途 · 空间 0.3.3 测试报告

2026-12-22　[Android 源码 33e81f0](https://github.com/creeper-QAQ/1/commit/33e81f0c3869f35d97b75db2d003f66a5f2cf518)

[RoadLens-0.3.3.apk](https://github.com/creeper-QAQ/1/actions/runs/50962606919/artifacts/17507705163) · [签名与单元测试](https://github.com/creeper-QAQ/1/actions/runs/50962606919/artifacts/17506004441) · [模拟器日志](https://github.com/creeper-QAQ/1/actions/runs/50962606919/artifacts/17507950008) · [Android 构建](https://github.com/creeper-QAQ/1/actions/runs/50962606919)

**结论**　预览和录像分辨率不同的回归用例已通过。两种绘制路径均检查了画面和线框。速览在受控几何下可以独立累积和回看。尚未在 Android 16 ARM64 实机上验证启动录像后的黑屏是否消失、实景投影偏差、帧率或整屋扫描耗时。

### 本次构建与验证

| 项目 | 结果 |
| --- | --- |
| 签名与清单 | Android Debug，apksigner v2 校验通过。应用 cn.roadlens.space.live，版本码 6，最低 API 26，目标 API 35。arm64-v8a 和 x86_64。没有录音、联网、后台定位或所有文件访问权限 |
| 归档 | 86,931,496 字节。APK SHA-256 为 `3924a8001a085221a8c298b1cefcce0f9961dac3350015796f1b3b8dde98afbd`。与 CI 输出、单独 APK 制品和本地解压结果一致。APK 与测试制品 ZIP 完整性校验通过 |
| 原生库 | 6 个 arm64-v8a 共享库未压缩，包内偏移和 ELF LOAD 段对齐均通过 16 KiB 静态检查。运行时兼容性待实机验证 |
| JVM | 37 项通过，无跳过或失败。含 4 项新增速览测试，另有重复观测、方向覆盖、虚拟墙、视差、画质和服务状态等回归 |
| Android 11 x86_64 模拟器 | 安装启动成功，10 项仪器测试全部通过。安装官方 1.49 模拟器服务后，单独复测同一个诊断用例 1 次通过 |
| 电脑端 | 独立运行 Python 测试 12 项，11 项通过，因无显示环境跳过 1 项桌面窗口测试。CI 另外跑了模拟器导出至电脑的文件校验与沿线 GLB 装配 |

### 预览与录像

- 用同一 EGL 上下文在 1260 × 2240 离屏预览和 720 × 1280 录像表面之间切换。分别输入测试专用的外部纹理与 YUV 平面。两次都核对了九处像素和录像范围之外的右上角线条。测试影片能解码为 720 × 1280。该测试覆盖编码与绘制顺序，未直接测试真实 AR 相机纹理、相机平面步幅、系统合成、亮度触发切换或特定厂商的 GPU。
- 模拟器普通相机两段 720 × 1280 视频可读，平均约 1.35 和 1.80 fps，均触发帧率偏低提示。导出和读回 48 个文件，共 529,836 字节，电脑校验 0 异常。生成沿线测试用 A-map.glb 和 B-photo.glb。该结果不能代表物理手机速度或真实空间贴图质量。
- 诊断页起初返回 UNKNOWN_ERROR 并可重试。安装 [Google 官方 x86 版 AR 服务](https://github.com/google-ar/arcore-android-sdk/releases/tag/1.49.0) 后实际版本码 250900093，APK 需求 250330000，首次和重试均为 SUPPORTED_INSTALLED。此复测只查询服务，没有启动 AR 相机。

### 速览和复核隔离

- 测试专用 32 × 56 平面在首帧产生 3410 个速览面。原地重复十次计数不变，复核顶点、复核面和多角度点保持为零。水平平移四列增加 440 个面，回到原视角不再增加。另核对近物遮挡、空深度不添面、断层不连面，以及 PLY 读回。上述结果只适用于指定输入，无实景精度推论。
- 模拟器仅打开速览文件时可进入第一人称，未显示「观察证据」或「复核网格」。基于测试视频和已知几何建立四个片段、三个坐标组，其中三份速览和三份复核均被选入导出。重复补拍记录新增多角度点为零。独立坐标组不产生跨组增量。
- 生产 APK 中存在 RoomOverview 与 CameraPlanes，未打包 RoomOverviewTest、SpaceFlowTest 测试类。无扫描样例写入实际项目。真机试拍步骤见[现场验收清单](FIELD_TEST.md)，使用边界见[已知问题](KNOWN_ISSUES.md)。

## 0.3.2 历史测试报告

2026-12-22　[Android 源码 e0cd318](https://github.com/creeper-QAQ/1/commit/e0cd31811a28788b48d5c73be331dfe39e14f052)

[RoadLens-0.3.2.apk](https://github.com/creeper-QAQ/1/actions/runs/50959455049/artifacts/17505158297) · [签名与单元测试](https://github.com/creeper-QAQ/1/actions/runs/50959455049/artifacts/17506405128) · [模拟器日志](https://github.com/creeper-QAQ/1/actions/runs/50959455049/artifacts/17505253544) · [Android 构建](https://github.com/creeper-QAQ/1/actions/runs/50959455049)

- Android Debug 签名，apksigner v2 校验通过。安装标识 cn.roadlens.space.compat，版本号 5，最低 API 26，目标 API 35。APK 为 86,931,496 字节，SHA-256 为 `65567ee4113a080485a9b8e65041bcdb8309735448c482c2ca18007af6307620`，与制品和构建清单一致。
- 静态比较 0.3.1 和 0.3.2 的签名 APK。Google ARCore 最低服务版本码从 251150000 变为 250330000。两版的 6 个 arm64-v8a 原生库都检查了未压缩文件的包内偏移和 ELF LOAD 段对齐，均满足 16 KiB 对齐。这个检查不代表已经在 Android 16 运行过。
- JVM 33 项通过，含 5 项启动判断测试。新增回归用例检查服务过旧与安装过程取消同时发生时的提示，并确保不会覆盖相机错误。
- API 30 x86_64 模拟器安装启动成功，9 项仪器测试通过。普通录像两段 720 × 1280，平均约 1.93 与 2.34 fps，均提示帧率偏低。读回 48 个文件、493,754 字节。独立相机纹理编码测试成功解码为 720 × 1280。未安装服务时两次返回 UNKNOWN_ERROR，页面保持可重试状态。
- 在同一个临时模拟器上安装 [Google 发布的 1.49.0 x86 模拟器服务](https://github.com/google-ar/arcore-android-sdk/releases/tag/1.49.0)，由 aapt 读出服务名 com.google.ar.core，版本名 1.49.250900093，版本码 250900093。再次运行相同的诊断用例，要求 SDK 实际识别到兼容服务。首次和手动重试均返回 SUPPORTED_INSTALLED，读取到最低要求 250330000，并检查到「进入深度扫描」按钮。此次单独复测 1 项通过。证据在模拟器制品的 ar-package.txt、ar-result.txt、ar-measurements.txt 和 ar-check.png 中。外部服务只用于这个临时环境，不包含在应用包内。
- 该复测没有打开 AR 相机，也没有通过模拟数据构造空间结果。仅说明诊断页面能在此环境中识别对应版本的服务，不能据此推断物理设备深度或会话启动已通过。
- 本轮未改电脑端。现场还需要核对真实设备 AR 服务的 Android 版本码、厂商软件商店、设备配置、权限、相机、深度和运动追踪。该版允许与 0.3.1 并存，不会迁移已有数据。参见[实地检查](FIELD_TEST.md)和[已知问题](KNOWN_ISSUES.md)。

---

## 0.3.1 历史测试报告

2026-12-22　[应用源码 16a829d](https://github.com/creeper-QAQ/1/commit/16a829d7c1a088b416417afa88f28ceb91cf3bfc) 增加 AR 启动检查和诊断页。

[RoadLens-0.3.1.apk](https://github.com/creeper-QAQ/1/actions/runs/50957962251/artifacts/17505072100) · [签名与单元测试](https://github.com/creeper-QAQ/1/actions/runs/50957962251/artifacts/17505018562) · [模拟器日志](https://github.com/creeper-QAQ/1/actions/runs/50957962251/artifacts/17504917835) · [Android 构建](https://github.com/creeper-QAQ/1/actions/runs/50957962251)

- 文件 86,931,492 字节，SHA-256 为 `173241812ff9f0ff10a01f06a498553dc83bd1940d2ef04a200cedfcdcaeae73`，与构建清单及 APK 制品一致。apksigner v2 验证通过。调试包 cn.roadlens.space.ar，版本号 4，Android API 26 起，arm64-v8a 与 x86_64。新旧测试包可并存，数据互不迁移。
- JVM 32 项通过，含原有 28 项和 4 项新增检查。覆盖未知和超时、设备不支持、服务停用、只读检查、商店返回时延、取消和显式重试。通过受控输入检查决策，未模拟设备成功获取深度。
- API 30 x86_64 模拟器安装启动成功，9 项仪器测试全部通过，用时 47.543 秒。诊断页两次实际返回 UNKNOWN_ERROR，页面给出状态不确定提示，可重新检测和复制诊断，没有申请安装、创建相机会话、生成项目或初始化位置传感器。两段模拟相机 MP4 平均约 2.17 与 2.06 fps，均提示低帧率，读回 48 个文件共 488,413 字节。使用受控纹理的独立编码测试成功解码 720 × 1280 AVC。
- 电脑端代码未改动，上一版的 12 项桌面测试及 5 个模型校验记录见下文。
- 仍需在物理设备上验证商店安装、更新和返回流程、服务版本识别、相机启动、AR 跟踪和深度数据。可用性检查通过也不能保证开启深度。详见[现场检查清单](FIELD_TEST.md)。

---

## 0.3.0 历史测试报告

**2026-12-22**　Android 调试包已通过验证、模拟器安装、自动化用例和导出回读。模拟器普通录像明显低于请求帧率。还没有物理手机上的空间扫描或道路实测结果。可用于受控短片试拍，不宜据此承诺生产环境性能、几何精度或空间完整度。

[RoadLens-0.3.0.apk](https://github.com/creeper-QAQ/1/actions/runs/50955415472/artifacts/17504480471) · [签名、清单、JVM 报告](https://github.com/creeper-QAQ/1/actions/runs/50955415472/artifacts/17502883516) · [模拟器记录和启动截图](https://github.com/creeper-QAQ/1/actions/runs/50955415472/artifacts/17504841049) · [构建日志](https://github.com/creeper-QAQ/1/actions/runs/50955415472)

- [Android 源码提交](https://github.com/creeper-QAQ/1/commit/7e9e218c885130b5f414dff9593a32b5a67cfe5e) 为本报告 APK 的构建源。下载文件 86,915,100 字节，SHA-256 为 `b48ddead18995ac821179b3cf62655f2531c5ef5d406665f8acb48560e3cddc5`，与 GitHub 制品和构建清单一致。压缩目录检查通过。
- apksigner 验证通过，APK Signature Scheme v2，Android Debug 签名。包名 cn.roadlens.space，版本号 3，最低 API 26，目标 API 35，包含 arm64-v8a 和 x86_64。合并清单无 INTERNET、RECORD_AUDIO 和后台定位权限。
- [电脑工作台构建与外部校验](https://github.com/creeper-QAQ/1/actions/runs/50849456583) 对应 [e5bb0a1](https://github.com/creeper-QAQ/1/commit/e5bb0a1a064aa5d8a7a72dfcc61944d3a8fd7702)。其后的应用变更没有修改桌面代码。
- [较早的失败记录](https://github.com/creeper-QAQ/1/actions/runs/50849081134) 中，空间视频停止时 MediaRecorder 报 -1007。提交时间从零起算会使系统可能忽略样本。[修复](https://github.com/creeper-QAQ/1/commit/6685fbd5b67c578a4167407a524b32d60798a5b3) 将相机时间增量映射到当前单调时钟，保持时间递增。[修复后复测](https://github.com/creeper-QAQ/1/actions/runs/50850021115) 与最终包均成功读回图像。

## 自动化结果

| 检查 | 结果 | 关键范围 |
| --- | --- | --- |
| JVM | 28 项通过，0 失败，0 跳过 | 归档 1、底图 5、虚拟墙 3、方向覆盖 9、视差 5、局部网格 2、画质 3 |
| Android 11 模拟器 | 8 项通过，46.399 秒 | 安装启动、两段录像、纹理跟踪、历史匹配、相机纹理编码、回看操作、划墙控件、归档与文件回读 |
| 电脑 Python | 12 项通过 | 清单 2、OSM 2、地图和桌面装配 6、空间模型与可见性 2，含 xvfb 下的窗口测试 |
| Khronos glTF Validator | 5 个 GLB 均 0 错误、0 警告 | 沿线 3 个版本及 2 个独立坐标系的空间文件。仅验证结构 |
| 手机导出至电脑 | 48 项、504,621 字节，含 2 段视频，0 项异常 | 逐文件读回与 SHA-256，PC 再验清单，生成测试 A-map.glb 和 B-photo.glb |

## 模拟器普通录像

使用可丢弃的 API 30 x86_64 虚拟设备和模拟摄像头。两段均为 720 × 1280 H.264，均能提取视频帧。采样计数来自分析流。帧率按 MP4 首末 PTS 和视频样本数计算。

| 结束方式 | 视频样本 | 末 PTS | 平均 fps | 视频字节 | 画质采样 | 最大分析耗时 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 暂停封段 | 13 | 7.059877 秒 | 1.70 | 45,056 | 20 | 209 ms |
| 手动结束 | 14 | 6.527422 秒 | 1.99 | 46,501 | 20 | 290 ms |

两段都出现低帧率提示。没有从模拟器读数推断实际手机帧率。没有注入校园轨迹，也没有把测试场景当作实际覆盖。

## 新功能核验范围

- 空间录像用仅在测试中建立的 SurfaceTexture，连续送入 18 帧已知颜色，通过应用的 OES 着色器、EGL 与 MediaRecorder 写出 104,009 字节的 MP4。MediaMetadataRetriever 解码为 720 × 1280 并核对中心颜色。该检查覆盖编码和解码，未验证 AR 相机纹理在真实设备上的角度、方向或稳定性。
- 用同一可解码测试片和受控网格检查三个片段、两个独立坐标系。相同扫描重复快照新增多角度点为零。新空间不与上次相减。导出选择中包含三段视频和三份网格。三维查看器可加载 PLY，进入第一人称、前进、切换观察证据。实际 AR 服务暂停、回看后重定位与继续录制仍需物理设备验证。
- 可控输入覆盖无观测、相同位置重复观察、换角度与深度断层。检查虚拟墙反向、两侧区分、无效定位与断路，进入实际应用页面按按钮，读回虚拟墙配置。未测真实定位误差、磁干扰、树林遮挡及斜坡。
- 电脑端使用测试数据检查不同扫描空间分离、同一空间累计快照、照片深度可见性筛选和仅顶点色处理。没有用真实场景做视觉配准评估。测试图片、几何及视频只在测试环境创建，不放进 APK。

## 复现

按 [README](../README.md) 运行 Gradle、Android 仪器测试及 Python 测试。Android CI 实际步骤见 [ci/build.sh](../ci/build.sh)、[ci/device.sh](../ci/device.sh)，独立桌面测试见 [check-export.yml](../.github/workflows/check-export.yml)。完整测试数据路径和结果以相应提交制品为准，GitHub 制品会过期。

**待做实地验证**　按[现场验收清单](FIELD_TEST.md)验证真机 AR 服务、深度与相机对齐、恢复跟踪、网格错误、原片帧率、温升、GNSS 与磁向偏差、虚拟墙补拍和系统文件提供器。限制与数据保留注意事项见[已知问题](KNOWN_ISSUES.md)。
