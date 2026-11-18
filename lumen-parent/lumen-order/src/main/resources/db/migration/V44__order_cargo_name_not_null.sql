-- 4.7 — 委托单货物明细的「品名」改 NOT NULL
--
-- 背景: 两个前端的货物明细表单一直要求品名必填, 而后端 CargoRequest 只标了
-- @Size(max=128)、没有 @NotBlank, V42 的 cargo_name_cn 又是 DEFAULT NULL ——
-- 前端比后端加严, 且没有单一口径。4.7 定口径: 委托单必须有品名。
--
-- ⚠️ V42 的 checksum 已冻结, 改 V42 会让已应用过它的环境启动失败 —— 所以新开 V44。
--
-- 前置检查(落到目标环境前必须先跑):
--   SELECT COUNT(*) FROM t_order_cargo WHERE cargo_name_cn IS NULL;
-- 结果必须为 0 —— 否则 ALTER 会失败。
--
-- ⚠️ 本条检查**未能在本地执行**: 本机 lumen 库的 flyway_schema_history 最大版本
-- 是 V33 (实测), t_order_cargo 尚未创建 —— 表是 V42 才建的, 而 V42 之后
-- 4.6 才产生委托单数据。所以「NULL 行数 = 0」这件事**必须在目标环境上实测**,
-- 不能在这里替它下结论。

ALTER TABLE t_order_cargo
    MODIFY COLUMN cargo_name_cn VARCHAR(128) NOT NULL;
