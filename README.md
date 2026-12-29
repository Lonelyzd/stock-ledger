---
AIGC:
    Label: "1"
    ContentProducer: 001191440300708461136T1XGW3
    ProduceID: f0e358d1719b1d5ef499f9b2d6c9d1dd_842c6ab8fab111f1aa13525400ffa3eb
    ReservedCode1: SI7oLnNafmUQEl2tya4M7Stq6sPaF5ASYIMj3aRI/3IkwCcLPO881OnB8Ey05LPCUGNsTrc9kFGI14IPbdrlAKviqTx8JreMoqzm5yyHhTyT1ALAXepeyLZ5QqKgfbzk6zZH+WscK95oLloVmQQLFG5hZUbgka+gKa3ACkS65XGanDgBUcTF0R2dZTY=
    ContentPropagator: 001191440300708461136T1XGW3
    PropagateID: f0e358d1719b1d5ef499f9b2d6c9d1dd_842c6ab8fab111f1aa13525400ffa3eb
    ReservedCode2: SI7oLnNafmUQEl2tya4M7Stq6sPaF5ASYIMj3aRI/3IkwCcLPO881OnB8Ey05LPCUGNsTrc9kFGI14IPbdrlAKviqTx8JreMoqzm5yyHhTyT1ALAXepeyLZ5QqKgfbzk6zZH+WscK95oLloVmQQLFG5hZUbgka+gKa3ACkS65XGanDgBUcTF0R2dZTY=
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
- **持仓管理**：记录股票代码、名称、市场、币种、当前价，现价支持表格内直接改；持有页按「持仓中 / 已清仓」分段展示，已清仓股票单独列出不混排（见下文「持有页：持仓中 / 已清仓分段」）。
- **现价自动获取**：添加股票时自动拉取现价，持仓页支持一键批量刷新，也支持页面加载时静默刷新（见下文「现价自动获取」）。
- **代码联想**：添加股票时输入代码 / 名称 / 拼音首字母，自动带出对应代码、名称、市场与币种（见下文「代码 / 名称自动补全」）。
- **持仓标签**：给股票打自定义标签（如 白酒 / 新能源 / 长期持有），持仓页按标签筛选，点表格里的标签即可切换（见下文「持仓标签」）。
- **持仓分组**：每只股票可归到单选分组（如 养老仓 / 红利仓），持仓页顶部按分组汇总市值、成本、累计盈亏与年分红，点分组卡片即筛选；表格内可直接改分组或新建分组。
- **年度分红测算**：按「每股年分红 × 持仓股数」估算年分红、组合股息率、月均分红与 10 年复投倍数；每股年分红可手填，留空则按近 12 个月实收分红净额自动推算，明细弹窗标注每个数字的来源（手填 / 实收 / 待补）。
- **分红覆盖**：把话费、水电燃气、房贷房租等固定支出设成月度目标，年化分红覆盖后自动点亮，并提示距离下一个目标还差多少分红（见下文「分红看板」）。
- **分红日历**：按到账月份把分红铺到 12 个月上，支持跨年切换、按月/按股票两种汇总、待发放标记与日历内直接编辑；人民币口径单独汇总，外币并列展示不折算（见下文「分红日历」）。
- **分红税豁免**：按 FIFO（先进先出）逐笔还原每批股票的买入日期，判断每次分红除权当时各批持股适用税率（≤1 个月 20% / >1 个月且 ≤1 年 10% / >1 年免征），并给出当前可免税卖出的股数。**只有参与过分红的股份才涉及股息红利税**：未参与分红的股份（除权日之后才买入、或除权时未被本次分红覆盖）卖出不计税，全部计入可免税股数（无任何分红记录的股票是其自然特例，剩余持仓全部免税）；参与过分红的股份才按今天判定是否已满 1 年。持有页顶部「可免税卖出」提醒条、持仓表「可免税」列与单股明细分档提示，弹窗展示逐笔分红判定与 FIFO 批次（见下文「分红税豁免」）。
- **持仓下钻**：页面以持仓为主视图，点股票名称在当前页进入该股明细，点行尾「明细」则在当前标签页内进入该股明细子页（地址变为 `/?stockId=<id>`，可刷新 / 前进后退），交易记录与分红记录都在这一层查看，不再与持仓平级做 Tab（见下文「持仓 → 明细下钻」）。
- **交易流水**：买入 / 卖出，记录成交价、数量、佣金、印花税、其他费用。
- **费率设置**：按**市场**分别配置买入 / 卖出佣金费率、印花税率、过户费率与最低佣金，ETF / 场内基金走「基金」这一组，与股票费率完全独立；记交易时按该股票所属市场自动匹配费率算费（见下文「费率设置与自动算费」）。
- **分红记录**：每股分红、股数、扣税，自动算税后金额。
- **全部流水**：需要跨股票查看时，持仓页「全部流水」可打开全账户交易 / 分红总账，点股票名还能回到该股明细。
- **成本核算**：支持三种口径，账户级一键切换 —— 加权平均（默认，卖出按均价结转并结算已实现盈亏）、摊薄成本（卖出净收入冲减剩余成本）、分红摊薄（卖出净收入 + 累计分红净额一起冲减成本），见下文「成本口径」。
- **成本变动曲线**：持仓列表与个股明细的每股成本可点击，弹出逐笔成交后的成本折线与明细表，口径跟随账户设置，见下文「每股成本变动曲线」。
- **模拟加减仓**：单股明细页「模拟加减仓」可按指定价格 / 数量试算买卖后的成本价、持仓成本、市值、浮动与已实现盈亏变化，费用口径与真实下单一致，只算不写库。
- **收益统计**：分币种汇总总市值、持仓成本、浮动盈亏、已实现盈亏、分红净额、累计盈亏、收益率。
- **分红回本进度**：按「累计分红净额 ÷ 净投入」计算，持仓表显示进度条，个股明细与组合汇总同步展示；只看现金进出，与成本口径无关。
- **税费统计**：首页每张汇总卡展示累计交易税费（佣金 + 印花税 + 过户费），并在下方拆分佣金、印花税、过户费与红利税；单股明细页同样展示该股累计税费与拆分，口径为全部买入、卖出交易实付费用累加。
- **数据导出**：JSON 全量备份（可回导）、交易 CSV、分红 CSV。**备忘录（`memo` 表）不参与导入导出**，备份文件与回导都不会包含或改动备忘。
- **离线可用**：Vue 与 Element UI 静态资源随包内置，不依赖 CDN。
- **单文件存储**：SQLite，备份就是拷一个 `.db` 文件。
- **心选（自选列表）**：只跟踪现价、不记成本的观察池，支持代码 / 名称联想添加、现价批量刷新、表格内改价（含当日日期）、分组管理、目标价双模式（按目标价 / 按目标股息率）与目标变更留痕、股息率网格（全局模板 + 单股专属，高息区标买入、低息区标卖出）、估值水位计、只需一眼看「还差多少到目标价」，当现价跌到或低于目标买入价时顶部「买入到价提醒」条与整行红底高亮、现价仍高于目标但差距在 3% 以内的「临近」整行橙底提示（到价 / 临近条目自动排在表格最前）、分批建仓规划（计划总投入 + 最多 20 批触发价与执行进度），并可一键「转记持仓」把现价带入持仓表单；代码 + 市场唯一，跨市场可并存（见下文「心选与移动端导航」）。
- **备忘录**：记录「哪只股票在什么价位买入 / 卖出」的待办清单，可建多条、可设有效期（留空为长期有效）、可标记待办 / 已完成 / 已取消；到价与过期在页面顶部提醒，点击回到编辑（见下文「备忘录」）。
- **移动优先卡片化界面**：橙色主题（主色 `#FF6B35`），底部固定毛玻璃五 Tab 导航 —— 心选 / 持有 / 备忘 / 罐罐 / 我的；桌面端保留左侧栏与宽表布局，窄屏自动切卡片列表（见下文「心选与移动端导航」）。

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

