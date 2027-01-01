/**
 * Lumen Admin — Chinese (Simplified) translations.
 *
 * Keep keys flat (dotted) and ordered by feature area.
 * Missing keys fall back to the key string itself (see LocaleProvider.t).
 */
export const zhCN = {
  // Menu
  'menu.users': '用户管理',
  'menu.roles': '角色管理',
  'menu.permissions': '权限矩阵',
  'menu.dicts': '数据字典',
  'menu.numberRules': '编号规则',
  'menu.notifications': '通知模板',
  'menu.notificationMessages': '通知消息',
  'menu.notificationUnsubscribes': '通知退订',
  'menu.auditLogs': '审计日志',
  'menu.wms': '仓储管理',
  'menu.wms.warehouses': '仓库',
  'menu.wms.locations': '库位',
  'menu.wms.items': '货品',
  'menu.wms.customers': '客户',
  'menu.wms.inventories': '库存',
  'menu.wms.threshold': '审批阈值',
  'menu.wms.inbound': '入库单',
  'menu.wms.outbound': '出库单',
  'menu.wms.adjust': '调整单',
  'menu.wms.wave': '拣货波次',
  'menu.wms.move': '移库单',
  'menu.wms.stockCount': '盘点单',
  'menu.orders': '货运委托',
  'menu.orders.list': '委托单列表',
  'menu.dispatch': '配送调度',
  'menu.dispatch.vehicles': '车队',
  'menu.dispatch.drivers': '司机',
  'menu.dispatch.carriers': '承运人',
  'menu.dispatch.orders': '配送单',
  'menu.dispatch.exceptions': '异常工单',
  'menu.dispatch.dashboard': '仪表盘',
  'menu.cs': '客服中心',
  'menu.cs.slaConfigs': 'SLA 配置',
  'menu.cs.calendar': '业务时间',
  'menu.cs.holidays': '节假日',
  'menu.cs.exceptions': '异常工单',
  'menu.cs.tickets': '服务工单',
  'menu.finance': '财务',
  'menu.finance.invoices': '应收/应付单据',
  'menu.finance.adjustments': '调账单',
  'menu.finance.rules': '计费规则',
  'menu.finance.rates': '汇率管理',
  'menu.finance.taxRates': '税率管理',
  // Iteration 4.4 PR3
  'menu.finance.payments': '实收/实付',
  'menu.finance.closing': '财务月结',
  'menu.finance.reconciliation': '对账差异',
  'menu.finance.reports': '财务报表',
  // Iteration 4.45 — supplier payables
  'menu.finance.payables': '供应商应付',
  // Iteration 4.21 — 采购供应域
  'menu.procurement': '采购管理',
  'menu.procurement.suppliers': '供应商',
  'menu.procurement.contracts': '采购合同',
  'menu.procurement.requests': '采购申请',
  'menu.procurement.orders': '采购订单',
  // Iteration 4.50 — 采购质量扣款
  'menu.procurement.qualityClaims': '质量扣款',
  // Iteration 4.51 — 采购合同电子签与版本化
  'menu.procurement.contractVersions': '合同版本与签署',
  // Iteration 4.52 — 采购询比价与多轮报价
  'menu.procurement.rfqs': '询比价',
  // Iteration 4.22 — 报价与订舱域
  'menu.quotation': '报价管理',
  'menu.quotation.inquiries': '询价单',
  'menu.quotation.quotations': '报价单',
  'menu.booking': '订舱管理',
  'menu.booking.bookings': '订舱单',
  // Iteration 4.23 — 跟踪与报关域
  'menu.tracking': '跟踪管理',
  'menu.tracking.events': '跟踪事件',
  'menu.tracking.timeline': '委托单时间线',
  'menu.tracking.exceptions': '异常事件',
  'menu.customs': '报关管理',
  'menu.customs.declarations': '报关单',
  // Iteration 4.24 — 多式联运 / 装卸 / 逆向域
  'menu.segment': '多式联运',
  'menu.segment.segments': '运输段',
  'menu.handling': '装卸管理',
  'menu.handling.tasks': '转运任务',
  'menu.handling.resources': '枢纽与资源',
  'menu.reverse': '逆向物流',
  'menu.reverse.requests': '退货申请',
  'menu.forecast': '需求预测',
  'menu.forecast.runs': '预测批次',
  // Iteration 4.56 — 利润核算 / 成本归集 / 分润规则
  'menu.profit': '利润核算',
  'menu.profit.costItems': '成本归集',
  'menu.profit.shareRules': '分润规则',
  'menu.profit.snapshots': '利润快照',
  'menu.profit.settlements': '分润结算',

  // Common
  'common.search': '搜索',
  'common.add': '新增',
  'common.edit': '编辑',
  'common.delete': '删除',
  'common.confirm': '确认',
  'common.cancel': '取消',
  'common.save': '保存',
  'common.close': '关闭',
  'common.reset': '重置',
  'common.preview': '预览',
  'common.export': '导出',
  'common.refresh': '刷新',
  'common.loading': '加载中…',
  'common.noData': '暂无数据',

  // Status
  'status.enabled': '启用',
  'status.disabled': '禁用',
  'status.success': '成功',
  'status.failure': '失败',

  // Login
  'login.title': '登录',
  'login.username': '用户名',
  'login.password': '密码',
  'login.tenant': '租户',
  'login.submit': '登录',
  'login.invalidCredentials': '用户名或密码错误',

  // Theme
  'theme.toggle.toDark': '切换为深色',
  'theme.toggle.toLight': '切换为浅色',
} as const;

export type ZhKey = keyof typeof zhCN;
