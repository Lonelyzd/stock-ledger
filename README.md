# Stock Ledger

> 自托管的股票持仓账本：记录买入、卖出、分红，自动算成本与收益。一个 jar + 一个 SQLite 文件，跑在自己的 NAS 或服务器上。

[![Java](https://img.shields.io/badge/Java-17-orange)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2-brightgreen)](https://spring.io/projects/spring-boot)
[![Element UI](https://img.shields.io/badge/Element%20UI-2.15-blue)](https://element.eleme.io/)
[![SQLite](https://img.shields.io/badge/SQLite-3-003B57)](https://www.sqlite.org/)
[![build](https://github.com/Lonelyzd/stock-ledger/actions/workflows/ci.yml/badge.svg)](https://github.com/Lonelyzd/stock-ledger/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-MIT-green)](LICENSE)

## 功能

- **持仓管理**：记录股票代码、名称、市场、币种、当前价，现价支持表格内直接改。
- **交易流水**：买入 / 卖出，记录成交价、数量、佣金、印花税、其他费用。
- **分红记录**：每股分红、股数、扣税，自动算税后金额。
- **成本核算**：移动加权平均成本，卖出时同步结转已实现盈亏。
- **收益统计**：分币种汇总总市值、持仓成本、浮动盈亏、已实现盈亏、分红净额、累计盈亏、收益率。
- **数据导出**：JSON 全量备份（可回导）、交易 CSV、分红 CSV。
- **离线可用**：Vue 与 Element UI 静态资源随包内置，不依赖 CDN。
- **单文件存储**：SQLite，备份就是拷一个 `.db` 文件。

## 技术栈

| 层 | 选型 |
| --- | --- |
| 后端 | Spring Boot 3.2.5 / Java 17 / Spring JDBC |
| 数据库 | SQLite 3（`sqlite-jdbc`） |
| 前端 | Vue 2.7 + Element UI 2.15（本地静态资源，无构建步骤） |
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

## 配置项

全部通过环境变量注入，无需改代码：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `PORT` | `8080` | HTTP 端口 |
| `DB_PATH` | `./data/portfolio.db`（容器内 `/data/portfolio.db`） | SQLite 文件路径，父目录会自动创建 |
| `JAVA_OPTS` | `-Xms128m -Xmx256m` | JVM 参数（Dockerfile 内默认） |
| `TZ` | `Asia/Shanghai` | 容器时区 |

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
- 所有金额保留 2 位小数，平均成本保留 4 位小数，收益率保留 6 位小数（前端展示 2 位百分比）。

## API

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/portfolio` | 持仓指标 + 分币种汇总 + 全部交易 + 全部分红 |
| POST | `/api/stocks` | 新增股票 |
| PUT | `/api/stocks/{id}` | 编辑股票 |
| PATCH | `/api/stocks/{id}/price` | 只更新现价 / 价格日期 |
| DELETE | `/api/stocks/{id}` | 删除股票（级联删除其交易与分红） |
| POST | `/api/trades` | 新增交易 |
| PUT | `/api/trades/{id}` | 编辑交易 |
| DELETE | `/api/trades/{id}` | 删除交易 |
| POST | `/api/dividends` | 新增分红 |
| PUT | `/api/dividends/{id}` | 编辑分红 |
| DELETE | `/api/dividends/{id}` | 删除分红 |
| GET | `/api/export/json` | 导出全量 JSON 备份 |
| GET | `/api/export/trades.csv` | 导出交易 CSV（UTF-8 BOM，Excel 可直接打开） |
| GET | `/api/export/dividends.csv` | 导出分红 CSV |
| POST | `/api/import` | 导入 JSON 备份（合并模式） |

请求示例：

```bash
curl -X POST http://127.0.0.1:8080/api/stocks \
  -H 'Content-Type: application/json' \
  -d '{"code":"600519","name":"贵州茅台","market":"A股","currency":"CNY","currentPrice":1520.5}'

curl -X POST http://127.0.0.1:8080/api/trades \
  -H 'Content-Type: application/json' \
  -d '{"stockId":1,"side":"buy","tradeDate":"2026-01-06","price":1480,"quantity":100,"commission":5,"stampTax":0}'
```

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
│   ├── domain/          # Stock / Trade / Dividend
│   ├── dto/             # 请求体、指标、汇总、导入结构
│   ├── repo/            # JdbcTemplate + SQLite
│   ├── service/         # 成本与收益计算、业务校验
│   └── web/             # REST 接口
├── src/main/resources/
│   ├── application.yml
│   ├── schema.sql
│   └── static/          # index.html / app.js / style.css / vendor/
└── data/                # 本地运行时生成（已 gitignore）
```

## 部署建议

- 这是**单用户、无认证**的自托管工具。不要直接暴露到公网；需要外网访问时请放在反向代理（Nginx / Caddy / 群晖反代）后面并加 Basic Auth 或接入统一鉴权。
- SQLite 并发能力有限，已限制为单连接串行写入，适合个人量级（几千条记录无压力）。
- 想换数据库（MySQL / PostgreSQL）时，替换 `sqlite-jdbc` 依赖、数据源配置，并把 `RETURNING id` 改回自增主键回填即可，业务代码无需改动。

## Roadmap

- [ ] 交易手续费模板（按券商费率自动算佣金 / 印花税）
- [ ] 定投计划与提醒
- [ ] 历史净值曲线与年度收益对比
- [ ] 多用户与登录鉴权

## License

[MIT](LICENSE) © 2026 Lonelyzd
