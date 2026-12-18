-- =============================================================
-- V55: 城配单显式关联国际货运委托单 (Iteration 4.39)
--
-- 背景:
--   4.39 原方案假设 wms_delivery_stop/line.order_id 可映射到 t_order.id;
--   实测该列指向配送单自身, wms_delivery_order 也没有任何指向委托单的字段
--   (source_no 是出库单号或门户起运地址, customer_id 一个客户可对应多单).
--   因此改为显式关联: 管理端在配送单详情手工关联/解除委托单.
--
-- 口径:
--   可空、无 FK (与仓内 customer_id / warehouse_id 既有做法一致);
--   不做历史数据回填 —— 没有可信映射来源, 不臆造.
-- =============================================================

ALTER TABLE wms_delivery_order
    ADD COLUMN freight_order_id BIGINT NULL COMMENT '显式关联的国际货运委托单 t_order.id (4.39; 可空)' AFTER source_type;

ALTER TABLE wms_delivery_order
    ADD INDEX idx_wms_delivery_order_freight_order (tenant_id, freight_order_id);
