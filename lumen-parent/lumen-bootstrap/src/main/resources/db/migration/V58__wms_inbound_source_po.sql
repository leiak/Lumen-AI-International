-- ============================================================
-- 迭代 4.43 / WMS 采购入库真实接线：入库单显式关联采购订单
-- V1-V57 冻结；只加 1 个可空列 + 1 个唯一键
-- MySQL 唯一索引允许多个 NULL，手工入库单（source_po_id=NULL）不受影响；
-- 同一 PO 只能关联一张采购入库单（幂等承重墙）。
-- ============================================================

ALTER TABLE wms_inbound_note
    ADD COLUMN source_po_id BIGINT NULL COMMENT '采购订单 id（4.43 采购入库接线）' AFTER warehouse_id,
    ADD UNIQUE KEY uk_wms_inbound_source_po (tenant_id, source_po_id);