> 容器入口会先尝试把挂载目录的属主修正为容器内 `app` 用户再降权运行；若宿主机目录由 root 创建、或 Windows/macOS 挂载盘不支持 `chown`，会自动回退为容器内 root 运行，无需手动 `chmod`。Linux 宿主机也可预先执行 `sudo chown -R 10001:10001 ./data` 以保持非 root 运行。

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

更早的带账户库（缺 `stop_profit_ratio / stop_loss_ratio` 等止盈止损列）启动时同样由 `SchemaMigration` 幂等补列，原有固定止盈止损价保留，比例为空。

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

## 持有页：持仓中 / 已清仓分段

持有页（底部 Tab「持有」）的表头右侧有「持仓中 / 已清仓」分段切换，按 `StockMetrics.hasOpenPosition`（持仓数量 > 0）把股票分成两段独立展示，**两段永不混排**，默认停留在「持仓中」。

- **分段切换**：两个按钮各自带当前只数徽标（`openStockCount / closedStockCount`），切换即更换表格数据源（`visibleStocks`）并重算表格布局。
- **筛选候选按段聚合**：标签、分组、市场三个下拉（`holdingTagOptions / holdingGroupOptions / holdingMarketOptions`）只列出当前段实际存在的候选——标签按出现次数降序、空分组归「未分组」、空市场归「未分类」且均排最后，避免出现只在另一段存在的分组 / 市场导致筛出空表。
- **切段清理**：从一段切到另一段时，若已选的分组 / 市场 / 标签在目标段不存在会被自动剔除（`switchHoldingStatus`）；工具栏提示与「已筛选：显示 N / M 只」的分母（`holdingTotal`）随段切换，空表文案按段区分（`holdingEmptyText`）。
- **看板口径**：后端口径同样按在持仓统计 —— `DividendAnalyticsService` 的 `computeForecast`、`groupsFrom`、`marketsFrom` 跳过已清仓股票（只清仓股票的市场 / 分组不再出现在分布卡片里、不计入「N 只」），`knownGroups / knownMarkets` 仍保留其名称作为候选；`PortfolioResponse.summary.stockCount` 仍含全部股票，`positionCount` 为在持仓只数。
- **清仓段隐藏非适用内容**：「已清仓」分段下不显示止盈止损提醒条与「收息概览」看板（已清仓股票没有止盈止损距离、不产生未来分红），分红日历与「全部流水」不受分段影响，历史分红照常可查。
- **行内表现**：持仓表股票列与单股明细顶部保留 `已清仓` 标签（清仓段表格行内不再重复显示该标签），现价输入框对已清仓股票禁用，止盈止损提醒条（`targetAlerts`）跳过已清仓股票。
- **两段指标不同**（`StockMetrics` 新增字段 `firstBuyDate / closedDate / holdingDays / avgSellPrice`）：
  - **持仓中**列：股票 / 标签 / 分组 / 现价 / 止盈止损 / 持仓 / 成本口径（`costBasisLabel`，点开每股成本变动）/ 持仓成本 / 市值 / 浮动盈亏 / 已实现 / 分红净额 / 分红回本 / 年分红(预估) / 累计盈亏 / 收益率 / 操作。
  - **已清仓**列：股票 / 标签 / 分组 / **清仓日期**（`closedDate`，最后一笔把持仓卖到 0 的成交日）/ **持有天数**（`holdingDays`，清仓日期 − 首次买入日期 `firstBuyDate` 的自然日，悬浮显示首买 → 清仓）/ **卖出均价**（`avgSellPrice`，Σ卖出金额 ÷ Σ卖出股数，未扣费用，4 位小数）/ **累计买入**（`buyCash`，含费用）/ **累计卖出**（`sellCash`，已扣费用）/ **净投入**（`netInvest`）/ 已实现 / 分红净额 / **交易税费**（`feeTotal`，悬浮显示佣金 / 印花税 / 过户费）/ 累计盈亏 / 收益率 / 操作。现价、止盈止损、持仓、成本口径、持仓成本、市值、浮动盈亏、分红回本、年分红(预估) 这些只在持仓才有意义的列在清仓段不展示（换列用 `<el-table :key="'holdings-' + holdingStatus">` 触发重渲染并 `relayoutTables()`）。复仓（清仓后再买入）时 `closedDate` 重新置空，回到持仓口径。
  - **单股明细页**同理：`activeStock.hasOpenPosition` 为真时统计块展示现价 / 持仓 / 成本口径 / 持仓成本 / 市值 / 浮动盈亏 / 已实现 / 分红净额 / 净投入 / 分红回本 / 累计盈亏 / 收益率 / 交易税费 / 分红税；已清仓时改为 清仓日期 / 持有天数 / 卖出均价 / 累计买入 / 累计卖出 / 净投入 / 已实现 / 分红净额 / 累计盈亏 / 收益率 / 交易税费 / 分红税，工具条隐藏「卖出 / 刷新现价 / 模拟加减仓」（保留买入 / 登记分红 / 编辑股票，便于重新建仓）。
- **窄屏**：≤ 768px 下状态分段独占一行、两段等宽居中（样式见 `style.css` `.status-switch`）。
- **列排序**：持仓表所有数据列（24 列，操作列除外）支持点击表头排序，`sortable="custom"` 由前端在 `visibleStocks` computed 内重排，后端 `ORDER BY market, code` 保持为取消排序后的默认序。单击表头按「升序 → 降序 → 取消」轮转；排序为前端内存态 `holdingSort`（不写 localStorage），切换分段时自动复位（表格按 `:key="'holdings-' + holdingStatus"` 重建，箭头同步复位）。空值（`null` / 空串 / `NaN` / 未分组 / 无标签 / 可免税 0 / 年分红 0）无论升序降序恒排最后，同值保留后端默认相对序；数值按大小、日期按 `YYYY-MM-DD` 字典序、文本按`localeCompare(…, 'zh-CN')` 中文拼音序（拼音相同再按字符码兜底）。派生列排序键：标签取 `tags.join('、')`、可免税取 `taxExemptionByStockId[id].exemptShares`（>0 才有效）、年分红(预估)取 `forecastById[id].annualDividend`（>0 才有效）、成本口径列取 `avgCost`、止盈止损复合列取 `stopProfitPrice`。「已清仓」分段同样可排序（清仓日期 / 持有天数 / 卖出均价 / 累计买入 / 累计卖出 / 净投入 / 交易税费 等列）。表头箭头激活色为品牌橙 `--brand`，已排序列标题高亮 `--brand-dark`，表头标题单行不换行（`style.css` `.holdings-table` 段）。

## 分红看板

持仓页顶部一排三张卡片，数据来自一次 `GET /api/dividends/dashboard`（一次装配持仓、分红、目标，避免前端连打三次接口）。

> 看板口径：年度分红测算、分红覆盖、持仓分组与市场分布**只统计在持仓股票**（`hasOpenPosition = true`）；已清仓股票不产生未来分红，不进入测算明细与分组 / 市场分布。12 个月收息柱状图按历史分红记录统计，已清仓股票当年已发生的分红仍照常入账。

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

## 持有页收息概览与止盈止损

持仓页顶部「收息概览」看板整体可收起 / 展开（**默认收起**，仅显示标题行「收息概览 + 年度目标 + 展开按钮」，避免看板把持仓表挤到首屏之外），由三张卡片组成，数据仍来自一次 `GET /api/dividends/dashboard`：

**1. 年度收息目标**（`dashboard.target`，即 `DividendTargetResponse`）

