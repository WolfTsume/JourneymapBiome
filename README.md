# JourneyMap Biome

> [!NOTE]
> 本项目使用AI构建

GTNH 2.9.3 客户端扩展。在 JourneyMap 全屏地图查看已测绘区域的生物群系，支持搜索和边界描边。

![preview](docs/images/preview.png)

## 游戏内使用

1. 按 **J** 打开大地图，在矿脉、油井所在的工具栏点击 **生物群系** 图标。首次加载时会在后台读取当前视野内的地图。
2. 将鼠标移到已着色的区域，查看群系名称、基础温湿度和 Forge 标签。默认黑色描边，放大后可区分很窄的群系。
3. 在左下角搜索框里输入关键词。命中区域默认用黄色描边，较小的区域会额外标圈。清空搜索框恢复全部颜色。
4. 打开 **选项 → 全屏地图** 调整填充不透明度、描边开关、颜色和宽度、名称、编号、温湿度、标签、压暗未匹配区域及高亮颜色。设置独立保存在 `config/journeymapbiome.cfg`。

| 搜索示例 | 含义 |
| --- | --- |
| `魔法森林` 或 `Magical Forest` | 按群系名称搜索 |
| `mofasenlin`、`mfsl` 或 `魔法sl` | 安装 NECH 后，用全拼、首字母或混合输入搜索魔法森林 |
| `t=wennuan h=chaoshi tag=senlin` | 用拼音组合筛选温暖、潮湿并有森林标签的群系 |
| `192` 或 `id=192` | 精确匹配群系编号 |
| `温度=温暖 湿度=潮湿` | 同时满足两个气候等级 |
| `标签=魔法 标签=森林` | 同时具有两个 Forge 标签 |
| `t=cold h=normal tag=river` | 按寒冷、正常湿度和河流标签筛选 |

空格分隔的条件需要同时满足。温度等级有严寒、寒冷、正常、温暖、炎热和地狱。湿度等级有干旱、正常和潮湿。`湿度=潮湿` 使用 Forestry 的基础降雨量分级，`标签=潮湿` 查询 Forge 的 WET 标签，两者可能不同。选址还要考虑高度、环境改造和具体物种要求。本扩展不读取作物或蜜蜂的适生条件。未收录中文名称的群系会显示游戏注册名。

## 数据和兼容性

- 拼音搜索自动使用客户端的 NeverEnoughCharacters（NECH，已测试 v0.1.5）及其键盘和模糊音设置。可搜索有中文名称的群系、温湿度和标签。未安装 NECH 时，中文、英文和编号搜索照常可用。
- 单人模式只读本地存档的区块群系数据，使用 JourneyMap 的测绘覆盖范围筛选，优先采用客户端收到的最新区块。尚未完整测绘的区块留空。
- 多人模式仅使用客户端收到的区块，按服务器、世界和维度缓存在 `journeymapbiome/mp/`。安装前只有地图图片的区域可能需要重新到访。
- 全屏地图设置接入依赖 JourneyMap 5.2.24 的内部界面结构。升级时需要重新检查。如果入口初始化失败，可在关闭游戏后编辑独立配置。排查时在客户端日志搜索 `JourneyMap Biome`。

## 构建

使用项目的 Gradle Wrapper。以 Minecraft 1.7.10、Forge 10.13.4.1614 为目标，编译时需要实例中的 Navigator 1.1.10、JourneyMap 5.2.24 FairPlay 和 EndlessIDs 1.7.4。

```powershell
$mc = 'D:/Games/GTNH/.minecraft'
.\gradlew.bat build "-PmodsDir=$mc\mods"
```

将 `$mc` 换成你的 GTNH 实例目录中的 `.minecraft`。也可在项目根目录的 `local.properties` 中写入 `modsDir=D:/Games/GTNH/.minecraft/mods`，之后直接运行 `.\gradlew.bat build`。Windows 路径在该配置文件中用正斜杠。Git 会忽略这个文件。

### 本地存档测试

普通构建会跳过存档测试。要运行它，用 `-PsampleWorld` 指向一个已有 JourneyMap 主世界日间地图的单人存档目录。

```powershell
.\gradlew.bat test "-PmodsDir=$mc\mods" "-PsampleWorld=$mc\saves\你的存档文件夹"
```

测试只读取存档和对应的 JourneyMap 地图，从其中选一张有群系数据的地图瓦片，生成 `build/reports/biome-all.png` 和 `build/reports/biome-search.png`。预览按群系编号着色和高亮。
