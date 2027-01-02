/**
 * 4.5A.4-T4.3 — English (en-US) copy.
 *
 * 4.5A pages may hardcode Chinese labels; this file is the source of truth for
 * the English fallback and a future react-i18next integration. Key set must stay
 * in lock-step with zh-CN.ts.
 */

export const enUS = {
  common: {
    confirm: 'Confirm',
    cancel: 'Cancel',
    save: 'Save',
    submit: 'Submit',
    back: 'Back',
    refresh: 'Refresh',
    loading: 'Loading...',
    yes: 'Yes',
    no: 'No',
    detail: 'Detail',
  },
  menu: {
    track: 'Track',
    notifications: 'Notifications',
    tickets: 'My Tickets',
    profile: 'Profile',
    logout: 'Logout',
    freightOrders: 'My Freight Orders',
    createFreightOrder: 'New Freight Order',
    segments: 'My Segments',
    handling: 'My Transshipment Tasks',
    returns: 'My Returns',
    quotations: 'My Quotations',
    bookings: 'My Bookings',
  },
  /**
   * 4.6 — 货运委托单文案 (结构与 zh-CN.ts 的 freightOrder 段逐字一致)。
   */
  freightOrder: {
    title: 'My Freight Orders',
    create: 'New Freight Order',
    createTitle: 'New Freight Order',
    edit: 'Edit',
    editTitle: 'Edit Freight Order',
    confirm: 'Confirm Order',
    cancel: 'Cancel Order',
    cancelTitle: 'Cancel Freight Order',
    cancelReasonPlaceholder: 'Please provide a cancellation reason (at least 5 characters)',
    /** 4.7 — 单号检索框的 placeholder。后端走的是 LIKE (模糊匹配), 不能写「精确查找」。 */
    orderNoPlaceholder: 'Search by order no.',
    /**
     * 4.8 — 「这张单是我方代建的」提示。
     *
     * <p>客户自助编辑会把我方填的供应商与成本额永久抹掉 ⇒ 这类单客户改不了,
     * 前端要告诉客户**为什么**改不了、该找谁。
     */
    adminCreatedHint: 'This order was created by our team. Please contact customer service to make changes.',
    backToList: 'Back to List',
    /** 4.26 — 委托单详情 → 段/任务只读深链入口。 */
    viewSegments: 'View Segments',
    viewHandlingTasks: 'View Handling Tasks',
    cargoTitle: 'Cargo Items',
    serviceTitle: 'Service Items / Charges',
    addCargo: 'Add Cargo Item',
    addServiceItem: 'Add Service Item',
    column: {
      orderNo: 'Order No.',
      status: 'Status',
      businessType: 'Business Type',
      tradeDirection: 'Trade Direction',
      incoterms: 'Incoterms',
      serviceType: 'Service Type',
      origin: 'Origin',
      destination: 'Destination',
      weight: 'Weight (kg)',
      volume: 'Volume (m³)',
      containerQty: 'Container Qty',
      containerType: 'Container Type',
      container: 'Container Qty / Type',
      etd: 'ETD',
      eta: 'ETA',
      cargoReadyDate: 'Cargo Ready Date',
      currency: 'Currency',
      marks: 'Marks & Nos',
      description: 'Cargo Description',
      remark: 'Remark',
      createdAt: 'Created At',
      // 服务项 / 费用相关列名 —— 结构必须与 zh-CN 逐字一致
      feeType: 'Charge Type',
      feeName: 'Charge Name',
      feeCategory: 'Charge Category',
      calcBasis: 'Calculation Basis',
    },
    status: {
      DRAFT: 'Draft',
      PENDING_CONFIRM: 'Pending Confirmation',
      CONFIRMED: 'Confirmed',
      IN_OPERATION: 'In Operation',
      DELIVERED: 'Delivered',
      SETTLED: 'Settled',
      CLOSED: 'Archived',
      CANCELLED: 'Cancelled',
      VOID: 'Voided',
    },
    /**
     * 4.7 Task 7 —— 危险品申报文案 (下单表单 + 详情页货物明细表共用)。
     *
     * <p>键集必须与 `zh-CN.ts` 的 `freightOrder.cargo` **完全一致** ——
     * 少一个键, 切到英文时那个字段就是 `undefined`。
     *
     * <p>前 5 个键是**货物明细行 8 个控件的 label** —— 4.7 Task 7 的代码质量
     * 收尾把这一行原来「5 个字段只有 placeholder / 3 个新字段有 label」的
     * 参差补齐成**全都恒显 label** (只有一半有 label 时, 控件不在一条水平线上)。
     */
    cargo: {
      cargoName: 'Cargo Name',
      pkgQty: 'Packages',
      weight: 'Weight (kg)',
      volume: 'Volume (m³)',
      hsCode: 'HS Code',
      isDangerous: 'Dangerous Goods',
      unNo: 'UN No.',
      dangerClass: 'Dangerous Goods Class',
      /** 详情页货物明细表 —— 是危险品但 UN 编号与类别都为空时的兜底文案。 */
      declared: 'Dangerous Goods Declared',
    },
  },
  login: {
    title: 'Lumen Customer Portal',
    subtitle: 'Sign in to view your shipments and profile',
    username: 'Username',
    password: 'Password',
    submit: 'Sign in',
    welcomeBack: 'Welcome, {name}',
    invalidCredentials: 'Invalid credentials, please try again',
  },
  selectCustomer: {
    title: 'Choose a customer',
    subtitle: 'You belong to multiple customers; please pick one to continue',
    primaryBadge: 'Primary',
    choose: 'Choose',
  },
  track: {
    title: 'Delivery Order Tracking',
    column: {
      doNo: 'DO No.',
      status: 'Status',
      origin: 'Origin',
      destination: 'Destination',
      recipient: 'Recipient',
      phone: 'Phone',
      createdAt: 'Created',
      signedAt: 'Signed',
    },
    filter: {
      doNo: 'DO No.',
      status: 'Status',
    },
    detail: {
      title: 'Delivery Order Detail',
      base: 'Overview',
      timeline: 'Timeline',
      pod: 'Proof of Delivery',
      weight: 'Weight',
      volume: 'Volume',
      weightUnit: 'kg',
      volumeUnit: 'm³',
      emptyTimeline: 'No timeline events',
      podLoading: 'Loading POD...',
      podNone: 'No POD available',
      podPhoto: 'Photo POD',
      podSignature: 'Signature POD',
      signer: 'Signer',
      signedAtLabel: 'Signed at',
    },
  },
  status: {
    CREATED: 'Created',
    PENDING_DISPATCH: 'Pending Dispatch',
    DISPATCHED: 'Dispatched',
    IN_TRANSIT: 'In Transit',
    ARRIVED: 'Arrived',
    DELIVERED: 'Delivered',
    EXCEPTION: 'Exception',
    CANCELLED: 'Cancelled',
    UNKNOWN: 'Unknown',
  },
  profile: {
    title: 'My Profile',
    current: 'Current profile',
    update: 'Update profile',
    customerId: 'Customer ID',
    note: 'Note',
    phone: 'Phone',
    address: 'Address',
    password: 'New password (optional)',
    passwordPlaceholder: 'Leave blank to keep current',
    success: 'Saved',
    fail: 'Save failed',
  },
  notifications: {
    title: 'Notifications',
    unreadCount: 'Unread',
    unreadTag: 'Unread',
    markRead: 'Mark read',
    markAllRead: 'Mark all read',
    markAllDone: 'All marked as read',
    unsubscribeEmail: 'Unsubscribe email',
    unsubscribeSms: 'Unsubscribe SMS',
    unsubscribeDone: 'Unsubscribed',
    unsubscribeFailed: 'Unsubscribe failed, please retry later',
    markReadFailed: 'Operation failed, please retry later',
    loadFailed: 'Failed to load notifications, please retry later',
    retry: 'Retry',
    empty: 'No notifications',
  },
  notFound: {
    title: '404',
    description: 'Page not found',
    back: 'Back to home',
  },
};

export type Locale = typeof enUS;