- 目标值存 `user_prefs.annual_dividend_target`（账户级，按 `user_id` 隔离），`PUT /api/settings/annual-dividend-target` 保存，`GET /api/settings` 一并回读。负数返回 `400 "年度收息目标不能为负"`，`0` 归为 `null` 即未设置；保存目标时用 UPSERT，**不覆盖同表的 `cost_basis`**。
- 计算口径：预计全年 = 分红测算的人民币年分红；`receivedThisYear` = 12 个月收息柱状图里「已到账」之和；`remaining = max(0, 预计 − 已到账)`。
- 目标已设置时给出 `achieved`（预计 ≥ 目标）、`gap`（未达成时为目标缺口，达成时为 0）、`progress`（预计 ÷ 目标）、`requiredPrincipal`（缺口 ÷ 组合股息率，已达成或息率为 0 时为 `null`）、`targetMonthly`（目标 ÷ 12）；未设置目标时除 `estimated / receivedThisYear / remaining / portfolioYield` 外均为 `null`。
- 看板文案：显示进度条、预计 / 目标金额与百分比、缺口或「已达成目标」、本年已到账、年内待收、目标月均、组合息率、还需本金约；未设目标时显示「设置年度收息目标」入口。

**2. 12 个月收息柱状图**（`dashboard.monthlyDividends`，固定 12 条 `MonthlyDividend`）

- 只统计**当前自然年**、**人民币币种**股票的分红；归月日期取到账日 `payDate`，缺失时回退除权日 `exDate`；外币与非本年记录跳过。
- 每条给出 `month(1..12) / label("1月") / receivedNet / pendingNet / count / pendingCount`：到账日 ≤ 今天计入「已到账」，晚于今天计入「待发放」，两者在柱子上分段堆叠（已到账实心、待发放浅色），鼠标悬停显示金额；高度按全年单月最高值归一化。
- 当前月份高亮标注，柱子下方给出月份简称。

**3. 止盈止损**（`stocks.stop_profit_price / stop_loss_price / stop_profit_ratio / stop_loss_ratio`，指标里的 `stopProfitPrice / stopLossPrice / stopProfitRatio / stopLossRatio / dilutedDividendCost / stopProfitDistance / stopLossDistance / stopProfitHit / stopLossHit`）

- **每侧二选一**：可选**固定金额**（`stopProfitPrice / stopLossPrice`，原币种）或**成本比例**（`stopProfitRatio / stopLossRatio`，按「分红摊薄每股成本」的倍数）。弹窗里比例输入框默认预填止盈 `1.025`、止损 `0.975`（未配置该侧时；仅切到「成本比例」才生效，仍可清空或改成任意值）。同侧同时传固定价与比例时以比例为准并清空固定价；传 `null` 或 `0` 表示清除该侧。旧 4 参入口只写固定价，传 `null` 比例会清除已有比例。
- **比例口径固定为「分红摊薄每股成本」**（与用户 `user_prefs.cost_basis` 偏好解耦）：`(累计买入支出含费 − 累计卖出净收入 − 累计分红净额) ÷ 持股数`，4 位 `HALF_UP`，可为负；仅持仓中（`quantity > 0`）有值，空仓为 `null`。
- **生效目标价**：比例模式为 `分红摊薄每股成本 × 比例`（4 位 `HALF_UP`），缺成本（空仓）时生效价为 `null`；`StockMetrics.stopProfitPrice / stopLossPrice` 始终是生效目标价，另回传 `stopProfitRatio / stopLossRatio / dilutedDividendCost` 供前端标注来源（如 `（成本×1.025）`）与弹窗预览。
- 写入：`POST /api/stocks`、`PUT /api/stocks/{id}` 可带两个价格与两个比例；持仓表「止盈止损」列的「设置止盈止损」或提醒条打开弹窗，走独立接口 `PATCH /api/stocks/{id}/targets`（只改止盈止损四列，不动其它字段）；止盈止损弹窗与股票弹窗里每侧都可在「固定金额 / 成本比例」间切换，比例模式显示换算预览「分红摊薄成本 X × 比例 ≈ 价格」，无持仓成本时提示暂不换算。
- 校验：比例负数返回 `400 "止盈比例不能为负" / "止损比例不能为负"`，固定价负数返回 `400 "止盈止损价不能为负"`；`0` 归为 `null`（未设置 / 清除该侧）。距离 = (生效目标价 − 现价) ÷ 现价，止盈为正、止损为负，保留 6 位；仅当持仓数量 > 0 且现价 > 0 时计算距离与命中，空仓时距离为 `null`、命中为 `false`（比例配置仍保留）。
- 命中：`stopProfitHit = 现价 ≥ 止盈价`，`stopLossHit = 现价 ≤ 止损价`。
- 提醒条：未筛选时列出**已触及**或**距触发 ≤ 3%** 的持仓（`targetAlerts`），比例模式的提示文案带来源后缀如「止盈价 10.25（成本×1.025）」，点击可直接打开该股的止盈止损弹窗；**提醒条默认收起**，仅显示头部「止盈止损提醒 + 共 N 条 + 展开/收起」，避免提醒过多时挤压下方持仓表格；表格单元格分两行展示止盈 / 止损价、比例标注（`×1.025`）与距触发百分比，命中时标签高亮；仅有比例而无成本（如清仓）时显示「成本×比例」占位。
- 备份：JSON 导出 / 导入携带 `stopProfitRatio / stopLossRatio`，旧备份缺字段按空处理。
- 账户隔离：`updateStockTargets` 先按 `(user_id, id)` 校验股票归属，跨账户修改返回 `404`。

**4. 市场分布与市场筛选**（`dashboard.markets`，即 `HoldingsMarketResponse`）

- 按 `stocks.market` 归并，空市场归入「未分类」并排在最后；每个市场给出股票数，以及按币种的市值、成本、累计盈亏、年分红（不做汇率折算），另返回 `knownMarkets`（不含未分类）与 `unclassifiedLabel = "未分类"`；只统计在持仓股票（见上「持有页：持仓中 / 已清仓分段」）。
- 看板卡片的「市场」chip 点击即按该市场筛选持仓表（与标签、分组筛选为**与**关系），工具栏下拉同步可单独切换，多个条件生效时提示「已筛选：显示 N / M 只」+ 一键「清空筛选」。

**5. 布局与响应**

- 窄屏（≤ 768px）下持有页不再固定视口：`fitView` 对持有页返回 `false`，页面回退自然滚动，持仓表按内容高度展示（避免上方筛选 + 看板把表格压成 1px）；筛选下拉两列排布、`toolbar-tip` 占满整行、概览默认收起可手动展开。
- 桌面端保持「页面不滚动、表格内部滚动」的固定视口布局；窗口尺寸变化时 `viewportWidth` 同步更新并触发 `relayoutTables()`。

**接口补充**：`PUT /api/settings/annual-dividend-target`、`PATCH /api/stocks/{id}/targets`，详见下方接口一览。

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

## 分红税豁免

A 股股息红利所得税按持股期限差异化征收，本功能按 FIFO 逐笔还原买入日期，回答「哪只股票在分红前已持有超过 1 年、当前有多少股卖出可免征分红税」。核心口径是：**只有实际参与过分红的股份才涉及股息红利税**；未参与分红的股份（除权日之后买入、或除权当时未被本次分红覆盖）卖出直接免税，不受持股满 1 年限制。数据来自只读聚合接口 `GET /api/dividends/tax-exemption`，不新增表结构。

