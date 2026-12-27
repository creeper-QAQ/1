# 沿途 RoadLens 开发交接

2026-12-27 更新。当前试拍版为 **0.5.0 围栏街区与高程**。开发请从 [work/terrain-050](https://github.com/creeper-QAQ/1/tree/work/terrain-050) 最新提交接续，先核对分支头、工作区与未提交内容。默认分支 main 仍保留旧应用，仅同步本交接文档。旧版 0.4.1 见 work/geofence-041。以下方对应历史提交为准，不用旧 ZIP 覆盖新分支。

[首次使用和数据约定](https://github.com/creeper-QAQ/1/blob/work/terrain-050/docs/TERRAIN.md) · [测试报告](https://github.com/creeper-QAQ/1/blob/work/terrain-050/docs/TEST_REPORT.md) · [已知问题](https://github.com/creeper-QAQ/1/blob/work/terrain-050/docs/KNOWN_ISSUES.md) · [外场验收](https://github.com/creeper-QAQ/1/blob/work/terrain-050/docs/FIELD_TEST.md)

[RoadLens-0.5.0.apk](https://github.com/creeper-QAQ/1/actions/runs/52046619917/artifacts/17951110629) · [签名和单元测试](https://github.com/creeper-QAQ/1/actions/runs/52046619917/artifacts/17951145186) · [模拟器记录与样例](https://github.com/creeper-QAQ/1/actions/runs/52046619917/artifacts/17950807671) · [完整构建](https://github.com/creeper-QAQ/1/actions/runs/52046619917)

## 0.5.0 需求和交付

- 原始意图是圈定手机要采集的街区，先得到有空间位置的街区粗模，再用 GPS、拍摄姿态和稳定画面关联楼体、立面和地面，安排补拍并输出 AI 可追溯的参考包。最新反馈是旧版道路和建筑仍要手绘、取景地图没有楼体与坡势。
- 从 [0.4.1 交接 18d65a9](https://github.com/creeper-QAQ/1/commit/18d65a98aa7c996ac95ccfe8ae5a95772b912800) 分支开发。[399a9e2](https://github.com/creeper-QAQ/1/commit/399a9e272995b7a8ad5dca1a1595723481c06ac1) 加入范围查询、路网裁切、地形、相机和小地图、卫星图候选及网格导出。[7c9fc22](https://github.com/creeper-QAQ/1/commit/7c9fc2219acd2fe76d285082ea58118c6a8078b4) 增加旧版地图恢复、连通路网优先和导出高度测试。[安装包提交 b2c5eb7](https://github.com/creeper-QAQ/1/commit/b2c5eb7c3c3d1e467d09a7fe883722b9e66457c6) 增加路网服务选择、可选的连接故障切换与相应测试。后续仅文档与电脑校验工具，无未提交的应用改动。
- 圈选地图用显示瓦片。District 与 DistrictLoader 在用户发起后向 Overpass 读取原始 OSM way。Relief 解析 Mapzen Terrarium 高程。BuildPanel 先给预览再落盘。两个数据源独立失败，缺图提示补充，未测高的建筑标明来源。公开实例仅供个人按需小范围试用。后续大量部署须另选数据服务。
- WorldView 和 CampusMap 通过 ReliefPainter 显示地形。WorldLens 根据地面加 1.55 米估计相机中心，和 Campus 共用地面与墙体命中逻辑。WorldPack 包含地形网格。MapRestore 能恢复本应用 AI 包中的底图、围栏、楼高校正与高程。保留旧应用、原片、编号、原始轨迹和照片记录，地图恢复不迁移这些拍摄数据。
- JDK 17、Gradle 8.9、Android SDK 35。独立调试包 cn.roadlens.terrain，版本码 12。不要在公开仓库放真实采集、定位、图商密钥或签名凭据。构建制品可能过期。应用代码和自动化测试留在工作分支。
- 82 项 JVM 测试、22 项安卓模拟器测试及独立 AR 服务检查通过。联网测试与设备回读详见报告。公开示例与合成夹具不能证明目标街道覆盖。天地图授权、目标网络和 Android 16 ARM 真机未验。
- 后续重点是目标区域数据完整性、手绘与导入对象的重叠、复杂院落和立交、相机方向偏差、采集时温度与存储。先在一个路口验收圈选、生成、地形和立面命中，再扩大范围。高程网格不负责还原台阶，未实现照片自动精细重建和生成式补全。旧版 ARCore 兼容故障见历史记录。

---

以下是历史版本交接，接续时以最上方记录为准。

## 0.4.1 交付与后续验收

- 目标是在第三方地图上划定采集范围，延续街区粗模、实拍关联、方向覆盖、路线规划与导出。允许先存一条围栏直接拍。在线底图用于定位和手工描画，楼体自动建议仍只对用户导入并标定的本地影像生效。
- 项目上限为一个简单多边形，可从圆形开始。地图入口在 WorldStudio。FenceActivity、FenceMap、MapGrid、MapTiles 负责编辑与显示。OpenStreetMap 和天地图图层需用户主动选择。后者使用用户本次编辑填写的服务密钥。禁止把地图密钥、位置轨迹、真实素材和签名文件提交到公共仓库。
- Fence 和 FenceFile 管几何、进出判定与存盘。Campus 等路径代码检查整段与连接线。CaptureActivity 仅在前台取景时提醒，GPS 误差覆盖边界时等待。越界继续录制。Take 保留当时的边界和采样。WorldPack 按导出时的边界分类。保留项目编号、历史照片和拍摄快照。
- 本版用 JDK 17、Gradle 8.9、Android SDK 35，独立调试包 cn.roadlens.fence，不自动继承旧版目录。保留旧安装和原始数据。此交接无依赖的未提交应用修改。构建制品有保留期限。
- 已通过 72 项 JVM 测试、16 项安卓模拟器测试和额外一次 AR 服务只读检查。两种新导出样例及旧样例均已回读。测试瓦片、合成定位和模拟器画面不能替代现场验证。
- 下步优先核对目标手机两个图层的加载、地标与 GPS 对齐。用真实步道检查跨界一次只提醒一次、误差带不反复提醒、录制持续、修改边界后新分类与原始快照可追溯。再评估长录像和耗电。若图商无法访问，应仍能切换本机项目图继续圈选。旧版 AR 故障与建模限制见下文。

---

以下是历史版本记录，接续时以本页顶部的分支和版本为准。

## 0.4.0 需求与交付

- 原始目标是用日常步行视频逐步采集街道或校园，实时检查画质、方向和漏拍点，支持有计划的补拍、复评与导出。最新调整是先在手机建立带坐标的粗模，把实拍证据对应到楼、墙、地面和拍摄方向，给后续 AI 补全和桌面制作使用。实拍、估算、人工确认和未知要能区分。
- 从 0.3.6 交接基线 1f271e5 开出独立分支。[707f2a4](https://github.com/creeper-QAQ/1/commit/707f2a42b54708a0c63ec13510fb5a5b5f3cda35) 完成卫星图校准、三维预览、候选关联、规划与 AI 包。[4e5ad3a](https://github.com/creeper-QAQ/1/commit/4e5ad3a9d1f5e89e93782352bd71831a0b884b2d) 增加单面瞄准、手工四角校正、实景贴图、OBJ 材质导出和回读测试。
- 首页首选「新建实景项目」。GeoSheet、RoofFinder、AtlasActivity 负责本地制图，也可导入 WGS84 GeoJSON。Campus 和 SurveyMap 保留现有道路规划，支持场地、楼高修订与单面目标。WorldStudio 和 WorldView 呈现粗模、走过、候选、缺图与人工确认。CaptureActivity 走 CameraX，街区模式不依赖 ARCore。旧版自由空间与沿线任务仍在「更多采集模式」。
- Take、Telemetry、References 记录带单调时间的光学数据和视频参考帧。WorldLens 按相机朝向和视场取 9 × 7 个方向，WorldIndex 以原始帧、人工归属和当前几何重建候选。FacadeGuide 只辅助瞄准，FacadePhoto 读人工四角。WorldPack 导出本地 ZIP。使用工具 tools/check_world.py 检查 ZIP，旧版 tools/verify_export.py 仍检查原始目录。
- 保留项目里的 campus.geojson、heights.json、satellite.png、drawing.json、itinerary.json、原始视频、质量与传感器 CSV、references/index.json 和照片。草稿与卫星图存在应用私有目录，不随 AI 包导出。不要把用户图像、现场坐标、签名材料或访问凭证提交到公开仓库。
- 环境为 JDK 17、Gradle Wrapper 8.9、Android SDK 35、最低 API 26、OpenCV 4.12。CI 用 bash ci/build.sh 和 bash ci/device.sh。APK 调试签名，cn.roadlens.world，可独立安装，不迁移旧数据。SHA-256 `7931069d4908787bea8abf982379ab3c48fcc0533e8f19b61d2370cea60a57cf`。本次交接没有待提交的应用修改。
- 65 项单元测试、Android 11 模拟器 13 项测试和额外一项服务识别通过。实录测试在模拟器无 GNSS 时保留图片且不生成定位。另用合成街区跑识别、投影、贴图、索引、排除和路线，电脑侧读回 OBJ 15 面。模拟器的两段连续录制约 2 fps。未在物理设备或真实卫星图上验证。只在历史版本里测过的内容不可写为新版现场结论。

## 下一步验收

1. 用可复核的两个远距离地标校准，另取第三个地标记录偏差。先走短路线，实测标定误差、相机朝向与时间偏差。不要从两个控制点本身反推精度。
2. 用相邻建筑、拐角和树荫检查中心、侧边与遮挡。抽样逐图真值核对，报告候选命中率、错误楼栋、缺失姿态和人工修正次数。弱定位不得虚构已确认覆盖。
3. 街区模式录制 10 分钟，核查掉帧、发热、暂停续录和原片可读性。导出后逐项回读确认相同帧号和材质，并在桌面复核方向、贴图比例和坐标。硬件和场地未达标前不要宣称厘米精度或自动完整重建。
4. 视实测再决定视觉重定位、选帧时码精化、多图融合和推断补全。现版本用边缘候选加手工复核，尚无可靠的全自动建筑分类、实测深度和内置生成服务。

---

下面第 1–9 节为 0.3.5 与 0.3.6 的历史交接。其主线、安装包与旧验收优先级以本页上方为准。

## 1. 新 Work 先确认基线

核查 0.3.5 对照版本时，先在 GitHub 读取 [main 上的 HANDOFF.md](https://github.com/creeper-QAQ/1/blob/main/HANDOFF.md) 和 [最新提交](https://github.com/creeper-QAQ/1/commits/main/)。记下 main 当前 SHA，按该 SHA 读取源码、[构建配置](app/build.gradle)、[测试报告](docs/TEST_REPORT.md)和[已知问题](docs/KNOWN_ISSUES.md)。如主分支已有后续提交，先检查差异。交接文档提交本身及后来的说明性提交不等于新 APK。

全新目录可执行以下命令。已有工作区先看状态和差异，保留未提交的工作，禁止用旧压缩包覆盖新提交。

```bash
git clone --branch main https://github.com/creeper-QAQ/1.git RoadLens
cd RoadLens
git status --short --branch
git rev-parse HEAD
git log -8 --oneline
git diff --stat 240b1875a75602dc59f92d7cec08e0af12bc75b5..HEAD -- app ci .github/workflows
```

若当前环境不能直接克隆，用 GitHub 连接器按 `main` 取提交，再用返回的 SHA 读取文件。写回前重新核对远端头，避免覆盖并行修改。源码和交接说明均可在仓库内获取，无需依赖旧会话、临时工作区或构建制品。

### 版本与关键提交

| 阶段 | 提交 | 接续时的意义 |
| --- | --- | --- |
| 采集闭环 | `b63b1b2`、`ca8e25b`、`971c653`、`b8e86aa`、`3d2258b` | 固定参考线、跨批次复评、相机和传感器、中文界面、导出读回 |
| 实景与路网 | `0e2dfcf`、`91a9ee3`、`26b716c` | 图像跟踪、引导球、首次路线、补拍路线、参考图和回访 |
| 通用空间 | `fdc4a1a`、`6685fbd`、`7e9e218` | 自由空间、两侧虚拟墙、录像时间、暂停续拍 |
| 0.3.1–0.3.3 | `16a829d`、`e0cd318`、`473734b`、`33e81f0` | AR 启动检查、1.49 兼容、录像视口恢复和空间重投影 |
| 0.3.4 | `3ffc2e1`、`88a82a5`、`d11a276` | 新录制仅引导、连续深度、暂停查漏与补拍。保留旧档兼容 |
| 0.3.5 APK 源码 | [240b1875a75602dc59f92d7cec08e0af12bc75b5](https://github.com/creeper-QAQ/1/commit/240b1875a75602dc59f92d7cec08e0af12bc75b5) | 线框显隐与取景统计分开，去掉闪彩，稳定光球 |
| 本次交接前的 main | [9f31f39150da974eabd9e95cb4ce3565febfdd23](https://github.com/creeper-QAQ/1/commit/9f31f39150da974eabd9e95cb4ce3565febfdd23) | 补充 0.3.5 文档与像素测试，未改 Android 代码 |

## 2. 需求、最新调整与取舍

最初要沿可通行的校园道路低成本拍摄高质量视频，随时知道哪一段、哪一侧、哪个角度还缺素材，现场获得下一步动作，分多次补齐。首版必须能从真实视频提取信息，经历 **录制 → 实时质量检查 → 方向与视角分析 → 补拍建议 → 同任务追加 → 复评 → 本地导出**。原片、传感器记录、时间、参考图、任务及判断依据应可追溯。兼容性和维护成本优先，复用前检查开源许可、实际构建和适配风险。

后续范围和优先级如下。

- 通用于室内、物件、展位、街巷、园区。校园是沿线场景之一。保留无需底图的自由取景和无需 AR 服务的普通相机入口。
- 素材供 AI 建模参考、日常增量归档和其他外部重建流程使用。手机端优先提供实景引导和干净视频。无需生成模型、高斯训练、编辑器或新建云端服务。
- 参考 Remy 的实景查漏和 Quest 视频的视觉反馈。转动镜头时白网应留在同一物理表面，新扫到的连续区域出现一次柔和彩边。橙色与光球帮助补拍。参考视频无法给出冷启动耗时、真实精度或内部算法。
- 保留小地图、道路数据导入、首遍路线及补拍路线。允许沿路两侧划定虚拟墙，按侧别和高度选择目标。建筑轮廓、重复物件和路面参考图可另行归档。
- 离线优先、中文、少干扰、单手可用。普通采集不依赖订阅、付费 API 或在线地图。录制与数据安全优先于动画。设备、定位、跟踪或画质不可靠时降级并提示未知。
- **证据分层**　道路方向满足规则、相机重复取景、合格的多视角观测和真实三维表面覆盖必须分别解释。纯旋转、时长、检测到平面、动画完成或新建视频均不能单独增加有效多视角证据。不得显示推算不出的空间覆盖百分比。测试输入只能用于测试。

## 3. 已构建的 0.3.5 能做什么

Java 入口均在 [app/src/main/java/cn/roadlens](app/src/main/java/cn/roadlens)。以下描述代码路径，实际通过的测试另列。

| 路径 | 已实现的能力与边界 | 优先读取 |
| --- | --- | --- |
| 工程和普通相机 | 真实无声视频、分段、亮度和清晰度风险、转速及相邻帧关联、传感器记录、解码选图。普通相机请求 1080p30，设备可降档 | MainActivity、CaptureActivity、Take、Movie、Vision、Telemetry、References |
| 普通实景 | 纹理跟踪、局部视差、引导球与有限回访匹配。缺纹理可能无结果，无米制表面测量 | SceneTracker、Parallax、Revisit、SurfaceOverlay |
| 沿线 | 参考轨迹分段、固定方向矩阵、合并缺口、人工豁免、追加后重算。离线 WGS84 GeoJSON 步行路网、首次遍历、补拍路线和左右三层虚拟墙。仅按显式连通关系规划 | Route、Coverage、Archive、Campus、CampusMap、Corridor |
| 深度取景 | AR 服务检查、局部锚点、深度与预览对齐、贴面线、待补区域、光球、小地图。独立编码无引导的 H.264 原片，请求 720 × 1280 或横向互换、30 fps | ArPreflight、ArCheck、SpaceActivity、DepthSamples、SpaceGl、CameraPlanes、SpaceHud |
| 复拍和导出 | 暂停封段，同次扫描可查漏、继续和重新评估。空间报告依据画质、最后有效视野和同一 scanId 的新增记录。系统目录选择、按项导出、SHA-256 清单和回读校验 | SpaceReport、Archive、Exporter、[导出格式](docs/EXPORT.md)、[桌面校验](tools/verify_export.py) |

### 对闪烁问题最重要的现状

1. [SpaceActivity](app/src/main/java/cn/roadlens/SpaceActivity.java) 启用深度 AUTOMATIC，明确设置 `PlaneFindingMode.DISABLED`。预览已经更新相机姿态和深度。分析间隔门槛约 104 ms，理论上限约 9.6 次/秒，与显示刷新率、成片帧率不同。[DepthSamples](app/src/main/java/cn/roadlens/DepthSamples.java) 竖屏取样为 32 × 56，横屏转置，这是应用的采样格。
2. [RoomMesh](app/src/main/java/cn/roadlens/RoomMesh.java) 以 `new RoomMesh(false)` 运行。原始深度置信度和多角度点独立判断。新片段只保留临时表面引导，未写 PLY。[RoomOverview](app/src/main/java/cn/roadlens/RoomOverview.java) 将既有顶点投回当前视野并检查深度，不能用保持期间的旧深度新增记录。
3. [SweepGuide](app/src/main/java/cn/roadlens/SweepGuide.java) 在录制、画面筛选通过且完整深度时间戳更新时累积。首见为淡线，两次有效观测至少相隔 95 ms 后才有白线。取景门槛比严格画质门槛宽，弱纹理区域仍可能出白线。橙色只在查漏视图显示，至少六个连通格。退出后不能延续原空间坐标。
4. [GuidePainter](app/src/main/java/cn/roadlens/GuidePainter.java) 在原片提交编码后单独绘制。点状深度缺失最长保持约 260 ms，整帧中断最迟约 470 ms 隐藏。跟踪失效立即停绘。[AimLock](app/src/main/java/cn/roadlens/AimLock.java) 先确认连续候选再显示光球。保留「画面 · 兼容」及「只看待补」开关。

## 4. 可复核的结果

[GitHub Actions 51476851279](https://github.com/creeper-QAQ/1/actions/runs/51476851279) 的 build 成功，独立上游基线任务跳过。以下是 **0.3.5** 结果。交接时核对了该次制品、测试 XML、模拟器日志和 APK 摘要，另在本地复跑了最后两项。完整记录见[测试报告](docs/TEST_REPORT.md)。

| 范围 | 实际观察 |
| --- | --- |
| APK | `cn.roadlens.space.steady`，versionCode 8，Android 调试签名 v2 通过，86,947,876 字节。SHA-256 为 `5f70c42475b0618f4b15a7ac3dc07b847e7e2bc2d4c388a4c8056c7096cce46c` |
| JVM | 48 项通过，失败、错误、跳过均为 0。包括暂停不记分、深度孔洞、前景遮挡、补拍复评、运动稳定性等 |
| API 30 x86_64 模拟器 | 安装启动及 10 项仪器测试通过。AR 服务初检为 UNKNOWN_ERROR。安装官方 1.49 模拟器服务后单独复测 1 项通过，首次与重试均为 SUPPORTED_INSTALLED。该用例只检查服务可用性 |
| 预览和编码 | 在受控纹理和 YUV 路径检查 1260 × 2240 预览及 720 × 1280 编码。抽查解码帧 8、15 的指定像素未见引导污染。普通模拟相机两段视频约 1.60、1.48 fps，低帧率有告警。导出回读 50 个文件共 577,191 字节 |
| [MotionProbe](app/src/test/java/cn/roadlens/MotionProbe.java) | 三组各 90 次更新，每次追踪中央 1024 个三角形。三分之一格平移、带噪移动旋转、轮换深度孔洞三组的中央漏画、显隐变化、误报目标帧均为 0。移动旋转组全视野新增 1874 面。仅验证给定输入下的绘制列表 |
| [GLES 像素检查](tests/guide_pixels.py) | Mesa llvmpipe 上 2 条着色路径 × 3 个边长 × 32 个亚像素位置，共 192 次，未出现整条测试线消失。亮度仍有波动 |

**没有实测结论的项目**　Android 16 / ColorOS ARM64 真机上的冷启动、贴合与漂移、遮挡、长录稳定性和温升，摄像头、IMU 与成片 PTS 的精确配准，实地路口与立面归属、漏拍召回率和重建质量收益。历史实机反馈可用于复现，不能当作当前版通过验收。APK 与日志的 Actions 链接有保留期限，历史结果不等于一次新的构建。

## 5. 走过的弯路与遗留风险

| 现象或尝试 | 已知原因、处理与剩余风险 |
| --- | --- |
| 从归档的 OpenCamera Sensors 直接派生 | 旧工具链在新版 Ubuntu 缺少 libncurses5，切回兼容环境后原版能编译。存储迁移、旧构建链、许可和维护成本仍较高。保留验证记录，实际使用 CameraX 和平台 API。[技术审查](docs/TECHNICAL.md) |
| 服务已安装却提示更新或安装取消 | 0.3.1 引用 1.50，最低服务码 251150000。0.3.2 起用原厂 1.49，最低 250330000。应分别检查可用性、配置、相机、跟踪和深度。不要篡改最低版本或要求反复卸载服务 |
| 开始录制后黑屏、线框缩到左下角 | 切换 EGL 编码表面后未恢复预览视口可解释缩角。已恢复全屏并加 YUV 后备路径。黑屏的独立成因仍需在物理设备定位。保留编码先行、预览重绘和原片解码检查 |
| 早期按复核模型出网慢 | 形成多角度模型需要更多证据，长时间等模型会延迟现场反馈。沿用分开的临时引导、严格观测与干净原片。旧模型读档和可选桌面工具仍需保留 |
| 白网和彩色三角形反复亮灭 | 0.3.4 把历史面能否显示绑定到当前采样格质心归属，小幅移动会换面并重播颜色。0.3.5 分离显隐与统计并去掉彩色填充。当前仍受深度噪声、斜视、反光、遮挡、锚点漂移和有限缓存影响。不得宣称真机问题已消失 |

## 6. 接下来做什么，怎样验收

以下是相对 0.3.5 的验收目标。第 1–4 项已有实现和受控回归，详见第 9 节。优先做第 5–6 项实机对照。避免只加密三角形、延长残影或重开彩色闪烁。

1. **先固定测量方法。** 区分从进取景到首次跟踪、首次有效深度、首条淡线、首次白线的耗时。复用 `space.json` 的 trackingBreaks、depthMisses、trackedSamples 和 `depth.csv`。新增指标只记本地诊断，记录分析耗时和实际视频帧率。预览和暂停时不累计。
2. **在预览阶段识别平面。** 尝试 ARCore 水平及垂直检测。把有效平面的有限多边形转换到当前锚点坐标，给墙、地面、桌面稳定的局部网格原点与轴向。覆盖边界扩大、平面中心变化、父子平面合并和跟踪中断要有测试。用当前可见性及深度约束显示，无可靠匹配时保留局部深度路径。整墙外推不得计入取景证据。
3. **只给新增边缘一次过渡。** 按已确认的空间区域维护首次出现时间，颜色沿相邻新增区短暂推进，已扫区域保持细白网。离开再回看、切换查漏、抖动、深度短缺和父平面接管都不应让同一块反复闪彩。动画只参与预览，不写入原片、质量或补拍统计。
4. **受控验收。** 保持现有 JVM、模拟器、运动和像素测试通过。新增斜墙、墙地交界、平面合并、纯转动、间歇缺深度、书本遮挡和暂停恢复用例。固定表面在相同投影下不能换网，已确认区域重复显色次数应为 0。没有新证据时计数不增长，近景遮挡处不透出墙线。
5. **现场验收。** 按[现场清单](docs/FIELD_TEST.md)在相同设备、墙角和光照下对照 0.3.5。先静止，再横移约 3 cm、前后移、遮挡、转开再回看。用独立屏幕录制核对贴合，用原片核对画面与无叠加。记录首次出网耗时、闪灭次数、固定参照物处的偏差和跟踪丢失。无法连接真机就明确列为未测。
6. **闭环与发布。** 故意遗漏一块，暂停查漏并继续补拍。新增合格证据才能让目标消退，已拍区域保持。另做 30–100 米往返道路对照，检查左右不翻转、低可信定位不误判、虚拟墙和补拍路线重算。原始性能目标包括连续录制 15 分钟和常规提示约 2 秒内更新，仍待实测。交付可安装 APK、对应源码、测试报告和已知问题，注明实际设备、提交及文件校验值。

## 7. 工作树、保留文件与环境

- **未提交状态**　原先滞留工作区的 12 个修改文件和 4 个新文件已全部提交到独立开发分支，范围见第 8 节。本次核对未发现其他待恢复的工程改动。`main` 的应用源码仍是 0.3.5，开发分支未合并。不要用旧缓存或压缩包覆盖任一分支。
- 保留 `app/src/main`、`app/src/test`、`app/src/androidTest`、`tests/`、`tools/`、`docs/`、`ci/`、`.github/workflows/`、Gradle 配置、Wrapper 脚本和 JAR、许可证与第三方声明。保留旧数据读取、原片、稳定 ID 及 [导出契约](docs/EXPORT.md)。安装包、源代码归档和历史测试制品留在各自的发布位置，勿提交二进制构建输出。
- 仓库公开。仅提交应用源码、必要构建配置、测试和说明。不要上传对话、原始需求附件、现场影像、坐标、传感器日志、项目备份、个人目录、签名文件、访问令牌或其他凭证。测试夹具和真实项目分开。调试签名可能跨构建变化，先保留原版及已导出资料，不要要求卸载有项目的版本。
- 使用 JDK 17、Gradle Wrapper 8.9、AGP 8.7.3、Android SDK 35，minSdk 26，targetSdk 35，arm64-v8a 与 x86_64。CameraX 1.4.2、OpenCV 4.12.0、ARCore 1.49.0。详见[依赖清单](docs/DEPENDENCIES.md)。普通录制无需 AR 服务，深度模式还需运行时支持 Depth。
- 本轮交接环境只有可运行独立 Java 测试的 OpenJDK 21 和软件 GLES，无完整 Android SDK 或已连接的物理手机。Android 构建证据来自已获准的 GitHub Actions。桌面工具可选，依赖见 [requirements.txt](tools/requirements.txt)。

```bash
./gradlew --no-daemon :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
python3 tests/guide_pixels.py
```

Windows 使用 `gradlew.bat`。第二条命令需要 Linux Mesa、cffi、NumPy。APK 默认输出在 `app/build/outputs/apk/debug/app-debug.apk`。有测试设备时可执行 `./gradlew :app:connectedDebugAndroidTest`。仓库的 [Android 工作流](.github/workflows/android.yml) 用 [build.sh](ci/build.sh) 和 [device.sh](ci/device.sh) 在一次性 API 30 模拟器上检查安装、录像、签名及导出。仅更新文档不会触发 Android 构建。发新版时同步检查工作流、两个脚本中的制品名、包标识、清单、界面显示和测试命令。

操作补充见 [README](README.md)、[空间取景](docs/SPACE.md)、[路网与参考图](docs/STUDIO.md)。

<a id="wip036"></a>

## 8. 实验快照与失败记录（历史）

**已找到并保存此前不确定能否恢复的未提交代码。** [ce17cf6](https://github.com/creeper-QAQ/1/commit/ce17cf683811e1439b2d4baa46263e4f8a345dac) 首次建立交接文档并更正模拟器诊断结果。[c187bd4](https://github.com/creeper-QAQ/1/commit/c187bd4765811b037685bd82e6c35ec94f6ffc09) 记录了当时尚未核实的工作区状态。随后已从这个基点分出 `work/plane-guide-036`，保存代码快照 [49a084a7339149adaeae8892cf7be0b211d9e8f0](https://github.com/creeper-QAQ/1/commit/49a084a7339149adaeae8892cf7be0b211d9e8f0)。[查看 16 个文件的改动](https://github.com/creeper-QAQ/1/compare/c187bd4765811b037685bd82e6c35ec94f6ffc09...49a084a7339149adaeae8892cf7be0b211d9e8f0)。本次只保存进度和交接，不合并或发布实验版。

在干净的克隆目录中继续开发时使用下列命令。如果只用 GitHub 连接器，先读取分支当前 SHA，再按该 SHA 逐个读取文件。只看默认分支会漏掉实验代码。

```bash
git fetch origin main work/plane-guide-036
git switch work/plane-guide-036
git status --short --branch
git log -4 --oneline
git diff --stat origin/main...HEAD
./gradlew :app:testDebugUnitTest --tests cn.roadlens.SurfaceGridTest
```

- [PlaneFeed.java](https://github.com/creeper-QAQ/1/blob/49a084a7339149adaeae8892cf7be0b211d9e8f0/app/src/main/java/cn/roadlens/PlaneFeed.java) 与 [SurfaceGrid.java](https://github.com/creeper-QAQ/1/blob/49a084a7339149adaeae8892cf7be0b211d9e8f0/app/src/main/java/cn/roadlens/SurfaceGrid.java) 读取已跟踪的有限平面，尝试在锚点下保留网格坐标，按深度和多边形筛选。RoomMesh、RoomOverview 增加仅供显示的坐标与遮挡判断。原始深度和观测质量分开保留。
- [Frontier.java](https://github.com/creeper-QAQ/1/blob/49a084a7339149adaeae8892cf7be0b211d9e8f0/app/src/main/java/cn/roadlens/Frontier.java)、SweepGuide、GuidePainter 尝试给连续新增区安排一次彩边。SpaceActivity 尝试开启水平与垂直检测、预览浅蓝网、彩边开关、动态分析间隔和本地耗时诊断。另有界面版本、清单、构建和 CI 文件改动，实验包标识为 `cn.roadlens.space.plane`，版本码 9。
- **快照 49a084a 当时的验证情况**　工作区曾以 OpenJDK 21 临时断言程序执行 [SurfaceGridTest.java](https://github.com/creeper-QAQ/1/blob/49a084a7339149adaeae8892cf7be0b211d9e8f0/app/src/test/java/cn/roadlens/SurfaceGridTest.java) 的 8 个方法，4 通过、4 失败。预览不记分、墙地分离及上限、孤立格不闪彩、模拟斜墙与纯旋转通过。这是独立 Java 检查，未运行完整 Gradle 或 Android 套件。旧的线条像素检查通过，未覆盖新彩边及真实平面渲染。第 4 节的发布测试数字仅属 0.3.5。

| 失败方法 | 快照行号 | 当次断言的期望与实际 |
| --- | ---: | --- |
| planeRecenteringAndParentMergeRetainAnchor | 44 | 3410 / 2963 |
| aLatePlaneDoesNotReplayTheReveal | 57 | 3410 / 2963 |
| silhouetteClippingHolesAndBookOcclusion | 82 | 3410 / 2936，同一行有两个断言，需分开定位 |
| oneShotWaveAcrossNewNeighbourhoodAndNotNoise | 110 | 3410 / 2963 |

上述四项已在第 9 节的提交中修正，保留此表供回溯。

<a id="current036"></a>

## 9. 0.3.6 试拍版已构建，待真机对照

2026-12-24 从开发分支 `efe8134` 接续。Android 源码提交 [0999aa8f4d35ebe987e2f02a9a23e84c98b8f153](https://github.com/creeper-QAQ/1/commit/0999aa8f4d35ebe987e2f02a9a23e84c98b8f153)。后续文档和桌面像素测试未改变该 APK 的应用代码。工程与测试修改已提交到开发分支，无需从旧对话找回文件。未合并应用到 main。开发分支和 main 的 Android 路径推送均会触发构建，纯文档提交不触发。

[试拍 APK](https://github.com/creeper-QAQ/1/actions/runs/51578330908/artifacts/17764843184) · [构建、签名与日志](https://github.com/creeper-QAQ/1/actions/runs/51578330908) · [试拍版测试报告](https://github.com/creeper-QAQ/1/blob/work/plane-guide-036/docs/TEST_REPORT.md) · [试拍版已知问题](https://github.com/creeper-QAQ/1/blob/work/plane-guide-036/docs/KNOWN_ISSUES.md) · [现场清单](https://github.com/creeper-QAQ/1/blob/work/plane-guide-036/docs/FIELD_TEST.md)

- 包标识 `cn.roadlens.space.plane`，版本码 9，调试签名 v2。86,947,884 字节，SHA-256 为 `f8cf78f2a43efca1ca59eddd01bf30e61fdf8ac4ae86b278c1aa568b20e30de4`。请保留 0.3.5 和原资料。两个包数据分开。
- 复现结果为 3410 个可见面中，有 447 格受噪声影响切换了对角线。每格两个质心落在同一旧边，漏记 447 面。遮挡用例恢复时的 2936 是彩边调度数，实际可见 3410。修正后同一固定视野第二帧确认 3410，未放宽原断言。旧版模型保存路径未改。
- 平面网格仅在有限轮廓内匹配深度。预览浅蓝，录制首次有效采样淡线，重复取景白线。Frontier 给连续新增区安排一次沿线过渡。查漏与关闭彩边会抑制旧过渡。跟踪中断清除深度保持和未确认的首次记录，已确认区域需再次通过深度检查才能显示。新增「原片与记录 → 查看引导诊断 → 复制摘要」，仅复制计时、计数和成片帧率。导出字段见[说明](https://github.com/creeper-QAQ/1/blob/work/plane-guide-036/docs/EXPORT.md)。
- 已核对 GitHub Actions 的 APK、校验值、测试 XML 和模拟器日志。59 项 JVM、10 项 API 30 x86_64 仪器测试通过。首次检查 AR 服务为 UNKNOWN_ERROR，安装官方 1.49 模拟器服务后单独复测 1 项通过，仅验证服务识别。两条渲染路径均通过贴面线和彩边读回，原片抽查帧 8、15 指定位置未见叠加。普通模拟相机帧率约 1.58 和 1.87 fps，有告警。导出读回 48 个文件。软件 GLES2 的 384 次位移检查未出现整条测试线消失，亮度仍有变化。
- **下一步**　尚无物理手机证据。按第 8 节的分支命令先取最新代码。在相同墙角和照明下比较两版，观察静止、3 厘米侧移、书本遮挡、转开再回看、查漏切换和续拍。检查已有区域不重播彩边、无效帧不记分、原片无叠加。用诊断摘要分别记录打开取景到跟踪、深度、贴面数据就绪的耗时，以及本段开录到新增淡线、白线的耗时。不能把两组时间直接相减。应用内复制操作、ARM64 实际速度、长录温升、道路往返与补拍闭环仍待现场验证。优先根据现象和记录定位，避免仅凭模拟器结果宣称真机已消除闪烁。
