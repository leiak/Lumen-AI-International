package com.lumen.bootstrap.adapter;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lumen.common.tenant.TenantContext;
import com.lumen.procurement.entity.PurchaseOrder;
import com.lumen.procurement.mapper.PurchaseOrderMapper;
import com.lumen.procurement.service.InventoryReceiptPort;
import com.lumen.wms.dto.CreateInboundNoteRequest;
import com.lumen.wms.dto.InboundLineDto;
import com.lumen.wms.entity.WmsInboundNote;
import com.lumen.wms.entity.WmsItem;
import com.lumen.wms.entity.WmsWarehouse;
import com.lumen.wms.exception.WmsDuplicateCodeException;
import com.lumen.wms.mapper.WmsInboundNoteMapper;
import com.lumen.wms.mapper.WmsItemMapper;
import com.lumen.wms.mapper.WmsWarehouseMapper;
import com.lumen.wms.service.InboundService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 4.43 — 采购入库端口真实实现：采购订单全部到货时在 WMS 生成采购入库草稿单（{@code DRAFT}）.
 *
 * <p><b>边界</b>：
 * <ul>
 *   <li>只创建草稿单并显式关联 {@code source_po_id}；<b>不自动</b> submit / receive / putaway，
 *       不写 WMS 库存账 —— 后续收货上架与阈值审批仍归 WMS 作业端。</li>
 *   <li>SKU 映射：按 {@code wms_item.sku} 查货品；查不到的行跳过（采购物料未必是 WMS 货品）。</li>
 *   <li>质检：{@code UNQUALIFIED} 行不入库；qty <= 0 跳过。</li>
 *   <li>仓库：采购单暂无仓库字段，取该租户 {@code status='ACTIVE'} 的最早仓库；无仓库则跳过建单并告警
 *       （不阻塞采购收货）。</li>
 *   <li>客户：WMS 入库单 {@code customer_id} 必填但无外键，采购入库无销售客户，固定 0 占位。</li>
 *   <li>幂等：按 {@code (tenantId, sourcePoId)} 查重 + {@code uk_wms_inbound_source_po} 唯一键；
 *       单号固定 {@code PI-{poId}}。</li>
 * </ul>
 */
@Component
@Primary
@RequiredArgsConstructor
@Slf4j
public class WmsInventoryReceiptAdapter implements InventoryReceiptPort {

    private static final String QUALITY_UNQUALIFIED = "UNQUALIFIED";
    private static final String WAREHOUSE_ACTIVE = "ACTIVE";

    private final InboundService inboundService;
    private final WmsInboundNoteMapper noteMapper;
    private final WmsItemMapper itemMapper;
    private final WmsWarehouseMapper warehouseMapper;
    private final PurchaseOrderMapper purchaseOrderMapper;

    @Override
    public void receive(Long tenantId, Long poId, List<ReceiptLine> lines) {
        Long prev = TenantContext.get();
        try {
            TenantContext.set(tenantId);
            if (findByPo(tenantId, poId) != null) {
                log.info("采购入库接线幂等跳过：草稿单已存在 tenantId={}, poId={}", tenantId, poId);
                return;
            }
            if (lines == null || lines.isEmpty()) {
                return;
            }
            WmsWarehouse warehouse = warehouseMapper.selectOne(new LambdaQueryWrapper<WmsWarehouse>()
                    .eq(WmsWarehouse::getTenantId, tenantId)
                    .eq(WmsWarehouse::getStatus, WAREHOUSE_ACTIVE)
                    .orderByAsc(WmsWarehouse::getId)
                    .last("LIMIT 1"));
            if (warehouse == null) {
                log.warn("采购入库接线跳过：租户无 ACTIVE 仓库 tenantId={}, poId={}", tenantId, poId);
                return;
            }

            List<InboundLineDto> noteLines = new ArrayList<>();
            for (ReceiptLine line : lines) {
                if (line == null || line.qty() == null || line.qty().signum() <= 0) {
                    continue;
                }
                if (QUALITY_UNQUALIFIED.equals(line.qualityStatus())) {
                    log.info("采购质检疫合格判定：UNQUALIFIED 行不入 WMS 入库单 poId={}, sku={}", poId, line.sku());
                    continue;
                }
                WmsItem item = itemMapper.selectOne(new LambdaQueryWrapper<WmsItem>()
                        .eq(WmsItem::getTenantId, tenantId)
                        .eq(WmsItem::getSku, line.sku())
                        .last("LIMIT 1"));
                if (item == null) {
                    log.warn("WMS 货品不存在，跳过采购入库行 poId={}, sku={}", poId, line.sku());
                    continue;
                }
                InboundLineDto dto = new InboundLineDto();
                dto.setItemId(item.getId());
                dto.setQty(line.qty());
                noteLines.add(dto);
            }
            if (noteLines.isEmpty()) {
                log.warn("采购入库接线跳过：无可入库的 WMS 货品行 tenantId={}, poId={}", tenantId, poId);
                return;
            }

            PurchaseOrder po = purchaseOrderMapper.selectById(poId);
            CreateInboundNoteRequest req = new CreateInboundNoteRequest();
            req.setNo("PI-" + poId);
            req.setCustomerId(0L);
            req.setWarehouseId(warehouse.getId());
            req.setSourcePoId(poId);
            req.setRemark("采购订单 " + (po == null ? String.valueOf(poId) : po.getPoNo()));
            req.setLines(noteLines);
            try {
                WmsInboundNote created = inboundService.create(req);
                log.info("采购入库接线完成 tenantId={}, poId={}, noteId={}, noteNo={}, lines={}",
                        tenantId, poId, created.getId(), created.getNo(), noteLines.size());
            } catch (WmsDuplicateCodeException dup) {
                WmsInboundNote existing = findByPo(tenantId, poId);
                log.info("采购入库单并发创建命中唯一键，复用已存在草稿 poId={}, noteId={}",
                        poId, existing == null ? null : existing.getId());
            }
        } finally {
            restoreTenant(prev);
        }
    }

    private WmsInboundNote findByPo(Long tenantId, Long poId) {
        return noteMapper.selectOne(new LambdaQueryWrapper<WmsInboundNote>()
                .eq(WmsInboundNote::getTenantId, tenantId)
                .eq(WmsInboundNote::getSourcePoId, poId)
                .last("LIMIT 1"));
    }

    private static void restoreTenant(Long prev) {
        if (prev == null) {
            TenantContext.clear();
        } else {
            TenantContext.set(prev);
        }
    }
}
