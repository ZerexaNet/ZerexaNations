# ZerexaNations

Minecraft 国家系统插件: 国家、公民、护照、签证、边境检查与外交。
为 Folia / Lophine 26.3 编写 (`folia-supported: true`), Java 25。

同系列交通插件: [ZerexaMetro](https://github.com/ZerexaNet/ZerexaMetro) (线路/列车/闸机, 与本插件联动跨境边检与票价)。

## 功能

### 国家与公民
- `/nation create <3位代码> <国名>` 建国 (成为领袖), `/nation apply` 申请入籍, 官员审批
- 首都传送、国库 (存取款)、官员任免、驱逐、解散
- 移民政策: `OPEN` 免签 / `VISA` 需签证 / `CLOSED` 仅公民与条约国
- 税率: 票价等收入按比例入国库 (与 ZerexaMetro 联动)
- 海关违禁品名单: 入境携带被拦截 (可配置没收)
- 领袖选举: 发起/参选/投票/到期自动结算
- 国家统计: 公民/国库/信誉/实力/条约/发签数

### 护照与签证
- 护照物品带服务端签名 (SHA-256 + 密钥), 伪造、篡改、换发旧照均可验出
- `/passport issue|show|verify`, 右键护照查看护照/签证/出入境章
- 五类签证: 旅游/工作/留学/居留/外交, 单次/多次入境, 申请-审批-吊销全流程

### 边境检查
- `/border wand` 选区创建边境区 (ENTRY/EXIT/BOTH), 无资格者被拦回
- 通缉/禁止入境名单、驱逐出境、通缉人员闯关警报官员
- 官员 `/border inspect <玩家>` 或潜行右键玩家核验护照与签证
- 入境自动盖章 (含地铁跨境到达)

### 外交 (算法 / AI 双模式, 用户配置选择)
- 双边关系评分与状态: 同盟/友好/中立/紧张/制裁/战争, 战绩记分
- 五类条约: 同盟、互不侵犯、贸易协定、签证互免、自由通行
  (条约真实生效: 免签入境、贸易票价八折、互不侵犯条约阻止宣战等)
- 宣战/议和、制裁 (对方公民票价加倍)、撕毁条约的信誉代价、信誉榜
- 外交电文与收件箱
- **AI 国家**: 管理员 `/nation aicreate <代码> <国名> <peaceful|trade|expansionist|isolationist>`
  创建由系统驱动的国家, 定期自动外交 (提议条约/制裁/宣战/议和/发文), 并自动评估回复条约提议
- **决策模式** (`config.yml` 的 `diplomacy.mode`, 或 `/diplomacy mode` 运行时切换):
  - `algorithm`: 规则算法, 按关系评分/实力对比/信誉/性格权重决策, 零成本确定性
  - `ai`: 调用 OpenAI 兼容接口 (OpenAI / DeepSeek / 通义 / Ollama 等) 生成决策与外交辞令,
    在 `diplomacy.ai` 配置 base-url / api-key / model; 调用失败自动回退算法
  - `off`: 关闭 AI 国家自动行动
- `/diplomacy advise <代码>` 外交顾问: 按当前模式给出行动建议
- `/diplomacy simulate` 管理员立即运行一轮 AI 国家外交

## 图形化界面

`/nation` 或 `/diplomacy` 无参数 (玩家) 直接打开箱子菜单 GUI, 也可 `/nation gui`:
主菜单 → 我的国家 (成员管理/国库/移民政策/税率/选举/入籍与签证审批)、
国家列表与详情 (申请入籍/签证)、护照、我的签证、外交 (双边关系/条约提议与审批/
撕约/宣战议和/制裁/电文/顾问)、边境与通缉名单。点击动作复用命令逻辑,
权限校验与打命令一致; 需输入文字的给出可点击预填的命令。

## 安装

1. 将 jar 放入 Folia/Lophine 服务端 `plugins/` (软依赖 Vault 经济, 无经济时收费自动跳过)
2. 重启服务器, 按需修改 `plugins/ZerexaNations/config.yml`
3. 玩家 `/nation create` 建国; 管理员可 `/nation aicreate` 添加 AI 国家

## 配置要点

见 `src/main/resources/config.yml`: 建国费、护照费与有效期、双重国籍、
边检免检模式、签证期限、外交模式与 AI 接口、选举时长等。
数据存储于 `data.yml` (内存为准, 变更异步落盘), 可手改后 `/nation reload`。

## 对外 API

`net.zerexa.nations.NationsAPI`: `canEnter` / `recordEntry` / `isCitizen` /
`hasValidVisa` / `hasValidPassport` / `fareModifier` / `depositTreasury` / `taxRate`。

## 构建

```bash
gradle build   # 需要 JDK 25
```

## 许可证

[Mozilla Public License 2.0](LICENSE)