- **税率规则（含边界）**：持股 ≤ 1 个月（含）按分红额 20% 计税；> 1 个月且 ≤ 1 年（含）按 10% 计税；> 1 年免征（0%）。持有期限用自然月 / 自然年比较（`plusMonths(1)` / `plusYears(1)`，见 `DividendTaxExemptionService.tierAt`），不是固定 30 / 365 天；恰好满 1 个月仍属 20% 档，恰好满 1 年仍属 10% 档，严格超过 1 天才免征。
- **FIFO 还原**：交易按 `(trade_date, id)` 升序回放：买入入队批次 `(buyDate, remainingQty)`，卖出从队首依次扣减（卖出超过持仓时不报错，扣到队列空为止）；非法日期 / 非法方向 / 非正股数的交易跳过。
- **分红判定时点**：以除权日 `exDate` 为判定时点，只回放 `trade_date < exDate` 的买卖 —— 除权日当天买入不享有本次分红，当天卖出仍享有。`exDate` 缺失或非法时回退到账日 `payDate` 并标记 `dateAssumed=true`；两者都无法解析则整笔按 20% 兜底（股数全部计入 `unmatchedShares`）。
- **分红股数分摊**：按 FIFO 顺序覆盖当时持仓的各批次（先覆盖最早买入的批次），每批按其 `buyDate` 与判定日期的档位分别计入 `tier1Shares / tier2Shares / tier3Shares`；找不到买入批次的股数计入 `unmatchedShares` 并按 20% 兜底。四档股数之和 = 该笔 `quantity`。
- **金额算法**：`gross = perShare × quantity`；`tier1Tax = perShare × (tier1Shares + unmatchedShares) × 20%`、`tier2Tax = perShare × tier2Shares × 10%`，每档各自 2 位四舍五入后相加为 `estimatedTax`；`taxSaved = gross × 20% − estimatedTax`（相对 20% 顶格征收的节省额）；`taxDiff = recordedTax − estimatedTax`（手填税与估算税的差额）。
- **参与分红事件（`Event`）**：每次分红依据除权当时 FIFO 覆盖结果产生一条事件 `(date, covered)`，其中 `covered = quantity − unmatchedShares`，即该次分红实际覆盖到的股数；除权时点无法解析的股数累加为一条无日期事件，排在时间线最后。
- **单次时间线回放**：把现有交易与参与分红事件按日期归并、**单次回放**（同一日期先处理交易、再处理该日分红覆盖）。买入入队批次 `Lot(buyDate, remainingQty, entitledHead)`；卖出从队首扣减 `remainingQty`，同时扣减 `entitledHead`（批次内先消耗已参与分红的前缀）；分红事件把 `covered` 依次补到各批的 `entitledHead`（上限为该批剩余股数）。这样除权日之后买入的新批次 `entitledHead=0`，标记为「未参与分红」。
- **当前可免税卖出股数**（`exemptShares` 等）：回放结束后对每个剩余批次，`entitled = min(remainingQty, entitledHead)`、`notEntitled = remainingQty − entitled`。
  - **未参与分红的部分**（`notEntitled`）：卖出不涉及股息红利税，**全部计入 `exemptShares`**（同时计入 `notEntitledShares`），不受持股满 1 年限制；
  - **参与过分红的部分**（`entitled`）：按 `today` 判定，`today` 严格晚于 `buyDate.plusYears(1)` 才计入 `exemptShares`；恰好满 1 年仍归 `midTermShares`（10% 档），≤ 1 个月归 `shortTermShares`（20% 档）。
  - 批次行 `BatchRow(buyDate, remainingQty, holdingDays, entitledQty, tier, exemptByToday)`：`entitledQty` 为该批参与过分红的股数（`remainingQty − entitledQty` 股未参与分红）；`entitledQty = 0` 时 `tier = "exempt"`、`exemptByToday = true`；整只股票没有任何分红记录时 `noDividendRecord=true`，所有剩余批次 `entitledQty=0` → 全部免税（`shortTermShares / midTermShares` 恒为 0）。已清仓股票 `quantity=0`、`exemptShares=0`、`batches` 为空（无分红记录股票仍标记 `noDividendRecord=true` 但不计入 `exemptStockCount`），但历史分红判定仍保留。
- **多币种**：金额按股票 `currency` 分组到 `Map<币种, 金额>`（空或空白归 `CNY` 并转大写），不做汇率折算；`totals.exemptShares / exemptDividendShares` 为跨币种直接相加的计数。
- **排序与范围**：股票行按 `exemptShares` 倒序、`taxSaved` 倒序、`code` 升序；分红行按有效日期（`exDate` 优先，否则 `payDate`）倒序、再按 `dividendId` 倒序；既无交易又无分红记录的股票跳过不返回。接口严格按 `userId` 隔离。
- **页面展示**：持有页顶部「可免税卖出（未参与分红 / 持股已超 1 年）」提醒条列出 `exemptShares > 0` 的股票（**默认收起**，头部显示「可免税卖出 + 共 N 只 + 分红税明细 + 展开/收起」，避免挤压持仓表；点击下钻该股明细，或点「分红税明细」打开弹窗）；持仓表持仓段新增「可免税」列；单股明细指标条新增「可免税卖出股数」（含 20% / 10% / 免征三档股数与未参与分红股数，无分红记录股票改示「无分红记录 · 当前剩余持仓全部免征」）；「分红税豁免明细」弹窗支持展开每只股票查看逐笔分红判定与 FIFO 批次（批次子表含「参与分红」列，`entitledQty = 0` 的批次档位显示「未参与分红」，并在股票列对无分红记录股票打「无分红记录」标签）。窄屏（≤768px）提醒条字号缩小、允许折行。
- **边界**：除权日当天买卖、部分卖出、多批持仓、无买入记录、清仓后保留历史、`exDate` 缺失回退、多币种分组、**除权后新买入的批次不参与扣税**（如建设银行：11-30 买入 100 股 → 12-11 除权分红 → 12-14 再买 100 股，后 100 股 `exemptShares` 直接免税、前 100 股仍按今天判档）、同一批次部分参与分红（除权覆盖 100 股后卖出 100 股先耗已参与分红的前缀，剩余 100 股转为未参与分红 → 免税）、老批已参与分红且已超 1 年与新批未参与分红同为免税、除权未覆盖的批次不参与扣税、老批参与分红但当前仍不满 1 年仍按 20% / 10% 计税、无分红记录股票全部持仓免税（含持股不足 1 年、部分卖出、已清仓）及有分红记录不满 1 年不免税等，均已由 `DividendTaxExemptionTest` 覆盖。

## 持仓 → 明细下钻

页面只有一个顶层视图「持仓」，交易记录与分红记录不再是同级 Tab，而是挂在具体股票下面：

- **进入明细**：点持仓表里的股票名称，在当前页进入该股明细层；点行尾「明细」按钮，则在当前标签页内 `history.pushState` 进入明细子页（地址变为 `/?stockId=<id>`，不新开浏览器标签页），支持直接刷新、收藏与浏览器前进 / 后退（`popstate` 同步视图）；明细层不展示顶部的总览卡片（市值 / 持仓成本等）与年度分红测算看板，只保留该股明细内容。面包屑显示 `持仓 / 股票名（代码）`，左上角「返回持仓」可回到完整持仓列表（同时清理地址栏 `stockId` 参数）。明细子页里若登录已过期，重新登录后仍会回到该股明细。
- **明细层内容**：顶部是该股指标条（现价、持仓、平均成本、持仓成本、市值、浮动盈亏、已实现、分红净额、累计盈亏、收益率、交易税费及拆分、分红税），现价可直接改；下方两个子 Tab 分别是该股的交易记录与该股的分红记录，买入 / 卖出 / 登记分红时股票自动锁定为当前这只。
- **全部流水**：仍需要跨股票翻账时，持仓页工具栏「全部流水」下拉可打开全账户交易记录 / 分红记录总账；总账里点股票名会下钻到对应个股明细。
- **前端实现**：视图状态只有 `view`（`holdings` / `stock` / `ledger`）、`activeStockId`、`detailTab`、`ledgerTab` 四个字段，`activeStockTrades` / `activeStockDividends` 由 `/api/portfolio` 已返回的全量流水按 `stockId` 过滤并按日期倒序得到，**不需要新增后端接口**。
- **表格滚动**：登录后的外壳（`.app-shell`）固定为 `100vh` 并禁止整页滚动；持仓、单股明细、全部流水视图（`.page-fit`）用 flex 布局把 `.content-card` 撑满剩余高度，表格设置 `:height="fitView ? '100%' : null"` 填满卡片内部剩余空间，数据过多时只在表体内部纵向滚动（表头固定、固定列同步）；切换视图或 Tab 后调用 `relayoutTables()` 触发 `el-table.doLayout()` 重算高度。**例外**：窄屏（≤ 768px）的持有页 `fitView=false`，页面回退 `page-scroll` 自然滚动，表格按内容高度展示。
- **边界**：下钻后刷新数据，若该股已被删除或换账户登录，会自动退回持仓列表；标签筛选、现价刷新、账户隔离的行为与改造前一致。

