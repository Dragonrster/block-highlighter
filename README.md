# Block Highlighter

一个用于高亮指定方块或坐标的 Fabric 模组，方块被埋起来也能穿墙看到。

A Fabric mod to highlight specific block types or coordinates through walls, even when buried.

## 支持版本 / Supported Versions

Fabric `1.16.5` – `26.4.1`（需安装 Fabric API；可选装 Mod Menu）：

- `26.4.1`, `26.3`, `26.2`, `26.1.2`
- `1.21.11`, `1.21.10`, `1.21.8`, `1.21.5`, `1.21.4`, `1.21.1`
- `1.20.6`, `1.20.4`, `1.20.1`
- `1.19.4`, `1.19.2`
- `1.18.2`, `1.17.1`, `1.16.5`

所有版本打包文件可在 [Releases](https://github.com/Dragonrster/block-highlighter/releases) 下载。

## 功能

- **方块种类高亮**：按方块 ID 或准星对准的方块扫描周围同类方块，穿墙显示。
- **坐标标记**：固定标记某个具体坐标，支持按维度保存。
- **多种效果**：呼吸框、线框、定位框、信标、雷达、晶核；支持固定色、彩虹、距离热力、闪烁，以及标记点信标、追踪射线、距离标签等开关。
- **配置菜单**：兼容 Mod Menu，也可在游戏内按 `O` 或输入 `/bh gui` 打开；添加方块种类支持实时补全。
- **客户端与服务端兼容**：
  - 仅客户端安装：单人或原版服务器可直接正常使用。
  - 客户端与服务端同时安装：支持全服共享标记、管理员通过 `/bhs` 下发标记/方块规则、发放标记杖，以及设置扫描权限。
  - （注：仅服务端安装时，未装模组的原版客户端看不到穿墙高亮。）

## 快捷键

| 按键 | 说明 |
| :--- | :--- |
| `O` | 打开设置菜单 |
| `I` | 切换高亮样式 |
| `H` | 开关高亮显示 |
| `G` | 标记/取消标记准星方块（`Shift + G` 在已装模组的服务器上共享） |
| `J` | 添加/移除准星方块种类高亮 |
| `K` | 开关追踪射线 |
| `U` | 开关距离与名称标签 |

## 命令

### 客户端 (`/bh`)
- `/bh gui` — 打开设置菜单
- `/bh toggle` — 开关高亮
- `/bh block add <方块ID> [颜色]` / `look` / `remove` / `list` / `clear`
- `/bh pin look [颜色] [备注]` / `add <x> <y> <z> [颜色] [备注]` / `remove` / `nearest` / `list` / `clear`
- `/bh share look [颜色] [备注]` — 与服务器同步标记
- `/bh style ...` — 调整样式、颜色模式、半径等参数

### 服务端 (`/bhs`)
- `/bhs status` — 查看状态与策略
- `/bhs wand [颜色] [玩家]` — 发放标记杖
- `/bhs pin add/addfor/look/remove/list/clear` — 管理服务端坐标标记
- `/bhs block add/addfor/remove/list/clear` — 管理服务端方块种类高亮
- `/bhs policy <allowClientTypeScan|allowTracers|allowPlayerSharedPins|allowNonOpWand|maxRadius> <值>`

## 构建

```powershell
# 构建单个版本（结果输出到 dist/）
.\gradlew.bat collectDist -Pmc=26.2

# 构建全部版本
.\build-all.ps1
```
