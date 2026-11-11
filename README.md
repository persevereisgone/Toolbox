# Toolbox

Toolbox 是一款 Android 多功能工具应用，把计时、闹钟、待办、菜谱和物品统计集中在一个应用中，并提供对应的桌面小组件。

![Android](https://img.shields.io/badge/Android-API%2030%2B-blue) ![Java](https://img.shields.io/badge/语言-Java%208-orange) ![Version](https://img.shields.io/badge/当前源码版本-1.4.1-brightgreen)

## 导航

应用使用底部导航，在“主页”和“我的”之间切换。主页提供功能搜索、常用功能置顶、全部功能列表和更新日志入口；“我的”页面显示个人资料、应用版本，并可进入设置。

## 正式功能

| 功能 | 当前支持 |
|---|---|
| 计时器 | 使用快捷时长或自定义时长启动倒计时；到时可返回桌面，并可选择自动锁屏。倒计时可通过悬浮窗查看和取消。 |
| 闹钟 | 设置指定时刻提醒或倒计时提醒；到时响铃并震动，也可延后五分钟再提醒。 |
| 待办 | 新增、完成和筛选待办；支持滑动删除、清除已完成，以及撤销误删。 |
| 菜谱 | 创建和编辑菜谱、管理分类、搜索和收藏；支持相册选图或拍照、裁剪封面、安排今日菜单、整理采购清单，并支持 CSV/ZIP 导入导出。 |
| 物品统计 | 使用多个统计组记录物品和数量；支持搜索、排序、调整数量、批量操作及 CSV 导入导出。 |
| 更新日志 | 查看当前版本和历史版本的更新内容；主页会提示尚未查看的新日志。 |

## 测试区

录音机、转盘抽奖和定时录屏目前属于测试功能，不在主页默认功能列表中。快速连续点击主页顶部的 `TOOLBOX` 标记五次，可显示或隐藏测试区。

## 桌面小组件

提供定时返回、闹钟、闹钟倒计时、待办清单和今日菜谱小组件。闹钟与倒计时组件包含标准和紧凑样式。

## 个人资料与设置

设置页现在只保留外观、启动页和清除缓存；账号、同步、更新日志和版本信息分别放在账号中心与“我的”页。

## 账号与云同步

“我的”页的账号卡片会打开独立账号页，不再使用旧登录弹窗：

- 登录、注册、服务器地址设置；
- 首次登录或切换账号时选择数据策略：合并本机数据，或只使用云端数据；“只使用云端”会先备份本机数据，首次同步失败时自动恢复，避免断网丢数据；
- 账号中心可编辑资料、修改密码、查看登录设备、调整同步策略、退出和注销；
- 登录后同步待办、统计组、菜谱（含封面）、收藏和次数；闹钟仍只保存在本地；
- 本地新增、编辑、完成、删除会推送；删除使用墓碑；前台每 5 分钟节流同步，后台由 JobScheduler 每 6 小时同步，网络恢复时自动补同步；
- 账号中心的同步状态会显示上次成功、待上传数量和最近失败原因，可手动重试；
- access/refresh token 使用 Android Keystore 加密保存；退出当前设备会撤销服务端 refresh token；退出所有设备会撤销全部会话；
- 注销会立即停用账号并撤销全部 token，当前版本不支持撤销注销；
- 更新日志从服务端公开接口拉取并缓存；断网时显示上次缓存或内置记录；首页红点会在有更新内容时出现；
- “我的”页提供“检查更新”入口，可主动检查并在应用内下载安装；App 每 30 分钟最多自动检查一次服务端版本，`JobScheduler` 每小时在后台检查一次，发现新版本会发通知；
- 普通更新可稍后处理，强制更新不可取消；点击更新后直接在 App 内下载 APK，校验包名与版本号后打开系统安装器，不再跳转浏览器下载；
- Android 要求首次允许“安装未知应用”，系统安装确认页仍需用户点一次；普通应用无法静默安装。

默认 API 地址为 `https://muyuns.top/toolbox/api/v1`；也可在构建时覆盖：

```powershell
.\gradlew.bat :app:assembleDebug -PTOOLBOX_API_BASE_URL=https://muyuns.top/toolbox/api/v1
```

服务端与协议见 `D:\项目\ToolBox\服务器\docs\ANDROID_INTEGRATION.md`。

## 权限说明

网络权限用于账号登录和云同步。其余权限按功能使用：闹钟可能需要精准闹钟和通知权限；悬浮倒计时需要悬浮窗权限；自动锁屏需要设备管理员授权；拍照和录音分别需要相机、麦克风权限；录屏由 Android 系统授权。导入导出通过系统文件选择器选择文件。

## 技术信息

| 项目 | 配置 |
|---|---|
| 当前源码版本 | 1.4.1（`versionCode` 125） |
| 最低 Android 版本 | Android 11（API 30） |
| 目标 Android 版本 | Android 16（API 36）；Android 17 尚未验证 |
| `compileSdk` / `targetSdk` | 36 / 36 |
| 语言 | Java 8 |
| 构建工具 | Gradle Wrapper 8.13、Android Gradle Plugin 8.11.1 |
| 主要组件 | AndroidX Fragments、Navigation、Material Components、RecyclerView、Gson、Android Image Cropper |

界面使用 Android Views 与 XML 布局。功能页面由 Fragment 导航承载，具体功能逻辑按模块组织；计时、闹钟和小组件使用 Android 系统服务与组件。

## 项目结构

```text
app/src/main/java/Yu/code/toolbox/
├── MainActivity.java
├── ui/home/                 # 主页、常用功能和测试区
├── ui/slideshow/            # “我的”页面
├── ui/settings/             # 个人资料、设置和云端账号
├── ui/function/             # 功能导航、菜谱和待办
├── sync/                    # 账号、云同步 API 与待办同步引擎
└── function/
    ├── alarm/               # 闹钟及闹钟小组件
    ├── time/                # 计时器、悬浮倒计时及组件
    ├── statistics/          # 物品统计
    ├── lottery/             # 测试区转盘抽奖
    ├── recorder_photo/      # 测试区录屏
    └── changelog/           # 更新日志
```

## 构建与测试

在 Android Studio 中打开项目并同步 Gradle 后，可使用 Gradle Wrapper 构建 Debug APK：

```powershell
.\gradlew.bat :app:assembleDebug
```

macOS / Linux:

```bash
./gradlew :app:assembleDebug
```

运行 JVM 单元测试：

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

连接 Android 设备或模拟器后运行仪器测试：

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest
```

详细版本记录见应用内的“更新日志”页面。