## 模拟加减仓

单股明细页工具栏的「模拟加减仓」用于**预测成交后的成本变化**，不产生任何交易记录。

- 输入：方向（加仓 / 减仓）、模拟价格（可一键填当前现价）、模拟数量。
- 费用：默认按该股票所属市场的费率自动试算（ETF 走「基金」费率，不收印花税与过户费）；也可取消勾选后手工填佣金 / 印花税 / 其他费用。关闭账户的自动算费开关时按 0 计。
- 输出：成交金额、费用明细，以及「模拟前 / 模拟后 / 变化」对照表 —— 持仓数量、成本价（即含费后的保本价）、每股成本变化（含本笔费用）、持仓成本、持仓市值、浮动盈亏、已实现盈亏。
- 每股成本变化（含本笔费用）= 模拟后每股成本 − 模拟前每股成本，已扣除本笔佣金 / 印花税 / 其他费用，保留 4 位小数；模拟后清仓或模拟前无持仓时为空。加权平均口径下卖出不改变每股成本（`0.0000`），摊薄口径卖出时手续费冲减净收入也会改变每股成本。
- 结果摘要另给出「费用对每股成本影响」= 含本笔费用的每股成本 − 同一笔按 0 费用试算的每股成本，只衡量本笔手续费本身的效应（买入为正；摊薄卖出按冲减方向可正可负；加权平均卖出为 0）；模拟后清仓时为空。
- 口径与真实记账完全一致：买入把成交金额与费用一并计入持仓成本，减仓按当前成本口径结转，全部卖出后成本价归零。

接口：`POST /api/stocks/{id}/simulate`，请求体 `{"side":"buy|sell","price":12.5,"quantity":100}`，费用字段可省略表示按费率自动试算；响应含 `avgCostDelta`（2 位小数的成本价变化）、`costPerShareDelta`（4 位小数，含费每股成本变化）与 `feeCostImpact`（4 位小数，费用对每股成本影响）。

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

## 分红回本进度

定义（与成本口径无关，只看现金进出）：

- `净投入 = 买入花销（含费用）− 卖出回收（已扣费用）`
- `分红回本进度 = 累计分红净额 ÷ 净投入`

展示位置：持仓表「分红回本」列（进度条 + 百分比，鼠标悬停显示分子分母）、个股明细指标条（净投入 / 分红回本）、顶部组合汇总卡片（按币种汇总）。

口径说明：

- 分红取税后净额（与「分红净额」一致），红利税已扣除。
- 进度可超过 100%，照实显示，进度条画满并转为成功色。
- 净投入 ≤ 0（卖出已收回全部投入）时分母无意义，不再计算进度，显示「已回本」；没有任何投入时显示「—」。
- 与分红摊薄成本的关系：持仓期间 `分红摊薄成本 = 净投入 × (1 − 进度) ÷ 持仓量`，进度 100% 时成本归零，与 `dilutedDividend` 口径自洽。
- 接口：`GET /api/portfolio` 中每只股票新增 `netInvest`、`dividendPayback`，`summary` 按币种给出同名字段；`dividendPayback` 为小数（0.4 表示 40%），净投入 ≤ 0 时为 `null`。

## 每股成本变动曲线

持仓表与个股明细里的「每股成本」可点击，弹出该股的成本折线：横轴按交易先后排列，纵轴是每次成交**之后**重算的每股成本，蓝点买入、红点卖出、绿点当前值，橙色虚线为现价参考。

- 数据来自 `GET /api/stocks/{id}/cost-history`，后端按时间顺序重放该股交易，逐笔复用同一套 `compute()` 计算，口径跟随账户设置（加权平均 / 摊薄 / 分红摊薄），因此曲线终点与持仓列表里的成本完全一致。
- 分红计入时点：按到账日（缺失时回退除权日）判断，只有不晚于某笔交易的分红才参与该笔之后的成本计算，不会回溯改写更早的点。
- 清仓后没有「每股成本」，该点为 `null`，前端在此处断开曲线；之后再买入会从新成本重新起线。
- 弹窗下方表格列出每笔的日期、方向、成交价、数量、成交后持仓、每股成本（下方小字为较上一笔的差价，正数红、负数绿，4 位小数）、持仓成本与已实现盈亏，当前值行高亮。
- 「较上一次成本的差价」= 本次 `costPerShare` − 上一行 `costPerShare`，由后端随每点下发 `costPerShareDelta`（4 位小数 `HALF_UP`）；首笔交易、清仓点（无每股成本）以及清仓后重新买入的首笔为空，与折线在清仓处断开保持一致。
- 未填现价时只画成本线，不画现价参考线（顺带修掉了 `normalizePrice` 传入 `null` 时的 NPE）。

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

## 备忘录

底部 Tab「备忘」是独立的买卖待办清单，只记「打算在什么价位做什么」，不产生交易、不影响持仓与分红统计，数据同样按 `user_id` 隔离。

- **多条独立**：每条备忘独立成行，同一只股票可以有多条不同方向、不同价位、不同有效期的记录；列表默认把待办排在最前，其余按创建时间倒序（`CASE status WHEN 'pending' THEN 0 ELSE 1 END, created_at DESC, id DESC`）。
- **字段**：股票代码、名称（可选「持仓股票」下拉直接选取持有中的股票，带入代码 / 名称 / 市场；也可在代码框自行输入，联想结果中持仓股票排在最前并带「持仓」标记）、市场（缺省 `A股`）、方向 `side`（`buy` 买入 / `sell` 卖出）、目标价位 `price`（必填、> 0，保留 4 位小数）、可选数量 `quantity`（> 0）、有效期 `expire_date`（`YYYY-MM-DD`，留空表示长期有效）、备注 `note`（≤ 500 字）。
- **状态**：`pending` 待办（新建缺省）/ `done` 已完成 / `canceled` 已取消。列表操作列在待办行给出「完成 / 取消」，在非待办行给出「恢复待办」，恒有「编辑 / 删除」；进入 `done` 时写入 `done_at`，非完成态清空 `done_at`。状态可由 `PATCH /api/memos/{id}/status` 单独切换，也可在编辑弹窗保存时一并提交。
- **有效期与过期提醒**：`expireDate` 早于今天且仍为 `pending` 的条目视为已过期，页面顶部「过期提醒」条列出（点击回到编辑弹窗），对应表格行浅红底高亮；已完成 / 已取消行灰字显示。有效期列在日期后标注剩余天数 / 今天到期 / 已过期 / 长期有效。
- **筛选**：页头分段切换 全部 / 待办 / 已完成 / 已取消，各段显示当前计数；过期数单独计数。
- **不参与导入导出**：`POST /api/import` 与 `/api/export/json`、`/api/export/trades.csv`、`/api/export/dividends.csv` 均不含备忘录（`ImportPayload` 仍只有 `stocks / trades / dividends`），备份导入不会清空或覆盖已有备忘。
- **表结构**：`memo(id, user_id, code, name, market, side, price, quantity, expire_date, status, note, created_at, updated_at, done_at)`，`user_id` 外键 `ON DELETE CASCADE`，索引 `idx_memo_user(user_id, status, expire_date)`；新库由 `schema.sql` 直接创建，旧库启动时 `CREATE TABLE IF NOT EXISTS` 幂等补建。

