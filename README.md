# ReFocus 2.4.1（MIUIx 风格 · Release）

按 `ReFocus-MIUIx-UI.html`（浅色）/ `ReFocus-MIUIx-UI-Dark.html`（深色）界面稿重建的 Android 应用：通过 Root 或 Shizuku 冻结应用，控制单次使用时长，支持手动冻结、冻结计划、三档提前解冻门槛；首页与通知栏下拉均可实时看到解冻倒计时。

## 产物与工程

| 文件 / 目录 | 说明 |
| --- | --- |
| `ReFocus-v2.4.1-release.apk` | 可直接安装的 release APK（R8 混淆 + 资源压缩，约 1 MB，v2 签名） |
| `ReFocus-产品与技术设计方案.md` | 产品与技术设计文档（v0.7） |
| `ReFocus-MIUIx-UI.html` / `ReFocus-MIUIx-UI-Dark.html` | 界面稿（可切换主题，含倒计时演示） |
| `app/src/main/java/com/refocus/app/` | 应用源码 |
| `app/src/main/res/` | 矢量图标（由界面稿 SVG 生成）、通知布局、主题与无障碍配置 |

### 源码结构

- `data/`：`Models`、`GuardStore`（SQLite，13 张表）、`SettingsStore`
- `core/`：
  - `GuardEngine`：单写者串行队列（Mutex），负责会话、租约、周期、计划发生、锁定期、紧急解冻、备份恢复与通知/浮窗调度
  - `FreezeBackend`：Root / Shizuku 双后端，使用系统 `pm suspend` / `pm unsuspend` 冻结与解冻（桌面图标保留、仅变灰无法打开，不隐藏应用），执行后用 `dumpsys package` 校验 `suspended` 状态
  - `AlarmScheduler` + `EventReceiver` / `BootReceiver` / `ActionReceiver`：闹钟事件、开机对账、通知动作
  - `OverlayController`：经典 View 实现的系统浮层（底部卡片时长选择、已冻结拦截遮罩）
  - `NotificationHelper`：全部通知均为自定义 RemoteViews 卡片（与应用同款圆角、配色与图标）：冻结倒计时（展开显示逐应用 Chronometer 倒计时与进度）、最后一分钟提醒、延迟解冻申请、结果/告警
  - `RefocusAccessibilityService`（前台应用识别与回桌面）
- `ui/`：`Theme`（浅/深色令牌与界面稿一致）、`Components`、`HomeScreen`、`AppsScreen`、`PlansScreen` + `PlanEditScreen`、`StatsScreen` + `RecordsScreen`、`SettingsScreen` + `PresetsScreen`、`AppPickerScreen`、`OnboardingScreen`、`Dialogs`、`AppRoot`

### 与界面稿对应的页面

01 首页守护（含解冻倒计时 / 活跃使用会话 / 紧急解冻行） · 02 通知栏下拉（冻结时显示倒计时通知，展开显示全部倒计时；无常驻“守护中”通知） · 03/04 应用（受管应用 / 手动冻结：名单芯片 + 已选应用卡片 + 二级选择页） · 05 计划（含锁定只读态） · 06 统计 · 07 设置 · 08 打开受管应用底部卡片。
因功能需要新增：引导页、计划编辑、应用选择、明细记录、时长预设管理、权限检查弹窗、紧急解冻/延迟申请确认对话框——均复用同一套颜色令牌、圆角与控件样式。

## 构建

工具链（已安装在工作区外，可直接复用）：

- JDK 17：`/home/chenpeng/AndroidDev/jdk-17`
- Gradle 8.7：`/home/chenpeng/AndroidDev/gradle-8.7`
- Android SDK：`/home/chenpeng/Android/Sdk`（platform 34、build-tools 34.0.0、platform-tools）

```bash
cd "/media/chenpeng/文件/Android/ReFocus"
export JAVA_HOME=/home/chenpeng/AndroidDev/jdk-17
export ANDROID_HOME=/home/chenpeng/Android/Sdk
export PATH=$JAVA_HOME/bin:$PATH
/home/chenpeng/AndroidDev/gradle-8.7/bin/gradle --no-daemon assembleRelease
# 或使用仓库自带的 Gradle Wrapper（需已配置好 JDK 17 与 ANDROID_HOME）
./gradlew assembleRelease
```

首次使用需在根目录创建 `local.properties`：`sdk.dir=/home/chenpeng/Android/Sdk`（已存在时可忽略）。

**Release 构建说明**：

- 已开启 R8 混淆与资源压缩（`isMinifyEnabled = true`、`isShrinkResources = true`），移除了 AndroidX 非中文语言资源与无用资源/依赖；
- 签名使用工程根目录的 `refocus-release.jks`，密码配置在 `keystore.properties`（均已加入 `.gitignore`，**不随仓库上传**；如自行构建 release，请自备 keystore 并按同样格式创建 `keystore.properties`，后续升级必须使用同一签名）；
- 构建产物：`app/build/outputs/apk/release/app-release.apk`，混淆映射：`app/build/outputs/mapping/release/mapping.txt`（排查崩溃时用）；
- 已删除单元测试目录与测试依赖，源码不再包含测试代码。

## 安装与首次配置

```bash
/home/chenpeng/Android/Sdk/platform-tools/adb install -r ReFocus-v2.4.1-release.apk
```

首次打开进入引导页，按顺序完成：

