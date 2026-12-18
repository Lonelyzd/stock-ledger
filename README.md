---
AIGC:
    Label: "1"
    ContentProducer: 001191440300708461136T1XGW3
    ProduceID: f0e358d1719b1d5ef499f9b2d6c9d1dd_64e68334fa2111f1b0e9525400dc9a98
    ReservedCode1: Ykr2bq3Ys0BdEiDwsBwP8KAAioI0A7ttLVNbTQ+kJiFXCbaBbE0h9CITCE3MyHwbivffruQVQvNd9bt3Ox8gpncdnAVuGPSXMtU/xNBxG2ElVLGp3AjERiov32pMlP+0xoDagHoR6VctrGtraXS62pz4t/QBW420Hy2oBFWueM7P6r+29ssWtYMt5LM=
    ContentPropagator: 001191440300708461136T1XGW3
    PropagateID: f0e358d1719b1d5ef499f9b2d6c9d1dd_64e68334fa2111f1b0e9525400dc9a98
    ReservedCode2: Ykr2bq3Ys0BdEiDwsBwP8KAAioI0A7ttLVNbTQ+kJiFXCbaBbE0h9CITCE3MyHwbivffruQVQvNd9bt3Ox8gpncdnAVuGPSXMtU/xNBxG2ElVLGp3AjERiov32pMlP+0xoDagHoR6VctrGtraXS62pz4t/QBW420Hy2oBFWueM7P6r+29ssWtYMt5LM=
---



# Stock Ledger

> 自托管的股票持仓账本：记录买入、卖出、分红，自动算成本与收益。一个 jar + 一个 SQLite 文件，跑在自己的 NAS 或服务器上。