接口：`GET /api/memos` 返回 `{items: [...]}`；`POST /api/memos` 返回 `201 {"id": n}`；`PUT /api/memos/{id}` 整体更新；`PATCH /api/memos/{id}/status` 请求体 `{"status":"done|canceled|pending"}`；`DELETE /api/memos/{id}`。跨账户操作一律 404。

## 心选与移动端导航

- **心选定位**：自选观察池，跟踪代码、名称、市场、现价、价格日期、每股年分红（DPS）与目标配置，不记成本、不参与盈亏与分红统计。添加时输入代码 / 名称 / 拼音首字母联想，自动带出行情与当天日期；未填现价时自动取一次行情，取不到则留空待手填。
- **唯一约束**：`(user_id, code, market)` 唯一，同一代码在不同市场（如 A股 / 港股）可并存；重复添加返回 400，编辑自身不判重。
- **分组管理**：心选条目可归到单选分组（`wishlist.grp`，最长 16 字，空值即未分组），工具栏下拉按分组筛选，表格内下拉直接改分组或新建分组（`PATCH /api/wishlist/{id}/group`），顶部统计条展示总数与买入 / 合理 / 卖出档位数量。
- **目标价双模式**：每条心选可设 `targetMode`：
  - `price`（按目标价）：直接填目标买入价、目标卖出价；
  - `yield`（按目标股息率）：填目标股息率（%），由后端按 `目标价 = DPS × 100 ÷ 目标股息率` 实时换算目标价；当前股息率 `= DPS × 100 ÷ 现价`。
  - 表格「距目标还差」列直接给出 `buyGap / buyGapPct` 与 `sellGap / sellGapPct`（均为 `目标价 − 现价`）：**买入侧 `buyGap ≥ 0` 表示现价已跌到或低于目标买入价（已到价），`buyGap < 0` 为仍高于目标（还差）；卖出侧 `sellGap ≤ 0` 表示现价已涨到或高于目标卖出价（已到价），`sellGap > 0` 为仍低于目标（还差）**；编辑弹窗内实时预览换算结果与到价距离。
- **买入到价高亮**：心选页当现价跌到或低于目标买入价（`buyGap ≥ 0`）时，整行红底高亮，股票名旁显示红色「到买入价」徽章，顶部出现「买入到价提醒」条（列出每只已到价股票及「现价 ≤ 目标买入价」），工具栏统计条展示「已到价 N 只」；当现价仍高于目标买入价但差距在 3% 以内（`buyGap < 0` 且 `buyGapPct ≥ -3`，阈值 `WISHLIST_NEAR_PCT = 3`）时，整行橙底、橙色「临近买入价」徽章并列入提醒条（标「仅高 X%」）、统计「临近 N 只」。已到价 / 临近条目在表格中稳定排到最前（同组内保持原有顺序），点击提醒条任一股票可直接打开编辑弹窗调整目标买入价。
- **目标变更留痕**：新增（带目标或 DPS 时）、编辑、快捷改目标都会在 `wishlist_target_history` 追加一条快照（模式、目标买入 / 卖出价、目标股息率、DPS、来源、时间），行尾菜单「目标记录」可查时间倒序的完整变更史，账户间隔离。
- **股息率网格**：按股息率从低到高配置档位（最多 10 档，默认 `0% 低息区 / 3% 合理区 / 5% 高息区`），每个档位带动作 `buy / sell / hold`；后端取「不超过当前股息率的最高档位」作为信号，低于最低档按最低档，高股息率对应买入区、低股息率对应卖出区。支持**全局模板**（`PUT /api/wishlist/yield-grid`，传空数组恢复默认）与**单股专属档位**（`PUT /api/wishlist/{id}/yield-grid`，传空数组清空专属、回退全局），表格「股息率网格」列展示命中的档位标签及来源（`· 全局` / `· 专属`）。
- **估值水位计**：后端取近 250 个交易日收盘价（腾讯日 K，前复权优先），按 `percentile = clamp((现价 − 最低) × 100 ÷ (最高 − 最低), 0, 100)` 计算水位，样本不足 20 个交易日返回空；表格用进度条展示水位位置（≤30 低位绿色 / ≤70 中位橙色 / 其余高位红色）与近 N 日区间。
- **建仓规划**：为每条心选制定分批建仓计划，整份规划以 JSON 存于 `wishlist.build_plan`（旧库由 `SchemaMigration` 幂等补列），不建子表。一份规划含可选「计划总投入 `totalAmount`」（未填时自动取各批计划金额合计）、规划备注 `note` 与最多 20 个批次 `batches`：
  - 每批必填「触发价 `price`」（> 0，保存后按触发价**从高到低**排列）；计划金额 `amount`（≥ 0）与计划股数 `quantity`（> 0）至少填一项，只填股数时 `amount = 触发价 × 股数`（保留四位小数）。
  - 每批状态 `status` 为 `pending`（待执行）或 `done`（已执行）。`done` 必须填执行日期 `executedAt`（`YYYY-MM-DD`）；成交价 `executedPrice`、成交股数 `executedQuantity` 可选，未填成交价时默认取触发价。已执行金额 `executedAmount`：有正成交价与正成交股数时取 `成交价 × 成交股数`（四位小数），否则取计划金额；待执行批次为 0。
  - `totalAmount` 与 `batches` 均为空时视为清空规划（`build_plan` 置 NULL）；仅填总投入不拆批次同样有效。
  - 派生视图 `buildPlan`：`totalAmount / plannedAmount / note / updatedAt / totalCount / doneCount / doneAmount / remainingAmount / progressPct / nextPrice / nextAmount / nextGap / nextGapPct / nextIndex / batches`。`progressPct = doneAmount × 100 ÷ totalAmount`（一位小数，封顶 100，总投入非正时为 `null`）；`next*` 指向触发价最高（即排序后第一个）的待执行批次，`nextGap = nextPrice − 现价`、`nextGapPct = nextGap × 100 ÷ 现价`（现价缺失时为 `null`），`nextGap ≥ 0`（现价 ≤ 触发价）表示已到价，批次 `triggered` 同口径。
  - 表格「建仓规划」列展示建仓进度条、已执行批次数，以及下一批触发价与「还差多少 / 已到价」；工具栏统计条展示「已规划建仓 N 只」；行尾「更多 → 建仓规划」打开规划弹窗，可增删批次、切换执行状态、填成交信息并实时预览；弹窗底部可清空整份规划。
