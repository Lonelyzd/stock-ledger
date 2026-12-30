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

    /* 心选到价临近阈值（%）：现价仍高于目标买入价、但差距不超过该值视为「临近」 */
    var WISHLIST_NEAR_PCT = 3;

    /* 止盈止损「成本比例」模式的默认比例：止盈 1.025（+2.5%）、止损 0.975（-2.5%），
       未配置比例时预填到输入框，用户仍可改成任意值 */
    var DEFAULT_STOP_PROFIT_RATIO = 1.025;
    var DEFAULT_STOP_LOSS_RATIO = 0.975;

    /* 现价已到买入目标价：目标买入价 − 现价 ≥ 0（现价低于或等于目标买入价） */
    function wishlistBuyHit(row) {
        var gap = row ? toNumber(row.buyGap) : null;
        return gap !== null && gap >= 0;
    }

    /* 现价仍高于目标买入价但差距在 3% 以内：buyGap < 0 且 buyGapPct ≥ -3 */
    function wishlistBuyNear(row) {
        var gap = row ? toNumber(row.buyGap) : null;
        var pct = row ? toNumber(row.buyGapPct) : null;
        return gap !== null && gap < 0 && pct !== null && pct >= -WISHLIST_NEAR_PCT;
    }

    /* 到价提醒优先级：已到价 2 > 临近 1 > 其他 0 */
    function wishlistBuyRank(row) {
        if (wishlistBuyHit(row)) {
            return 2;
        }
        return wishlistBuyNear(row) ? 1 : 0;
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

    /* ---------- 持仓表列排序 ---------- */
    /* 取排序键值：直接取 StockMetrics 字段，派生列（标签 / 可免税 / 年分红）从上下文映射取；
       空值统一归一为 null，排序时恒排最后 */
    function holdingSortValue(row, prop, context) {
        if (!row) {
            return null;
        }
        var value;
        if (prop === 'tags') {
            value = (row.tags && row.tags.length) ? row.tags.join('、') : null;
        } else if (prop === 'group') {
            value = row.group ? String(row.group).trim() : null;
        } else if (prop === 'exemptShares') {
            var exemption = context.taxExemptionByStockId ? context.taxExemptionByStockId[row.id] : null;
            var exempt = exemption && exemption.exemptShares > 0 ? exemption.exemptShares : null;
            value = exempt;
        } else if (prop === 'annualDividend') {
            var forecast = context.forecastById ? context.forecastById[row.id] : null;
            var annual = forecast && forecast.annualDividend > 0 ? forecast.annualDividend : null;
            value = annual;
        } else {
            value = row[prop];
        }
        if (value === null || value === undefined || value === '') {
            return null;
        }
        if (typeof value === 'number') {
            return isNaN(value) ? null : value;
        }
        if (typeof value === 'boolean') {
            return value ? 1 : 0;
        }
        return String(value);
    }

    /* 排序键值比较：数值按大小，日期（YYYY-MM-DD）按字符，其余文本按中文拼音；空值由调用方统一置后 */
    function compareHoldingSortValue(a, b) {
        if (typeof a === 'number' && typeof b === 'number') {
            if (a === b) {
                return 0;
            }
            return a < b ? -1 : 1;
        }
        var left = String(a);
        var right = String(b);
        if (left === right) {
            return 0;
        }
        var datePattern = /^\d{4}-\d{2}-\d{2}/;
        if (datePattern.test(left) && datePattern.test(right)) {
            return left < right ? -1 : 1;
        }
        var result = left.localeCompare(right, 'zh-CN');
        if (result !== 0) {
            return result;
        }
        return left < right ? -1 : 1;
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
                authAgree: false,
                agreementVisible: false,
                currentUser: null,
                authForm: { username: '', password: '', confirmPassword: '' },
                loading: false,
                saving: false,
                stocks: [],
                summary: [],
                trades: [],
                dividends: [],
                /* 视图层级：wishlist=心选，holdings=持仓列表，memo=备忘录，stock=单股明细（下钻），ledger=全部流水，
                   asset=罐罐总览，mine=我的 */
                view: 'holdings',
                tabs: [
                    { key: 'wishlist', label: '心选', icon: 'el-icon-star-off' },
                    { key: 'holdings', label: '持有', icon: 'el-icon-s-finance' },
                    { key: 'memo', label: '备忘', icon: 'el-icon-notebook-2' },
                    { key: 'asset', label: '罐罐', icon: 'el-icon-wallet' },
                    { key: 'mine', label: '我的', icon: 'el-icon-user' }
                ],
                /* ---------- 心选（自选列表） ---------- */
                wishlist: [],
                wishlistLoading: false,
                wishlistRefreshing: false,
                wishlistDialogVisible: false,
                wishlistEditingId: null,
                wishlistLookupSeq: 0,
                wishlistQuoteLoading: false,
                wishlistQuoteTip: '保存时不填现价，会自动获取最新行情',
                wishlistGroupFilter: '',
                wishlistKnownGroups: [],
                wishlistUngroupedLabel: '未分组',
                wishlistGlobalGrid: [],
                wishlistGlobalGridCustom: false,
                wishlistForm: {
                    code: '',
                    name: '',
                    market: 'A股',
                    currency: 'CNY',
                    currentPrice: null,
                    priceDate: '',
                    note: '',
                    group: '',
                    dps: null,
                    targetMode: 'price',
                    targetBuyPrice: null,
                    targetSellPrice: null,
                    targetBuyYield: null,
                    targetSellYield: null
                },
                wishlistRules: {
                    code: [{ required: true, message: '请填写股票代码', trigger: 'blur' }],
                    name: [{ required: true, message: '请填写股票名称', trigger: 'blur' }]
                },
                /* 心选目标变更记录弹窗 */
                wishlistHistoryVisible: false,
                wishlistHistoryLoading: false,
                wishlistHistory: null,
                /* 股息率网格配置弹窗：scope = global（全局模板）| item（单股专属） */
                gridDialogVisible: false,
                gridDialogSaving: false,
                gridDialogScope: 'global',
                gridDialogRow: null,
                gridDialogTiers: [],
                /* 建仓规划弹窗：总投入 + 分批买入与执行状态 */
                buildPlanDialogVisible: false,
                buildPlanSaving: false,
                buildPlanRow: null,
                buildPlanForm: {
                    totalAmount: '',
                    note: '',
                    batches: []
                },
                /* ---------- 备忘录：某只股票在什么价位买入 / 卖出，可设有效期与状态 ---------- */
                memos: [],
                memoLoading: false,
                memoDialogVisible: false,
                memoEditingId: null,
                memoLookupSeq: 0,
                /* 从持仓股票下拉选中的股票 id（为空表示自行输入或未选） */
                memoPickHolding: '',
                /* 状态筛选：all=全部，pending=待办，done=已完成，canceled=已取消 */
                memoStatusFilter: 'all',
                memoForm: {
                    code: '',
                    name: '',
                    market: 'A股',
                    side: 'buy',
                    price: null,
                    quantity: null,
                    expireDate: null,
                    status: 'pending',
                    note: ''
                },
                memoRules: {
                    code: [{ required: true, message: '请填写股票代码', trigger: 'blur' }],
                    name: [{ required: true, message: '请填写股票名称', trigger: 'blur' }],
                    side: [{ required: true, message: '请选择买卖方向', trigger: 'change' }],
                    price: [{ required: true, message: '请填写目标价位', trigger: 'blur' }]
                },
                /* 单股明细下钻 */
                activeStockId: null,
                /* 明细页深链待打开：从新页面进入时，等账户数据加载后再定位到该股票 */
                deepLinkStockId: parseStockIdFromQuery(),
                /* 视口高度，用于计算数据表格的最大高度 */
                viewportHeight: window.innerHeight,
                viewportWidth: window.innerWidth,
                detailTab: 'trades',
                ledgerTab: 'trades',
                tagFilter: [],
                /* 持有页状态分段：open = 持仓中，closed = 已清仓（按 hasOpenPosition 区分，不混排） */
                holdingStatus: 'open',
                /* 持仓表列排序：prop 为列排序键（对应 StockMetrics 字段或派生键），order 为 ascending / descending；
                   空对象表示未排序，回退后端默认序（market, code） */
                holdingSort: { prop: '', order: null },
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
                    tags: [],
                    stopProfitMode: 'price',
                    stopProfitPrice: null,
                    stopProfitRatio: DEFAULT_STOP_PROFIT_RATIO,
                    stopLossMode: 'price',
                    stopLossPrice: null,
                    stopLossRatio: DEFAULT_STOP_LOSS_RATIO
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

                /* ---------- 分红看板：年度测算 / 覆盖目标 / 持仓分组 / 市场分布 / 年度收息目标 / 12 月收息 ---------- */
                dashboard: {
                    forecast: null,
                    coverage: null,
                    groups: null,
                    markets: null,
                    target: null,
                    monthlyDividends: []
                },

                /* ---------- 分红税豁免：FIFO 还原每批买入日 + 逐笔分红适用税率（只读；接口失败降级为 null） ---------- */
                taxExemption: null,
                taxExemptionDialogVisible: false,

                /* 持仓列表的分组筛选，空串表示不筛 */
                groupFilter: '',
                /* 持仓列表的市场筛选，空串表示不筛；值为「未分类」时匹配 market 为空的股票 */
                marketFilter: '',
                /* 持仓表止盈止损快捷设置弹窗 */
                targetsDialogVisible: false,
                targetsEditingId: null,
                targetsSaving: false,
                /* 每侧二选一：price 固定金额 / ratio 按分红摊薄成本的比例（止盈默认 1.025 / 止损默认 0.975） */
                targetsForm: {
                    stopProfitMode: 'price',
                    stopProfitPrice: null,
                    stopProfitRatio: DEFAULT_STOP_PROFIT_RATIO,
                    stopLossMode: 'price',
                    stopLossPrice: null,
                    stopLossRatio: DEFAULT_STOP_LOSS_RATIO
                },
                /* 年度收息目标设置弹窗 */
                annualTargetDialogVisible: false,
                annualTargetSaving: false,
                annualTargetInput: null,
                /* 持有页顶部概览（年度目标 / 12 月收息 / 市场分布）展开状态：
                   默认收起，避免概览挤压下方持仓表格；需要时点击标题栏「展开」查看 */
                holdingsBoardOpen: false,
                /* 止盈止损提醒 / 可免税卖出提醒的展开状态：默认收起，
                   提醒条数多时只显示标题行，避免挤压下方持仓表格；点击标题栏「展开」查看明细 */
                targetAlertsOpen: false,
                taxExemptAlertsOpen: false,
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
                /* 折线图悬停：costHoverIndex 为 costChart.points 的下标，-1 表示未悬停；
                   costTipLeft/costTipTop 为提示卡片相对视口的像素坐标（fixed 定位，避免被弹窗 overflow 裁切） */
                costHoverIndex: -1,
                costTipLeft: 0,
                costTipTop: 0,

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
            /* 登录 / 注册表单校验：注册时多一个确认密码，必须与密码一致 */
            authRules: function () {
                var rules = {
                    username: [
                        { required: true, message: '请输入用户名', trigger: 'blur' },
                        { pattern: /^[A-Za-z0-9_]{3,32}$/, message: '3-32 位字母、数字或下划线', trigger: 'blur' }
                    ],
                    password: [
                        { required: true, message: '请输入密码', trigger: 'blur' },
                        { min: 6, max: 128, message: '密码长度 6-128 位', trigger: 'blur' }
                    ]
                };
                if (this.authMode === 'register') {
                    var self = this;
                    rules.confirmPassword = [
                        { required: true, message: '请再次输入密码', trigger: 'blur' },
                        {
                            validator: function (rule, value, callback) {
                                if (value !== self.authForm.password) {
                                    callback(new Error('两次输入的密码不一致'));
                                } else {
                                    callback();
                                }
                            },
                            trigger: 'blur'
                        }
                    ];
                }
                return rules;
            },
            /* 自适应高度的视图：表格撑满卡片，页面本身不滚动。
               窄屏下持有页上方有概览看板 + 多行筛选，固定视口会把表格压到看不见，
               因此窄屏下持有页改为自然滚动，表格按内容自适应高度。 */
            fitView: function () {
                if (this.viewportWidth <= 768) {
                    if (this.view === 'holdings') {
                        return false;
                    }
                }
                return ['holdings', 'stock', 'ledger', 'wishlist', 'memo'].indexOf(this.view) >= 0;
            },
            /* 是否需要渲染通用内容卡片（asset 只有总览看板，mine 自带卡片，都不需要空壳） */
            panelWithContentCard: function () {
                return this.view !== 'asset' && this.view !== 'mine';
            },
            /* 当前高亮的底部 Tab */
            activeTab: function () {
                if (this.view === 'holdings' || this.view === 'stock' || this.view === 'ledger') {
                    return 'holdings';
                }
                return this.view;
            },
            tabIndex: function () {
                var current = this.activeTab;
                for (var i = 0; i < this.tabs.length; i++) {
                    if (this.tabs[i].key === current) {
                        return i;
                    }
                }
                return 1;
            },
            /* 毛玻璃指示条的位置：按 Tab 数量等分 */
            tabPillLeft: function () {
                return 'calc(' + (this.tabIndex * (100 / this.tabs.length)) + '% + 4px)';
            },
            tabPillWidth: function () {
                return 'calc(' + (100 / this.tabs.length) + '% - 8px)';
            },
            /* 单股明细层隐藏顶部总览与分红看板，只保留该股明细，给表格留出视口空间 */
            showOverview: function () {
                return this.view !== 'stock';
            },
            hasStocks: function () {
                return this.stocks.length > 0;
            },
            /* 持仓中（quantity > 0）与已清仓的股票数量，供持有页分段切换与筛选提示使用 */
            openStockCount: function () {
                var count = 0;
                this.stocks.forEach(function (stock) {
                    if (stock.hasOpenPosition) {
                        count += 1;
                    }
                });
                return count;
            },
            closedStockCount: function () {
                return this.stocks.length - this.openStockCount;
            },
            /* 当前状态分段下的股票总数（作为筛选计数分母） */
            holdingTotal: function () {
                return this.holdingStatus === 'closed' ? this.closedStockCount : this.openStockCount;
            },
            /* 当前状态下没有可展示股票时的空表文案 */
            holdingEmptyText: function () {
                if (this.tagFilter.length || this.groupFilter || this.marketFilter) {
                    return '当前筛选条件下没有股票';
                }
                return this.holdingStatus === 'closed'
                    ? '暂无已清仓股票'
                    : (this.closedStockCount > 0 ? '暂无持仓股票，已清仓的可在「已清仓」查看' : '暂无股票，点击「添加股票」开始');
            },
            currentYear: function () {
                return new Date().getFullYear();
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
            /* 市场分布：按市场归并市值/成本/盈亏/年分红，未分类排在最后 */
            marketSummaries: function () {
                return (this.dashboard && this.dashboard.markets && this.dashboard.markets.markets)
                    ? this.dashboard.markets.markets : [];
            },
            knownMarkets: function () {
                return (this.dashboard && this.dashboard.markets && this.dashboard.markets.knownMarkets)
                    ? this.dashboard.markets.knownMarkets : [];
            },
            unclassifiedMarketLabel: function () {
                return (this.dashboard && this.dashboard.markets && this.dashboard.markets.unclassifiedLabel)
                    ? this.dashboard.markets.unclassifiedLabel : '未分类';
            },
            /* 年度收息目标进度：目标空时其余字段仍展示组合测算值 */
            annualTarget: function () {
                return (this.dashboard && this.dashboard.target) ? this.dashboard.target : null;
            },
            annualTargetSet: function () {
                return !!(this.annualTarget && this.annualTarget.annualTarget !== null
                    && this.annualTarget.annualTarget !== undefined);
            },
            annualTargetPercent: function () {
                var target = this.annualTarget;
                if (!target || target.progress === null || target.progress === undefined) {
                    return 0;
                }
                var value = toNumber(target.progress) || 0;
                var percent = value * 100;
                if (percent > 100) {
                    return 100;
                }
                return percent < 0 ? 0 : Number(percent.toFixed(1));
            },
            /* 年度目标进度条状态：达成用 success */
            annualTargetStatus: function () {
                return (this.annualTarget && this.annualTarget.achieved) ? 'success' : '';
            },
            /* 12 个月收息柱状图：按 已到账 + 待发放 堆叠，柱高按全年最大月归一化 */
            monthlyDividends: function () {                var raw = (this.dashboard && this.dashboard.monthlyDividends) ? this.dashboard.monthlyDividends : [];
                var list = [];
                for (var m = 1; m <= 12; m++) {
                    var found = null;
                    for (var i = 0; i < raw.length; i++) {
                        if (raw[i] && raw[i].month === m) {
                            found = raw[i];
                            break;
                        }
                    }
                    var item = found || {
                        month: m,
                        label: m + '月',
                        receivedNet: 0,
                        pendingNet: 0,
                        count: 0,
                        pendingCount: 0
                    };
                    var received = toNumber(item.receivedNet) || 0;
                    var pending = toNumber(item.pendingNet) || 0;
                    list.push({
                        month: m,
                        label: item.label || (m + '月'),
                        receivedNet: received,
                        pendingNet: pending,
                        total: received + pending,
                        count: item.count || 0,
                        pendingCount: item.pendingCount || 0
                    });
                }
                var max = 0;
                list.forEach(function (item) {
                    if (item.total > max) {
                        max = item.total;
                    }
                });
                return list.map(function (item) {
                    return {
                        month: item.month,
                        label: item.label,
                        receivedNet: item.receivedNet,
                        pendingNet: item.pendingNet,
                        total: item.total,
                        count: item.count,
                        pendingCount: item.pendingCount,
                        receivedHeight: max > 0 ? Number((item.receivedNet / max * 100).toFixed(2)) : 0,
                        pendingHeight: max > 0 ? Number((item.pendingNet / max * 100).toFixed(2)) : 0
                    };
                });
            },
            /* 当前月份（1-12），用于柱状图高亮当月 */
            currentMonth: function () {
                return new Date().getMonth() + 1;
            },
            /* 12 个月中收息最高的月份金额，用于柱状图脚注提示 */
            monthlyMaxTotal: function () {
                var max = 0;
                (this.monthlyDividends || []).forEach(function (item) {
                    if (item.total > max) {
                        max = item.total;
                    }
                });
                return max;
            },
            /* 12 个月收息合计，用于柱状图标题提示 */
            monthlyDividendTotal: function () {
                var list = this.monthlyDividends || [];
                var total = 0;
                list.forEach(function (item) {
                    total += item.total;
                });
                return total;
            },
            /* 止盈止损提醒：统计触及或临近（±3% 内）的持仓，供持有页顶部提示 */
            targetAlerts: function () {
                var alerts = [];
                var money = function (value) {
                    var number = toNumber(value);
                    return number === null ? '—' : number.toFixed(2);
                };
                var self = this;
                var pctText = function (value) {
                    var number = toNumber(value);
                    if (number === null) {
                        return '';
                    }
                    var percent = number * 100;
                    return (percent >= 0 ? '+' : '') + percent.toFixed(2) + '%';
                };
                this.stocks.forEach(function (stock) {
                    if (!stock.hasOpenPosition) {
                        return;
                    }
                    var price = toNumber(stock.currentPrice);
                    if (price === null || price <= 0) {
                        return;
                    }
                    var profit = toNumber(stock.stopProfitPrice);
                    var loss = toNumber(stock.stopLossPrice);
                    var profitDist = toNumber(stock.stopProfitDistance);
                    var lossDist = toNumber(stock.stopLossDistance);
                    var profitSource = self.targetSourceSuffix(stock.stopProfitRatio);
                    var lossSource = self.targetSourceSuffix(stock.stopLossRatio);
                    if (stock.stopProfitHit) {
                        alerts.push({ key: stock.id + '-profit', id: stock.id, row: stock, name: stock.name, type: 'profit', level: 'hit', text: '已达止盈价 ' + money(profit) + profitSource });
                    } else if (profitDist !== null && profitDist <= 0.03) {
                        alerts.push({ key: stock.id + '-profit', id: stock.id, row: stock, name: stock.name, type: 'profit', level: 'near', text: '接近止盈价 ' + money(profit) + profitSource + '（距 ' + pctText(profitDist) + '）' });
                    }
                    if (stock.stopLossHit) {
                        alerts.push({ key: stock.id + '-loss', id: stock.id, row: stock, name: stock.name, type: 'loss', level: 'hit', text: '已达止损价 ' + money(loss) + lossSource });
                    } else if (lossDist !== null && lossDist >= -0.03) {
                        alerts.push({ key: stock.id + '-loss', id: stock.id, row: stock, name: stock.name, type: 'loss', level: 'near', text: '接近止损价 ' + money(loss) + lossSource + '（距 ' + pctText(lossDist) + '）' });
                    }
                });
                return alerts;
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
            /* 分红税豁免明细（接口按可免税股数倒序返回，原样渲染） */
            taxExemptionRows: function () {
                return (this.taxExemption && this.taxExemption.stocks) ? this.taxExemption.stocks : [];
            },
            /* 按股票 id 索引豁免判定，持仓表与明细页直接按 id 取 */
            taxExemptionByStockId: function () {
                var map = {};
                this.taxExemptionRows.forEach(function (item) {
                    map[item.stockId] = item;
                });
                return map;
            },
            /* 当前持仓中可免税卖出股数 > 0 的股票（接口已按可免税股数倒序） */
            exemptStocks: function () {
                return this.taxExemptionRows.filter(function (item) {
                    return item.exemptShares > 0;
                });
            },
            /* 当前下钻股票的分红税豁免判定，无数据时为 null */
            activeTaxExemption: function () {
                if (this.activeStockId === null || this.activeStockId === undefined) {
                    return null;
                }
                return this.taxExemptionByStockId[this.activeStockId] || null;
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
            /* 持仓表先按标签 / 分组 / 市场筛选，再按「持仓中 / 已清仓」分段，两段不混排；
             * 标签多选之间是「或」的关系，分组、市场与标签筛选是「与」的关系，
             * 分组为「未分组」时匹配 group 为空的股票，市场为「未分类」时匹配 market 为空的股票 */
            filteredStocks: function () {
                var selected = this.tagFilter || [];
                var group = this.groupFilter;
                var market = this.marketFilter;
                var self = this;
                return this.stocks.filter(function (stock) {
                    if (market) {
                        var marketName = (stock.market || '').trim();
                        if (market === (self.unclassifiedMarketLabel || '未分类')) {
                            if (marketName !== '') {
                                return false;
                            }
                        } else if (marketName !== market) {
                            return false;
                        }
                    }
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
            /* 当前分段下的股票：持仓中只取 hasOpenPosition=true，已清仓只取 false，两段永不混排；
             * 若已点表头排序（holdingSort），在此处按排序键重排：空值恒排最后，同值保持后端默认序 */
            visibleStocks: function () {
                var wantOpen = this.holdingStatus !== 'closed';
                var rows = this.filteredStocks.filter(function (stock) {
                    return !!stock.hasOpenPosition === wantOpen;
                });
                var sort = this.holdingSort;
                if (!sort || !sort.prop || !sort.order) {
                    return rows;
                }
                var context = {
                    forecastById: this.forecastById,
                    taxExemptionByStockId: this.taxExemptionByStockId
                };
                var prop = sort.prop;
                var factor = sort.order === 'descending' ? -1 : 1;
                return rows.slice().sort(function (a, b) {
                    var left = holdingSortValue(a, prop, context);
                    var right = holdingSortValue(b, prop, context);
                    if (left === null && right === null) {
                        return 0;
                    }
                    if (left === null) {
                        return 1;
                    }
                    if (right === null) {
                        return -1;
                    }
                    return compareHoldingSortValue(left, right) * factor;
                });
            },
            /* 工具栏「按标签筛选」候选：按当前分段聚合，避免出现只在另一段存在的标签 */
            holdingTagOptions: function () {
                var wantOpen = this.holdingStatus !== 'closed';
                var counter = {};
                var order = [];
                this.stocks.forEach(function (stock) {
                    if (!!stock.hasOpenPosition !== wantOpen) {
                        return;
                    }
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
            /* 工具栏「按分组筛选」候选：按当前分段（持仓中 / 已清仓）聚合，避免出现该段没有的分组；
             * 分组为空的股票统一归到「未分组」且排在最后 */
            holdingGroupOptions: function () {
                var wantOpen = this.holdingStatus !== 'closed';
                var ungrouped = this.ungroupedLabel || '未分组';
                var names = [];
                var hasBlank = false;
                this.stocks.forEach(function (stock) {
                    if (!!stock.hasOpenPosition !== wantOpen) {
                        return;
                    }
                    var name = (stock.group || '').trim();
                    if (!name) {
                        hasBlank = true;
                    } else if (names.indexOf(name) < 0) {
                        names.push(name);
                    }
                });
                if (hasBlank) {
                    names.push(ungrouped);
                }
                return names;
            },
            /* 工具栏「按市场筛选」候选：按当前分段聚合，市场为空的归到「未分类」且排在最后 */
            holdingMarketOptions: function () {
                var wantOpen = this.holdingStatus !== 'closed';
                var unclassified = this.unclassifiedMarketLabel || '未分类';
                var names = [];
                var hasBlank = false;
                this.stocks.forEach(function (stock) {
                    if (!!stock.hasOpenPosition !== wantOpen) {
                        return;
                    }
                    var name = (stock.market || '').trim();
                    if (!name) {
                        hasBlank = true;
                    } else if (names.indexOf(name) < 0) {
                        names.push(name);
                    }
                });
                if (hasBlank) {
                    names.push(unclassified);
                }
                return names;
            },
            /* ---------- 备忘录 ---------- */
            /* 新增备忘可选「持仓股票」：仅持仓中（hasOpenPosition），带出代码、名称、市场与持仓数量 */
            memoHoldingOptions: function () {
                var options = [];
                this.stocks.forEach(function (stock) {
                    if (!stock.hasOpenPosition) {
                        return;
                    }
                    options.push({
                        id: stock.id,
                        code: stock.code,
                        name: stock.name,
                        market: stock.market || 'A股',
                        quantity: toNumber(stock.quantity) || 0
                    });
                });
                return options;
            },
            /* 按状态筛选后的备忘录；待办在前、已完成 / 已取消在后，同状态内保持后端返回顺序 */
            visibleMemos: function () {
                var filter = this.memoStatusFilter;
                var list = this.memos;
                if (filter && filter !== 'all') {
                    list = this.memos.filter(function (item) {
                        return item.status === filter;
                    });
                }
                return list;
            },
            /* 备忘录统计：各状态数量与已过期待办数量 */
            memoStats: function () {
                var stats = { total: 0, pending: 0, done: 0, canceled: 0, expired: 0 };
                var today = todayString();
                this.memos.forEach(function (item) {
                    stats.total += 1;
                    if (item.status === 'done') {
                        stats.done += 1;
                    } else if (item.status === 'canceled') {
                        stats.canceled += 1;
                    } else {
                        stats.pending += 1;
                        if (item.expireDate && item.expireDate < today) {
                            stats.expired += 1;
                        }
                    }
                });
                return stats;
            },
            /* 当前正在编辑的备忘录；新增或已删除时为 null */
            memoEditingRow: function () {
                var id = this.memoEditingId;
                if (id === null || id === undefined) {
                    return null;
                }
                for (var i = 0; i < this.memos.length; i++) {
                    if (this.memos[i].id === id) {
                        return this.memos[i];
                    }
                }
                return null;
            },
            /* 生效中的过期提醒：待办且有效期已过的条目 */
            memoExpiredAlerts: function () {
                var today = todayString();
                return this.memos.filter(function (item) {
                    return item.status === 'pending' && item.expireDate && item.expireDate < today;
                });
            },
            /* 当前是否有任何筛选条件生效（用于工具栏提示切换） */
            hasHoldingFilters: function () {
                return !!(this.tagFilter.length || this.groupFilter || this.marketFilter);
            },
            /* 心选：按分组筛选；分组为「未分组」时匹配 group 为空的条目。
             * 已到 / 临近目标买入价的条目稳定提到最前，其余保持原有顺序 */
            visibleWishlist: function () {
                var group = this.wishlistGroupFilter;
                var self = this;
                var list = this.wishlist;
                if (group) {
                    list = this.wishlist.filter(function (item) {
                        var name = (item.group || '').trim();
                        if (group === (self.wishlistUngroupedLabel || '未分组')) {
                            return name === '';
                        }
                        return name === group;
                    });
                }
                return list.map(function (item, index) {
                    return { item: item, index: index };
                }).sort(function (a, b) {
                    return (wishlistBuyRank(b.item) - wishlistBuyRank(a.item)) || (a.index - b.index);
                }).map(function (entry) {
                    return entry.item;
                });
            },
            /* 心选统计：关注只数、所处网格档位分布、专属网格数量、已规划建仓数量、买入到价 / 临近数量 */
            wishlistStats: function () {
                var stats = {
                    total: this.wishlist.length, buy: 0, hold: 0, sell: 0,
                    customGrid: 0, planned: 0, buyHit: 0, buyNear: 0
                };
                this.wishlist.forEach(function (item) {
                    if (item.gridAction === 'buy') {
                        stats.buy += 1;
                    } else if (item.gridAction === 'sell') {
                        stats.sell += 1;
                    } else if (item.gridAction === 'hold') {
                        stats.hold += 1;
                    }
                    if (item.gridSource === 'custom') {
                        stats.customGrid += 1;
                    }
                    if (item.buildPlan) {
                        stats.planned += 1;
                    }
                    if (wishlistBuyHit(item)) {
                        stats.buyHit += 1;
                    } else if (wishlistBuyNear(item)) {
                        stats.buyNear += 1;
                    }
                });
                return stats;
            },
            /* 心选买入到价提醒：列出当前可见条目中已到价 / 临近目标买入价的股票，供顶部提醒条展示 */
            wishlistBuyAlerts: function () {
                var alerts = [];
                var self = this;
                this.visibleWishlist.forEach(function (item) {
                    if (wishlistBuyHit(item)) {
                        alerts.push({
                            key: item.id,
                            row: item,
                            name: item.name,
                            level: 'hit',
                            text: '现价 ' + self.money(item.currentPrice) + ' ≤ 目标买入价 ' + self.money(item.buyTargetPrice)
                        });
                    } else if (wishlistBuyNear(item)) {
                        var pct = toNumber(item.buyGapPct);
                        alerts.push({
                            key: item.id,
                            row: item,
                            name: item.name,
                            level: 'near',
                            text: '现价 ' + self.money(item.currentPrice) + '，距目标买入价 ' + self.money(item.buyTargetPrice)
                                + (pct === null ? '' : ' 仅高 ' + Math.abs(pct).toFixed(2) + '%')
                        });
                    }
                });
                return alerts;
            },
            /* 当前正在编辑的心选条目；新增或已删除时为 null */
            wishlistEditingRow: function () {
                var id = this.wishlistEditingId;
                if (id === null || id === undefined) {
                    return null;
                }
                for (var i = 0; i < this.wishlist.length; i++) {
                    if (this.wishlist[i].id === id) {
                        return this.wishlist[i];
                    }
                }
                return null;
            },
            /* 心选弹窗底部实时口径提示：按目标股息率换算目标价 / 按现价测算距目标距离 */
            wishlistTargetPreview: function () {
                var self = this;
                var form = this.wishlistForm || {};
                var price = toNumber(form.currentPrice);
                var dps = toNumber(form.dps);
                if (form.targetMode === 'yield') {
                    if (dps === null || dps <= 0) {
                        return '';
                    }
                    var buyYield = toNumber(form.targetBuyYield);
                    var sellYield = toNumber(form.targetSellYield);
                    var hasBuy = buyYield !== null && buyYield > 0;
                    var hasSell = sellYield !== null && sellYield > 0;
                    if (!hasBuy && !hasSell) {
                        return '';
                    }
                    var parts = [];
                    if (hasBuy) {
                        parts.push('目标买入 ≈ ' + self.money(round2(dps * 100 / buyYield)));
                    }
                    if (hasSell) {
                        parts.push('目标卖出 ≈ ' + self.money(round2(dps * 100 / sellYield)));
                    }
                    var text = '按 DPS ' + self.money(dps, 4) + ' 换算：' + parts.join(' · ');
                    if (price !== null && price > 0) {
                        text += '；按现价 ' + self.money(price) + ' 当前股息率 ' + (dps * 100 / price).toFixed(2) + '%';
                    }
                    return text;
                }
                var buy = toNumber(form.targetBuyPrice);
                var sell = toNumber(form.targetSellPrice);
                if (price === null || price <= 0 || (buy === null && sell === null)) {
                    return '';
                }
                var gapText = function (gap, isBuy) {
                    var pct = gap / price * 100;
                    var sign = pct > 0 ? '+' : '';
                    var hit = isBuy ? gap >= 0 : gap <= 0;
                    var near = isBuy
                        ? (gap < 0 && pct >= -WISHLIST_NEAR_PCT)
                        : (gap > 0 && pct <= WISHLIST_NEAR_PCT);
                    var note = hit ? '已到价 ' : (near ? '临近 ' : '还差 ');
                    return note + self.signed(gap) + '（' + sign + pct.toFixed(2) + '%）';
                };
                var segments = [];
                if (buy !== null) {
                    segments.push('买入 ' + gapText(round2(buy - price), true));
                }
                if (sell !== null) {
                    segments.push('卖出 ' + gapText(round2(sell - price), false));
                }
                return '按现价 ' + self.money(price) + '：' + segments.join(' · ');
            },
            /* 网格弹窗底部预览：按股息率升序展示档位链条，并提示无效档位 */
            gridDialogPreview: function () {
                var tiers = this.gridDialogTiers || [];
                var valid = [];
                var invalid = 0;
                tiers.forEach(function (tier) {
                    var y = toNumber(tier && tier.yield);
                    if (y === null || y < 0) {
                        invalid += 1;
                        return;
                    }
                    valid.push({
                        yield: y,
                        action: tier.action === 'buy' ? 'buy' : (tier.action === 'sell' ? 'sell' : 'hold'),
                        label: (tier.label || '').trim()
                    });
                });
                var actionText = function (action) {
                    return action === 'buy' ? '买入' : (action === 'sell' ? '卖出' : '合理');
                };
                if (!valid.length) {
                    var empty = this.gridDialogScope === 'item'
                        ? '当前没有有效档位：保存后清空专属档位，沿用全局模板。'
                        : '当前没有有效档位：保存后恢复内置默认模板。';
                    return invalid ? '有 ' + invalid + ' 档未填写有效股息率，保存时请补全或删除。' + empty : empty;
                }
                valid.sort(function (a, b) {
                    return a.yield - b.yield;
                });
                var chain = valid.map(function (t) {
                    var yieldText = t.yield.toFixed(2).replace(/\.?0+$/, '');
                    return yieldText + '% ' + actionText(t.action) + (t.label ? '（' + t.label + '）' : '');
                }).join(' → ');
                var text = '保存后共 ' + valid.length + ' 档，按股息率升序判定：' + chain;
                if (invalid) {
                    text += '；另有 ' + invalid + ' 档无效，保存时请补全或删除';
                }
                return text;
            },
            /* 建仓规划弹窗底部实时预览：按已执行/待执行算出实际与计划投入、下一批到价提示 */
            buildPlanPreview: function () {
                var self = this;
                var form = this.buildPlanForm || {};
                var batches = form.batches || [];
                if (!batches.length) {
                    var rawTotal = toNumber(form.totalAmount);
                    if (rawTotal !== null && rawTotal > 0) {
                        return '只填了计划总投入 ' + this.money(rawTotal) + '，尚未拆分批次；保存后仍视为有效规划。';
                    }
                    return '';
                }
                var planned = 0;
                var doneAmount = 0;
                var doneCount = 0;
                var pending = [];
                batches.forEach(function (batch) {
                    var price = toNumber(batch.price);
                    var amount = toNumber(batch.amount);
                    var quantity = toNumber(batch.quantity);
                    var planAmount = amount !== null ? amount : (price !== null && price > 0 && quantity !== null && quantity > 0
                        ? round2(price * quantity) : null);
                    if (planAmount !== null && planAmount >= 0) {
                        planned += planAmount;
                    }
                    if (batch.status === 'done') {
                        doneCount += 1;
                        var executedPrice = toNumber(batch.executedPrice);
                        var executedQuantity = toNumber(batch.executedQuantity);
                        if (executedPrice !== null && executedPrice > 0 && executedQuantity !== null && executedQuantity > 0) {
                            doneAmount += round2(executedPrice * executedQuantity);
                        } else if (planAmount !== null) {
                            doneAmount += planAmount;
                        }
                    } else if (price !== null && price > 0) {
                        pending.push(price);
                    }
                });
                var total = toNumber(form.totalAmount);
                if (total === null || total <= 0) {
                    total = round2(planned);
                }
                var text = '共 ' + batches.length + ' 批，已执行 ' + doneCount + ' 批，已建仓 ' + this.money(doneAmount) +
                    '，剩余 ' + this.money(Math.max(total - doneAmount, 0));
                if (total > 0) {
                    text += '，进度 ' + Math.min(100, doneAmount * 100 / total).toFixed(1) + '%';
                }
                if (pending.length) {
                    var next = Math.max.apply(null, pending);
                    var price = toNumber(self.buildPlanRow && self.buildPlanRow.currentPrice);
                    if (price !== null && price > 0) {
                        var gap = round2(next - price);
                        text += '；下一批 ' + this.money(next) + (gap >= 0 ? ' 已到价' : '，还差 ' + this.signed(gap) + '（' + this.signedPct(gap * 100 / price) + '）');
                    } else {
                        text += '；下一批触发价 ' + this.money(next);
                    }
                } else {
                    text += '；所有批次已执行';
                }
                return text;
            },
            /* 当前下钻的股票；股票被删除或数据未加载时为 null */
            /* 模拟弹窗使用的市场口径：与费率设置同一套归一化，ETF 归入「基金」 */
            simMarket: function () {
                return this.feeMarket(this.activeStock ? this.activeStock.market : 'A股');
            },
            /* 本笔手续费本身对每股成本的影响：与零费用场景对比，4 位小数，符号由数值正负决定 */
            simFeeCostImpactText: function () {
                var result = this.simResult;
                if (!result) {
                    return '—';
                }
                var value = toNumber(result.feeCostImpact);
                if (value === null) {
                    return '—';
                }
                var text = Math.abs(value).toLocaleString('zh-CN', {
                    minimumFractionDigits: 4,
                    maximumFractionDigits: 4
                });
                if (value > 0) {
                    return '+' + text;
                }
                if (value < 0) {
                    return '-' + text;
                }
                return text;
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
                /* 4 位小数的带符号格式：每股成本变化本身就常在 0.0001 ~ 0.0X 量级，2 位会把变化抹成 0.00 */
                var priceDeltaText = function (value) {
                    if (value === null || value === undefined) {
                        return '—';
                    }
                    var number = toNumber(value);
                    if (number === null) {
                        return '—';
                    }
                    var text = Math.abs(number).toLocaleString('zh-CN', {
                        minimumFractionDigits: 4,
                        maximumFractionDigits: 4
                    });
                    if (number > 0) {
                        return '+' + text;
                    }
                    if (number < 0) {
                        return '-' + text;
                    }
                    return text;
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
                        label: '每股成本变化（含本笔费用）',
                        before: priceText(before.avgCost),
                        after: priceText(after.avgCost),
                        delta: priceDeltaText(result.costPerShareDelta)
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
            /* 当前悬停的点：未悬停或图表未就绪时返回 null */
            costHoverPoint: function () {
                var chart = this.costChart;
                if (!chart || this.costHoverIndex < 0) {
                    return null;
                }
                return chart.points[this.costHoverIndex] || null;
            },
            costTipStyle: function () {
                return {
                    position: 'fixed',
                    left: Math.round(this.costTipLeft) + 'px',
                    top: Math.round(this.costTipTop) + 'px'
                };
            },
            /* 悬停点较上次每股成本的差价文案（含正负号，4 位小数） */
            costHoverDeltaText: function () {
                var point = this.costHoverPoint;
                return point ? this.costDeltaText(point.costPerShareDelta) : '';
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
                        index: index,
                        x: xOf(index),
                        y: yOf(value),
                        value: value,
                        current: !!p.current,
                        color: p.side === 'sell' ? '#f56c6c' : (p.side === 'buy' ? '#409eff' : '#67c23a'),
                        /* 悬停提示用的数据：全部取自后端 CostHistoryResponse.Point，文案与弹窗表格一致 */
                        date: p.date || '',
                        side: p.side,
                        sideText: self.sideLabel(p.side),
                        quantity: p.quantity === null || p.quantity === undefined ? null : Number(p.quantity),
                        price: toNumber(p.price),
                        positionAfter: toNumber(p.positionAfter),
                        costPerShare: value,
                        costPerShareDelta: toNumber(p.costPerShareDelta),
                        costAmount: toNumber(p.costAmount),
                        realizedPnl: toNumber(p.realizedPnl),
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
                var self = this;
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
                /* 悬停时的引导线和放大环：由 costHoverPoint 驱动，随悬停点变化重绘 */
                var hoverPoint = self.costHoverPoint;
                if (hoverPoint) {
                    out.push('<line x1="' + round(hoverPoint.x) + '" x2="' + round(hoverPoint.x)
                        + '" y1="' + round(chart.plot.top) + '" y2="' + round(chart.plot.top + chart.plot.height)
                        + '" stroke="#409eff" stroke-opacity="0.45" stroke-dasharray="3 3"></line>');
                }
                chart.points.forEach(function (point, index) {
                    out.push('<circle cx="' + round(point.x) + '" cy="' + round(point.y) + '" r="'
                        + (point.current ? 4 : 2.6) + '" fill="' + esc(point.color)
                        + '" stroke="#fff" stroke-width="1"></circle>');
                });
                if (hoverPoint) {
                    out.push('<circle cx="' + round(hoverPoint.x) + '" cy="' + round(hoverPoint.y)
                        + '" r="6" fill="none" stroke="' + esc(hoverPoint.color)
                        + '" stroke-width="2" stroke-opacity="0.75" pointer-events="none"></circle>');
                }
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
                self.viewportWidth = window.innerWidth;
                self.relayoutTables();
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
            /* 底部 Tab 切换 */
            switchTab: function (view) {
                if (view === this.activeTab && view === this.view) {
                    return;
                }
                this.view = view;
                this.activeStockId = null;
                this.clearStockDeepLink();
                this.scrollTop();
                if (view === 'wishlist' && !this.wishlist.length) {
                    this.loadWishlist();
                }
                if (view === 'memo' && !this.memos.length) {
                    this.loadMemos();
                }
                this.relayoutTables();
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
                        'ledgerTradesTable', 'ledgerDividendsTable', 'wishlistTable',
                        'memoTable'].forEach(function (ref) {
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
                if (this.view === 'holdings') {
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
                this.authAgree = false;
                this.agreementVisible = false;
                this.authSubmitting = false;
                this.authForm.password = '';
                this.authForm.confirmPassword = '';
                this.stocks = [];
                this.summary = [];
                this.trades = [];
                this.dividends = [];
                this.taxExemption = null;
                this.taxExemptionDialogVisible = false;
                this.wishlist = [];
                this.wishlistKnownGroups = [];
                this.wishlistGroupFilter = '';
                this.wishlistGlobalGrid = [];
                this.wishlistGlobalGridCustom = false;
                this.wishlistDialogVisible = false;
                this.wishlistHistoryVisible = false;
                this.wishlistHistory = null;
                this.gridDialogVisible = false;
                this.gridDialogRow = null;
                this.memos = [];
                this.memoDialogVisible = false;
                this.memoEditingId = null;
                this.view = 'holdings';
                this.activeStockId = null;
            },
            switchAuthMode: function (mode) {
                var self = this;
                this.authMode = mode === 'register' ? 'register' : 'login';
                this.authForm.confirmPassword = '';
                this.$nextTick(function () {
                    if (self.$refs.authForm) {
                        self.$refs.authForm.clearValidate();
                    }
                });
            },
            openAgreement: function () {
                this.agreementVisible = true;
            },
            submitAuth: function () {
                var self = this;
                if (!this.authAgree) {
                    this.$message.warning('请先阅读并同意《账户与数据说明》');
                    return;
                }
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
                        self.authForm.confirmPassword = '';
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
                self.loadWishlist();
                self.loadMemos();
                self.loadTaxExemption();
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
                var fallback = {
                    forecast: null, coverage: null, groups: null,
                    markets: null, target: null, monthlyDividends: []
                };
                return request('/api/dividends/dashboard').then(function (data) {
                    self.dashboard = data || fallback;
                }).catch(function () {
                    self.dashboard = fallback;
                });
            },
            /* ---------- 分红税豁免 ---------- */
            /* 按 FIFO 还原每批买入日，给出逐笔分红适用税率与当前可免税卖出股数；失败不阻塞主流程 */
            loadTaxExemption: function () {
                var self = this;
                return request('/api/dividends/tax-exemption').then(function (data) {
                    self.taxExemption = data || null;
                }).catch(function () {
                    self.taxExemption = null;
                });
            },
            openTaxExemptionDialog: function () {
                this.taxExemptionDialogVisible = true;
            },
            /* 档位文案：与后端 tierAt 口径一致（含边界） */
            tierText: function (tier) {
                if (tier === 'short') {
                    return '≤ 1 个月 · 20%';
                }
                if (tier === 'mid') {
                    return '> 1 个月且 ≤ 1 年 · 10%';
                }
                if (tier === 'exempt') {
                    return '> 1 年 · 免征';
                }
                return '';
            },
            tierShortText: function (tier) {
                if (tier === 'short') {
                    return '20% 档';
                }
                if (tier === 'mid') {
                    return '10% 档';
                }
                if (tier === 'exempt') {
                    return '免征';
                }
                return '—';
            },
            tierTag: function (tier) {
                if (tier === 'short') {
                    return 'danger';
                }
                if (tier === 'mid') {
                    return 'warning';
                }
                if (tier === 'exempt') {
                    return 'success';
                }
                return 'info';
            },
            openForecastDetail: function () {
                this.forecastDialogVisible = true;
            },
            /* 点分组卡片：切到该分组筛选，再点一次取消 */
            toggleGroupFilter: function (group) {
                this.groupFilter = (this.groupFilter === group) ? '' : group;
            },
            /* 点市场卡片：切到该市场筛选，再点一次取消 */
            toggleMarketFilter: function (market) {
                this.marketFilter = (this.marketFilter === market) ? '' : market;
            },
            clearHoldingFilters: function () {
                this.tagFilter = [];
                this.groupFilter = '';
                this.marketFilter = '';
            },
            /* 切换「持仓中 / 已清仓」分段，表格数据源随之切换，并重新计算表格布局；
             * 清掉只属于另一段的筛选值，避免切过去后停在空表上；分段切换时同时清掉列排序（表格按 key 重建） */
            switchHoldingStatus: function (status) {
                var next = status === 'closed' ? 'closed' : 'open';
                if (this.holdingStatus === next) {
                    return;
                }
                this.holdingStatus = next;
                this.holdingSort = { prop: '', order: null };
                if (this.groupFilter && this.holdingGroupOptions.indexOf(this.groupFilter) < 0) {
                    this.groupFilter = '';
                }
                if (this.marketFilter && this.holdingMarketOptions.indexOf(this.marketFilter) < 0) {
                    this.marketFilter = '';
                }
                if (this.tagFilter.length) {
                    var available = this.holdingTagOptions;
                    this.tagFilter = this.tagFilter.filter(function (tag) {
                        return available.indexOf(tag) >= 0;
                    });
                }
                this.relayoutTables();
            },
            /* 持仓表表头点击排序（sortable="custom"）：记下当前排序列与方向，由 visibleStocks 重排；
             * order 为 null 表示第三次点击取消排序，回退后端默认序（market, code） */
            onHoldingSortChange: function (payload) {
                var order = payload && (payload.order === 'ascending' || payload.order === 'descending')
                    ? payload.order
                    : null;
                var prop = order ? (payload.prop || '') : '';
                this.holdingSort = { prop: prop, order: order };
            },

            /* ---------- 年度收息目标 ---------- */
            /* 目标保存后重新拉看板刷新达成进度与所需本金 */
            refreshTargetViews: function () {
                return this.loadDashboard();
            },
            openAnnualTarget: function () {
                this.annualTargetInput = this.annualTarget ? toNumber(this.annualTarget.annualTarget) : null;
                this.annualTargetDialogVisible = true;
            },
            saveAnnualTarget: function () {
                var self = this;
                var value = optionalNumber(self.annualTargetInput);
                if (value !== null && value < 0) {
                    self.$message.warning('年度收息目标不能为负');
                    return;
                }
                self.annualTargetSaving = true;
                request('/api/settings/annual-dividend-target', {
                    method: 'PUT',
                    body: { annualDividendTarget: value }
                }).then(function () {
                    self.$message.success(value ? '年度收息目标已保存' : '已清除年度收息目标');
                    self.annualTargetDialogVisible = false;
                    return self.refreshTargetViews();
                }).catch(function (error) {
                    self.$message.error('保存失败：' + error.message);
                }).then(function () {
                    self.annualTargetSaving = false;
                });
            },
            /* 清空目标（值为 0 时后端按 null 处理） */
            clearAnnualTarget: function () {
                var self = this;
                self.annualTargetInput = null;
                self.annualTargetDialogVisible = false;
                self.annualTargetSaving = true;
                request('/api/settings/annual-dividend-target', {
                    method: 'PUT',
                    body: { annualDividendTarget: null }
                }).then(function () {
                    self.$message.success('已清除年度收息目标');
                    return self.refreshTargetViews();
                }).catch(function (error) {
                    self.$message.error('清除失败：' + error.message);
                }).then(function () {
                    self.annualTargetSaving = false;
                });
            },

            /* ---------- 止盈止损 ---------- */
            /* 持仓表「止盈止损」列弹窗：只改这两侧配置，不动股票其余字段 */
            openTargetsDialog: function (row) {
                this.targetsEditingId = row ? row.id : null;
                var profitRatio = row ? toNumber(row.stopProfitRatio) : null;
                var lossRatio = row ? toNumber(row.stopLossRatio) : null;
                this.targetsForm = {
                    stopProfitMode: profitRatio !== null ? 'ratio' : 'price',
                    stopProfitPrice: row && profitRatio === null ? toNumber(row.stopProfitPrice) : null,
                    /* 未配置比例时预填默认比例，只在该侧切到「成本比例」后才会生效 */
                    stopProfitRatio: profitRatio !== null ? profitRatio : DEFAULT_STOP_PROFIT_RATIO,
                    stopLossMode: lossRatio !== null ? 'ratio' : 'price',
                    stopLossPrice: row && lossRatio === null ? toNumber(row.stopLossPrice) : null,
                    stopLossRatio: lossRatio !== null ? lossRatio : DEFAULT_STOP_LOSS_RATIO
                };
                this.targetsDialogVisible = true;
            },
            saveStockTargets: function () {
                var self = this;
                var id = self.targetsEditingId;
                if (!id) {
                    return;
                }
                var form = self.targetsForm || {};
                var useProfitRatio = form.stopProfitMode === 'ratio';
                var useLossRatio = form.stopLossMode === 'ratio';
                var profit = useProfitRatio ? null : optionalNumber(form.stopProfitPrice);
                var loss = useLossRatio ? null : optionalNumber(form.stopLossPrice);
                var profitRatio = useProfitRatio ? optionalNumber(form.stopProfitRatio) : null;
                var lossRatio = useLossRatio ? optionalNumber(form.stopLossRatio) : null;
                if (profit !== null && profit < 0) {
                    self.$message.warning('止盈价不能为负');
                    return;
                }
                if (loss !== null && loss < 0) {
                    self.$message.warning('止损价不能为负');
                    return;
                }
                if (profitRatio !== null && profitRatio < 0) {
                    self.$message.warning('止盈比例不能为负');
                    return;
                }
                if (lossRatio !== null && lossRatio < 0) {
                    self.$message.warning('止损比例不能为负');
                    return;
                }
                self.targetsSaving = true;
                request('/api/stocks/' + id + '/targets', {
                    method: 'PATCH',
                    body: {
                        stopProfitPrice: profit,
                        stopLossPrice: loss,
                        stopProfitRatio: profitRatio,
                        stopLossRatio: lossRatio
                    }
                }).then(function () {
                    self.$message.success('止盈止损已保存');
                    self.targetsDialogVisible = false;
                    self.load();
                }).catch(function (error) {
                    self.$message.error('保存失败：' + error.message);
                }).then(function () {
                    self.targetsSaving = false;
                });
            },
            /* 止盈止损比例的文字形式，去掉无意义的尾零（1.0250 → 1.025） */
            targetRatioText: function (value) {
                var number = toNumber(value);
                if (number === null) {
                    return '';
                }
                return String(parseFloat(number.toFixed(4)));
            },
            /* 比例模式的来源后缀，如「（成本×1.025）」；固定金额模式返回空串 */
            targetSourceSuffix: function (ratio) {
                var number = toNumber(ratio);
                if (number === null) {
                    return '';
                }
                return '（成本×' + this.targetRatioText(number) + '）';
            },
            /* 止盈止损弹窗 / 股票弹窗里每侧的比例换算预览；比例模式且填了有效比例时展示 */
            targetRatioPreview: function (setup) {
                var isStockForm = setup.form === 'stock';
                var form = (isStockForm ? this.stockForm : this.targetsForm) || {};
                if (!form[setup.modeField] || form[setup.modeField] !== 'ratio') {
                    return '';
                }
                var ratio = optionalNumber(form[setup.ratioField]);
                if (ratio === null || ratio <= 0) {
                    return '';
                }
                var fallback = '× 分红摊薄成本（当前无持仓成本，暂不换算目标价）';
                var row = this.stockById(isStockForm ? this.stockEditingId : this.targetsEditingId);
                var cost = row ? toNumber(row.dilutedDividendCost) : null;
                if (cost === null) {
                    return fallback;
                }
                var price = cost * ratio;
                return '分红摊薄成本 ' + this.money(cost, 4) + ' × ' + this.targetRatioText(ratio)
                    + ' ≈ ' + this.money(price, 4);
            },
            /* 股票弹窗里与持仓表同口径的止盈止损校验，返回提示文案；通过返回空串 */
            validateStockTargets: function (payload) {
                if (payload.stopProfitPrice !== null && payload.stopProfitPrice < 0) {
                    return '止盈价不能为负';
                }
                if (payload.stopLossPrice !== null && payload.stopLossPrice < 0) {
                    return '止损价不能为负';
                }
                if (payload.stopProfitRatio !== null && payload.stopProfitRatio < 0) {
                    return '止盈比例不能为负';
                }
                if (payload.stopLossRatio !== null && payload.stopLossRatio < 0) {
                    return '止损比例不能为负';
                }
                return '';
            },
            /* 距触发涨跌幅，正数带 +，显示为百分比 */
            distanceText: function (value) {
                var number = toNumber(value);
                if (number === null) {
                    return '';
                }
                var percent = number * 100;
                var text = (percent >= 0 ? '+' : '') + percent.toFixed(2) + '%';
                return text;
            },
            /* 已清仓持有天数：后端按 清仓日期 − 首次买入日期 给自然日，0 天是合法值（当日买当日卖清） */
            holdingDaysText: function (days) {
                var number = toNumber(days);
                if (number === null) {
                    return '—';
                }
                return number + ' 天';
            },
            /* 该持仓是否已设置止盈或止损配置（固定价或成本比例任一即可） */
            hasTargets: function (row) {
                if (!row) {
                    return false;
                }
                return toNumber(row.stopProfitPrice) !== null || toNumber(row.stopLossPrice) !== null
                    || toNumber(row.stopProfitRatio) !== null || toNumber(row.stopLossRatio) !== null;
            },
            /* 某个月份的柱状图提示：已到账 / 待发放 / 笔数 */
            monthTitle: function (m) {
                if (!m) {
                    return '';
                }
                var text = m.label + '：已到账 ¥' + this.money(m.receivedNet);
                if (m.pendingNet > 0) {
                    text += '，待发放 ¥' + this.money(m.pendingNet) + '（' + m.pendingCount + ' 笔）';
                }
                return text + '，共 ' + m.count + ' 笔';
            },
            /* 币种金额 Map 的展示串，如「CNY 12,345.00 · HKD 2,000.00」 */
            mapText: function (map) {
                if (!map) {
                    return '';
                }
                var self = this;
                return Object.keys(map).map(function (currency) {
                    return currency + ' ' + self.money(map[currency]);
                }).join(' · ');
            },
            stopProfitHint: function (row) {
                if (!row) {
                    return '';
                }
                var profit = toNumber(row.stopProfitPrice);
                var ratio = toNumber(row.stopProfitRatio);
                if (profit === null && ratio === null) {
                    return '尚未设置止盈，点击设置';
                }
                if (profit === null) {
                    return '止盈比例 ' + this.targetRatioText(ratio) + '（分红摊薄成本 × ' + this.targetRatioText(ratio) + '）'
                        + '，当前无持仓成本，暂不提供距触发提示';
                }
                var source = this.targetSourceSuffix(ratio);
                var price = toNumber(row.currentPrice);
                var base = '止盈价 ' + this.money(profit, 2) + source;
                if (price === null || price <= 0) {
                    return base + '，填写现价后提供距触发提示';
                }
                base += '，距触发 ' + this.distanceText(row.stopProfitDistance);
                return row.stopProfitHit ? base + '（已触及）' : base;
            },
            stopLossHint: function (row) {
                if (!row) {
                    return '';
                }
                var loss = toNumber(row.stopLossPrice);
                var ratio = toNumber(row.stopLossRatio);
                if (loss === null && ratio === null) {
                    return '尚未设置止损，点击设置';
                }
                if (loss === null) {
                    return '止损比例 ' + this.targetRatioText(ratio) + '（分红摊薄成本 × ' + this.targetRatioText(ratio) + '）'
                        + '，当前无持仓成本，暂不提供距触发提示';
                }
                var source = this.targetSourceSuffix(ratio);
                var price = toNumber(row.currentPrice);
                var base = '止损价 ' + this.money(loss, 2) + source;
                if (price === null || price <= 0) {
                    return base + '，填写现价后提供距触发提示';
                }
                base += '，距触发 ' + this.distanceText(row.stopLossDistance);
                return row.stopLossHit ? base + '（已触及）' : base;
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
            /* 比例转百分比（不带正号）：0.1234 → 12.34%，用于息率 / 收益率 / 进度率 */
            ratePct: function (value) {
                var number = toNumber(value);
                if (number === null) {
                    return '—';
                }
                return (number * 100).toFixed(2) + '%';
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

            /* ---------- 心选（自选列表） ---------- */
            loadWishlist: function () {
                var self = this;
                self.wishlistLoading = true;
                return request('/api/wishlist').then(function (data) {
                    self.wishlist = (data && data.items) || [];
                    self.wishlistKnownGroups = (data && data.knownGroups) || [];
                    self.wishlistUngroupedLabel = (data && data.ungroupedLabel) || '未分组';
                    self.wishlistGlobalGrid = (data && data.yieldGrid) || [];
                    self.wishlistGlobalGridCustom = !!(data && data.yieldGridCustom);
                    if (self.wishlistGroupFilter &&
                            self.wishlistGroupFilter !== self.wishlistUngroupedLabel &&
                            self.wishlistKnownGroups.indexOf(self.wishlistGroupFilter) < 0) {
                        self.wishlistGroupFilter = '';
                    }
                }).catch(function () {
                    self.wishlist = self.wishlist || [];
                }).then(function () {
                    self.wishlistLoading = false;
                    self.relayoutTables();
                });
            },
            openWishlistDialog: function (row) {
                var self = this;
                self.wishlistEditingId = row ? row.id : null;
                self.wishlistQuoteTip = '保存时不填现价，会自动获取最新行情';
                self.wishlistLookupSeq += 1;
                self.wishlistForm = {
                    code: row ? row.code : '',
                    name: row ? row.name : '',
                    market: row ? row.market : 'A股',
                    currency: row ? row.currency : 'CNY',
                    currentPrice: row ? toNumber(row.currentPrice) : null,
                    priceDate: row ? (row.priceDate || '') : '',
                    note: row ? (row.note || '') : '',
                    group: row ? (row.group || '') : '',
                    dps: row ? toNumber(row.dps) : null,
                    targetMode: row && row.targetMode === 'yield' ? 'yield' : 'price',
                    targetBuyPrice: row ? toNumber(row.targetBuyPrice) : null,
                    targetSellPrice: row ? toNumber(row.targetSellPrice) : null,
                    targetBuyYield: row ? toNumber(row.targetBuyYield) : null,
                    targetSellYield: row ? toNumber(row.targetSellYield) : null
                };
                self.wishlistDialogVisible = true;
                self.$nextTick(function () {
                    if (self.$refs.wishlistForm) {
                        self.$refs.wishlistForm.clearValidate();
                    }
                });
                if (!row && self.wishlistForm.code) {
                    self.fetchWishlistQuote();
                }
            },
            /* 心选代码 / 名称联想：行情源不可用时静默返回空列表 */
            lookupWishlist: function (queryString, cb) {
                var self = this;
                var keyword = (queryString || '').trim();
                if (!keyword) {
                    cb([]);
                    return;
                }
                self.wishlistLookupSeq += 1;
                var seq = self.wishlistLookupSeq;
                request('/api/stocks/search?q=' + encodeURIComponent(keyword) + '&limit=10')
                    .then(function (data) {
                        if (seq !== self.wishlistLookupSeq) {
                            return;
                        }
                        cb((data && data.items) || []);
                    })
                    .catch(function () {
                        if (seq === self.wishlistLookupSeq) {
                            cb([]);
                        }
                    });
            },
            applyWishlistSuggestion: function (item) {
                var self = this;
                if (!item) {
                    return;
                }
                self.wishlistForm.code = item.code || self.wishlistForm.code;
                if (item.name) {
                    self.wishlistForm.name = item.name;
                }
                if (item.market) {
                    self.wishlistForm.market = item.market;
                }
                if (item.currency) {
                    self.wishlistForm.currency = item.currency;
                }
                self.fetchWishlistQuote();
            },
            fetchWishlistQuote: function () {
                var self = this;
                var code = (self.wishlistForm.code || '').trim();
                if (!code) {
                    return;
                }
                self.wishlistQuoteLoading = true;
                self.wishlistQuoteTip = '正在获取行情…';
                request('/api/stocks/quote?code=' + encodeURIComponent(code) +
                        '&market=' + encodeURIComponent(self.wishlistForm.market || 'A股'))
                    .then(function (data) {
                        if (data && data.available && data.price !== null && data.price !== undefined) {
                            self.wishlistForm.currentPrice = Number(data.price);
                            if (!self.wishlistForm.priceDate) {
                                self.wishlistForm.priceDate = todayString();
                            }
                            var tip = '已获取最新价' + data.price;
                            if (data.changePercent !== null && data.changePercent !== undefined) {
                                tip += '（当日 ' + data.changePercent + '%）';
                            }
                            self.wishlistQuoteTip = tip;
                        } else {
                            self.wishlistQuoteTip = '未取到行情，请手动填写现价';
                        }
                    })
                    .catch(function (error) {
                        self.wishlistQuoteTip = '行情获取失败：' + error.message;
                    })
                    .then(function () {
                        self.wishlistQuoteLoading = false;
                    });
            },
            submitWishlist: function () {
                var self = this;
                this.$refs.wishlistForm.validate(function (valid) {
                    if (!valid) {
                        return;
                    }
                    var payload = {
                        code: self.wishlistForm.code,
                        name: self.wishlistForm.name,
                        market: self.wishlistForm.market,
                        currency: self.wishlistForm.currency,
                        currentPrice: optionalNumber(self.wishlistForm.currentPrice),
                        priceDate: emptyToNull(self.wishlistForm.priceDate),
                        note: emptyToNull(self.wishlistForm.note),
                        group: emptyToNull(self.wishlistForm.group),
                        dps: optionalNumber(self.wishlistForm.dps),
                        targetMode: self.wishlistForm.targetMode === 'yield' ? 'yield' : 'price',
                        targetBuyPrice: optionalNumber(self.wishlistForm.targetBuyPrice),
                        targetSellPrice: optionalNumber(self.wishlistForm.targetSellPrice),
                        targetBuyYield: optionalNumber(self.wishlistForm.targetBuyYield),
                        targetSellYield: optionalNumber(self.wishlistForm.targetSellYield)
                    };
                    self.saving = true;
                    var promise = self.wishlistEditingId
                        ? request('/api/wishlist/' + self.wishlistEditingId, { method: 'PUT', body: payload })
                        : request('/api/wishlist', { method: 'POST', body: payload });
                    promise.then(function () {
                        self.$message.success('已保存');
                        self.wishlistDialogVisible = false;
                        self.loadWishlist();
                    }).catch(function (error) {
                        self.$message.error('保存失败：' + error.message);
                    }).then(function () {
                        self.saving = false;
                    });
                });
            },
            /* 心选列表里直接改现价 */
            saveWishlistPrice: function (row) {
                var self = this;
                var price = optionalNumber(row.currentPrice);
                request('/api/wishlist/' + row.id + '/price', {
                    method: 'PATCH',
                    body: { price: price }
                }).then(function () {
                    self.$message.success('现价已更新');
                    self.loadWishlist();
                }).catch(function (error) {
                    self.$message.error('保存失败：' + error.message);
                    self.loadWishlist();
                });
            },
            removeWishlist: function (row) {
                var self = this;
                self.$confirm('把「' + row.name + '」移出心选？不会影响已记入持仓的记录。', '确认删除', {
                    type: 'warning',
                    confirmButtonText: '移出心选'
                }).then(function () {
                    return request('/api/wishlist/' + row.id, { method: 'DELETE' });
                }).then(function () {
                    self.$message.success('已移出心选');
                    self.loadWishlist();
                }).catch(function (error) {
                    if (error !== 'cancel' && error !== 'close') {
                        self.$message.error('删除失败：' + (error.message || error));
                    }
                });
            },
            refreshWishlistPrices: function () {
                var self = this;
                if (self.wishlistRefreshing) {
                    return null;
                }
                self.wishlistRefreshing = true;
                return request('/api/wishlist/refresh-prices', { method: 'POST' })
                    .then(function (data) {
                        var updated = (data && data.updated) || 0;
                        var failed = (data && data.failed) || 0;
                        if (failed > 0) {
                            self.$message.warning('已更新 ' + updated + ' 只现价，' +
                                failed + ' 只未取到行情：' + (data.failedCodes || []).join('、'));
                        } else if (updated > 0) {
                            self.$message.success('已更新 ' + updated + ' 只现价');
                        } else {
                            self.$message.info('没有需要刷新的心选');
                        }
                        self.loadWishlist();
                    })
                    .catch(function (error) {
                        self.$message.error('刷新现价失败：' + error.message);
                    })
                    .then(function () {
                        self.wishlistRefreshing = false;
                    });
            },
            /* 心选转记持仓：复用添加股票弹窗，带入名称、代码、市场与现价 */
            convertWishlistToStock: function (item) {
                if (!item) {
                    return;
                }
                this.wishlistDialogVisible = false;
                this.openStockDialog({
                    id: null,
                    code: item.code,
                    name: item.name,
                    market: item.market,
                    currency: item.currency,
                    currentPrice: toNumber(item.currentPrice),
                    priceDate: item.priceDate || null,
                    note: item.note || '',
                    tags: [],
                    group: item.group || '',
                    dps: toNumber(item.dps)
                });
            },

            /* ---------- 心选扩展：分组 / 目标留痕 / 股息率网格 ---------- */
            /* 列表内快速改分组；传空表示未分组，失败时重载恢复 */
            changeWishlistGroup: function (row, value) {
                var self = this;
                var group = (value === null || value === undefined) ? '' : String(value).trim();
                var previous = row.group || '';
                row.group = group || null;
                request('/api/wishlist/' + row.id + '/group', { method: 'PATCH', body: { group: group } })
                    .then(function () {
                        self.$message.success('分组已更新');
                        self.loadWishlist();
                    })
                    .catch(function (error) {
                        row.group = previous || null;
                        self.$message.error('分组更新失败：' + error.message);
                        self.loadWishlist();
                    });
            },
            /* 「更多」下拉：建仓规划 / 目标记录 / 专属网格 / 移出心选 */
            handleWishlistCommand: function (command) {
                if (!command || !command.row) {
                    return;
                }
                var row = command.row;
                if (command.action === 'buildPlan') {
                    this.openBuildPlanDialog(row);
                } else if (command.action === 'history') {
                    this.openWishlistHistory(row);
                } else if (command.action === 'grid') {
                    this.openGridDialog('item', row);
                } else if (command.action === 'remove') {
                    this.removeWishlist(row);
                }
            },
            /* 目标变更留痕弹窗：打开即拉一次记录 */
            openWishlistHistory: function (row) {
                var self = this;
                if (!row) {
                    return;
                }
                self.wishlistHistory = { name: row.name, code: row.code, items: [] };
                self.wishlistHistoryVisible = true;
                self.wishlistHistoryLoading = true;
                request('/api/wishlist/' + row.id + '/target-history')
                    .then(function (data) {
                        if (self.wishlistHistory) {
                            self.wishlistHistory.items = (data && data.items) || [];
                        }
                    })
                    .catch(function (error) {
                        self.$message.error('读取目标记录失败：' + error.message);
                    })
                    .then(function () {
                        self.wishlistHistoryLoading = false;
                    });
            },
            /* 目标股息率换算目标价：dps × 100 ÷ 目标股息率；任一缺失返回 null */
            historyConverted: function (row) {
                var result = { buy: null, sell: null };
                if (!row || row.mode !== 'yield') {
                    return result;
                }
                var dps = toNumber(row.dps);
                if (dps === null || dps <= 0) {
                    return result;
                }
                var buyYield = toNumber(row.targetBuyYield);
                var sellYield = toNumber(row.targetSellYield);
                if (buyYield !== null && buyYield > 0) {
                    result.buy = round2(dps * 100 / buyYield);
                }
                if (sellYield !== null && sellYield > 0) {
                    result.sell = round2(dps * 100 / sellYield);
                }
                return result;
            },
            /* 股息率数值已是百分数（5 = 5%），直接保留两位展示 */
            yieldPct: function (value) {
                var number = toNumber(value);
                if (number === null) {
                    return '—';
                }
                return number.toFixed(2) + '%';
            },
            /* 带符号的百分比展示：正数补 +，用于距目标涨跌幅 */
            signedPct: function (value) {
                var number = toNumber(value);
                if (number === null) {
                    return '—';
                }
                return (number > 0 ? '+' : '') + number.toFixed(2) + '%';
            },
            /* 是否有可展示的距目标数据 */
            hasGap: function (row) {
                return !!row && ((row.buyGap !== null && row.buyGap !== undefined)
                    || (row.sellGap !== null && row.sellGap !== undefined));
            },
            /* 现价已到买入目标价：目标买入价 − 现价 ≥ 0（现价低于或等于目标买入价） */
            buyGapHit: function (row) {
                return wishlistBuyHit(row);
            },
            /* 现价仍高于目标买入价，但差距在 3% 以内 */
            buyGapNear: function (row) {
                return wishlistBuyNear(row);
            },
            /* 距买入目标价的样式类：已到价 gap-hit（红）、临近 gap-near（橙）、其余 gap-wait */
            buyGapClass: function (row) {
                if (wishlistBuyHit(row)) {
                    return 'gap-hit';
                }
                if (wishlistBuyNear(row)) {
                    return 'gap-near';
                }
                return 'gap-wait';
            },
            /* 距买入目标价的文案：已到价 / 临近 / 还差 */
            buyGapNote: function (row) {
                if (wishlistBuyHit(row)) {
                    return '已到价';
                }
                if (wishlistBuyNear(row)) {
                    return '临近';
                }
                return '还差';
            },
            /* 股票列到价 / 临近徽标的悬停说明 */
            wishlistBuyHint: function (row) {
                if (!row) {
                    return '';
                }
                if (wishlistBuyHit(row)) {
                    return '现价 ' + this.money(row.currentPrice) + '，已低于或等于目标买入价 ' + this.money(row.buyTargetPrice);
                }
                if (wishlistBuyNear(row)) {
                    var pct = toNumber(row.buyGapPct);
                    return '现价 ' + this.money(row.currentPrice) + '，距目标买入价 ' + this.money(row.buyTargetPrice)
                        + (pct === null ? '' : ' 仅高 ' + Math.abs(pct).toFixed(2) + '%');
                }
                return '';
            },
            /* 心选表格行高亮：已到价整行红底，临近整行橙底 */
            wishlistRowClass: function (context) {
                var row = context && context.row;
                if (!row) {
                    return '';
                }
                if (wishlistBuyHit(row)) {
                    return 'wishlist-hit';
                }
                if (wishlistBuyNear(row)) {
                    return 'wishlist-near';
                }
                return '';
            },
            /* 网格动作 → el-tag 类型：高息买入用红色（涨），低息卖出用绿色（跌），合理区灰色 */
            gridActionTag: function (action) {
                if (action === 'buy') {
                    return 'danger';
                }
                if (action === 'sell') {
                    return 'success';
                }
                return 'info';
            },
            gridActionText: function (action) {
                if (action === 'buy') {
                    return '买入';
                }
                if (action === 'sell') {
                    return '卖出';
                }
                return '合理';
            },
            /* 估值水位：0~100 的百分位，进度条与颜色分段 */
            valuationBar: function (percentile) {
                var number = toNumber(percentile);
                if (number === null) {
                    return 0;
                }
                if (number < 0) {
                    return 0;
                }
                if (number > 100) {
                    return 100;
                }
                return number;
            },
            valuationColor: function (percentile) {
                var number = toNumber(percentile);
                if (number === null) {
                    return '#C0C4CC';
                }
                if (number <= 30) {
                    return '#18A058';
                }
                if (number <= 70) {
                    return '#FA8C16';
                }
                return '#E34D4D';
            },
            valuationLevel: function (percentile) {
                var number = toNumber(percentile);
                if (number === null) {
                    return '';
                }
                if (number <= 30) {
                    return '低位';
                }
                if (number <= 70) {
                    return '中位';
                }
                return '高位';
            },
            valuationHint: function (row) {
                if (!row || row.valuationPercentile === null || row.valuationPercentile === undefined) {
                    return '';
                }
                var low = toNumber(row.valuationLow);
                var high = toNumber(row.valuationHigh);
                var text = '估值水位 = 现价在近一年日 K 收盘价区间中的位置（0 为最低，100 为最高）';
                if (row.valuationDays) {
                    text += '；样本 ' + row.valuationDays + ' 个交易日';
                }
                if (low !== null && high !== null) {
                    text += '，区间 ' + this.money(low) + ' ~ ' + this.money(high);
                }
                return text + '；数据取不到时显示「—」';
            },
            /* 切换目标模式时清掉另一套口径的草稿，避免两套目标混在一起 */
            onWishlistTargetModeChange: function (mode) {
                if (mode === 'yield') {
                    this.wishlistForm.targetBuyPrice = null;
                    this.wishlistForm.targetSellPrice = null;
                } else {
                    this.wishlistForm.targetBuyYield = null;
                    this.wishlistForm.targetSellYield = null;
                }
            },
            /* 内置默认股息率网格：与后端 DEFAULT_TIERS 保持一致 */
            defaultGridTiers: function () {
                return [
                    { yield: 0, action: 'sell', label: '低息区' },
                    { yield: 3, action: 'hold', label: '合理区' },
                    { yield: 5, action: 'buy', label: '高息区' }
                ];
            },
            /* 后端档位（yieldPct）转弹窗草稿（yield，字符串便于输入） */
            toGridDraft: function (tiers) {
                return (tiers || []).map(function (tier) {
                    var y = tier ? toNumber(tier.yield) : null;
                    return {
                        yield: y === null ? '' : String(y),
                        action: tier && (tier.action === 'buy' || tier.action === 'sell') ? tier.action : 'hold',
                        label: (tier && tier.label) || ''
                    };
                });
            },
            /* 打开股息率网格配置弹窗：global 编辑全局模板；item 编辑单股专属档位 */
            openGridDialog: function (scope, row) {
                var self = this;
                var isItem = scope === 'item' && row;
                self.gridDialogScope = isItem ? 'item' : 'global';
                self.gridDialogRow = isItem ? row : null;
                if (isItem) {
                    var hasCustom = row.gridSource === 'custom' && row.gridTiers && row.gridTiers.length;
                    self.gridDialogTiers = self.toGridDraft(hasCustom ? row.gridTiers : self.wishlistGlobalGrid);
                    self.gridDialogVisible = true;
                    return;
                }
                self.gridDialogTiers = self.toGridDraft(self.wishlistGlobalGrid);
                self.gridDialogVisible = true;
                request('/api/wishlist/yield-grid').then(function (data) {
                    if (self.gridDialogScope === 'global' && self.gridDialogVisible) {
                        self.wishlistGlobalGrid = (data && data.tiers) || self.wishlistGlobalGrid;
                        self.gridDialogTiers = self.toGridDraft(self.wishlistGlobalGrid);
                    }
                }).catch(function () {
                    if (!self.gridDialogTiers.length) {
                        self.gridDialogTiers = self.toGridDraft(self.defaultGridTiers());
                    }
                });
            },
            addGridTier: function () {
                if ((this.gridDialogTiers || []).length >= 10) {
                    this.$message.warning('最多 10 档');
                    return;
                }
                var last = this.gridDialogTiers.length
                    ? toNumber(this.gridDialogTiers[this.gridDialogTiers.length - 1].yield) : null;
                var next = last === null ? 0 : last + 1;
                this.gridDialogTiers.push({ yield: String(next), action: 'hold', label: '' });
            },
            removeGridTier: function (index) {
                if (index >= 0 && index < this.gridDialogTiers.length) {
                    this.gridDialogTiers.splice(index, 1);
                }
            },
            resetGridTiers: function () {
                this.gridDialogTiers = this.toGridDraft(this.defaultGridTiers());
            },
            /* 清空单股专属档位：保存空数组后回到沿用全局模板 */
            clearItemGrid: function () {
                var self = this;
                if (!self.gridDialogRow) {
                    return;
                }
                request('/api/wishlist/' + self.gridDialogRow.id + '/yield-grid', {
                    method: 'PUT',
                    body: { tiers: [] }
                }).then(function () {
                    self.$message.success('已清空专属档位，沿用全局模板');
                    self.gridDialogVisible = false;
                    self.loadWishlist();
                }).catch(function (error) {
                    self.$message.error('清空失败：' + error.message);
                });
            },
            /* 网格弹窗保存：校验每档股息率非负、按升序提交；空档位即恢复默认 / 清空 */
            submitGridDialog: function () {
                var self = this;
                var tiers = [];
                for (var i = 0; i < self.gridDialogTiers.length; i++) {
                    var draft = self.gridDialogTiers[i] || {};
                    var raw = draft.yield;
                    if (raw === null || raw === undefined || String(raw).trim() === '') {
                        self.$message.warning('第 ' + (i + 1) + ' 档请填写股息率，或删除该档');
                        return;
                    }
                    var y = Number(raw);
                    if (isNaN(y)) {
                        self.$message.warning('第 ' + (i + 1) + ' 档股息率不是有效数字');
                        return;
                    }
                    if (y < 0) {
                        self.$message.warning('第 ' + (i + 1) + ' 档股息率不能为负');
                        return;
                    }
                    tiers.push({
                        yield: y,
                        action: draft.action === 'buy' || draft.action === 'sell' ? draft.action : 'hold',
                        label: (draft.label || '').trim()
                    });
                }
                tiers.sort(function (a, b) {
                    return a.yield - b.yield;
                });
                self.gridDialogSaving = true;
                var isItem = self.gridDialogScope === 'item';
                var promise;
                if (isItem) {
                    if (!self.gridDialogRow) {
                        self.gridDialogSaving = false;
                        return;
                    }
                    promise = request('/api/wishlist/' + self.gridDialogRow.id + '/yield-grid', {
                        method: 'PUT',
                        body: { tiers: tiers }
                    });
                } else {
                    promise = request('/api/wishlist/yield-grid', {
                        method: 'PUT',
                        body: { tiers: tiers }
                    });
                }
                promise.then(function (data) {
                    self.$message.success(tiers.length ? '网格已保存' : (isItem ? '已清空专属档位' : '已恢复默认模板'));
                    if (!isItem) {
                        self.wishlistGlobalGrid = (data && data.tiers) || [];
                        self.wishlistGlobalGridCustom = !!(data && data.custom);
                    }
                    self.gridDialogVisible = false;
                    self.loadWishlist();
                }).catch(function (error) {
                    self.$message.error('保存失败：' + error.message);
                }).then(function () {
                    self.gridDialogSaving = false;
                });
            },

            /* ---------- 心选扩展：建仓规划 ---------- */
            /* 后端规划 → 弹窗草稿（字符串便于输入；已执行批次保留成交信息） */
            toBuildBatchDraft: function (batch) {
                var price = batch ? toNumber(batch.price) : null;
                var amount = batch ? toNumber(batch.amount) : null;
                var quantity = batch ? toNumber(batch.quantity) : null;
                var executedPrice = batch ? toNumber(batch.executedPrice) : null;
                var executedQuantity = batch ? toNumber(batch.executedQuantity) : null;
                var done = !!batch && batch.status === 'done';
                return {
                    price: price === null ? '' : String(price),
                    amount: amount === null ? '' : String(amount),
                    quantity: quantity === null ? '' : String(quantity),
                    status: done ? 'done' : 'pending',
                    executedPrice: done && executedPrice !== null ? String(executedPrice) : '',
                    executedQuantity: done && executedQuantity !== null ? String(executedQuantity) : '',
                    executedAt: done && batch.executedAt ? batch.executedAt : (done ? todayString() : ''),
                    note: batch && batch.note ? batch.note : ''
                };
            },
            openBuildPlanDialog: function (row) {
                var self = this;
                if (!row) {
                    return;
                }
                self.buildPlanRow = row;
                var plan = row.buildPlan || null;
                self.buildPlanForm = {
                    totalAmount: plan && toNumber(plan.totalAmount) !== null ? String(toNumber(plan.totalAmount)) : '',
                    note: plan && plan.note ? plan.note : '',
                    batches: plan && plan.batches && plan.batches.length
                        ? plan.batches.map(function (b) { return self.toBuildBatchDraft(b); })
                        : []
                };
                self.buildPlanDialogVisible = true;
            },
            /* 新增一批：触发价默认取现价，金额默认已填总投入的 1/3（四舍五入到分） */
            addBuildBatch: function () {
                var batches = this.buildPlanForm.batches;
                if (batches.length >= 20) {
                    this.$message.warning('建仓批次最多 20 批');
                    return;
                }
                var price = this.buildPlanRow ? toNumber(this.buildPlanRow.currentPrice) : null;
                var total = toNumber(this.buildPlanForm.totalAmount);
                var amount = total !== null && total > 0 ? String(round2(total / 3)) : '';
                batches.push({
                    price: price !== null && price > 0 ? String(price) : '',
                    amount: amount,
                    quantity: '',
                    status: 'pending',
                    executedPrice: '',
                    executedQuantity: '',
                    executedAt: '',
                    note: ''
                });
            },
            removeBuildBatch: function (index) {
                if (index >= 0 && index < this.buildPlanForm.batches.length) {
                    this.buildPlanForm.batches.splice(index, 1);
                }
            },
            /* 切换为「已执行」时补默认执行日期与成交价，切回待执行时清掉成交字段 */
            onBatchStatusChange: function (batch) {
                if (!batch) {
                    return;
                }
                if (batch.status === 'done') {
                    if (!batch.executedAt) {
                        batch.executedAt = todayString();
                    }
                    if (!batch.executedPrice && batch.price) {
                        batch.executedPrice = batch.price;
                    }
                } else {
                    batch.executedPrice = '';
                    batch.executedQuantity = '';
                    batch.executedAt = '';
                }
            },
            /* 弹窗内单批触发价相对现价的差额：hit=true 表示现价已跌到或低于触发价 */
            planBatchGap: function (price) {
                var trigger = toNumber(price);
                var current = this.buildPlanRow ? toNumber(this.buildPlanRow.currentPrice) : null;
                if (trigger === null || trigger <= 0 || current === null || current <= 0) {
                    return { hit: false, gap: null, pct: null };
                }
                var gap = round2(trigger - current);
                return { hit: gap >= 0, gap: gap, pct: gap * 100 / current };
            },
            planBatchGapText: function (price) {
                var result = this.planBatchGap(price);
                if (result.gap === null) {
                    return '填写触发价后显示距现价';
                }
                return (result.hit ? '已到价 ' : '还差 ') + this.signed(result.gap) + '（' + this.signedPct(result.pct) + '）';
            },
            /* 列表内建仓进度：百分比保留 1 位，无有效总投入显示 — */
            buildPlanPctText: function (pct) {
                var number = toNumber(pct);
                if (number === null) {
                    return '—';
                }
                return number.toFixed(1) + '%';
            },
            /* 建仓进度条只接受 0~100 */
            buildPlanBar: function (pct) {
                var number = toNumber(pct);
                if (number === null || number <= 0) {
                    return 0;
                }
                return number > 100 ? 100 : number;
            },
            evalProgressColor: function (pct) {
                var number = toNumber(pct);
                if (number === null) {
                    return '#C0C4CC';
                }
                if (number >= 100) {
                    return '#18A058';
                }
                return '#FF6B35';
            },
            /* 保存建仓规划：前端先做必填校验，再整体提交（后端按触发价降序排序） */
            submitBuildPlan: function () {
                var self = this;
                if (!self.buildPlanRow) {
                    return;
                }
                var rawTotal = self.buildPlanForm.totalAmount;
                var total = null;
                if (rawTotal !== null && rawTotal !== undefined && String(rawTotal).trim() !== '') {
                    total = Number(rawTotal);
                    if (isNaN(total)) {
                        self.$message.warning('计划总投入不是有效数字');
                        return;
                    }
                    if (total < 0) {
                        self.$message.warning('计划总投入不能为负');
                        return;
                    }
                }
                var batches = [];
                for (var i = 0; i < self.buildPlanForm.batches.length; i++) {
                    var d = self.buildPlanForm.batches[i] || {};
                    var price = optionalNumber(d.price);
                    if (price === null || price <= 0) {
                        self.$message.warning('第 ' + (i + 1) + ' 批请填写大于 0 的触发价');
                        return;
                    }
                    var amount = optionalNumber(d.amount);
                    if (amount !== null && amount < 0) {
                        self.$message.warning('第 ' + (i + 1) + ' 批计划金额不能为负');
                        return;
                    }
                    var quantity = optionalNumber(d.quantity);
                    if (quantity !== null && quantity <= 0) {
                        self.$message.warning('第 ' + (i + 1) + ' 批计划股数必须大于 0');
                        return;
                    }
                    if (amount === null && quantity === null) {
                        self.$message.warning('第 ' + (i + 1) + ' 批请填写计划金额或股数');
                        return;
                    }
                    var done = d.status === 'done';
                    var item = {
                        price: price,
                        amount: amount,
                        quantity: quantity,
                        status: done ? 'done' : 'pending',
                        executedPrice: null,
                        executedQuantity: null,
                        executedAt: null,
                        note: emptyToNull(d.note)
                    };
                    if (done) {
                        var executedAt = emptyToNull(d.executedAt);
                        if (!executedAt) {
                            self.$message.warning('第 ' + (i + 1) + ' 批已执行，请填写执行日期（YYYY-MM-DD）');
                            return;
                        }
                        var executedPrice = optionalNumber(d.executedPrice);
                        if (executedPrice !== null && executedPrice <= 0) {
                            self.$message.warning('第 ' + (i + 1) + ' 批成交价需大于 0');
                            return;
                        }
                        var executedQuantity = optionalNumber(d.executedQuantity);
                        if (executedQuantity !== null && executedQuantity <= 0) {
                            self.$message.warning('第 ' + (i + 1) + ' 批成交股数需大于 0');
                            return;
                        }
                        item.executedAt = executedAt;
                        item.executedPrice = executedPrice;
                        item.executedQuantity = executedQuantity;
                    }
                    batches.push(item);
                }
                if (total === null && !batches.length) {
                    self.$message.warning('请填写计划总投入，或至少添加一批买入计划');
                    return;
                }
                self.buildPlanSaving = true;
                request('/api/wishlist/' + self.buildPlanRow.id + '/build-plan', {
                    method: 'PUT',
                    body: { totalAmount: total, note: emptyToNull(self.buildPlanForm.note), batches: batches }
                }).then(function () {
                    self.$message.success('建仓规划已保存');
                    self.buildPlanDialogVisible = false;
                    self.loadWishlist();
                }).catch(function (error) {
                    self.$message.error('保存失败：' + error.message);
                }).then(function () {
                    self.buildPlanSaving = false;
                });
            },
            /* 清空规划：提交空体，后端置空 build_plan */
            clearBuildPlan: function () {
                var self = this;
                if (!self.buildPlanRow) {
                    return;
                }
                self.$confirm('清空「' + self.buildPlanRow.name + '」的建仓规划？', '清空规划', {
                    type: 'warning',
                    confirmButtonText: '清空'
                }).then(function () {
                    self.buildPlanSaving = true;
                    return request('/api/wishlist/' + self.buildPlanRow.id + '/build-plan', {
                        method: 'PUT',
                        body: {}
                    }).then(function () {
                        self.$message.success('已清空建仓规划');
                        self.buildPlanDialogVisible = false;
                        self.loadWishlist();
                    }).catch(function (error) {
                        self.$message.error('清空失败：' + error.message);
                    }).then(function () {
                        self.buildPlanSaving = false;
                    });
                }).catch(function (error) {
                    if (error !== 'cancel' && error !== 'close') {
                        self.$message.error('清空失败：' + (error.message || error));
                    }
                });
            },

            /* ---------- 备忘录 ---------- */
            loadMemos: function () {
                var self = this;
                self.memoLoading = true;
                return request('/api/memos').then(function (data) {
                    self.memos = (data && data.items) || [];
                }).catch(function () {
                    self.memos = self.memos || [];
                }).then(function () {
                    self.memoLoading = false;
                    self.relayoutTables();
                });
            },
            openMemoDialog: function (row) {
                var self = this;
                self.memoEditingId = row ? row.id : null;
                self.memoLookupSeq += 1;
                /* 编辑已有备忘时，若该股票仍在持仓中，下拉自动指向它 */
                self.memoPickHolding = '';
                if (row && row.code) {
                    self.memoHoldingOptions.forEach(function (option) {
                        if (String(option.code) === String(row.code)) {
                            self.memoPickHolding = option.id;
                        }
                    });
                }
                self.memoForm = {
                    code: row ? row.code : '',
                    name: row ? row.name : '',
                    market: row ? (row.market || 'A股') : 'A股',
                    side: row && row.side === 'sell' ? 'sell' : 'buy',
                    price: row ? toNumber(row.price) : null,
                    quantity: row ? toNumber(row.quantity) : null,
                    expireDate: row ? (row.expireDate || null) : null,
                    status: row ? (row.status || 'pending') : 'pending',
                    note: row ? (row.note || '') : ''
                };
                self.memoDialogVisible = true;
                self.$nextTick(function () {
                    if (self.$refs.memoForm) {
                        self.$refs.memoForm.clearValidate();
                    }
                });
            },
            /* 从持仓股票下拉选中：只带入代码、名称、市场，目标价位保持用户自己填 */
            pickMemoHolding: function (stockId) {
                var self = this;
                if (stockId === '' || stockId === null || stockId === undefined) {
                    self.memoPickHolding = '';
                    return;
                }
                var picked = null;
                self.memoHoldingOptions.forEach(function (option) {
                    if (option.id === stockId) {
                        picked = option;
                    }
                });
                if (!picked) {
                    return;
                }
                self.memoForm.code = picked.code;
                self.memoForm.name = picked.name;
                self.memoForm.market = picked.market;
                self.$nextTick(function () {
                    if (self.$refs.memoForm) {
                        self.$refs.memoForm.clearValidate();
                    }
                });
            },
            /* 代码 / 名称联想：持仓股票恒在最前（带「持仓」标记），其余来自行情源；行情不可用时仅返回持仓匹配 */
            lookupMemo: function (queryString, cb) {
                var self = this;
                var keyword = (queryString || '').trim().toLowerCase();
                var picked = [];
                if (!keyword) {
                    /* 空关键词：仅列出持仓股票，方便不输入直接选 */
                    self.memoLookupSeq += 1;
                    cb(self.memoHoldingOptions.map(function (option) {
                        return {
                            code: option.code,
                            name: option.name,
                            market: option.market,
                            exchange: option.market,
                            holding: true,
                            quantity: option.quantity
                        };
                    }));
                    return;
                }
                self.memoHoldingOptions.forEach(function (option) {
                    if (String(option.code).toLowerCase().indexOf(keyword) >= 0
                        || String(option.name).toLowerCase().indexOf(keyword) >= 0) {
                        picked.push({
                            code: option.code,
                            name: option.name,
                            market: option.market,
                            exchange: option.market,
                            holding: true,
                            quantity: option.quantity
                        });
                    }
                });
                self.memoLookupSeq += 1;
                var seq = self.memoLookupSeq;
                request('/api/stocks/search?q=' + encodeURIComponent(keyword) + '&limit=10')
                    .then(function (data) {
                        if (seq !== self.memoLookupSeq) {
                            return;
                        }
                        cb(self.mergeMemoSuggestions(picked, (data && data.items) || []));
                    })
                    .catch(function () {
                        if (seq === self.memoLookupSeq) {
                            cb(picked);
                        }
                    });
            },
            /* 合并联想结果：持仓在前，代码相同的行情候选去重；持仓候选带 holding=true 与持股数 */
            mergeMemoSuggestions: function (holdingItems, marketItems) {
                var merged = [];
                var seen = {};
                holdingItems.forEach(function (item) {
                    var key = String(item.code || '');
                    if (key) {
                        seen[key] = true;
                    }
                    merged.push({
                        code: item.code,
                        name: item.name,
                        market: item.market,
                        exchange: item.market,
                        holding: true,
                        quantity: item.quantity
                    });
                });
                marketItems.forEach(function (item) {
                    var key = String(item.code || '');
                    if (key && seen[key]) {
                        return;
                    }
                    if (key) {
                        seen[key] = true;
                    }
                    merged.push({
                        code: item.code,
                        name: item.name,
                        market: item.market,
                        exchange: item.exchange || item.market
                    });
                });
                return merged;
            },
            applyMemoSuggestion: function (item) {
                if (!item) {
                    return;
                }
                if (item.code) {
                    this.memoForm.code = item.code;
                }
                if (item.name) {
                    this.memoForm.name = item.name;
                }
                if (item.market) {
                    this.memoForm.market = item.market;
                }
                /* 选中持仓候选时，下拉同步指向该股票；选行情候选则清空下拉选中 */
                this.memoPickHolding = '';
                if (item.holding) {
                    var self = this;
                    this.memoHoldingOptions.forEach(function (option) {
                        if (String(option.code) === String(item.code)) {
                            self.memoPickHolding = option.id;
                        }
                    });
                }
            },
            /* 手工改代码后，若与下拉选中的持仓股票不一致就清空选中，避免下拉显示与表单脱节 */
            onMemoCodeInput: function () {
                var self = this;
                if (self.memoPickHolding === '' || self.memoPickHolding === null || self.memoPickHolding === undefined) {
                    return;
                }
                self.$nextTick(function () {
                    var selected = null;
                    self.memoHoldingOptions.forEach(function (option) {
                        if (option.id === self.memoPickHolding) {
                            selected = option;
                        }
                    });
                    if (!selected || String(selected.code) !== String(self.memoForm.code || '').trim()) {
                        self.memoPickHolding = '';
                    }
                });
            },
            submitMemo: function () {
                var self = this;
                this.$refs.memoForm.validate(function (valid) {
                    if (!valid) {
                        return;
                    }
                    var payload = {
                        code: self.memoForm.code,
                        name: self.memoForm.name,
                        market: self.memoForm.market || 'A股',
                        side: self.memoForm.side === 'sell' ? 'sell' : 'buy',
                        price: optionalNumber(self.memoForm.price),
                        quantity: optionalNumber(self.memoForm.quantity),
                        expireDate: emptyToNull(self.memoForm.expireDate),
                        status: self.memoForm.status || 'pending',
                        note: emptyToNull(self.memoForm.note)
                    };
                    self.saving = true;
                    var promise = self.memoEditingId
                        ? request('/api/memos/' + self.memoEditingId, { method: 'PUT', body: payload })
                        : request('/api/memos', { method: 'POST', body: payload });
                    promise.then(function () {
                        self.$message.success('已保存');
                        self.memoDialogVisible = false;
                        self.loadMemos();
                    }).catch(function (error) {
                        self.$message.error('保存失败：' + error.message);
                    }).then(function () {
                        self.saving = false;
                    });
                });
            },
            changeMemoStatus: function (row, status) {
                var self = this;
                if (!row || !status || row.status === status) {
                    return;
                }
                var text = status === 'done' ? '标记为已完成' : (status === 'canceled' ? '标记为已取消' : '恢复为待办');
                request('/api/memos/' + row.id + '/status', {
                    method: 'PATCH',
                    body: { status: status }
                }).then(function () {
                    self.$message.success('已' + text);
                    self.loadMemos();
                }).catch(function (error) {
                    self.$message.error('更新失败：' + error.message);
                });
            },
            removeMemo: function (row) {
                var self = this;
                self.$confirm('删除这条 ' + row.name + ' 的备忘录？', '确认删除', {
                    type: 'warning',
                    confirmButtonText: '删除'
                }).then(function () {
                    return request('/api/memos/' + row.id, { method: 'DELETE' });
                }).then(function () {
                    self.$message.success('已删除');
                    self.loadMemos();
                }).catch(function (error) {
                    if (error !== 'cancel' && error !== 'close') {
                        self.$message.error('删除失败：' + (error.message || error));
                    }
                });
            },
            memoSideText: function (side) {
                return side === 'sell' ? '卖出' : '买入';
            },
            memoStatusText: function (status) {
                if (status === 'done') {
                    return '已完成';
                }
                if (status === 'canceled') {
                    return '已取消';
                }
                return '待办';
            },
            memoStatusTag: function (status) {
                if (status === 'done') {
                    return 'success';
                }
                if (status === 'canceled') {
                    return 'info';
                }
                return 'warning';
            },
            /* 有效期是否已过：仅对待办且填了有效期且日期早于今天生效 */
            memoExpired: function (row) {
                return !!(row && row.status === 'pending' && row.expireDate && row.expireDate < todayString());
            },
            /* 有效期剩余天数：长期有效 / 已过期 / 剩余 N 天 / 今天到期 */
            memoExpireHint: function (row) {
                if (!row || !row.expireDate) {
                    return '长期有效';
                }
                var today = todayString();
                if (row.expireDate < today) {
                    return '已过期';
                }
                if (row.expireDate === today) {
                    return '今天到期';
                }
                var start = new Date(today + 'T00:00:00');
                var end = new Date(row.expireDate + 'T00:00:00');
                var days = Math.round((end.getTime() - start.getTime()) / 86400000);
                return '剩余 ' + days + ' 天';
            },
            /* 备忘录表格行高亮：已过期的待办整行标红 */
            memoRowClass: function (context) {
                var row = context && context.row;
                if (!row) {
                    return '';
                }
                if (this.memoExpired(row)) {
                    return 'memo-expired';
                }
                if (row.status === 'done' || row.status === 'canceled') {
                    return 'memo-closed';
                }
                return '';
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
                    dps: row ? toNumber(row.dps) : null,
                    stopProfitMode: row && toNumber(row.stopProfitRatio) !== null ? 'ratio' : 'price',
                    stopProfitPrice: row && toNumber(row.stopProfitRatio) === null ? toNumber(row.stopProfitPrice) : null,
                    stopProfitRatio: row && toNumber(row.stopProfitRatio) !== null
                        ? toNumber(row.stopProfitRatio) : DEFAULT_STOP_PROFIT_RATIO,
                    stopLossMode: row && toNumber(row.stopLossRatio) !== null ? 'ratio' : 'price',
                    stopLossPrice: row && toNumber(row.stopLossRatio) === null ? toNumber(row.stopLossPrice) : null,
                    stopLossRatio: row && toNumber(row.stopLossRatio) !== null
                        ? toNumber(row.stopLossRatio) : DEFAULT_STOP_LOSS_RATIO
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
                        dps: optionalNumber(self.stockForm.dps),
                        stopProfitPrice: self.stockForm.stopProfitMode === 'ratio'
                            ? null : optionalNumber(self.stockForm.stopProfitPrice),
                        stopLossPrice: self.stockForm.stopLossMode === 'ratio'
                            ? null : optionalNumber(self.stockForm.stopLossPrice),
                        stopProfitRatio: self.stockForm.stopProfitMode === 'ratio'
                            ? optionalNumber(self.stockForm.stopProfitRatio) : null,
                        stopLossRatio: self.stockForm.stopLossMode === 'ratio'
                            ? optionalNumber(self.stockForm.stopLossRatio) : null
                    };
                    var badField = self.validateStockTargets(payload);
                    if (badField) {
                        self.$message.warning(badField);
                        return;
                    }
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
                this.costHoverIndex = -1;
                this.costHistoryDialogVisible = true;
                this.costHistory = null;
                this.loadCostHistory(row.id);
            },
            /* 折线图悬停：按绘图区坐标就近高亮点（2.6px 的点直接命中太细），
               同时按吸附后的点定位提示卡片。提示用 fixed 定位，不受弹窗 overflow 裁切。 */
            onCostChartMove: function (event) {
                var chart = this.costChart;
                if (!chart) {
                    return;
                }
                var svg = event && event.currentTarget ? event.currentTarget.querySelector('svg.cost-chart-svg')
                    : null;
                if (!svg || !svg.getBoundingClientRect) {
                    return;
                }
                var rect = svg.getBoundingClientRect();
                if (!rect.width || !rect.height) {
                    return;
                }
                var scale = Math.min(rect.width / chart.width, rect.height / chart.height);
                var offsetX = (rect.width - chart.width * scale) / 2;
                var offsetY = (rect.height - chart.height * scale) / 2;
                var svgX = (event.clientX - rect.left - offsetX) / scale;
                var svgY = (event.clientY - rect.top - offsetY) / scale;
                var points = chart.points || [];
                var nearest = null;
                var nearestDist = Infinity;
                for (var i = 0; i < points.length; i++) {
                    var dx = points[i].x - svgX;
                    var dy = points[i].y - svgY;
                    var dist = dx * dx + dy * dy;
                    if (dist < nearestDist) {
                        nearestDist = dist;
                        nearest = i;
                    }
                }
                /* 距离阈值（SVG 坐标）：20px 以内才吸附，避免鼠标在两簇点之间时仍显示远处提示 */
                if (nearest === null || nearestDist > 20 * 20) {
                    this.costHoverIndex = -1;
                    return;
                }
                /* 悬停点变化时赋值即可：costHoverPoint / costChartSvg 均为依赖它的计算属性，
                   会自动重绘「高亮点引导线 + 放大环」并更新提示卡片内容 */
                this.costHoverIndex = nearest;
                var point = points[nearest];
                /* 卡片真实宽高交给 CSS 固定（.cost-hover-card），这里按固定值估算定位，避免先渲染再测量抖动 */
                var cardW = 240;
                var cardH = 182;
                var px = rect.left + offsetX + point.x * scale;
                var py = rect.top + offsetY + point.y * scale;
                var margin = 10;
                var viewportW = window.innerWidth || document.documentElement.clientWidth || 0;
                var viewportH = window.innerHeight || document.documentElement.clientHeight || 0;
                var left = px + 14;
                if (left + cardW + margin > viewportW) {
                    left = px - 14 - cardW;
                }
                if (left < margin) {
                    left = margin;
                }
                var below = py + 14 + cardH + margin > viewportH;
                var top = below ? py - 14 - cardH : py + 14;
                if (top < margin) {
                    top = margin;
                }
                this.costTipLeft = left;
                this.costTipTop = top;
            },
            onCostChartLeave: function () {
                this.costHoverIndex = -1;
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
            /* 每股成本差价文案：4 位小数带正负号，正数红、负数绿由 pnlClass 决定。
               未提供差价（首笔、清仓、清仓后重新买入首笔）返回空字符串，单元格只显示成本值。 */
            costDeltaText: function (value) {
                var number = toNumber(value);
                if (number === null) {
                    return '';
                }
                var text = Math.abs(number).toLocaleString('zh-CN', {
                    minimumFractionDigits: 4,
                    maximumFractionDigits: 4
                });
                if (number > 0) {
                    return '+' + text;
                }
                if (number < 0) {
                    return '-' + text;
                }
                return text;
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