[![Java](https://img.shields.io/badge/Java-17-orange)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2-brightgreen)](https://spring.io/projects/spring-boot)
[![Element UI](https://img.shields.io/badge/Element%20UI-2.15-blue)](https://element.eleme.io/)
[![SQLite](https://img.shields.io/badge/SQLite-3-003B57)](https://www.sqlite.org/)
[![build](https://github.com/Lonelyzd/stock-ledger/actions/workflows/ci.yml/badge.svg)](https://github.com/Lonelyzd/stock-ledger/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-MIT-green)](LICENSE)

## 功能

- **多账户**：注册 / 登录，每个账户只能看到自己的股票、交易与分红，数据按 `user_id` 隔离。
- **持仓管理**：记录股票代码、名称、市场、币种、当前价，现价支持表格内直接改。
- **现价自动获取**：添加股票时自动拉取现价，持仓页支持一键批量刷新，也支持页面加载时静默刷新（见下文「现价自动获取」）。
- **代码联想**：添加股票时输入代码 / 名称 / 拼音首字母，自动带出对应代码、名称、市场与币种（见下文「代码 / 名称自动补全」）。
- **持仓标签**：给股票打自定义标签（如 白酒 / 新能源 / 长期持有），持仓页按标签筛选，点表格里的标签即可切换（见下文「持仓标签」）。
- **持仓分组**：每只股票可归到单选分组（如 养老仓 / 红利仓），持仓页顶部按分组汇总市值、成本、累计盈亏与年分红，点分组卡片即筛选；表格内可直接改分组或新建分组。
- **年度分红测算**：按「每股年分红 × 持仓股数」估算年分红、组合股息率、月均分红与 10 年复投倍数；每股年分红可手填，留空则按近 12 个月实收分红净额自动推算，明细弹窗标注每个数字的来源（手填 / 实收 / 待补）。
- **分红覆盖**：把话费、水电燃气、房贷房租等固定支出设成月度目标，年化分红覆盖后自动点亮，并提示距离下一个目标还差多少分红（见下文「分红看板」）。
- **分红日历**：按到账月份把分红铺到 12 个月上，支持跨年切换、按月/按股票两种汇总、待发放标记与日历内直接编辑；人民币口径单独汇总，外币并列展示不折算（见下文「分红日历」）。
- **持仓下钻**：页面以持仓为主视图，点股票名称（或「明细」）进入该股明细，交易记录与分红记录都在这一层查看，不再与持仓平级做 Tab（见下文「持仓 → 明细下钻」）。
- **交易流水**：买入 / 卖出，记录成交价、数量、佣金、印花税、其他费用。
- **费率设置**：按**市场**分别配置买入 / 卖出佣金费率、印花税率、过户费率与最低佣金，ETF / 场内基金走「基金」这一组，与股票费率完全独立；记交易时按该股票所属市场自动匹配费率算费（见下文「费率设置与自动算费」）。
- **分红记录**：每股分红、股数、扣税，自动算税后金额。
- **全部流水**：需要跨股票查看时，持仓页「全部流水」可打开全账户交易 / 分红总账，点股票名还能回到该股明细。
- **成本核算**：支持三种口径，账户级一键切换 —— 加权平均（默认，卖出按均价结转并结算已实现盈亏）、摊薄成本（卖出净收入冲减剩余成本）、分红摊薄（卖出净收入 + 累计分红净额一起冲减成本），见下文「成本口径」。
- **模拟加减仓**：单股明细页「模拟加减仓」可按指定价格 / 数量试算买卖后的成本价、持仓成本、市值、浮动与已实现盈亏变化，费用口径与真实下单一致，只算不写库。
- **收益统计**：分币种汇总总市值、持仓成本、浮动盈亏、已实现盈亏、分红净额、累计盈亏、收益率。
- **税费统计**：首页每张汇总卡展示累计交易税费（佣金 + 印花税 + 过户费），并在下方拆分佣金、印花税、过户费与红利税；单股明细页同样展示该股累计税费与拆分，口径为全部买入、卖出交易实付费用累加。
- **数据导出**：JSON 全量备份（可回导）、交易 CSV、分红 CSV。
- **离线可用**：Vue 与 Element UI 静态资源随包内置，不依赖 CDN。
- **单文件存储**：SQLite，备份就是拷一个 `.db` 文件。

## 技术栈

| 层 | 选型 |
| --- | --- |
| 后端 | Spring Boot 3.2.5 / Java 17 / Spring JDBC |
| 数据库 | SQLite 3（`sqlite-jdbc`） |
| 前端 | Vue 2.7 + Element UI 2.15（本地静态资源，无构建步骤） |
| 认证 | HttpSession + PBKDF2-HMAC-SHA256 密码哈希 |
| 部署 | Docker 多阶段构建，运行时仅 JRE |

## 快速开始

### 方式一：Docker Compose（推荐）

```bash
git clone https://github.com/Lonelyzd/stock-ledger.git
cd stock-ledger
docker compose up -d --build
```

打开 `http://<宿主IP>:8080`。

数据库文件落在宿主机 `./data/portfolio.db`，删除容器不影响数据。

### 方式二：只用 Dockerfile

```bash
docker build -t stock-ledger:latest .
docker run -d --name stock-ledger \
  -p 8080:8080 \
  -v "$(pwd)/data:/data" \
  -e TZ=Asia/Shanghai \
  --restart unless-stopped \
  stock-ledger:latest
```

### 方式三：本地开发（需要 JDK 17 + Maven 3.9+）

```bash
mvn spring-boot:run
```

本地开发时建议把数据库放到项目目录，避免写系统路径：

```bash
DB_PATH=./data/portfolio.db mvn spring-boot:run
```

或打包后运行：

```bash
mvn clean package -DskipTests
java -jar target/stock-ledger.jar
```

## 账户与数据隔离

首次打开页面会停在登录框，切到「注册」建一个账户即可（用户名 3-32 位字母数字下划线，密码 6-128 位）。

- **隔离方式**：`stocks` 表带 `user_id`，唯一约束为 `(user_id, code, market)`，不同账户可以各自持有同一只股票；交易与分红通过所属股票继承归属。所有 SQL 都带 `user_id` 条件，跨账户读写一律返回 404，扫 `id` 猜不到别人的数据。
- **会话**：登录成功后重建 Session（防会话固定），有效期 7 天，Cookie 为 `HttpOnly` 的 `JSESSIONID`。
- **登录态**：前端每个请求带 `credentials: same-origin`；任何接口返回 401 会立刻退回登录页。
- **密码**：PBKDF2-HMAC-SHA256，21 万次迭代、每密码独立 16 字节随机盐，库里不存明文。
- **备份范围**：「导出 JSON / CSV」只导出当前登录账户的数据；换账户导出即得到另一份。
- **库文件层面**：所有账户共用一个 `.db`，文件级备份/恢复是全账户一起。

### 旧版本库自动升级

老版本（无账户）的 `data/portfolio.db` 直接启动新版即可：启动时 `SchemaMigration` 会给 `stocks` 补 `user_id` 列、重建唯一约束并保留全部旧数据（旧数据的 `user_id` 为空）。

> 第一个注册的账户会自动认领这些无主旧数据，之后注册的账户从空账户开始。所以升级后请先用你原本的主账户注册。迁移是幂等的，重复启动不会重复执行。

带账户的上一版本库（有 `user_id`、无 `tags`）升级时同样免手工操作：`SchemaMigration` 检测到缺少 `tags` 列会自动 `ALTER TABLE stocks ADD COLUMN tags`，原有股票全部保留，标签为空。

`user_settings` 表同样免手工迁移：新库由 `schema.sql` 直接建成为 `(user_id, market)` 唯一；老库若还是「每账户一套费率」的旧结构（没有 `market` 列），`SchemaMigration` 会在启动时重建该表，把旧记录整体归入 `A股`，其余市场回落到各自默认值。迁移幂等，重复启动不会重复执行。

未配置过任何费率的账户一律按市场默认值计算：A 股佣金万 2.5、印花税 0.05%、过户费万 0.1、最低佣金 5 元；**ETF / 场内基金归入「基金」市场，默认免印花税、免过户费**，只有佣金；港股印花税双向 0.1%；美股 / 可转债默认免印花税与过户费。任一市场未单独配置时，该市场的交易都会回落到该市场的默认值，不会串用 A 股费率。

## 配置项

全部通过环境变量注入，无需改代码：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `PORT` | `8080` | HTTP 端口 |
| `DB_PATH` | `./data/portfolio.db`（容器内 `/data/portfolio.db`） | SQLite 文件路径，父目录会自动创建 |
| `JAVA_OPTS` | `-Xms128m -Xmx256m` | JVM 参数（Dockerfile 内默认） |
| `TZ` | `Asia/Shanghai` | 容器时区 |

## 代码 / 名称自动补全

添加或编辑股票时，「代码」与「名称」两个输入框都是联想输入，输入以下任意一种即可触发：

- 股票代码：`600519`、`00700`、`AAPL`
- 股票名称：`贵州茅台`、`腾讯控股`、`苹果`
- 拼音首字母：`gzmt`、`ndsd`

选中候选项后，代码、名称、市场、币种四个字段会自动填好，并立即拉取一次现价。市场按 `A股 / 港股 / 美股 / 基金 / 可转债` 归一化，币种对应 `CNY / HKD / USD`。

实现方式：

- 前端用 Element UI 的 `el-autocomplete`，250ms 防抖，选中回调 `applyStockSuggestion` 回填表单。
- 后端 `GET /api/stocks/search` 转发到东方财富公开联想接口，`StockLookupService` 负责解析、归一化市场币种、丢弃指数与期货等无关品种。
- 连接超时 2s、整体超时 3s，结果按关键词缓存 10 分钟（最多 400 条），空结果同样缓存，避免上游异常时反复打网络。
- **容错**：接口不可用、超时、被限流时一律返回 `{"items":[]}`，联想下拉为空但**不影响手工填写与保存**，账本核心功能不依赖任何外部服务。
- 联想数据只用于前端填表，不写入数据库，也不影响账户隔离。

## 现价自动获取

现价不再依赖手工填写，覆盖四种取值方式：

1. **添加股票时自动取价**：保存时若「当前价」留空，后端按代码 + 市场拉取行情并写入，价格日期记为当天。
2. **联想选中即取价**：选中联想候选，或对话框里手动点「获取行情」，都会立刻回填现价。
3. **持仓页「刷新现价」**：一次性刷新当前账户所有股票，返回 `updated / failed / failedCodes`。
4. **进入页面自动刷新**：登录后静默刷新一次，同一浏览器会话 3 分钟内不重复请求。

表格里的现价输入框仍可手工覆盖，下一次刷新会被行情价覆盖。

实现方式：

- 主源为腾讯行情 `https://qt.gtimg.cn/q=`（GBK 文本，`~` 分隔），东方财富 `push2` 批量接口作兜底。
- 代码映射：A 股 / 基金 / 可转债按前缀映射 `sh / sz / bj`，港股 `hk` + 5 位，美股 `us` + 代码；兼容 `600519.SH`、`AAPL.OQ` 这类带后缀的写法。
- 连接超时 2s、请求超时 4s，单品种结果按 60 秒 LRU 缓存（最多 500 条），批量刷新时命中缓存不再打网络。
- **容错**：上游超时、HTTP 非 200、解析失败、价格无效（≤0）一律降级为空，取不到价的股票保留原价并计入 `failedCodes`，账本核心功能不依赖任何外部服务。
- 现价统一保留 4 位小数入库，基金 / ETF 净值不会被截断；现价与行情更新按 `user_id` 隔离，一个账户的刷新不会影响其他账户。

## 持仓标签

每只股票可以带 0-8 个自定义标签，用来分组看持仓，不参与任何收益计算。

- **录入**：股票对话框「标签」一栏可选已有标签，也可直接输入新标签后回车创建（`el-select` + `allow-create`）。
- **筛选**：持仓页工具栏的「按标签筛选」支持多选，多个标签之间是**或**关系：选中 `白酒` 与 `新能源` 会同时显示两类股票。点表格里某个标签可快速切入选 / 取消，点「清空筛选」恢复全量。
- **口径**：标签按账户隔离，跟着股票走；持仓页的计数、空表提示、筛选结果都会随当前筛选联动，不改变汇总与盈亏计算。

后端约定：

- 表结构：`stocks.tags TEXT`，库里存逗号分隔的原始文本，空值存 `NULL`，接口出入参统一为字符串数组，前端不需要关心存储格式。
- 规范化（`PortfolioService.joinTags / splitTags`）：去掉首尾空白，中英文逗号视为分隔符，连续空白压缩为一个，单个标签超过 16 字截断，忽略大小写去重，最多保留 8 个，过滤空标签。
- 校验：`StockRequest.tags` 限制最多 8 个、单个不超过 16 字符，超出返回 `400`；同时兼容缺省（不传即视为清空）。
- 备份：`/api/export/json` 的 `stocks[].tags` 为数组，`/api/import` 原样回导，旧备份没有该字段时按空处理。

## 分红看板

持仓页顶部一排三张卡片，数据来自一次 `GET /api/dividends/dashboard`（一次装配持仓、分红、目标，避免前端连打三次接口）。

**1. 年度分红测算**

- 口径：`每股年分红 × 持仓股数`，按币种分组汇总；主结论只算人民币口径（`cnyAnnualDividend`），外币股票单独列出，不做汇率折算。
- `dps` 取值优先级：编辑股票时手填的「每股年分红」→ 近 365 天该股实收分红净额 ÷ 当前持仓股数 → 无数据。明细里每行用标签标注来源：`手填` / `实收` / `待补`。
- 派生指标：组合股息率 = 人民币年分红 ÷ **全部人民币持仓市值**（没有 dps 的股票也计入分母，避免高估），10 年复投倍数 = `(1 + 股息率)^10`，月均分红 = 年分红 ÷ 12。
- 明细弹窗列出每只股票的持仓、每股年分红、来源、年分红与个股股息率，按年分红倒序。

**2. 分红覆盖**

- 把固定生活支出（话费、水电燃气、房贷房租、午餐等）设成月度目标，年需求 = 月金额 × 12；年化分红 ≥ 年需求即点亮。
- 卡片显示已点亮数 / 总数、每个目标的进度，以及「再攒多少年分红点亮下一个目标」。
- 目标按账户隔离，存在 `dividend_goals` 表，同账户内目标名不可重复；弹窗内可直接新增、改名改额、删除。

**3. 持仓分组**

- 每只股票一个单选分组（`stocks.grp`，最长 16 字，空值即未分组），与多选标签互不影响，二者在筛选时是**与**关系。
- 卡片按分组汇总股票数、市值、成本、累计盈亏与年分红（未分组永远排最后）；点卡片即按该分组筛选，再点取消。
- 持仓表「分组」列可直接下拉选已有分组、输入新分组名回车创建，或清空退回未分组（`PATCH /api/stocks/{id}/group`），改完只刷新行数据与看板，不整页重载。

**数据与迁移**

- 新增字段：`stocks.grp TEXT`、`stocks.dps REAL`；新增表 `dividend_goals(id, user_id, name, monthly_amount, sort_order, created_at)`，索引 `idx_goals_user`。
- 旧库启动时由 `SchemaMigration` 幂等补列补表，原有持仓分组为空、dps 为空，走「实收推算」口径，不会出现负值或空指针。
- JSON 备份导出 / 导入包含 `group` 与 `dps`；旧备份无这两个字段时按空处理。

## 分红日历

持仓页工具栏「分红日历」打开独立视图，数据来自只读聚合接口 `GET /api/dividends/calendar?year=YYYY`（缺省当前年）。

- **归档规则**：按分红记录的「到账日」所在月份铺到 12 个月上；到账日缺失或格式非法时回退「除权日」，两者都不可解析的记录不进入日历，避免落到 1 月。
- **待发放**：到账日晚于今天的记录标 `pending`，在月份卡片、明细表与年度汇总里单独计数，年度汇总还会给出「其中待发放」净额。
- **币种口径**：每笔金额按股票币种分组（`netByCurrency` / `pendingNetByCurrency`），不做汇率折算；顶部「全年净分红（人民币）」「其中待发放（人民币）」「有分红月份月均（人民币）」只统计 CNY，外币部分在「外币净分红」里并列展示。
- **金额算法**：税前 = `每股分红 × 股数`，税后 = 税前 − 扣税，与分红记录页保持一致。
- **汇总维度**：月份卡片给出该月笔数、待发放数与按币种净额，点卡片筛选明细；年度汇总给出笔数、待发放笔数、涉及股票数与月均分红；「按股票」视图按税后净额倒序列出每只股票当年的税前 / 扣税 / 税后 / 待发放（不同币种不折算，仅按原币种净额排序）。
- **年份切换**：`minYear` / `maxYear` 覆盖已有分红的最早年份到最晚年份（至少包含今年），前端据此禁用越界按钮。
- **在日历内编辑**：明细表「编辑」直接打开分红弹窗，保存后按当前年份与选中月份就地刷新。
- **账户隔离**：与其它接口一致，只返回当前登录账户的股票与分红。

## 持仓 → 明细下钻

页面只有一个顶层视图「持仓」，交易记录与分红记录不再是同级 Tab，而是挂在具体股票下面：

- **进入明细**：点持仓表里的股票名称，或行尾「明细」按钮，进入该股明细层；面包屑显示 `持仓 / 股票名（代码）`，左上角「返回持仓」可原路返回。
- **明细层内容**：顶部是该股指标条（现价、持仓、平均成本、持仓成本、市值、浮动盈亏、已实现、分红净额、累计盈亏、收益率、交易税费及拆分、分红税），现价可直接改；下方两个子 Tab 分别是该股的交易记录与该股的分红记录，买入 / 卖出 / 登记分红时股票自动锁定为当前这只。
- **全部流水**：仍需要跨股票翻账时，持仓页工具栏「全部流水」下拉可打开全账户交易记录 / 分红记录总账；总账里点股票名会下钻到对应个股明细。
- **前端实现**：视图状态只有 `view`（`holdings` / `stock` / `ledger`）、`activeStockId`、`detailTab`、`ledgerTab` 四个字段，`activeStockTrades` / `activeStockDividends` 由 `/api/portfolio` 已返回的全量流水按 `stockId` 过滤并按日期倒序得到，**不需要新增后端接口**。
- **边界**：下钻后刷新数据，若该股已被删除或换账户登录，会自动退回持仓列表；标签筛选、现价刷新、账户隔离的行为与改造前一致。

## 模拟加减仓

单股明细页工具栏的「模拟加减仓」用于**预测成交后的成本变化**，不产生任何交易记录。

- 输入：方向（加仓 / 减仓）、模拟价格（可一键填当前现价）、模拟数量。
- 费用：默认按该股票所属市场的费率自动试算（ETF 走「基金」费率，不收印花税与过户费）；也可取消勾选后手工填佣金 / 印花税 / 其他费用。关闭账户的自动算费开关时按 0 计。
- 输出：成交金额、费用明细，以及「模拟前 / 模拟后 / 变化」对照表 —— 持仓数量、成本价（即含费后的保本价）、持仓成本、持仓市值、浮动盈亏、已实现盈亏。
- 口径与真实记账完全一致：买入把成交金额与费用一并计入持仓成本，减仓按当前成本口径结转，全部卖出后成本价归零。

接口：`POST /api/stocks/{id}/simulate`，请求体 `{"side":"buy|sell","price":12.5,"quantity":100}`，费用字段可省略表示按费率自动试算。

## 成本口径

账户级设置（`PUT /api/settings/cost-basis`，请求体 `{"costBasis":"average|diluted|dilutedDividend"}`），
存 `user_prefs` 表（一用户一行，无记录时按 `average`），对全部市场、所有股票与模拟加减仓同时生效。
`GET /api/settings` 与 `GET /api/portfolio` 都会带回当前口径，前端据此切换「平均成本 / 摊薄成本」文案。

| 口径 | 卖出处理 | 分红处理 | 成本价含义 |
| --- | --- | --- | --- |
| `average` 加权平均 | 按当前均价结转成本，逐笔结算已实现盈亏 | 只计入收益，不冲减成本 | 剩余成本 / 剩余股数，恒为正 |
| `diluted` 摊薄成本 | 卖出净收入直接冲减剩余总成本 | 不冲减成本 | 剩余成本 / 剩余股数，回本后可为负 |
| `dilutedDividend` 分红摊薄 | 同上 | 累计分红净额（扣红利税）也冲减成本 | 同上，分红到账即降成本 |

以「买入 1000 股 × 5 元，卖出 500 股 × 8 元，累计分红 500 元」为例：

| 口径 | 剩余总成本 | 每股成本 | 已实现盈亏 | 浮动盈亏 | 合计盈亏 |
| --- | --- | --- | --- | --- | --- |
| 加权平均 | 2500 | 5.00 | 1500 | 1500 | 3250（含分红 250） |
| 摊薄成本 | 1000 | 2.00 | 0 | 3000 | 3250 |
| 分红摊薄 | 750 | 1.50 | 0 | 3250 | 3250 |

三种口径的「合计盈亏」都等于现金口径 `市值 + 累计卖出净收入 + 累计分红净额 - 累计买入支出`，只是拆分方式不同：
加权平均拆成「浮动 + 已实现 + 分红」，摊薄口径全部体现在浮动盈亏里，分红摊薄口径的分红已在成本中体现、不再重复加总。
摊薄口径清仓时，剩余的负成本（即本轮实际盈利）一次性转入已实现盈亏，因此清仓后合计盈亏不变。

## 费率设置与自动算费

页面右上角「账本设置」分两块：上方是成本口径，下方按**市场**分组，每个市场一套费用参数，弹窗内用 Tab 切换：`A股 / 港股 / 美股 / 基金 / 可转债 / 其他`。费率单位统一是**百分比**：`0.025` 表示 `0.025%`，也就是万分之 2.5。

**ETF 与股票严格分开**：股票按自身 `market` 取费率；ETF、LOF、场内基金等在保存与算费时统一归一为「基金」市场，使用「基金」Tab 的费率，**不会**套用 A 股股票的印花税与过户费。

各组默认值：

| 市场 | 买入 / 卖出佣金 | 印花税 | 过户费 | 最低佣金 |
| --- | --- | --- | --- | --- |
| A股 | `0.025`（万 2.5） | `0.05`（仅卖出） | `0.001`（万 0.1，双向） | `5` 元 |
| 港股 | `0.025` | `0.1`（买卖双向） | `0` | `5` 元 |
| 美股 | `0.025` | `0` | `0` | `5` 元 |
| 基金（含 ETF） | `0.025` | `0` | `0` | `5` 元 |
| 可转债 | `0.025` | `0` | `0` | `5` 元 |
| 其他 | `0.025` | `0` | `0` | `5` 元 |

通用参数：

| 参数 | 说明 |
| --- | --- |
| 买入佣金费率 | 按买入成交额计算 |
| 卖出佣金费率 | 按卖出成交额计算 |
| 印花税率 | A 股仅卖出收取；港股买卖双向；ETF / 基金、可转债、美股为 0 |
| 过户费率 | 仅 A 股收取，买卖双向，写入「其他费用」 |
| 最低佣金 | 佣金按费率算出来不足该值时补足；佣金费率为 0 时不生效 |
| 自动计算费用 | 弹窗底部一个开关，对所有市场统一生效；关闭后记交易一律手动填费用 |

规则与实现细节：

- **按市场匹配费率**：落库时 `user_settings` 以 `(user_id, market)` 为唯一键，每用户每市场一条记录；新增 / 编辑交易时后端从股票记录读取 `market`，用该市场的费率算费，前端试算与后端落库口径一致。
- **未配置回落**：某市场没存过设置时使用该市场的默认值（而不是 A 股设置），所以只配过 A 股的账户，买 ETF 不会误收印花税与过户费。
- **保存互不覆盖**：费率设置弹窗保存时按市场逐个 PUT（每个市场一条请求），写入时只覆盖同一 `(user_id, market)` 的记录，改「基金」不会影响「A股」。
- **保存时以服务端为准**：交易弹窗勾选「按费率自动计算」时，前端只展示试算结果、提交时把费用字段置空，由后端用当前股票所属市场的费率重算后落库，避免前后端算法漂移；取消勾选则按手工填写值原样保存。
- **手工值优先**：请求里带了任一费用字段且三个都齐全时，后端不做任何覆盖，适用于按券商实际扣费记账。
- **编辑旧记录**：编辑已有交易时默认切到手动模式并回显原费用，避免重算覆盖历史实际扣费；需要重算就手动打开开关。
- **最低佣金只在有佣金费率时生效**：费率填 0 表示该渠道零佣金，不会被强收 5 元。
- **只影响新录入**：修改费率不会回算历史交易，历史成本与已实现盈亏保持原样。
- **金额精度**：单笔费用四舍五入到分，与后端 `BigDecimal` 的 `HALF_UP` 口径一致。

## 计算口径

单只股票：

```
买入：持仓 += 数量，成本 += 成交价 × 数量 + 费用
卖出：已实现盈亏 += 成交额 − 费用 − 卖出数量 × 卖出前平均成本
      持仓 -= 数量，成本 -= 卖出数量 × 卖出前平均成本
      平均成本 = 持仓成本 / 持仓数量（卖出不改变平均成本）
分红：税前 = 每股分红 × 股数，税后 = 税前 − 扣税
浮动盈亏 = 市值 − 持仓成本，其中 市值 = 现价 × 持仓数量
累计盈亏 = 已实现盈亏 + 分红税后 + 浮动盈亏
收益率 = 累计盈亏 / 累计买入现金流
```

补充约定：

- **未填现价**：市值按持仓成本计，浮动盈亏为 0，界面上会打「未填现价」标记。
- **卖出超过持仓**：接口拒绝，需先补录更早的买入记录。
- **币种**：不同币种分别汇总，不做汇率折算。
- **交易费用**：`费用 = 佣金 + 印花税 + 其他费用`，买入计入成本、卖出冲减卖出所得；自动算费时佣金、印花税、过户费按上文费率试算。
- 所有金额保留 2 位小数，平均成本保留 4 位小数，收益率保留 6 位小数（前端展示 2 位百分比）。

## API

除 `/api/auth/*` 外，所有接口都要求已登录，未登录返回 `401 {"error":"请先登录"}`。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/auth/register` | 注册并自动登录 |
| POST | `/api/auth/login` | 登录 |
| POST | `/api/auth/logout` | 退出登录 |
| GET | `/api/auth/me` | 当前用户，未登录 401 |
| GET | `/api/portfolio` | 持仓指标 + 分币种汇总 + 全部交易 + 全部分红 |
| GET | `/api/stocks/search?q=关键词&limit=10` | 代码 / 名称联想，供添加股票时自动补全（需登录） |
| GET | `/api/stocks/quote?code=600519&market=A股` | 单品种行情预览，返回 `available` 与现价 / 昨收 / 涨跌幅（需登录） |
| POST | `/api/stocks/refresh-prices` | 刷新当前账户全部股票的现价，返回 `total / updated / failed / failedCodes / asOf`（需登录） |
| POST | `/api/stocks` | 新增股票 |
| PUT | `/api/stocks/{id}` | 编辑股票 |
| POST | `/api/stocks/{id}/simulate` | 模拟加仓 / 减仓，返回费用明细与成交前后快照（`before` / `after` / `avgCostDelta` 等），不落库（需登录） |
| PATCH | `/api/stocks/{id}/price` | 只更新现价 / 价格日期 |
| PATCH | `/api/stocks/{id}/group` | 只更新持仓分组，请求体 `{"group":"养老仓"}`，传空字符串表示移出分组 |
| DELETE | `/api/stocks/{id}` | 删除股票（级联删除其交易与分红） |
| GET | `/api/settings` | 读取费率设置：不带 `market` 返回 `{defaultMarket, markets, settings}`（`settings` 按市场名分组）；带 `?market=基金` 只返回该市场（未配置则为默认值） |
| PUT | `/api/settings` | 保存某个市场的费率设置，请求体必须带 `market`；按 `(user_id, market)` 覆盖，不影响其他市场 |
| POST | `/api/trades` | 新增交易 |
| PUT | `/api/trades/{id}` | 编辑交易 |
| DELETE | `/api/trades/{id}` | 删除交易 |
| POST | `/api/dividends` | 新增分红 |
| PUT | `/api/dividends/{id}` | 编辑分红 |
| DELETE | `/api/dividends/{id}` | 删除分红 |
| GET | `/api/export/json` | 导出全量 JSON 备份 |
| GET | `/api/export/trades.csv` | 导出交易 CSV（UTF-8 BOM，Excel 可直接打开） |
| GET | `/api/export/dividends.csv` | 导出分红 CSV |
| GET | `/api/dividends/dashboard` | 分红看板聚合：一次返回 `forecast / coverage / groups` 三块（需登录） |
| GET | `/api/dividends/calendar?year=` | 分红日历：按到账月份归档 + 年度/按股票汇总，`year` 缺省当前年 |
| GET | `/api/dividends/forecast` | 只取年度分红测算 |
| GET | `/api/dividends/coverage` | 只取分红覆盖进度 |
| POST | `/api/dividends/goals` | 新增覆盖目标，请求体 `{"name":"话费","monthlyAmount":50}` |
| PUT | `/api/dividends/goals/{id}` | 修改覆盖目标（同名冲突返回 400） |
| DELETE | `/api/dividends/goals/{id}` | 删除覆盖目标 |
| GET | `/api/portfolio/groups` | 只取持仓分组汇总 |
| POST | `/api/import` | 导入 JSON 备份（合并模式） |

请求示例：

```bash
curl -X POST http://127.0.0.1:8080/api/stocks \
  -H 'Content-Type: application/json' \
  -d '{"code":"600519","name":"贵州茅台","market":"A股","currency":"CNY","currentPrice":1520.5,"tags":["白酒","核心"]}'

curl -X PUT http://127.0.0.1:8080/api/settings \
  -H 'Content-Type: application/json' \
  -d '{"market":"A股","buyCommissionRate":0.025,"sellCommissionRate":0.025,"stampTaxRate":0.05,"transferFeeRate":0.001,"minCommission":5,"autoFee":true}'

# ETF / 场内基金单独一组，免印花税、免过户费
curl -X PUT http://127.0.0.1:8080/api/settings \
  -H 'Content-Type: application/json' \
  -d '{"market":"基金","buyCommissionRate":0.025,"sellCommissionRate":0.025,"stampTaxRate":0,"transferFeeRate":0,"minCommission":5,"autoFee":true}'

# 不传费用字段时，按该股票所属市场的费率自动计算
curl -X POST http://127.0.0.1:8080/api/trades \
  -H 'Content-Type: application/json' \
  -d '{"stockId":1,"side":"buy","tradeDate":"2026-01-06","price":1480,"quantity":100}'

# market=基金 的股票（如 510300）会自动走「基金」费率，不收印花税与过户费
curl -X POST http://127.0.0.1:8080/api/trades \
  -H 'Content-Type: application/json' \
  -d '{"stockId":2,"side":"sell","tradeDate":"2026-01-07","price":4.02,"quantity":1000}'

# 传了费用字段则按填写值记账
curl -X POST http://127.0.0.1:8080/api/trades \
  -H 'Content-Type: application/json' \
  -d '{"stockId":1,"side":"buy","tradeDate":"2026-01-06","price":1480,"quantity":100,"commission":5,"stampTax":0}'
```

## 测试

```bash
mvn test
```

三组测试：

- `PortfolioServiceTest`：Mockito 打桩仓储，验证成本与收益计算口径（买卖结转、分红扣税、清仓、收益率）。
- `FeeSettingsServiceTest`：真实 SQLite 内存库，验证按市场取默认值、A 股与基金（ETF）费率互不影响、同一市场重复保存只更新一行、ETF 别名归一为基金。
- `AccountIsolationTest`：真实 SQLite 内存库 + 真实 SQL，验证注册登录、用户名大小写不敏感、密码错误 401、两账户同名股票共存、跨账户读写 404、导出只含本账户数据。

> 在受限容器里跑 Mockito 可能报 `Could not self-attach to current VM`，属环境限制，本地 IDE 或 CI 上正常。只想验证编译可加 `-DskipTests`。

## 数据备份与恢复

- **在线备份**：页面右上角「导出 → JSON 备份（可回导）」。
- **文件级备份**：直接复制 `data/portfolio.db`。冷备请先停容器，避免拿到写了一半的文件。
- **恢复**：把备份的 `.db` 覆盖回 `data/portfolio.db` 后重启；或用「导入备份」按 JSON 合并回库（同代码同市场的股票会复用，交易与分红追加）。

## 项目结构

```
stock-ledger/
├── pom.xml
├── Dockerfile
├── docker-compose.yml
├── src/main/java/com/lonelyzd/stockledger/
│   ├── StockLedgerApplication.java
│   ├── common/          # 统一异常与错误响应
│   ├── db/              # 旧库自动迁移
│   ├── domain/          # Stock / Trade / Dividend / User / UserSettings
│   ├── dto/             # 请求体、指标、汇总、导入结构
│   ├── repo/            # JdbcTemplate + SQLite（全部带 user_id）
│   ├── security/        # 密码哈希
│   ├── service/         # 认证、成本与收益计算、费率试算、业务校验、股票联想
│   └── web/             # REST 接口 + 登录拦截器
├── src/main/resources/
│   ├── application.yml
│   ├── schema.sql
│   └── static/          # index.html / app.js / style.css / vendor/
└── data/                # 本地运行时生成（已 gitignore）
```

## 部署建议

- 内置了账户体系，但**没有 HTTPS、没有找回密码、没有限流**。外网访问请务必挂反向代理（Nginx / Caddy / 群晖反代）并启用 HTTPS，勿用 HTTP 明文传密码。
- 适合家庭 / 小团队自用；如需公网多租户使用，建议再加注册开关、密码重置与登录限流。
- SQLite 并发能力有限，已限制为单连接串行写入，适合个人量级（几千条记录无压力）。
- 想换数据库（MySQL / PostgreSQL）时，替换 `sqlite-jdbc` 依赖、数据源配置，并把 `RETURNING id` 改回自增主键回填即可，业务代码无需改动。

## Roadmap

- [ ] 定投计划与提醒
- [ ] 历史净值曲线与年度收益对比
- [x] 多用户与登录鉴权（账户 + 数据隔离）
- [x] 添加股票时代码 / 名称自动补全
- [x] 持仓标签与标签筛选
- [x] 持仓下钻到单股交易 / 分红明细
- [x] 按市场配置费率并自动算佣金 / 印花税 / 过户费（含最低佣金，ETF / 基金与股票独立）
- [x] 模拟加仓 / 减仓并预览成本价变化

## License

[MIT](LICENSE) © 2026 Lonelyzd
*（内容由AI生成，仅供参考）*
*（内容由AI生成，仅供参考）*