- **一键转持仓**：心选行尾「转记持仓」把代码、名称、市场、币种、分组、DPS 与当前价带入持仓表单，确认后落到持仓页，心选条目保留。
- **现价刷新**：支持单条拉取行情与整表批量刷新，返回 `total / updated / failed / failedCodes / asOf`，部分失败不影响成功项。
- **底部五 Tab**：移动端固定毛玻璃导航为「心选 / 持有 / 备忘 / 罐罐 / 我的」，其中「备忘」为买卖价位备忘录、「罐罐」为全账户流水总账、「我的」为设置与数据导入导出入口；登录页为橙色 Hero + 白卡片，含登录 / 注册双 Tab 与协议勾选弹窗。
- **窄屏适配**：`max-width: 768px` 下宽表自动切换为卡片列表，导航栏底部悬浮为 56px 圆角胶囊，主内容区预留底部安全间距，不与导航重叠。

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
| POST | `/api/stocks/{id}/simulate` | 模拟加仓 / 减仓，返回费用明细与成交前后快照（`before` / `after` / `avgCostDelta` / `costPerShareDelta` / `feeCostImpact` 等），不落库（需登录） |
| GET | `/api/stocks/{id}/cost-history` | 每股成本变动：逐笔成交后的持仓与每股成本，末尾附当前点（需登录） |
| PATCH | `/api/stocks/{id}/price` | 只更新现价 / 价格日期 |
| PATCH | `/api/stocks/{id}/group` | 只更新持仓分组，请求体 `{"group":"养老仓"}`，传空字符串表示移出分组 |
| PATCH | `/api/stocks/{id}/targets` | 只更新止盈止损配置，请求体 `{"stopProfitPrice":1800,"stopLossPrice":1300,"stopProfitRatio":1.025,"stopLossRatio":0.975}`；每侧固定价与成本比例二选一（比例非空非 0 时以比例为准并清空固定价），传空或 0 表示清除该侧；负数 400 |
| DELETE | `/api/stocks/{id}` | 删除股票（级联删除其交易与分红） |
| GET | `/api/settings` | 读取费率设置与年度收息目标：不带 `market` 返回 `{defaultMarket, markets, annualDividendTarget, settings}`（`settings` 按市场名分组）；带 `?market=基金` 只返回该市场（未配置则为默认值） |
| PUT | `/api/settings/annual-dividend-target` | 保存年度收息目标，请求体 `{"annualDividendTarget":60000}`；负数 400，0 归为未设置；返回 `{annualDividendTarget}`，不覆盖成本口径 |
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
| GET | `/api/dividends/dashboard` | 持有页看板聚合：一次返回 `forecast / coverage / groups / markets / target / monthlyDividends` 六块（需登录） |
| GET | `/api/dividends/calendar?year=` | 分红日历：按到账月份归档 + 年度/按股票汇总，`year` 缺省当前年 |
| GET | `/api/dividends/tax-exemption` | 分红税豁免：按 FIFO 还原每批买入日期、逐笔分红的 20% / 10% / 免征分档与估算税，以及当前可免税卖出股数（只有参与过分红的股份才计税；`exemptShares` = 未参与分红股数 `notEntitledShares` + 参与分红且持股已超 1 年股数；无分红记录股票全部持仓免税，`noDividendRecord=true`） |
| GET | `/api/dividends/forecast` | 只取年度分红测算 |
| GET | `/api/dividends/coverage` | 只取分红覆盖进度 |
| POST | `/api/dividends/goals` | 新增覆盖目标，请求体 `{"name":"话费","monthlyAmount":50}` |
| PUT | `/api/dividends/goals/{id}` | 修改覆盖目标（同名冲突返回 400） |
| DELETE | `/api/dividends/goals/{id}` | 删除覆盖目标 |
| GET | `/api/portfolio/groups` | 只取持仓分组汇总 |
| POST | `/api/import` | 导入 JSON 备份（合并模式） |
| GET | `/api/wishlist` | 心选列表：`items` 为派生视图（含 `currentYield / buyTargetPrice / sellTargetPrice / buyGap / buyGapPct / sellGap / sellGapPct / valuationPercentile / valuationLow / valuationHigh / valuationDays / gridAction / gridLabel / gridTierYield / gridSource`），另返回 `knownGroups / ungroupedLabel / yieldGrid / yieldGridCustom` |
| POST | `/api/wishlist` | 新增心选，返回 `201 {"id":n}`；可带 `group / dps / targetMode / targetBuyPrice / targetSellPrice / targetBuyYield / targetSellYield`；代码 + 市场重复返回 400 |
| PUT | `/api/wishlist/{id}` | 编辑心选（不与他条重复，改自身不冲突；目标有变化时写入变更记录） |
| PATCH | `/api/wishlist/{id}/price` | 只改现价 / 价格日期 |
| PATCH | `/api/wishlist/{id}/group` | 只改心选分组，请求体 `{"group":"养老仓"}`，传空字符串表示移出分组 |
| PATCH | `/api/wishlist/{id}/target` | 修改目标配置与 DPS：`{mode, targetBuyPrice, targetSellPrice, targetBuyYield, targetSellYield, dps, note}`，未传字段沿用原值，变化自动留痕 |
| GET | `/api/wishlist/{id}/target-history` | 目标变更记录，时间倒序 `{items: [...]}` |
| GET | `/api/wishlist/yield-grid` | 当前用户全局股息率网格 `{tiers, custom}`，未自定义时返回默认档位且 `custom=false` |
| PUT | `/api/wishlist/yield-grid` | 保存全局股息率网格：`{tiers: [{yield, action, label}]}`（最多 10 档，`yield` 非负、`action` 取 `buy / sell / hold`），传空数组恢复默认 |
| PUT | `/api/wishlist/{id}/yield-grid` | 保存单股专属档位，传空数组清空专属并回退全局 |
| DELETE | `/api/wishlist/{id}` | 删除心选 |
| POST | `/api/wishlist/refresh-prices` | 批量刷新心选现价，返回 `total / updated / failed / failedCodes / asOf` |
| PUT | `/api/wishlist/{id}/build-plan` | 保存建仓规划（整体覆盖）：`{totalAmount, note, batches:[{price, amount, quantity, status, executedPrice, executedQuantity, executedAt, note}]}`，返回 `{"ok":true}`；空请求体或总投入与批次均为空表示清空规划；列表 `GET /api/wishlist` 的 `items[].buildPlan` 返回派生视图 |
| GET | `/api/memos` | 备忘录列表 `{items: [...]}`，待办在前、其余按创建时间倒序；不参与导入导出 |
| POST | `/api/memos` | 新增备忘，返回 `201 {"id": n}`；`side` 取 `buy / sell`，`status` 缺省 `pending`，`expireDate` 可空 |
| PUT | `/api/memos/{id}` | 编辑备忘（整体更新）；不存在或非本账户返回 404 |
| PATCH | `/api/memos/{id}/status` | 只改状态，请求体 `{"status":"pending|done|canceled"}`；进入 `done` 写 `done_at`，其余清空 |
| DELETE | `/api/memos/{id}` | 删除备忘 |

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

十组测试（共 110 例，`mvn test` 实测 0 errors / 0 failures）：