1. **冻结后端**：Root 授权（Magisk/KernelSU 弹窗允许）或启动 Shizuku 并点“授权 Shizuku”
2. **通知权限**（Android 13+ 弹系统授权框）
3. **无障碍服务**：系统设置 → 无障碍 → 已下载的应用 → ReFocus（Android 13+ 侧载若开关置灰：应用信息 → 右上角菜单 → 允许受限设置）
4. **悬浮窗权限**（时长选择卡片与冻结拦截遮罩必需）
5. **精确闹钟**（Android 12+ 需手动允许“闹钟和提醒”）
6. **电池优化白名单**（建议）

## 真机测试清单

- [ ] 引导页完成后首页状态卡显示“守护正常”（Root/Shizuku、无障碍、悬浮窗、通知四项绿色）
- [ ] 首页右上角设置按钮 → 设置页切换外观（跟随系统/浅色/深色），全应用配色与首页倒计时卡片一致
- [ ] 应用 → 受管应用：添加“微信/抖音”等，打开受管应用弹出底部时长卡片；单击切换时长、长按（约 0.65 秒）弹出修改/删除；不再有“默认”标记，下次打开自动选中上次选择的时长；每组至少保留一个时长
- [ ] 应用 → 受管应用 / 手动冻结：时长选项单击只切换、不弹菜单；长按再弹修改/删除；手动冻结下次进入仍选中上次选择的冻结时长；点击过的冻结名单也会记住并在下次进入时自动套用
- [ ] 选择 1 分钟 → 开始使用：首页出现使用中倒计时，同时通知栏出现“使用中”常驻倒计时通知（折叠显示剩余时间，展开显示大倒计时、进度条与“立即冻结”）；剩 60 秒时正常弹出最后一分钟提醒通知；到点应用被冻结后使用中通知自动消失并换成冻结倒计时
- [ ] 首页出现“最近解冻”大倒计时与冻结列表进度条；通知栏出现冻结倒计时卡片，下拉展开可见逐应用图标、Chronometer 倒计时与进度条；全部解冻后该通知自动消失
- [ ] 崩溃/重启 App 后无常驻“守护中”通知
- [ ] 冻结期间首页“紧急解冻”按默认随时解冻：确认后立即解除全部冻结
- [ ] 设置 → 提前解冻限制切换为延迟解冻（1 分钟）：首页“申请提前解冻”→ 等待倒计时 → 就绪后“立即解冻”需再次确认；等待中取消后重新申请重新计时
- [ ] 设置 → 不允许提前解冻：首页无可用解冻按钮，引擎拒绝绕过调用
- [ ] 应用 → 手动冻结：点“选择应用”进入二级页面勾选（已选应用默认置顶），返回后卡片显示已选应用；冻结时长 → 立即冻结；再次冻结已冻结应用给出“已在冻结中”提示
- [ ] 手动冻结：点“＋ 新建名单” → 二级页面选择 → 输入名称保存；点击名单套用；长按名单可选“编辑名单 / 重命名 / 删除”
- [ ] 计划编辑：选择应用进入二级页面，勾选后已选应用自动上移置顶；应用名单保存正确
- [ ] 计划：新建每周计划（跨午夜/多选星期/独立名单）；开始前 1 分钟进入预告并锁定计划与设置（预告期锁定开启时）；开始后名单应用冻结；到点结束后解冻；锁定期间计划页只读、开关与编辑置灰
- [ ] 关闭“预告期锁定”后，可在预告阶段取消/编辑计划
- [ ] 计划运行中触发紧急解冻：当前计划发生被中止（本时段不再回冻），未来计划照常
- [ ] 重启手机后：Root 模式下已冻结应用保持，闹钟重建，进行中的计划/会话按对账规则恢复或跳过
- [ ] 统计：今日/近 7 天/近 30 天/自定义区间；指标、柱状图、排行、明细筛选、CSV 导出、JSON 备份/恢复
- [ ] 清空数据：二次确认后回到引导页；锁定期内导入/清空被拒绝
- [ ] 无 INTERNET 权限（`aapt2 dump badging` 确认）

## 已知边界与说明

- 已在本机真机侧载验证过主要界面与通知；如遇闪退或 Root/Shizuku 命令兼容问题，请抓取日志：`adb logcat -s ReFocus AndroidRuntime Shizuku`（release 包已保留行号，可配合 `mapping.txt` 还原堆栈）。
- 不设常驻前台服务与常驻通知：仅在有冻结任务/提醒/延迟申请时显示对应通知。后台到点触发依赖精确闹钟与电池优化白名单；若进程被系统清理，闹钟仍会唤醒处理，部分厂商系统建议在电池设置中允许自启动/无限制。
- Android 14 起系统允许用户划掉 `ongoing` 的冻结倒计时通知；划掉后将在下一次冻结状态变化时重新出现；最后一分钟提醒与延迟解冻通知不受影响。
- 最后一分钟只发通知，不再实现系统悬浮倒计时胶囊。
- 折叠态通知卡片采用双行内容与最小高度 56dp（接近系统普通通知），避免 MIUI 的大圆角把矮卡片压成胶囊状。
- 时长预设不再设置默认项：使用时长与冻结时长分别记住最近一次选择（保存于 SharedPreferences），点击为切换、长按（650ms）为编辑/删除，每组至少保留一个时长。
- 冻结采用系统 `pm suspend`（Android 8+）：应用仍留在桌面，图标变灰且无法打开，不会像 `pm disable-user` 那样从桌面消失；解冻用 `pm unsuspend`。若其他应用已 suspend 该应用，ReFocus 不接管也不代为解冻。
- 应用不申请网络权限，全部数据保存在本机 SQLite / SharedPreferences。
