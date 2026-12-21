(function () {
    'use strict';

    // Element UI 的 UMD 包通常会自动安装，这里兜底一次，避免加载顺序问题
    if (window.Vue && window.ELEMENT && !window.Vue.prototype.$ELEMENT) {
        window.Vue.use(window.ELEMENT);
    }

    // 渲染阶段异常统一兜底：打印原始错误并提示，避免整页无声白屏
    if (window.Vue && window.Vue.config) {
        window.Vue.config.errorHandler = function (error) {
            if (window.console && console.error) {
                console.error('Vue error', error);
            }
            if (window.stockLedgerShowError) {
                window.stockLedgerShowError('渲染错误：' + ((error && error.message) || error));
            }
        };
    }

    // 401 统一回调，由 Vue 实例注册，用于切回登录界面
    var unauthorizedHandler = null;

    function request(url, options) {
        var config = {
            method: (options && options.method) || 'GET',
            headers: {},
            credentials: 'same-origin'
        };
        if (options && options.body !== undefined && options.body !== null) {
            config.headers['Content-Type'] = 'application/json';
            config.body = JSON.stringify(options.body);
        }
        return fetch(url, config).then(function (response) {
            var contentType = response.headers.get('content-type') || '';
            var parsed = contentType.indexOf('application/json') >= 0
                ? response.json()
                : response.text();
            return parsed.then(function (data) {
                if (!response.ok) {
                    var message = data && data.error ? data.error : '请求失败（HTTP ' + response.status + '）';
                    var error = new Error(message);
                    error.status = response.status;
                    var isAuthCall = url.indexOf('/api/auth/login') === 0
                        || url.indexOf('/api/auth/register') === 0;
                    if (response.status === 401 && !isAuthCall && unauthorizedHandler) {
                        unauthorizedHandler();
                    }
                    throw error;
                }
                return data;
            });
        });
    }

    function optionalNumber(value) {
        if (value === null || value === undefined || value === '') {
            return null;
        }
        var number = Number(value);
        return isNaN(number) ? null : number;
    }

    function toNumber(value) {
        if (value === null || value === undefined || value === '') {
            return null;
        }
        var number = Number(value);
        return isNaN(number) ? null : number;
    }

    function emptyToNull(value) {
        if (value === null || value === undefined) {
            return null;
        }
        var text = String(value).trim();
        return text === '' ? null : text;
    }

    /* 按日期字段倒序比较（日期为 YYYY-MM-DD 字符串，可直接比较），同日按 id 倒序 */
    function byDateDesc(field) {
        return function (a, b) {
            var left = emptyToNull(a[field]) || '';
            var right = emptyToNull(b[field]) || '';
            if (left !== right) {
                return left < right ? 1 : -1;
            }
            return (b.id || 0) - (a.id || 0);
        };
    }

    /* 金额统一四舍五入到分，与后端 BigDecimal HALF_UP 对齐 */
    function round2(value) {
        return Math.round((Number(value) + Number.EPSILON) * 100) / 100;
    }

    function todayString() {
        var now = new Date();
        var month = now.getMonth() + 1;
        var day = now.getDate();
        return now.getFullYear() + '-' + (month < 10 ? '0' + month : month) + '-' + (day < 10 ? '0' + day : day);
    }

    /* 解析明细深链参数：/?stockId=123，供「明细」在新页面打开时定位股票 */
    function parseStockIdFromQuery() {
        var search = window.location.search || '';
        if (search.charAt(0) === '?') {
            search = search.slice(1);
        }
        if (!search) {
            return null;
        }
        var pairs = search.split('&');
        for (var i = 0; i < pairs.length; i++) {
            var idx = pairs[i].indexOf('=');
            var key = idx >= 0 ? pairs[i].slice(0, idx) : pairs[i];
            var decodedKey;
            try {
                decodedKey = decodeURIComponent(key);
            } catch (e) {
                decodedKey = key;
            }
            if (decodedKey !== 'stockId') {
                continue;
            }
            var raw = idx >= 0 ? pairs[i].slice(idx + 1) : '';
            if (/^\d+$/.test(raw)) {
                return Number(raw);
            }
        }
        return null;
    }

    new Vue({
        el: '#app',
        data: function () {
            return {
                authChecked: false,
                authMode: 'login',
                authSubmitting: false,
                currentUser: null,
                authForm: { username: '', password: '' },
                authRules: {
                    username: [
                        { required: true, message: '请输入用户名', trigger: 'blur' },
                        { pattern: /^[A-Za-z0-9_]{3,32}$/, message: '3-32 位字母、数字或下划线', trigger: 'blur' }
                    ],
                    password: [
                        { required: true, message: '请输入密码', trigger: 'blur' },
                        { min: 6, max: 128, message: '密码长度 6-128 位', trigger: 'blur' }
                    ]
                },
                loading: false,
                saving: false,
                stocks: [],
                summary: [],
                trades: [],
                dividends: [],
                /* 视图层级：holdings=持仓列表，stock=单股明细（下钻），ledger=全部流水，calendar=分红日历 */
                view: 'holdings',
                /* ---------- 分红日历 ---------- */
                calendar: null,
                calendarLoading: false,
                calendarMode: 'month',
                selectedMonth: null,
                activeStockId: null,
                /* 明细页深链待打开：从新页面进入时，等账户数据加载后再定位到该股票 */
                deepLinkStockId: parseStockIdFromQuery(),
                /* 视口高度，用于计算数据表格的最大高度 */
                viewportHeight: window.innerHeight,
                detailTab: 'trades',
                ledgerTab: 'trades',
                tagFilter: [],
                markets: ['A股', '港股', '美股', '基金', '可转债', '其他'],

                stockDialogVisible: false,
                stockEditingId: null,
                lookupSeq: 0,
                quoteLoading: false,
                quoteTip: '保存时不填现价，会自动获取最新行情',
                priceRefreshing: false,
                stockForm: {
                    code: '',
                    name: '',
                    market: 'A股',
                    currency: 'CNY',
                    currentPrice: null,
                    priceDate: null,
                    note: '',
                    tags: []
                },
                stockRules: {
                    code: [{ required: true, message: '请填写股票代码', trigger: 'blur' }],
                    name: [{ required: true, message: '请填写股票名称', trigger: 'blur' }]
                },

                tradeDialogVisible: false,
                tradeEditingId: null,
                tradeForm: {
                    stockId: null,
                    market: 'A股',
                    side: 'buy',
                    tradeDate: todayString(),
                    price: null,
                    quantity: null,
                    commission: 0,
                    stampTax: 0,
                    otherFee: 0,
                    autoFee: true,
                    note: ''
                },
                tradeRules: {
                    stockId: [{ required: true, message: '请选择股票', trigger: 'change' }],
                    side: [{ required: true, message: '请选择方向', trigger: 'change' }],
                    tradeDate: [{ required: true, message: '请选择成交日期', trigger: 'change' }],
                    price: [{ required: true, message: '请填写成交价', trigger: 'blur' }],
                    quantity: [{ required: true, message: '请填写数量', trigger: 'blur' }]
                },

                /*
                 * 账户级费率设置：按市场维度存储，key 为市场名（A股 / 基金 / 港股 ...）。
                 * ETF 走「基金」这一组，与股票费率完全独立；费率为百分数，0.025 即万分之 2.5。
                 */
                settings: {
                    'A股': {
                        market: 'A股',
                        buyCommissionRate: 0.025,
                        sellCommissionRate: 0.025,
                        stampTaxRate: 0.05,
                        transferFeeRate: 0.001,
                        minCommission: 5,
                        autoFee: true
                    }
                },
                settingsLoaded: false,
                settingsDialogVisible: false,
                settingsSaving: false,
                /* 费率设置弹窗当前市场 Tab */
                settingsTab: 'A股',
                /* 弹窗内各市场的草稿表单，key 为市场名 */
                settingsForms: {},
                /* 底部共享的自动算费开关，对全部市场生效 */
                settingsAutoFee: true,
                /* 成本口径：average 加权平均 / diluted 摊薄成本 / dilutedDividend 分红摊薄 */
                costBasis: 'average',
                /* 弹窗内的成本口径草稿 */
                costBasisDraft: 'average',

                dividendDialogVisible: false,
                dividendEditingId: null,
                dividendForm: {
                    stockId: null,
                    market: 'A股',
                    exDate: null,
                    payDate: todayString(),
                    perShare: null,
                    quantity: null,
                    tax: 0,
                    note: ''
                },
                dividendRules: {
                    stockId: [{ required: true, message: '请选择股票', trigger: 'change' }],
                    payDate: [{ required: true, message: '请选择到账日期', trigger: 'change' }],
                    perShare: [{ required: true, message: '请填写每股分红', trigger: 'blur' }],
                    quantity: [{ required: true, message: '请填写股数', trigger: 'blur' }]
                },
                /* 分红方案自动获取：候选列表弹窗 */
                dividendPlanDialogVisible: false,
                dividendPlanLoading: false,
                dividendPlanItems: [],
                dividendPlanHint: '',

                /* ---------- 分红看板：年度测算 / 覆盖目标 / 持仓分组 ---------- */
                dashboard: { forecast: null, coverage: null, groups: null },
                /* 持仓列表的分组筛选，空串表示不筛 */
                groupFilter: '',
                /* 年度分红测算明细弹窗 */
                forecastDialogVisible: false,
                /* 分红覆盖目标维护弹窗 */
                goalDialogVisible: false,
                goalEditingId: null,
                goalEditForm: { name: '', monthlyAmount: null },
                goalForm: { name: '', monthlyAmount: null },
                goalSaving: false,
                goalRules: {
                    name: [{ required: true, message: '请填写目标名称', trigger: 'blur' }],
                    monthlyAmount: [{ required: true, message: '请填写每月金额', trigger: 'blur' }]
                },
                goalEditRules: {
                    name: [{ required: true, message: '请填写目标名称', trigger: 'blur' }],
                    monthlyAmount: [{ required: true, message: '请填写每月金额', trigger: 'blur' }]
                },

                /* ---------- 每股成本变动：逐笔交易后的成本折线 ---------- */
                costHistoryDialogVisible: false,
                costHistoryLoading: false,
                costHistory: null,

                /* ---------- 模拟加仓 / 减仓：只做试算，不落库 ---------- */
                simulateDialogVisible: false,
                simLoading: false,
                simResult: null,
                simForm: {
                    side: 'buy',
                    price: null,
                    quantity: 100,
                    autoFee: true,
                    commission: 0,
                    stampTax: 0,
                    otherFee: 0
                }
            };
        },
        watch: {
            /* 股票被改名 / 删除后，清掉已经不存在的筛选标签，避免停在空结果上 */
            autoTagsInvalid: function () {
                var available = this.allTags;
                var kept = this.tagFilter.filter(function (tag) {
                    return available.indexOf(tag) >= 0;
                });
                if (kept.length !== this.tagFilter.length) {
                    this.tagFilter = kept;
                }
            }
        },
        computed: {
            /* 单股明细层隐藏顶部总览与分红看板，只保留该股明细，给表格留出视口空间 */
            showOverview: function () {
                return this.view !== 'stock';
            },
            /* 日历等非自适应视图的表格最大高度：按视口一半左右封顶，避免表格过长 */
            tableViewMaxHeight: function () {
                return Math.max(300, Math.round(this.viewportHeight * 0.5));
            },
            hasStocks: function () {
                return this.stocks.length > 0;
            },
            currentYear: function () {
                return new Date().getFullYear();
            },
            /* 日历里所有月份的明细拍平，供「看全年」与筛选复用 */
            calendarItems: function () {
                var months = (this.calendar && this.calendar.months) ? this.calendar.months : [];
                var items = [];
                months.forEach(function (m) {
                    (m.items || []).forEach(function (item) {
                        items.push(item);
                    });
                });
                return items;
            },
            visibleCalendarItems: function () {
                if (this.selectedMonth === null) {
                    return this.calendarItems;
                }
                var months = (this.calendar && this.calendar.months) ? this.calendar.months : [];
                for (var i = 0; i < months.length; i++) {
                    if (months[i].month === this.selectedMonth) {
                        return months[i].items || [];
                    }
                }
                return [];
            },
            forecast: function () {
                return this.dashboard ? this.dashboard.forecast : null;
            },
            coverage: function () {
                return this.dashboard ? this.dashboard.coverage : null;
            },
            /* 覆盖目标列表：已按 sortOrder 排好，直接渲染 */
            coverageGoals: function () {
                return (this.coverage && this.coverage.goals) ? this.coverage.goals : [];
            },
            /* 目标维护弹窗用的同一份列表，单独命名避免模板里语义混淆 */
            stageGoals: function () {
                return this.coverageGoals;
            },
            groupSummaries: function () {
                return (this.dashboard && this.dashboard.groups && this.dashboard.groups.groups)
                    ? this.dashboard.groups.groups : [];
            },
            ungroupedLabel: function () {
                return (this.dashboard && this.dashboard.groups && this.dashboard.groups.ungroupedLabel)
                    ? this.dashboard.groups.ungroupedLabel : '未分组';
            },
            /* 分组候选：来自后端聚合结果，供下拉与新建复用 */
            knownGroups: function () {
                return (this.dashboard && this.dashboard.groups && this.dashboard.groups.knownGroups)
                    ? this.dashboard.groups.knownGroups : [];
            },
            /* 测算明细里按年分红倒序，只展示有值的；无预估的单独提示 */
            forecastRows: function () {
                return (this.forecast && this.forecast.stocks) ? this.forecast.stocks : [];
            },
            forecastMissingCount: function () {
                if (!this.forecast) {
                    return 0;
                }
                return this.forecastRows.filter(function (item) {
                    return item.dpsSource === 'none';
                }).length;
            },
            /* 按股票 id 索引测算结果，持仓表里直接取年分红，避免每行再算一次 */
            forecastById: function () {
                var map = {};
                (this.forecastRows || []).forEach(function (item) {
                    map[item.id] = item;
                });
                return map;
            },
            /* 所有已用过的标签，去重后按出现次数排序，供筛选与候选复用 */
            allTags: function () {
                var counter = {};
                var order = [];
                this.stocks.forEach(function (stock) {
                    (stock.tags || []).forEach(function (tag) {
                        if (counter[tag] === undefined) {
                            counter[tag] = 0;
                            order.push(tag);
                        }
                        counter[tag] += 1;
                    });
                });
                return order.sort(function (a, b) {
                    return counter[b] - counter[a] || a.localeCompare(b, 'zh-CN');
                });
            },
            /* 仅用于触发上面 watch 的派生值，不参与渲染 */
            autoTagsInvalid: function () {
                return this.allTags.join('|');
            },
            /* 持仓表只展示命中筛选标签的股票；多个标签之间是「或」的关系；
             * 分组筛选与标签筛选是「与」的关系，分组为「未分组」时匹配 group 为空的股票 */
            visibleStocks: function () {
                var selected = this.tagFilter || [];
                var group = this.groupFilter;
                var self = this;
                return this.stocks.filter(function (stock) {
                    if (group) {
                        var name = (stock.group || '').trim();
                        if (group === (self.ungroupedLabel || '未分组')) {
                            if (name !== '') {
                                return false;
                            }
                        } else if (name !== group) {
                            return false;
                        }
                    }
                    if (!selected.length) {
                        return true;
                    }
                    var tags = stock.tags || [];
                    return selected.some(function (tag) {
                        return tags.indexOf(tag) >= 0;
                    });
                });
            },
            /* 当前下钻的股票；股票被删除或数据未加载时为 null */
            /* 模拟弹窗使用的市场口径：与费率设置同一套归一化，ETF 归入「基金」 */
            simMarket: function () {
                return this.feeMarket(this.activeStock ? this.activeStock.market : 'A股');
            },
            /* 模拟结果转成「模拟前 / 模拟后 / 变化」三列，数字格式与页面其他位置保持一致 */
            simRows: function () {
                var self = this;
                var result = self.simResult;
                if (!result) {
                    return [];
                }
                var before = result.before || {};
                var after = result.after || {};
                var diff = function (field) {
                    var left = toNumber(after[field]);
                    var right = toNumber(before[field]);
                    if (left === null || right === null) {
                        return null;
                    }
                    return round2(left - right);
                };
                var deltaText = function (value) {
                    if (value === null || value === undefined) {
                        return '—';
                    }
                    var number = toNumber(value);
                    if (number === null) {
                        return '—';
                    }
                    return (number > 0 ? '+' : '') + self.money(number);
                };
                var priceText = function (value) {
                    return self.money(value, 4);
                };
                return [
                    {
                        label: '持仓数量（股）',
                        before: before.quantity === undefined ? '—' : String(before.quantity),
                        after: after.quantity === undefined ? '—' : String(after.quantity),
                        delta: (before.quantity === undefined || after.quantity === undefined)
                            ? '—'
                            : ((after.quantity - before.quantity > 0 ? '+' : '') + (after.quantity - before.quantity))
                    },
                    {
                        label: '成本价 / 保本价',
                        before: priceText(before.avgCost),
                        after: priceText(after.avgCost),
                        delta: deltaText(result.avgCostDelta)
                    },
                    {
                        label: '持仓成本',
                        before: self.money(before.costAmount),
                        after: self.money(after.costAmount),
                        delta: deltaText(diff('costAmount'))
                    },
                    {
                        label: '持仓市值',
                        before: self.money(before.marketValue),
                        after: self.money(after.marketValue),
                        delta: deltaText(diff('marketValue'))
                    },
                    {
                        label: '浮动盈亏',
                        before: self.money(before.unrealizedPnl),
                        after: self.money(after.unrealizedPnl),
                        delta: deltaText(diff('unrealizedPnl'))
                    },
                    {
                        label: '已实现盈亏',
                        before: self.money(before.realizedPnl),
                        after: self.money(after.realizedPnl),
                        delta: deltaText(result.realizedDelta)
                    }
                ];
            },
            /* 当前交易表单按「该股票所属市场」的费率试算，ETF 与股票各用各的参数 */
            tradeEstimate: function () {
                var form = this.tradeForm || {};
                var price = toNumber(form.price);
                var quantity = toNumber(form.quantity);
                if (!price || !quantity) {
                    return null;
                }
                var stock = form.stockId ? this.stockById(form.stockId) : null;
                var market = this.feeMarket(form.market || (stock ? stock.market : ''));
                var settings = this.feeSettingsFor(market);
                var sell = form.side === 'sell';
                var amount = price * quantity;
                var rate = sell ? Number(settings.sellCommissionRate || 0) : Number(settings.buyCommissionRate || 0);
                var commission = round2(amount * rate / 100);
                var minCommission = Number(settings.minCommission || 0);
                if (rate > 0 && commission < minCommission) {
                    commission = round2(minCommission);
                }
                /* 印花税：A 股仅卖出，港股买卖双向，ETF/基金、可转债、美股不收 */
                var stampApplies = market === '港股' || (market === 'A股' && sell);
                var stampTax = stampApplies ? round2(amount * Number(settings.stampTaxRate || 0) / 100) : 0;
                /* 过户费：仅 A 股收取 */
                var otherFee = market === 'A股' ? round2(amount * Number(settings.transferFeeRate || 0) / 100) : 0;
                return {
                    amount: round2(amount),
                    market: market,
                    commission: commission,
                    stampTax: stampTax,
                    otherFee: otherFee,
                    total: round2(commission + stampTax + otherFee)
                };
            },
            /* 成本口径对应的展示文案：加权平均叫「平均成本」，摊薄口径叫「摊薄成本」 */
            costBasisLabel: function () {
                if (this.costBasis === 'dilutedDividend') {
                    return '分红摊薄成本';
                }
                if (this.costBasis === 'diluted') {
                    return '摊薄成本';
                }
                return '平均成本';
            },
            /* 成本折线：按交易顺序铺点，清仓点断开；现价与 0 线只作参考 */
            costChart: function () {
                /* 任何绘图异常都只让弹窗降级为无图，不允许影响整体页面渲染 */
                try {
                    /* buildCostChart 是计算属性，这里按属性读取（不能加括号调用） */
                    return this.buildCostChart;
                } catch (error) {
                    if (window.console && console.error) {
                        console.error('costChart failed', error);
                    }
                    return null;
                }
            },
            buildCostChart: function () {
                var history = this.costHistory;
                if (!history || !history.points || !history.points.length) {
                    return null;
                }
                var W = 840, H = 260, left = 64, right = 18, top = 14, bottom = 28;
                var plotWidth = W - left - right;
                var plotHeight = H - top - bottom;
                var data = history.points;
                var values = [];
                data.forEach(function (p) {
                    var value = toNumber(p.costPerShare);
                    if (value !== null) {
                        values.push(value);
                    }
                });
                var price = toNumber(history.currentPrice);
                var scale = values.slice();
                if (price !== null) {
                    scale.push(price);
                }
                if (!scale.length) {
                    return null;
                }
                var min = Math.min.apply(null, scale);
                var max = Math.max.apply(null, scale);
                if (max === min) {
                    var base = Math.abs(min) > 0 ? Math.abs(min) * 0.1 : 1;
                    min -= base;
                    max += base;
                }
                var span = max - min;
                min -= span * 0.12;
                max += span * 0.12;
                var count = data.length;
                var self = this;

                function yOf(value) {
                    return top + (max - value) / (max - min) * plotHeight;
                }
                function xOf(index) {
                    return count === 1 ? left + plotWidth / 2 : left + plotWidth * index / (count - 1);
                }

                var lines = [], areas = [], points = [], segment = [];
                function flush() {
                    if (!segment.length) {
                        return;
                    }
                    var d = segment.map(function (pt, k) {
                        return (k ? 'L' : 'M') + pt.x.toFixed(1) + ' ' + pt.y.toFixed(1);
                    }).join(' ');
                    lines.push(d);
                    if (segment.length > 1) {
                        var bottomY = (top + plotHeight).toFixed(1);
                        areas.push(d + ' L' + segment[segment.length - 1].x.toFixed(1) + ' ' + bottomY
                            + ' L' + segment[0].x.toFixed(1) + ' ' + bottomY + ' Z');
                    }
                    segment = [];
                }

                data.forEach(function (p, index) {
                    var value = toNumber(p.costPerShare);
                    if (value === null) {
                        flush();
                        return;
                    }
                    var point = {
                        x: xOf(index),
                        y: yOf(value),
                        value: value,
                        current: !!p.current,
                        color: p.side === 'sell' ? '#f56c6c' : (p.side === 'buy' ? '#409eff' : '#67c23a'),
                        title: (p.date || '') + ' ' + self.sideLabel(p.side)
                            + (p.quantity ? ' ' + p.quantity + ' 股' : '')
                            + ' · 每股成本 ' + value.toFixed(4)
                    };
                    segment.push(point);
                    points.push(point);
                });
                flush();

                var yTicks = [];
                for (var k = 0; k < 4; k++) {
                    var tickValue = max - (max - min) * k / 3;
                    yTicks.push({ y: yOf(tickValue), text: tickValue.toFixed(4) });
                }
                var xLabels = [];
                var step = Math.max(1, Math.ceil(count / 6));
                for (var i = 0; i < count; i += step) {
                    xLabels.push({
                        x: xOf(i),
                        text: data[i].date || '',
                        anchor: i === 0 ? 'start' : 'middle'
                    });
                }
                if (!xLabels.length || xLabels[xLabels.length - 1].x < xOf(count - 1) - 1) {
                    xLabels.push({ x: xOf(count - 1), text: data[count - 1].date || '', anchor: 'end' });
                }

                return {
                    width: W,
                    height: H,
                    plot: { left: left, top: top, width: plotWidth, height: plotHeight },
                    lines: lines,
                    areas: areas,
                    points: points,
                    yTicks: yTicks,
                    xLabels: xLabels,
                    zeroY: (min < 0 && max > 0) ? yOf(0) : null,
                    priceY: (price !== null && price >= min && price <= max) ? yOf(price) : null,
                    priceText: price === null ? '' : price.toFixed(4)
                };
            },
            /* 用字符串拼出 SVG 再 v-html 注入：避免内联 SVG 模板影响整页渲染 */
            costChartSvg: function () {
                var chart = this.costChart;
                if (!chart) {
                    return '';
                }
                function esc(value) {
                    return String(value === null || value === undefined ? '' : value).replace(/[&<>"']/g, function (c) {
                        return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
                    });
                }
                function round(value) {
                    return Number(value).toFixed(1);
                }
                var left = chart.plot.left;
                var right = chart.plot.left + chart.plot.width;
                var out = ['<svg class="cost-chart-svg" viewBox="0 0 ' + chart.width + ' ' + chart.height
                    + '" preserveAspectRatio="xMidYMid meet" xmlns="http://www.w3.org/2000/svg">'];
                chart.yTicks.forEach(function (tick) {
                    var y = round(tick.y);
                    out.push('<line x1="' + round(left) + '" x2="' + round(right) + '" y1="' + y + '" y2="' + y
                        + '" stroke="#ebeef5" stroke-dasharray="3 3"></line>');
                    out.push('<text x="' + round(left - 8) + '" y="' + round(tick.y + 4)
                        + '" text-anchor="end" class="cost-chart-axis">' + esc(tick.text) + '</text>');
                });
                if (chart.zeroY !== null) {
                    out.push('<line x1="' + round(left) + '" x2="' + round(right) + '" y1="' + round(chart.zeroY)
                        + '" y2="' + round(chart.zeroY) + '" stroke="#c0c4cc" stroke-dasharray="4 3"></line>');
                    out.push('<text x="' + round(right) + '" y="' + round(chart.zeroY - 5)
                        + '" text-anchor="end" class="cost-chart-note">0</text>');
                }
                if (chart.priceY !== null) {
                    out.push('<line x1="' + round(left) + '" x2="' + round(right) + '" y1="' + round(chart.priceY)
                        + '" y2="' + round(chart.priceY) + '" stroke="#e6a23c" stroke-dasharray="6 4"></line>');
                    out.push('<text x="' + round(right) + '" y="' + round(chart.priceY - 5)
                        + '" text-anchor="end" class="cost-chart-price">现价 ' + esc(chart.priceText) + '</text>');
                }
                chart.areas.forEach(function (area) {
                    out.push('<path d="' + esc(area) + '" fill="rgba(64,158,255,0.08)" stroke="none"></path>');
                });
                chart.lines.forEach(function (line) {
                    out.push('<path d="' + esc(line) + '" fill="none" stroke="#409eff" stroke-width="2"'
                        + ' stroke-linejoin="round" stroke-linecap="round"></path>');
                });
                chart.points.forEach(function (point) {
                    out.push('<circle cx="' + round(point.x) + '" cy="' + round(point.y) + '" r="'
                        + (point.current ? 4 : 2.6) + '" fill="' + esc(point.color)
                        + '" stroke="#fff" stroke-width="1"><title>' + esc(point.title) + '</title></circle>');
                });
                chart.xLabels.forEach(function (label) {
                    out.push('<text x="' + round(label.x) + '" y="' + (chart.height - 10) + '" text-anchor="'
                        + esc(label.anchor) + '" class="cost-chart-axis">' + esc(label.text) + '</text>');
                });
                out.push('</svg>');
                return out.join('');
            },
            costBasisHint: function () {
                if (this.costBasis === 'dilutedDividend') {
                    return '成本按摊薄法计算：卖出收入与累计分红净额都冲减剩余成本，回本后成本可为负。';
                }
                if (this.costBasis === 'diluted') {
                    return '成本按摊薄法计算：卖出收入冲减剩余成本，持仓期间不结算已实现盈亏，回本后成本可为负。';
                }
                return '成本按移动加权平均法计算，卖出时同步结转已实现盈亏。';
            },

            /* 费率设置弹窗的市场 Tab：固定市场在前，用户已配置/持仓的自定义市场排后 */
            settingsTabs: function () {
                var tabs = [];
                var self = this;
                this.markets.forEach(function (market) {
                    if (tabs.indexOf(market) < 0) {
                        tabs.push(market);
                    }
                });
                Object.keys(this.settings || {}).forEach(function (key) {
                    var market = self.feeMarket(key);
                    if (tabs.indexOf(market) < 0) {
                        tabs.push(market);
                    }
                });
                return tabs;
            },
            activeStock: function () {
                if (this.activeStockId === null || this.activeStockId === undefined) {
                    return null;
                }
                return this.stockById(this.activeStockId);
            },
            /* 下钻用的该股流水，按日期倒序（同日按 id 倒序） */
            activeStockTrades: function () {
                var id = this.activeStockId;
                if (id === null || id === undefined) {
                    return [];
                }
                return this.trades.filter(function (trade) {
                    return trade.stockId === id;
                }).sort(byDateDesc('tradeDate'));
            },
            activeStockDividends: function () {
                var id = this.activeStockId;
                if (id === null || id === undefined) {
                    return [];
                }
                return this.dividends.filter(function (dividend) {
                    return dividend.stockId === id;
                }).sort(byDateDesc('payDate'));
            }
        },
        created: function () {
            var self = this;
            unauthorizedHandler = function () {
                self.handleUnauthorized();
            };
            this.checkAuth();
        },
        mounted: function () {
            var self = this;
            this.onViewportResize = function () {
                self.viewportHeight = window.innerHeight;
            };
            window.addEventListener('resize', this.onViewportResize);
            this.onViewPopState = function () {
                self.syncViewFromLocation();
            };
            window.addEventListener('popstate', this.onViewPopState);
        },
        beforeDestroy: function () {
            if (this.onViewportResize) {
                window.removeEventListener('resize', this.onViewportResize);
            }
            if (this.onViewPopState) {
                window.removeEventListener('popstate', this.onViewPopState);
            }
        },
        methods: {
            /* ---------- 视图导航 ---------- */
            /* 从持仓行下钻到单股明细（当前页内切换） */
            openStockDetail: function (row) {
                if (!row) {
                    return;
                }
                this.activeStockId = row.id;
                this.detailTab = 'trades';
                this.view = 'stock';
                this.scrollTop();
                this.relayoutTables();
            },
            /* 持仓行「明细」：在当前标签页内进入明细子页（地址更新为 ?stockId=<id>，可刷新 / 前进后退） */
            openStockDetailPage: function (row) {
                if (!row) {
                    return;
                }
                var url = window.location.pathname + '?stockId=' + encodeURIComponent(row.id);
                if (window.history && window.history.pushState) {
                    window.history.pushState({ stockId: row.id }, '', url);
                } else {
                    window.location.href = url;
                    return;
                }
                this.deepLinkStockId = null;
                this.activeStockId = row.id;
                this.detailTab = 'trades';
                this.view = 'stock';
                this.scrollTop();
                this.relayoutTables();
            },
            /* 浏览器前进 / 后退时，按地址栏 stockId 在明细子页与持仓列表间切换 */
            syncViewFromLocation: function () {
                var id = parseStockIdFromQuery();
                if (id === null) {
                    if (this.view === 'stock') {
                        this.view = 'holdings';
                        this.activeStockId = null;
                        this.scrollTop();
                        this.relayoutTables();
                    }
                    return;
                }
                var stock = this.stockById(id);
                if (!stock) {
                    return;
                }
                this.activeStockId = stock.id;
                this.detailTab = 'trades';
                this.view = 'stock';
                this.scrollTop();
                this.relayoutTables();
            },
            openStockDetailById: function (stockId) {
                var stock = this.stockById(stockId);
                if (!stock) {
                    this.$message.warning('该股票已删除，无法查看明细');
                    return;
                }
                this.openStockDetail(stock);
            },
            backToHoldings: function () {
                this.view = 'holdings';
                this.activeStockId = null;
                this.clearStockDeepLink();
                this.scrollTop();
                this.relayoutTables();
            },
            /* 离开深链明细后去掉地址栏 ?stockId=，避免刷新又跳回明细 */
            clearStockDeepLink: function () {
                if (window.history && window.history.replaceState && parseStockIdFromQuery() !== null) {
                    window.history.replaceState(null, '', window.location.pathname);
                }
            },
            openLedger: function (tab) {
                this.ledgerTab = tab === 'dividends' ? 'dividends' : 'trades';
                this.view = 'ledger';
                this.scrollTop();
                this.relayoutTables();
            },
            /* 打开分红日历：首次进入按当前年加载，之后复用已加载的年份 */
            openCalendar: function () {
                this.view = 'calendar';
                this.selectedMonth = null;
                this.scrollTop();
                var year = (this.calendar && this.calendar.year) ? this.calendar.year : new Date().getFullYear();
                if (!this.calendar || this.calendar.year !== year) {
                    this.loadCalendar(year);
                }
            },
            loadCalendar: function (year, keepMonth) {
                var self = this;
                var month = keepMonth ? self.selectedMonth : null;
                self.calendarLoading = true;
                var url = '/api/dividends/calendar' + (year ? '?year=' + encodeURIComponent(year) : '');
                return request(url).then(function (data) {
                    self.calendar = data;
                    var months = (data && data.months) ? data.months : [];
                    self.selectedMonth = months.some(function (m) {
                        return m.month === month && m.count;
                    }) ? month : null;
                }).catch(function (error) {
                    self.$message.error('分红日历加载失败：' + error.message);
                }).then(function () {
                    self.calendarLoading = false;
                });
            },
            shiftCalendarYear: function (delta) {
                var year = (this.calendar && this.calendar.year ? this.calendar.year : new Date().getFullYear()) + delta;
                this.loadCalendar(year);
            },
            selectMonth: function (month) {
                if (!month.count) {
                    this.selectedMonth = null;
                    return;
                }
                this.selectedMonth = (this.selectedMonth === month.month) ? null : month.month;
            },
            /* 月份卡片金额：优先人民币，多币种时并列展示，不做汇率折算 */
            monthNetText: function (month) {
                if (!month || !month.count) {
                    return '—';
                }
                var map = month.netByCurrency || {};
                var keys = Object.keys(map);
                if (!keys.length) {
                    return '—';
                }
                var self = this;
                return keys.map(function (currency) {
                    return (currency === 'CNY' ? '¥' : currency + ' ') + self.money(map[currency]);
                }).join(' / ');
            },
            /* 外币净分红汇总文案：人民币在顶部单独统计，这里只列非人民币币种，避免误读成汇率折算 */
            foreignNetText: function () {
                var map = (this.calendar && this.calendar.totals && this.calendar.totals.netByCurrency)
                    ? this.calendar.totals.netByCurrency : {};
                var self = this;
                var parts = [];
                Object.keys(map).forEach(function (currency) {
                    if (currency && currency !== 'CNY') {
                        parts.push(currency + ' ' + self.money(map[currency]));
                    }
                });
                return parts.join(' / ');
            },
            /* 日历明细行编辑：转交给已有的分红弹窗（需要原始分红记录） */
            openCalendarDividendEdit: function (item) {
                var found = this.dividends.filter(function (row) {
                    return row.id === item.id;
                });
                if (!found.length) {
                    this.$message.warning('找不到该分红记录，可能已删除');
                    return;
                }
                this.openDividendDialog(found[0]);
            },
            scrollTop: function () {
                if (window.scrollTo) {
                    window.scrollTo(0, 0);
                }
            },
            /* 视图 / Tab 切换后让自适应高度的表格重新计算布局（高度 100% 时依赖容器实际尺寸） */
            relayoutTables: function () {
                var self = this;
                this.$nextTick(function () {
                    ['holdingsTable', 'activeTradesTable', 'activeDividendsTable',
                        'ledgerTradesTable', 'ledgerDividendsTable'].forEach(function (ref) {
                        var table = self.$refs[ref];
                        if (table && typeof table.doLayout === 'function') {
                            table.doLayout();
                        }
                    });
                });
            },
            /* 账户数据就绪后打开深链指定的股票明细；股票不存在则提示并退回持仓列表 */
            applyDeepLinkStock: function () {
                if (this.deepLinkStockId === null || this.deepLinkStockId === undefined) {
                    return;
                }
                var id = this.deepLinkStockId;
                this.deepLinkStockId = null;
                var stock = this.stockById(id);
                if (!stock) {
                    this.clearStockDeepLink();
                    this.$message.warning('该股票已删除，无法查看明细');
                    return;
                }
                this.activeStockId = stock.id;
                this.detailTab = 'trades';
                this.view = 'stock';
            },
            /* 数据刷新后，若当前下钻的股票已不存在则退回持仓列表 */
            syncView: function () {
                if (this.view === 'stock' && !this.activeStock) {
                    this.view = 'holdings';
                    this.activeStockId = null;
                }
                if (this.view === 'holdings' || this.view === 'calendar') {
                    this.activeStockId = null;
                }
            },

            /* ---------- 账户 ---------- */
            checkAuth: function () {
                var self = this;
                return request('/api/auth/me').then(function (user) {
                    self.currentUser = user;
                    self.authChecked = true;
                    self.loadSettings();
                    self.load();
                    self.autoRefreshPrices();
                }).catch(function () {
                    self.currentUser = null;
                    self.authChecked = true;
                });
            },
            handleUnauthorized: function () {
                if (this.currentUser) {
                    this.$message.warning('登录已过期，请重新登录');
                }
                this.currentUser = null;
                this.authChecked = true;
                this.authMode = 'login';
                this.authForm.password = '';
                this.stocks = [];
                this.summary = [];
                this.trades = [];
                this.dividends = [];
                this.view = 'holdings';
                this.activeStockId = null;
            },
            submitAuth: function () {
                var self = this;
                this.$refs.authForm.validate(function (valid) {
                    if (!valid) {
                        return;
                    }
                    var isLogin = self.authMode === 'login';
                    self.authSubmitting = true;
                    request(isLogin ? '/api/auth/login' : '/api/auth/register', {
                        method: 'POST',
                        body: { username: self.authForm.username, password: self.authForm.password }
                    }).then(function (user) {
                        self.currentUser = user;
                        self.authForm.password = '';
                        self.$message.success(isLogin ? '登录成功' : '注册成功，已自动登录');
                        self.loadSettings();
                        self.load();
                        self.autoRefreshPrices();
                    }).catch(function (error) {
                        self.$message.error(error.message);
                    }).then(function () {
                        self.authSubmitting = false;
                    });
                });
            },
            logout: function () {
                var self = this;
                request('/api/auth/logout', { method: 'POST' }).catch(function () {
                    // 会话已失效也直接回登录页
                }).then(function () {
                    self.handleUnauthorized();
                    self.$message.success('已退出登录');
                });
            },

            load: function () {
                var self = this;
                self.loading = true;
                self.loadDashboard();
                request('/api/portfolio').then(function (data) {
                    if (data.costBasis) {
                        self.costBasis = data.costBasis;
                    }
                    self.stocks = data.stocks || [];
                    self.summary = data.summary || [];
                    self.trades = data.trades || [];
                    self.dividends = data.dividends || [];
                    self.applyDeepLinkStock();
                    self.syncView();
                    /* 分红日历与分红数据同源：改了分红/持仓后日历要跟着刷新，保留已选月份 */
                    if (self.view === 'calendar' && self.calendar) {
                        self.loadCalendar(self.calendar.year, true);
                    }
                }).catch(function (error) {
                    self.$message.error('加载失败：' + error.message);
                }).then(function () {
                    self.loading = false;
                    self.relayoutTables();
                });
            },

            /* ---------- 分红看板 ---------- */
            /* 测算 / 覆盖 / 分组一次拉全；接口失败不阻塞主流程，看板降级为不显示 */
            loadDashboard: function () {
                var self = this;
                return request('/api/dividends/dashboard').then(function (data) {
                    self.dashboard = data || { forecast: null, coverage: null, groups: null };
                }).catch(function () {
                    self.dashboard = { forecast: null, coverage: null, groups: null };
                });
            },
            openForecastDetail: function () {
                this.forecastDialogVisible = true;
            },
            /* 点分组卡片：切到该分组筛选，再点一次取消 */
            toggleGroupFilter: function (group) {
                this.groupFilter = (this.groupFilter === group) ? '' : group;
            },
            /* 持仓列表里直接改分组；传空表示移出分组 */
            changeStockGroup: function (row, value) {
                var self = this;
                var group = (value === null || value === undefined) ? '' : String(value).trim();
                request('/api/stocks/' + row.id + '/group', { method: 'PATCH', body: { group: group } })
                    .then(function () {
                        row.group = group || null;
                        self.$message.success('分组已更新');
                        self.loadDashboard();
                    })
                    .catch(function (error) {
                        self.$message.error('分组更新失败：' + error.message);
                        self.load();
                    });
            },
            openGoals: function () {
                this.goalEditingId = null;
                this.goalForm = { name: '', monthlyAmount: null };
                this.goalEditForm = { name: '', monthlyAmount: null };
                this.goalDialogVisible = true;
            },
            startGoalEdit: function (row) {
                this.goalEditingId = row.id;
                this.goalEditForm = {
                    name: row.name,
                    monthlyAmount: toNumber(row.monthlyAmount)
                };
            },
            cancelGoalEdit: function () {
                this.goalEditingId = null;
            },
            createGoal: function () {
                var self = this;
                if (!self.$refs.goalForm) {
                    return;
                }
                self.$refs.goalForm.validate(function (valid) {
                    if (!valid) {
                        return;
                    }
                    self.goalSaving = true;
                    request('/api/dividends/goals', {
                        method: 'POST',
                        body: { name: self.goalForm.name.trim(), monthlyAmount: toNumber(self.goalForm.monthlyAmount) }
                    }).then(function () {
                        self.$message.success('目标已添加');
                        self.goalForm = { name: '', monthlyAmount: null };
                        if (self.$refs.goalForm) {
                            self.$refs.goalForm.clearValidate();
                        }
                        self.loadDashboard();
                    }).catch(function (error) {
                        self.$message.error('添加失败：' + error.message);
                    }).then(function () {
                        self.goalSaving = false;
                    });
                });
            },
            saveGoalEdit: function (row) {
                var self = this;
                var name = (self.goalEditForm.name || '').trim();
                var amount = toNumber(self.goalEditForm.monthlyAmount);
                if (!name) {
                    self.$message.warning('请填写目标名称');
                    return;
                }
                if (amount === null || amount <= 0) {
                    self.$message.warning('请填写大于 0 的每月金额');
                    return;
                }
                self.goalSaving = true;
                request('/api/dividends/goals/' + row.id, {
                    method: 'PUT',
                    body: { name: name, monthlyAmount: amount }
                }).then(function () {
                    self.$message.success('目标已更新');
                    self.goalEditingId = null;
                    self.loadDashboard();
                }).catch(function (error) {
                    self.$message.error('更新失败：' + error.message);
                }).then(function () {
                    self.goalSaving = false;
                });
            },
            removeGoal: function (row) {
                var self = this;
                self.$confirm('删除覆盖目标「' + row.name + '」？', '确认删除', { type: 'warning' })
                    .then(function () {
                        return request('/api/dividends/goals/' + row.id, { method: 'DELETE' });
                    })
                    .then(function () {
                        self.$message.success('目标已删除');
                        self.loadDashboard();
                    })
                    .catch(function () {
                        // 用户取消或请求失败，保持原样
                    });
            },

            /* ---------- 费率设置（按市场维度） ---------- */
            /* 市场归一化：ETF 别名统一归入「基金」，与后端保持同一口径 */
            feeMarket: function (market) {
                var value = (market === null || market === undefined) ? '' : String(market).trim();
                if (!value) {
                    return 'A股';
                }
                var upper = value.toUpperCase();
                if (upper === 'ETF' || upper === 'ETF基金' || upper === 'LOF' || upper === 'LOF基金'
                    || value === '场内基金') {
                    return '基金';
                }
                return value;
            },
            feeSettingsFor: function (market) {
                var key = this.feeMarket(market);
                return this.settings[key] || this.settings['A股'] || {
                    market: 'A股',
                    buyCommissionRate: 0,
                    sellCommissionRate: 0,
                    stampTaxRate: 0,
                    transferFeeRate: 0,
                    minCommission: 0
                };
            },
            feeFormFrom: function (settings) {
                var source = settings || {};
                return {
                    buyCommissionRate: toNumber(source.buyCommissionRate) || 0,
                    sellCommissionRate: toNumber(source.sellCommissionRate) || 0,
                    stampTaxRate: toNumber(source.stampTaxRate) || 0,
                    transferFeeRate: toNumber(source.transferFeeRate) || 0,
                    minCommission: toNumber(source.minCommission) || 0,
                    autoFee: source.autoFee !== false
                };
            },
            normalizeSettingsMap: function (data) {
                var map = {};
                var source = (data && data.settings) ? data.settings : (data || {});
                /* 兼容旧接口的单对象返回，统一归入 A 股，避免升级瞬间界面空白 */
                if (source && source.buyCommissionRate !== undefined) {
                    map['A股'] = this.feeFormFrom(source);
                    map['A股'].market = 'A股';
                    return map;
                }
                var self = this;
                Object.keys(source || {}).forEach(function (key) {
                    var item = source[key];
                    if (!item || typeof item !== 'object') {
                        return;
                    }
                    var market = self.feeMarket(item.market || key);
                    var form = self.feeFormFrom(item);
                    form.market = market;
                    map[market] = form;
                });
                return map;
            },
            loadSettings: function () {
                var self = this;
                return request('/api/settings').then(function (data) {
                    self.settings = self.normalizeSettingsMap(data);
                    if (data && data.costBasis) {
                        self.costBasis = data.costBasis;
                    }
                    self.settingsLoaded = true;
                }).catch(function () {
                    // 设置读取失败不阻塞主流程，交易弹窗会退回手动填费用
                });
            },
            openSettings: function () {
                var forms = {};
                var autoFee = true;
                this.settingsTabs.forEach(function (market) {
                    var settings = this.feeSettingsFor(market);
                    forms[market] = this.feeFormFrom(settings);
                    if (market === this.settingsTab) {
                        autoFee = settings.autoFee !== false;
                    }
                }, this);
                this.settingsForms = forms;
                this.settingsAutoFee = autoFee;
                this.costBasisDraft = this.costBasis;
                this.settingsDialogVisible = true;
            },
            saveSettings: function () {
                var self = this;
                if (!self.settingsTabs.length) {
                    return;
                }
                var payloads = self.settingsTabs.map(function (market) {
                    var form = self.settingsForms[market] || {};
                    return {
                        market: market,
                        buyCommissionRate: toNumber(form.buyCommissionRate),
                        sellCommissionRate: toNumber(form.sellCommissionRate),
                        stampTaxRate: toNumber(form.stampTaxRate),
                        transferFeeRate: toNumber(form.transferFeeRate),
                        minCommission: toNumber(form.minCommission),
                        autoFee: !!self.settingsAutoFee
                    };
                });
                self.settingsSaving = true;
                Promise.all(payloads.map(function (payload) {
                    return request('/api/settings', { method: 'PUT', body: payload });
                }).concat([
                    request('/api/settings/cost-basis', {
                        method: 'PUT',
                        body: { costBasis: self.costBasisDraft }
                    })
                ])).then(function () {
                    return request('/api/settings');
                }).then(function (data) {
                    self.settings = self.normalizeSettingsMap(data);
                    if (data && data.costBasis) {
                        self.costBasis = data.costBasis;
                    }
                    self.settingsDialogVisible = false;
                    self.$message.success('设置已保存');
                    /* 口径变更会影响成本、盈亏与合计，重新拉一次组合数据 */
                    self.load();
                }).catch(function (error) {
                    self.$message.error('保存失败：' + error.message);
                }).then(function () {
                    self.settingsSaving = false;
                });
            },

            /* ---------- 格式化 ---------- */
            toNumber: function (value) {
                return toNumber(value);
            },
            money: function (value, digits) {
                var number = toNumber(value);
                if (number === null) {
                    return '—';
                }
                var fixed = digits === undefined ? 2 : digits;
                return number.toLocaleString('zh-CN', {
                    minimumFractionDigits: fixed,
                    maximumFractionDigits: fixed
                });
            },
            signed: function (value) {
                var number = toNumber(value);
                if (number === null) {
                    return '—';
                }
                var text = Math.abs(number).toLocaleString('zh-CN', {
                    minimumFractionDigits: 2,
                    maximumFractionDigits: 2
                });
                if (number > 0) {
                    return '+' + text;
                }
                if (number < 0) {
                    return '-' + text;
                }
                return text;
            },
            pct: function (value) {
                var number = toNumber(value);
                if (number === null) {
                    return '—';
                }
                var result = (number * 100).toFixed(2) + '%';
                return number > 0 ? '+' + result : result;
            },
            /* 分红回本进度：0.4 → 40.0%；比例本身可超过 100%，照实显示不做封顶 */
            paybackPct: function (value) {
                var number = toNumber(value);
                if (number === null) {
                    return '—';
                }
                return (number * 100).toFixed(1) + '%';
            },
            /* 进度条只接受 0~100，回本超过 100% 时条画满 */
            paybackBar: function (value) {
                var number = toNumber(value);
                if (number === null || number <= 0) {
                    return 0;
                }
                var percent = number * 100;
                return percent > 100 ? 100 : Number(percent.toFixed(1));
            },
            /* 回本进度的说明文案，带上当前股票的分子分母，便于核对 */
            paybackHint: function (row) {
                var netInvest = toNumber(row && row.netInvest);
                var dividend = toNumber(row && row.dividendNet);
                var text = '分红回本进度 = 累计分红净额 ÷ 净投入；净投入 = 买入花销（含费用）− 卖出回收（已扣费用），与成本口径无关。';
                if (netInvest !== null && dividend !== null) {
                    text += ' 当前：' + this.money(dividend) + ' ÷ ' + this.money(netInvest) + '。';
                }
                return text;
            },
            pnlClass: function (value) {
                var number = toNumber(value);
                if (number === null || number === 0) {
                    return 'neutral';
                }
                return number > 0 ? 'pos' : 'neg';
            },
            /* 分红测算来源：manual=手填预估，actual=近 12 个月实收推算，none=无数据 */
            dpsSourceText: function (source) {
                if (source === 'manual') {
                    return '手填';
                }
                if (source === 'actual') {
                    return '实收';
                }
                return '待补';
            },
            dpsSourceTag: function (source) {
                if (source === 'manual') {
                    return 'primary';
                }
                if (source === 'actual') {
                    return 'success';
                }
                return 'info';
            },
            /* 覆盖进度取整到 1 位，100% 只在真正覆盖时出现 */
            goalPercent: function (progress) {
                var number = toNumber(progress);
                if (number === null) {
                    return 0;
                }
                var percent = Math.min(100, Math.floor(number * 1000) / 10);
                return percent;
            },
            qty: function (value) {
                var number = toNumber(value);
                if (number === null) {
                    return '—';
                }
                return number.toLocaleString('zh-CN', { maximumFractionDigits: 0 });
            },

            stockById: function (id) {
                var found = this.stocks.filter(function (item) {
                    return item.id === id;
                });
                return found.length ? found[0] : null;
            },
            stockLabel: function (id) {
                var stock = this.stockById(id);
                return stock ? stock.name + '（' + stock.code + '）' : '已删除的股票';
            },
            tradeAmount: function (trade) {
                var price = toNumber(trade.price);
                var quantity = toNumber(trade.quantity);
                if (price === null || quantity === null) {
                    return null;
                }
                return price * quantity;
            },
            tradeFee: function (trade) {
                return (toNumber(trade.commission) || 0) + (toNumber(trade.stampTax) || 0) + (toNumber(trade.otherFee) || 0);
            },
            dividendGross: function (dividend) {
                var perShare = toNumber(dividend.perShare);
                var quantity = toNumber(dividend.quantity);
                if (perShare === null || quantity === null) {
                    return null;
                }
                return perShare * quantity;
            },
            dividendNet: function (dividend) {
                var gross = this.dividendGross(dividend);
                if (gross === null) {
                    return null;
                }
                return gross - (toNumber(dividend.tax) || 0);
            },

            /* ---------- 现价 ---------- */
            /* 一键刷新全部持仓现价；silent=true 时用于进入页面后的自动刷新 */
            refreshPrices: function (silent) {
                var self = this;
                if (self.priceRefreshing) {
                    return null;
                }
                self.priceRefreshing = true;
                return request('/api/stocks/refresh-prices', { method: 'POST' })
                    .then(function (data) {
                        var updated = (data && data.updated) || 0;
                        var failed = (data && data.failed) || 0;
                        if (!silent) {
                            if (failed > 0) {
                                self.$message.warning('已更新 ' + updated + ' 只现价，' +
                                    failed + ' 只未取到行情：' + (data.failedCodes || []).join('、'));
                            } else if (updated > 0) {
                                self.$message.success('已更新 ' + updated + ' 只现价');
                            } else {
                                self.$message.info('没有需要刷新的持仓');
                            }
                        }
                        self.load();
                    })
                    .catch(function (error) {
                        if (!silent) {
                            self.$message.error('刷新现价失败：' + error.message);
                        }
                    })
                    .then(function () {
                        self.priceRefreshing = false;
                    });
            },
            /* 进入页面后自动刷新一次，同一会话 3 分钟内不重复请求 */
            autoRefreshPrices: function () {
                var key = 'stock-ledger:auto-refresh';
                var last = 0;
                try {
                    last = Number(sessionStorage.getItem(key) || 0);
                } catch (e) {
                    last = 0;
                }
                if (Date.now() - last < 3 * 60 * 1000) {
                    return;
                }
                try {
                    sessionStorage.setItem(key, String(Date.now()));
                } catch (e) {
                    // 隐私模式下忽略
                }
                this.refreshPrices(true);
            },
            /* 添加股票对话框里手动获取一次行情 */
            fetchStockQuote: function () {
                var self = this;
                var code = (self.stockForm.code || '').trim();
                if (!code) {
                    self.$message.warning('请先填写股票代码');
                    return;
                }
                self.quoteLoading = true;
                self.quoteTip = '正在获取行情…';
                request('/api/stocks/quote?code=' + encodeURIComponent(code) +
                        '&market=' + encodeURIComponent(self.stockForm.market || 'A股'))
                    .then(function (data) {
                        if (data && data.available && data.price !== null && data.price !== undefined) {
                            self.stockForm.currentPrice = Number(data.price);
                            if (!self.stockForm.priceDate) {
                                self.stockForm.priceDate = todayString();
                            }
                            var tip = '已获取最新价' + data.price;
                            if (data.changePercent !== null && data.changePercent !== undefined) {
                                tip += '（当日 ' + data.changePercent + '%）';
                            }
                            self.quoteTip = tip;
                        } else {
                            self.quoteTip = '未取到行情，请手动填写';
                        }
                    })
                    .catch(function (error) {
                        self.quoteTip = '行情获取失败：' + error.message;
                    })
                    .then(function () {
                        self.quoteLoading = false;
                    });
            },
            savePrice: function (row) {
                var self = this;
                var price = optionalNumber(row.currentPrice);
                if (price !== null && price < 0) {
                    self.$message.warning('现价不能为负数');
                    self.load();
                    return;
                }
                request('/api/stocks/' + row.id + '/price', {
                    method: 'PATCH',
                    body: { price: price }
                }).then(function () {
                    self.$message.success('现价已更新');
                    self.load();
                }).catch(function (error) {
                    self.$message.error('保存失败：' + error.message);
                    self.load();
                });
            },

            /* ---------- 股票 ---------- */
            openStockDialog: function (row) {
                var self = this;
                self.stockEditingId = row ? row.id : null;
                self.quoteTip = '保存时不填现价，会自动获取最新行情';
                self.quoteLoading = false;
                self.stockForm = {
                    code: row ? row.code : '',
                    name: row ? row.name : '',
                    market: row ? row.market : 'A股',
                    currency: row ? row.currency : 'CNY',
                    currentPrice: row ? toNumber(row.currentPrice) : null,
                    priceDate: row ? row.priceDate : null,
                    note: row ? (row.note || '') : '',
                    tags: row && row.tags ? row.tags.slice() : [],
                    group: row ? (row.group || '') : '',
                    dps: row ? toNumber(row.dps) : null
                };
                self.stockDialogVisible = true;
                self.$nextTick(function () {
                    if (self.$refs.stockForm) {
                        self.$refs.stockForm.clearValidate();
                    }
                });
                // 新增时带着已有代码打开（如从持仓复制），也先取一次行情
                if (!row && self.stockForm.code) {
                    self.fetchStockQuote();
                }
            },
            /* 代码 / 名称联想：外部行情源不可用时静默返回空列表，退化为手工填写 */
            lookupStocks: function (queryString, cb) {
                var self = this;
                var keyword = (queryString || '').trim();
                if (!keyword) {
                    cb([]);
                    return;
                }
                self.lookupSeq += 1;
                var seq = self.lookupSeq;
                request('/api/stocks/search?q=' + encodeURIComponent(keyword) + '&limit=10')
                    .then(function (data) {
                        if (seq !== self.lookupSeq) {
                            return;
                        }
                        cb((data && data.items) || []);
                    })
                    .catch(function () {
                        if (seq !== self.lookupSeq) {
                            return;
                        }
                        cb([]);
                    });
            },
            applyStockSuggestion: function (item) {
                var self = this;
                if (!item) {
                    return;
                }
                if (item.code) {
                    self.stockForm.code = item.code;
                }
                if (item.name) {
                    self.stockForm.name = item.name;
                }
                if (item.market) {
                    self.stockForm.market = item.market;
                }
                if (item.currency) {
                    self.stockForm.currency = item.currency;
                }
                self.$nextTick(function () {
                    if (self.$refs.stockForm) {
                        self.$refs.stockForm.clearValidate();
                    }
                });
                // 选中候选后自动带出现价，避免新增时还要手工抄一次
                if (item.code) {
                    self.fetchStockQuote();
                }
            },
            /* 点表格里的标签即切换筛选，再点一次取消 */
            filterByTag: function (tag) {
                var index = this.tagFilter.indexOf(tag);
                if (index >= 0) {
                    this.tagFilter.splice(index, 1);
                } else {
                    this.tagFilter.push(tag);
                }
            },
            submitStock: function () {
                var self = this;
                self.$refs.stockForm.validate(function (valid) {
                    if (!valid) {
                        return;
                    }
                    var payload = {
                        code: self.stockForm.code,
                        name: self.stockForm.name,
                        market: self.stockForm.market,
                        currency: self.stockForm.currency,
                        currentPrice: optionalNumber(self.stockForm.currentPrice),
                        priceDate: emptyToNull(self.stockForm.priceDate),
                        note: emptyToNull(self.stockForm.note),
                        tags: self.stockForm.tags || [],
                        group: emptyToNull(self.stockForm.group),
                        dps: optionalNumber(self.stockForm.dps)
                    };
                    self.saving = true;
                    var promise = self.stockEditingId
                        ? request('/api/stocks/' + self.stockEditingId, { method: 'PUT', body: payload })
                        : request('/api/stocks', { method: 'POST', body: payload });
                    promise.then(function () {
                        self.$message.success('已保存');
                        self.stockDialogVisible = false;
                        self.load();
                    }).catch(function (error) {
                        self.$message.error('保存失败：' + error.message);
                    }).then(function () {
                        self.saving = false;
                    });
                });
            },
            onStockCommand: function (command, row) {
                if (command === 'edit') {
                    this.openStockDialog(row);
                } else if (command === 'dividend') {
                    this.openDividendDialog(null, row);
                } else if (command === 'delete') {
                    this.removeStock(row);
                }
            },
            removeStock: function (row) {
                var self = this;
                self.$confirm(
                    '删除「' + row.name + '」会同时删除其全部交易与分红记录，且无法恢复。建议先导出 JSON 备份。',
                    '确认删除',
                    {
                        type: 'warning',
                        confirmButtonText: '仍要删除',
                        confirmButtonClass: 'el-button--danger'
                    }
                ).then(function () {
                    return request('/api/stocks/' + row.id, { method: 'DELETE' });
                }).then(function () {
                    self.$message.success('已删除');
                    if (self.activeStockId === row.id) {
                        self.view = 'holdings';
                        self.activeStockId = null;
                    }
                    self.load();
                }).catch(function (error) {
                    if (error !== 'cancel' && error !== 'close') {
                        self.$message.error('删除失败：' + (error.message || error));
                    }
                });
            },

            /* ---------- 每股成本变动 ---------- */
            openCostHistory: function (row) {
                if (!row || !row.id) {
                    return;
                }
                this.costHistoryDialogVisible = true;
                this.costHistory = null;
                this.loadCostHistory(row.id);
            },
            loadCostHistory: function (stockId) {
                var self = this;
                self.costHistoryLoading = true;
                return request('/api/stocks/' + stockId + '/cost-history')
                    .then(function (data) {
                        self.costHistory = data;
                    })
                    .catch(function (error) {
                        self.$message.error('成本变动加载失败：' + error.message);
                    })
                    .then(function () {
                        self.costHistoryLoading = false;
                    });
            },
            basisLabel: function (code) {
                if (code === 'dilutedDividend') {
                    return '分红摊薄成本';
                }
                if (code === 'diluted') {
                    return '摊薄成本';
                }
                return '平均成本';
            },
            sideLabel: function (side) {
                if (side === 'buy') {
                    return '买入';
                }
                if (side === 'sell') {
                    return '卖出';
                }
                return '当前';
            },
            costRowClass: function (context) {
                return context && context.row && context.row.current ? 'cost-row-current' : '';
            },

            /* ---------- 模拟加仓 / 减仓 ---------- */
            openSimulateDialog: function (side) {
                var stock = this.activeStock;
                if (!stock) {
                    return;
                }
                var targetSide = side || 'buy';
                var holdings = stock.quantity || 0;
                this.simForm = {
                    side: targetSide,
                    /* 默认带出现价，没有现价时退回成本价，方便直接试算 */
                    price: toNumber(stock.currentPrice) || toNumber(stock.avgCost) || null,
                    quantity: targetSide === 'sell' ? (holdings > 0 ? holdings : 100) : 100,
                    autoFee: this.feeSettingsFor(stock.market).autoFee !== false,
                    commission: 0,
                    stampTax: 0,
                    otherFee: 0
                };
                this.simResult = null;
                this.simulateDialogVisible = true;
            },
            simUseCurrentPrice: function () {
                var stock = this.activeStock;
                if (stock && stock.currentPrice) {
                    this.simForm.price = toNumber(stock.currentPrice);
                }
            },
            runSimulate: function () {
                var self = this;
                var stock = self.activeStock;
                if (!stock) {
                    return;
                }
                var price = toNumber(self.simForm.price);
                if (!price || price <= 0) {
                    self.$message.warning('请填写模拟价格');
                    return;
                }
                var quantity = toNumber(self.simForm.quantity);
                if (!quantity || quantity < 1) {
                    self.$message.warning('模拟数量至少 1 股');
                    return;
                }
                if (self.simForm.side === 'sell' && quantity > (stock.quantity || 0)) {
                    self.$message.warning('减仓数量不能超过当前持仓 ' + (stock.quantity || 0) + ' 股');
                    return;
                }
                var payload = {
                    side: self.simForm.side,
                    price: price,
                    quantity: quantity,
                    /* 自动模式发 null，交给后端按账户费率算，和真实下单同一套逻辑 */
                    commission: self.simForm.autoFee ? null : (toNumber(self.simForm.commission) || 0),
                    stampTax: self.simForm.autoFee ? null : (toNumber(self.simForm.stampTax) || 0),
                    otherFee: self.simForm.autoFee ? null : (toNumber(self.simForm.otherFee) || 0)
                };
                self.simLoading = true;
                request('/api/stocks/' + stock.id + '/simulate', { method: 'POST', body: payload })
                    .then(function (result) {
                        self.simResult = result;
                    })
                    .catch(function (error) {
                        self.$message.error('试算失败：' + error.message);
                    })
                    .then(function () {
                        self.simLoading = false;
                    });
            },
            /* ---------- 交易 ---------- */
            openTradeDialog: function (row, stockId, side) {
                var self = this;
                var targetStock = self.stockById(row ? row.stockId : stockId);
                var market = self.feeMarket(targetStock ? targetStock.market : 'A股');
                self.tradeEditingId = row ? row.id : null;
                self.tradeForm = {
                    stockId: row ? row.stockId : (stockId || null),
                    /* 费用试算与后端一致：按该股票所属市场取费率，ETF 用「基金」这一组 */
                    market: market,
                    side: row ? row.side : (side || 'buy'),
                    tradeDate: row ? row.tradeDate : todayString(),
                    price: row ? toNumber(row.price) : null,
                    quantity: row ? row.quantity : null,
                    commission: row ? (toNumber(row.commission) || 0) : 0,
                    stampTax: row ? (toNumber(row.stampTax) || 0) : 0,
                    otherFee: row ? (toNumber(row.otherFee) || 0) : 0,
                    /* 编辑已有记录时默认手动模式，避免重算覆盖券商实际扣费 */
                    autoFee: row ? false : self.feeSettingsFor(market).autoFee !== false,
                    note: row ? (row.note || '') : ''
                };
                self.tradeDialogVisible = true;
                self.$nextTick(function () {
                    if (self.$refs.tradeForm) {
                        self.$refs.tradeForm.clearValidate();
                    }
                });
            },
            /* 交易弹窗内切换股票时同步市场，保证试算用的是该股票对应的费率 */
            onTradeStockChange: function (stockId) {
                var stock = this.stockById(stockId);
                this.tradeForm.market = this.feeMarket(stock ? stock.market : 'A股');
            },
            submitTrade: function () {
                var self = this;
                self.$refs.tradeForm.validate(function (valid) {
                    if (!valid) {
                        return;
                    }
                    var payload = {
                        stockId: self.tradeForm.stockId,
                        side: self.tradeForm.side,
                        tradeDate: self.tradeForm.tradeDate,
                        price: optionalNumber(self.tradeForm.price),
                        quantity: optionalNumber(self.tradeForm.quantity),
                        /* 自动模式发 null，交给后端按当前费率计算，避免前后端口径漂移 */
                        commission: self.tradeForm.autoFee ? null : optionalNumber(self.tradeForm.commission),
                        stampTax: self.tradeForm.autoFee ? null : optionalNumber(self.tradeForm.stampTax),
                        otherFee: self.tradeForm.autoFee ? null : optionalNumber(self.tradeForm.otherFee),
                        note: emptyToNull(self.tradeForm.note)
                    };
                    self.saving = true;
                    var promise = self.tradeEditingId
                        ? request('/api/trades/' + self.tradeEditingId, { method: 'PUT', body: payload })
                        : request('/api/trades', { method: 'POST', body: payload });
                    promise.then(function () {
                        self.$message.success('已保存');
                        self.tradeDialogVisible = false;
                        self.load();
                    }).catch(function (error) {
                        self.$message.error('保存失败：' + error.message);
                    }).then(function () {
                        self.saving = false;
                    });
                });
            },
            removeTrade: function (row) {
                var self = this;
                self.$confirm('删除这条交易记录？', '确认删除', {
                    type: 'warning',
                    confirmButtonText: '删除',
                    confirmButtonClass: 'el-button--danger'
                }).then(function () {
                    return request('/api/trades/' + row.id, { method: 'DELETE' });
                }).then(function () {
                    self.$message.success('已删除');
                    self.load();
                }).catch(function (error) {
                    if (error !== 'cancel' && error !== 'close') {
                        self.$message.error('删除失败：' + (error.message || error));
                    }
                });
            },

            /* ---------- 分红 ---------- */
            openDividendDialog: function (row, presetStock) {
                var self = this;
                var targetStock = self.stockById(row ? row.stockId : (presetStock ? presetStock.id : null));
                self.dividendEditingId = row ? row.id : null;
                self.dividendForm = {
                    stockId: row ? row.stockId : (presetStock ? presetStock.id : null),
                    /* 透传股票所属市场，供弹窗展示与后续口径判断（分红扣税按市场规则区分） */
                    market: self.feeMarket(targetStock ? targetStock.market : (presetStock ? presetStock.market : 'A股')),
                    exDate: row ? row.exDate : null,
                    payDate: row ? row.payDate : todayString(),
                    perShare: row ? toNumber(row.perShare) : null,
                    quantity: row ? row.quantity : (presetStock && presetStock.quantity > 0 ? presetStock.quantity : null),
                    tax: row ? (toNumber(row.tax) || 0) : 0,
                    note: row ? (row.note || '') : ''
                };
                self.dividendDialogVisible = true;
                self.dividendPlanDialogVisible = false;
                self.dividendPlanItems = [];
                self.dividendPlanHint = '';
                self.$nextTick(function () {
                    if (self.$refs.dividendForm) {
                        self.$refs.dividendForm.clearValidate();
                    }
                });
            },
            onDividendStockChange: function (stockId) {
                var stock = this.stockById(stockId);
                if (stock) {
                    this.dividendForm.market = this.feeMarket(stock.market);
                }
                if (stock && stock.quantity > 0 && !this.dividendForm.quantity) {
                    this.dividendForm.quantity = stock.quantity;
                }
            },
            /* 从后端拉取最近若干期分红方案；无数据 / 不支持的市场只提示，不阻塞手动填写 */
            fetchDividendPlans: function () {
                var self = this;
                if (!self.dividendForm.stockId) {
                    self.$message.warning('请先选择股票');
                    return;
                }
                self.dividendPlanLoading = true;
                request('/api/dividends/plans?stockId=' + encodeURIComponent(self.dividendForm.stockId) + '&limit=8')
                    .then(function (data) {
                        if (!data || !data.available || !data.items || !data.items.length) {
                            self.dividendPlanDialogVisible = false;
                            self.$message.warning((data && data.message) || '暂未查询到该股票的分红方案，请手动填写');
                            return;
                        }
                        self.dividendPlanItems = data.items;
                        self.dividendPlanHint = '数据来源：东方财富公开数据，仅供参考；采用后仍可手动修改。';
                        self.dividendPlanDialogVisible = true;
                    })
                    .catch(function (error) {
                        self.dividendPlanDialogVisible = false;
                        self.$message.warning('分红方案获取失败，请手动填写：' + (error.message || error));
                    })
                    .then(function () {
                        self.dividendPlanLoading = false;
                    });
            },
            /* 采用某条候选方案：仅带入表单，所有字段仍可手动修改 */
            applyDividendPlan: function (plan) {
                var self = this;
                if (!plan) {
                    return;
                }
                if (plan.exDate) {
                    self.dividendForm.exDate = plan.exDate;
                }
                if (plan.payDate) {
                    self.dividendForm.payDate = plan.payDate;
                }
                var perShare = toNumber(plan.perShare);
                if (perShare !== null) {
                    self.dividendForm.perShare = perShare;
                }
                var stock = self.stockById(self.dividendForm.stockId);
                if (stock && stock.quantity > 0) {
                    self.dividendForm.quantity = stock.quantity;
                }
                self.dividendPlanDialogVisible = false;
                self.$message.success('已带入分红方案，可继续手动修改');
            },
            planPerShareText: function (plan) {
                if (!plan || plan.perShare === null || plan.perShare === undefined) {
                    return '—';
                }
                return plan.perShare + (plan.currency ? ' ' + plan.currency : '');
            },
            submitDividend: function () {
                var self = this;
                self.$refs.dividendForm.validate(function (valid) {
                    if (!valid) {
                        return;
                    }
                    var payload = {
                        stockId: self.dividendForm.stockId,
                        exDate: emptyToNull(self.dividendForm.exDate),
                        payDate: self.dividendForm.payDate,
                        perShare: optionalNumber(self.dividendForm.perShare),
                        quantity: optionalNumber(self.dividendForm.quantity),
                        tax: optionalNumber(self.dividendForm.tax),
                        note: emptyToNull(self.dividendForm.note)
                    };
                    self.saving = true;
                    var promise = self.dividendEditingId
                        ? request('/api/dividends/' + self.dividendEditingId, { method: 'PUT', body: payload })
                        : request('/api/dividends', { method: 'POST', body: payload });
                    promise.then(function () {
                        self.$message.success('已保存');
                        self.dividendDialogVisible = false;
                        self.load();
                    }).catch(function (error) {
                        self.$message.error('保存失败：' + error.message);
                    }).then(function () {
                        self.saving = false;
                    });
                });
            },
            removeDividend: function (row) {
                var self = this;
                self.$confirm('删除这条分红记录？', '确认删除', {
                    type: 'warning',
                    confirmButtonText: '删除',
                    confirmButtonClass: 'el-button--danger'
                }).then(function () {
                    return request('/api/dividends/' + row.id, { method: 'DELETE' });
                }).then(function () {
                    self.$message.success('已删除');
                    self.load();
                }).catch(function (error) {
                    if (error !== 'cancel' && error !== 'close') {
                        self.$message.error('删除失败：' + (error.message || error));
                    }
                });
            },

            /* ---------- 导入导出 ---------- */
            exportData: function (command) {
                if (command === 'json') {
                    window.open('/api/export/json', '_blank');
                } else if (command === 'trades') {
                    window.open('/api/export/trades.csv', '_blank');
                } else if (command === 'dividends') {
                    window.open('/api/export/dividends.csv', '_blank');
                }
            },
            triggerImport: function () {
                if (this.$refs.fileInput) {
                    this.$refs.fileInput.value = '';
                    this.$refs.fileInput.click();
                }
            },
            onImportFile: function (event) {
                var self = this;
                var file = event.target.files && event.target.files[0];
                if (!file) {
                    return;
                }
                var reader = new FileReader();
                reader.onload = function () {
                    var payload;
                    try {
                        payload = JSON.parse(reader.result);
                    } catch (error) {
                        self.$message.error('JSON 解析失败，请确认文件未损坏');
                        return;
                    }
                    if (!payload || (!payload.stocks && !payload.trades && !payload.dividends)) {
                        self.$message.error('文件结构不正确：缺少 stocks / trades / dividends 字段');
                        return;
                    }
                    self.$confirm(
                        '导入会合并到现有数据：同代码、同市场的股票将复用，交易与分红会追加。确定继续？',
                        '导入备份',
                        { type: 'warning', confirmButtonText: '导入' }
                    ).then(function () {
                        return request('/api/import', { method: 'POST', body: payload });
                    }).then(function (result) {
                        var text = '导入完成：股票 ' + result.importedStocks +
                            '，交易 ' + result.importedTrades +
                            '，分红 ' + result.importedDividends;
                        if (result.skipped) {
                            text += '，跳过 ' + result.skipped + ' 条无效记录';
                        }
                        self.$message.success(text);
                        self.load();
                    }).catch(function (error) {
                        if (error !== 'cancel' && error !== 'close') {
                            self.$message.error('导入失败：' + (error.message || error));
                        }
                    });
                };
                reader.readAsText(file, 'utf-8');
            }
        }
    });
})();