- `PortfolioServiceTest`：Mockito 打桩仓储，验证成本与收益计算口径（买卖结转、分红扣税、清仓、收益率）。
- `FeeSettingsServiceTest`：真实 SQLite 内存库，验证按市场取默认值、A 股与基金（ETF）费率互不影响、同一市场重复保存只更新一行、ETF 别名归一为基金。
- `AccountIsolationTest`：真实 SQLite 内存库 + 真实 SQL，验证注册登录、用户名大小写不敏感、密码错误 401、两账户同名股票共存、跨账户读写 404、导出只含本账户数据。
- `CostHistoryServiceTest`：验证每股成本变动曲线逐笔成交后的持仓与成本口径。
- `DividendPaybackTest`：验证分红回本进度（累计分红净额 ÷ 净投入，含税费与部分卖出场景）。
- `DividendCalendarServiceTest`：验证分红日历按到账月份归档、待发放标记、多币种与账户隔离。
- `HoldingsBoardTest`：真实 SQLite 内存库，验证止盈止损距目标与固定价 0 / 负数 / 空仓规则、按分红摊薄成本的比例模式（`1.025` / `0.975` 换算生效价、分红摊薄后成本下降、与成本口径偏好解耦、固定价与比例二选一及比例优先、0 / 旧重载清除、负数 400、清仓保留比例但无生效价、账户隔离、导出导入透传比例）、年度收息目标进度与所需本金、12 个月收息聚合、分组/市场看板聚合、已清仓股票不计入分红测算与分组/市场统计（分组名 / 市场名仍保留为筛选候选、历史分红仍计入柱状图），以及清仓专属指标（首次买入日期、清仓日期取卖到 0 的那笔、持有天数按自然日、加权卖出均价、无买入记录 / 日期非法时的空值兜底、复仓后清仓日期重置）。
- `WishlistServiceTest`：真实 SQLite 内存库 + 行情桩，在既有 8 例回归（自动取价、无行情留空、代码 + 市场去重、跨市场并存、编辑自身不判重、账户隔离 404、改价日期规则、批量刷新部分成功）基础上新增 10 例：分组名归一与快捷改分组、目标价双模式换算与距目标差（买入 `buyGap ≥ 0` 为已到价、负数为还差；卖出 `sellGap ≤ 0` 为已到价；含临近边界 `buyGap < 0` 且 `buyGapPct ≥ -3` 的数据约定）、目标变化触发留痕与未变不留痕、目标与留痕的账户隔离、股息率网格全局模板与单股专属信号判定（含越界 400）、估值水位分位计算（含样本不足返回空）、建仓规划排序与进度、建仓规划空值兜底与清空、建仓规划现价缺失兜底、建仓规划校验与账户隔离（`triggered` 按 `gap = 触发价 − 现价 ≥ 0` 为已到价）。
- `DividendTaxExemptionTest`：真实 SQLite 内存库，21 例覆盖分红税豁免：20% / 10% / 免征三档边界（恰好满 1 个月 → 20%，满 1 个月 + 1 天 → 10%；恰好满 1 年 → 10%，满 1 年 + 1 天 → 免征）、FIFO 先耗最早批次、卖出先减最早批次后再分红、部分卖出保留老批免税、有分红记录的股票按今天判定当前可免税股数（含恰好满 1 个月 / 恰好满 1 年归 10% 档与 `holdingDays` 校验）、清仓保留历史分红判定但 `exemptShares = 0`、`exDate` 缺失 / 非法回退到账日与整笔 20% 兜底（`dateAssumed`）、`unmatchedShares` 兜底、除权日当天买入不享有 / 当天卖出仍享有、多币种分组与手填税差额、空股票跳过与账户隔离、**无分红记录股票全部剩余持仓计入免税**（持股不足 1 年、部分卖出、已清仓 `exemptShares = 0`，`noDividendRecord = true` 且批次 `tier = "exempt"`）、**有分红记录但当前不满 1 年仍为 0**（例外不适用于有分红记录的股票）、**除权日之后买入的新批次不参与扣税**（建设银行场景：11-30 买 100 → 12-11 除权 → 12-14 再买 100，后 100 股 `entitledQty = 0` 全额免税，前 100 股仍按今天判档）、**同一批次部分参与分红**（除权覆盖 100 股后卖出 100 股先耗已参与分红前缀，剩余 100 股转为未参与分红 → 免税）、**老批已参与分红且超 1 年与新批未参与分红同为免税**、**除权未覆盖的批次不参与扣税**（同批 100 股参与分红、`unmatchedShares = 50` 20% 兜底，新批 100 股免税）、**老批参与分红但当前仍不满 1 年仍计税**，以及 `tierAt` 自然月 / 自然年边界（含闰年 2 月 29 日）。
- `MemoServiceTest`：真实 SQLite 内存库，8 例覆盖备忘录：多条并存与排序（待办在前、其余按创建倒序）、状态缺省 `pending`、字段更新、状态切换与 `done_at` 维护（完成写时间、取消 / 恢复清空、保留原完成时间）、非法输入 400（方向 / 状态 / 有效期格式 / 价格缺失）、账户隔离（看不到、改不动、删不掉他账户备忘，均 404）、删除与重复删除 404、同一只股票多条不同价位 / 方向备忘。

> 在受限容器里跑 Mockito 可能报 `Could not self-attach to current VM`，属环境限制，本地 IDE 或 CI 上正常。只想验证编译可加 `-DskipTests`。

## 数据备份与恢复

- **在线备份**：页面右上角「导出 → JSON 备份（可回导）」。
- **文件级备份**：直接复制 `data/portfolio.db`。冷备请先停容器，避免拿到写了一半的文件。
- **恢复**：把备份的 `.db` 覆盖回 `data/portfolio.db` 后重启；或用「导入备份」按 JSON 合并回库（同代码同市场的股票会复用，交易与分红追加）。

## 项目结构

```
stock-ledger/
├── pom.xml
├── CHANGELOG.md         # 更新记录（每次改动追加，按日期倒序）
├── Dockerfile
├── docker-compose.yml
├── src/main/java/com/lonelyzd/stockledger/
│   ├── StockLedgerApplication.java
│   ├── common/          # 统一异常与错误响应
│   ├── db/              # 旧库自动迁移
│   ├── domain/          # Stock / Trade / Dividend / User / UserSettings / WishlistItem / WishlistTargetHistory / Memo
│   ├── dto/             # 请求体、指标、汇总、导入结构、心选派生视图与网格档位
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

## 更新记录

每次功能新增、行为调整与缺陷修复都会追加到根目录 [CHANGELOG.md](CHANGELOG.md)（按日期倒序，含标签约定与维护约定）。近期变更摘要：

- 2026-12-29：新增备忘录功能（多条备忘、股票 + 买卖方向 + 目标价位、可选数量、有效期与过期提醒、待办 / 已完成 / 已取消状态与筛选；底部新增第五个 Tab「备忘」；不参与导入导出）。
- 2026-12-28：持仓表（持有页）所有数据列支持点击表头排序（升序 → 降序 → 取消，空值置后，中文拼音序），表头箭头改为品牌橙。
- 2026-12-25：模拟加减仓新增「每股成本变化 / 费用对每股成本影响」；每股成本变动弹窗「每股成本」列新增较上一次成本的差价；持有页提醒条默认收起；止盈止损比例默认值 `1.025 / 0.975`；可免税股数计算修复。
- 2026-12-24：A 股分红股息免税提醒。
- 2026-12-23：心选到价高亮；止盈止损支持按分红摊薄每股成本比例换算。
- 2026-12-18：三种成本口径、模拟加减仓、每股成本变动弹窗、分红日历、分红回本进度、交易税费统计、息记看板、Docker 修复。
- 2026-12-17：首版打通账户体系、持仓下钻、标签、现价自动获取、代码联想、按市场费率与自动算费、分红方案自动获取。

## Roadmap

- [ ] 定投计划与提醒
- [ ] 历史净值曲线与年度收益对比
- [x] 多用户与登录鉴权（账户 + 数据隔离）
- [x] 添加股票时代码 / 名称自动补全
- [x] 持仓标签与标签筛选
- [x] 持仓下钻到单股交易 / 分红明细
- [x] 按市场配置费率并自动算佣金 / 印花税 / 过户费（含最低佣金，ETF / 基金与股票独立）
- [x] 模拟加仓 / 减仓并预览成本价变化
- [x] 心选（自选观察池）与一键转持仓
- [x] 心选分组 / 目标双模式（目标价、目标股息率）/ 目标变更留痕 / 股息率网格 / 估值水位 / 建仓规划 / 买入到价与临近高亮提醒
- [x] 移动优先卡片化界面 + 底部五 Tab 毛玻璃导航
- [x] 止盈止损双模式：固定金额或按分红摊薄每股成本的比例（如 1.025 倍）换算目标价
- [x] 分红税豁免：FIFO 逐笔还原买入日期，按除权时持股期限分档计税（20% / 10% / 免征）并给出当前可免税卖出股数
- [x] 备忘录：多条买卖价位备忘，支持有效期与过期提醒、待办 / 已完成 / 已取消状态

## License

[MIT](LICENSE) © 2026 Lonelyzd
*（内容由AI生成，仅供参考）*
*（内容由AI生成，仅供参考）*
*（内容由AI生成，仅供参考）*
