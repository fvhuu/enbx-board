# 云璃白板（enbx-board）

希沃课件兼容的安卓白板：**原创实现**，不含希沃的代码、皮肤或资源。
在安卓手机/平板上离线备课、授课，并与桌面希沃白板通过 `.enbx` 文件互通。

> 说明：这是功能兼容的 clean-room 实现，不是希沃白板 5 本体的移植。
> 希沃的云课件账号、资源库、学科工具在线资源等专有服务不在本应用内；
> 本地备课授课与 .enbx 互通是本项目的范围。姊妹项目：
> [seewo-enbx-builder](https://github.com/fvhuu/seewo-enbx-builder)（离线生成 .enbx）、
> [seewo-mcp-tools](https://github.com/fvhuu/seewo-mcp-tools)（MCP 操控桌面希沃）。

## 功能（v0.2.0）

- **UI**：深蓝顶栏（授课/导入/导出/MCP）、圆角工具按钮、画布投影，横屏适配
- **希沃 MCP 接入**：内置 MCP 客户端（Streamable HTTP / JSON-RPC），局域网连接
  桌面希沃白板 5 的内置 MCP Server：工具列表、查找 Shell、远程翻页、
  同步云课件、查看桌面当前页截图、当前课件信息。
  注意希沃 MCP 默认只监听电脑本机 `127.0.0.1` 且无鉴权，手机直连会失败。
  推荐在电脑上运行姊妹项目 [seewo-mcp-tools](https://github.com/fvhuu/seewo-mcp-tools)
  的 `bridge.py`（带随机令牌的局域网桥接，见其
  [docs/lan-bridge.md](https://github.com/fvhuu/seewo-mcp-tools/blob/main/docs/lan-bridge.md)），
  把它打印的那一行地址填进本应用即可；因此本版新增 INTERNET 权限（仅用于该连接）

- 多页课件：新建/复制/删除页，页眉、背景色、教师备注，本地自动保存
- 画笔（颜色/粗细）、橡皮、选择移动、元素编辑/缩放/置顶/删除、撤销重做
- 组件：文本、形状、图片、表格、思维导图、函数图像（多表达式）、
  汉字卡、拼音卡、单词卡、四线三格
- 课堂活动：趣味选择、判断对错、知识配对、超级分类；授课模式点击作答判分
- 授课模式：全屏翻页，隐藏编辑工具栏
- `.enbx` 导入：解析桌面希沃导出的课件页与元素（文本/形状/图片/表格/
  思维导图/函数图像/语英卡/活动）并渲染
- `.enbx` 导出：写出标准包结构（Board/Document/Reference/Slides/Resources），
  桌面希沃可打开；复杂组件数据以文本形式保留，完整组件 XML 由桌面端
  seewo-enbx-builder 生成
- 无账号无广告；除可选的 MCP 局域网连接外完全离线；Android 6.0+，横屏优化

## 已知限制

- 导入的课堂活动皮肤不还原（专有资源），以活动卡形式呈现题目与作答。
- 笔迹导出为占位形状（点位不写入 .enbx）；本地保存完整保留。
- 古诗词、在线资源、云同步不在范围内。

## 构建

手工打包（无 Gradle）：需要 JDK + Android build-tools，见 `build.sh`
（`ANDROID_TOOLS` 指向含 `jdk/` 与 `android-sdk/` 的目录）。

```bash
./build.sh   # 产物 out/enbx-board.apk
```

## 许可

MIT。非官方项目，与希沃（Seewo）无关；商标归其权利人所有。
