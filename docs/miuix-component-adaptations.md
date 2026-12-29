# 组件职责与适配入口

组件开关以 [ComponentKeys.kt](../app/src/main/java/com/ciallo/hyperbackground/appearance/ComponentKeys.kt) 为准。下表列出通用职责，目录相对 [hook](../app/src/main/java/com/ciallo/hyperbackground/hook/)。具体应用的私有组件、布局例外和写入时机统一在 [targets](../app/src/main/java/com/ciallo/hyperbackground/hook/targets/) 处理。

| 组件 | 配置键 | 通用职责 | 源码目录 |
| --- | --- | --- | --- |
| 分组卡片 | `GROUP_CARD` | 识别列表装饰器绘制的分组，按组处理背景、边界和裁剪 | `materials/card` |
| 独立卡片 | `STANDALONE_CARD` | 检查自有填充、圆角、尺寸和外层归属，跳过内容图和已接管的子项 | `materials/card` |
| 弹窗 | `POPUP` | 识别弹出菜单、下拉选择等弹层，保留内部选项和点击反馈 | `materials/popup`、`materials/dialog` |
| 底部弹窗 | `BOTTOM_SHEET` | 识别面板边界，协调底板、顶部区域和滚动状态 | `materials/dialog` |
| 搜索框 | `SEARCH` | 识别搜索材质容器，处理搜索进入与退出 | `materials/search` |
| 操作按钮底栏 | `FLOATING_BAR` | 处理处于悬浮状态的操作菜单 | `materials/bar` |
| 悬浮底栏 | `FLOATING_NAV_BAR` | 处理切换页面的悬浮导航容器 | `materials/bar` |
| 顶栏按钮 | `TOP_BAR_BUTTON` | 处理顶栏操作按钮背景，保留图标和交互 | `materials/topbar` |
| 全局壁纸 | `GLOBAL_WALLPAPER` | 判断页面范围，挂载背景媒体并管理会话 | `background`、`background/layer` |
| 布局清理 | `LAYOUT_CLEANUP` | 按作用域清理遮挡壁纸的页面底色，默认关闭 | `background/layer` |

## 接管顺序

1. 先核对应用及组件开关。材质由 `DynamicMaterialPalette.enabledFor` 判断，全局背景与清理由 `GlobalWallpaperPolicy.kt` 判断。
2. 确认实际绘制者和已有归属。嵌在面板、分组或专项容器中的子项不能重复接管同一层。
3. 通用路由只依赖可复用的结构与行为。需要应用私有知识时，在对应的 `targets` 目录完成匹配，再调用共享渲染能力。
4. 组件状态变化时更新已有材质。禁用、解绑或复用时清除模块状态，恢复原生表面。

具体实现约束见 [适配开发规范](development-guidelines.md)。
