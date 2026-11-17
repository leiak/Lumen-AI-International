package com.lumen.customer.dto;

import com.lumen.order.dto.CargoRequest;
import com.lumen.order.dto.ServiceItemRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * 门户端建单 + 自助编辑共用请求 (Iteration 4.7).
 *
 * <p>4.6 时它只是「建委托单请求」; 4.7 加了门户自助编辑端点
 * ({@code PUT /api/customer/freight-order/{id}}) 之后, <b>同一个 DTO 同时服务建单与编辑</b>。
 *
 * <p><b>与 {@code com.lumen.order.dto.CreateOrderRequest} 的差别</b>:
 * 建单路径走它, 本 DTO <b>没有 {@code customerId}</b> —— 客户由
 * {@code PortalIdentity.requireCounterpartyId()} 强制注入, body 里不该有这个字段。
 * 共用一个 DTO 会逼出「@NotNull 但门户不传」或「不标但管理端能漏传」的二选一, 两个都是坑。
 *
 * <p><b>与 {@code com.lumen.order.dto.UpdateOrderRequest} 的关系</b>:
 * 编辑路径走它, 而本 DTO 与它<b>逐字段完全一致 (19 个组件)</b> —— controller 里
 * {@code toCreateRequest} / {@code toUpdateRequest} 逐字段搬运, 没有任何字段名差异。
 * ({@code CreateOrderRequest} 是 20 个组件 —— 比本 DTO 多一个 {@code customerId};
 * 那是「门户 DTO 与建单 DTO」的比较口径, 别把它套到编辑口径上。)
 *
 * <p>{@code cargo} / {@code serviceItems} <b>不标 {@code @NotEmpty}</b> —— 空集合由
 * {@code OrderService} 抛 400_101 / 400_102, 避免同一个失败有两条码。
 *
 * <p><b>但集合组件上必须标 {@code @Valid}</b> —— {@code CargoRequest} /
 * {@code ServiceItemRequest} 自带 jakarta 约束 ({@code @Size} / {@code @PositiveOrZero} /
 * {@code @NotBlank}), 而嵌套对象的约束要生效, 父 record 的集合组件上必须有 {@code @Valid}
 * (Spring 的级联校验规则)。漏了 {@code @Valid} → 门户端这些字段的约束<b>一条都不会触发</b>
 * → 门户提交超长 hsCode / 负数量直接落库 (MySQL 1406 或负数入库), 而不是 400。
 * 管理端 {@code CreateOrderRequest} 的同名组件就是带 {@code @Valid} 的 —— <b>两边同口径</b>,
 * 不能一个级联一个不级联。
 *
 * <p><b>长度约束逐列对齐 {@code t_order} 的真实列宽</b> (V42 迁移) —— 与管理端
 * {@code CreateOrderRequest} <b>完全同口径</b>:
 * {@code business_type → VARCHAR(32)}、{@code trade_direction / incoterms / service_type → VARCHAR(16)}、
 * {@code origin_address / dest_address → VARCHAR(255)}、{@code container_type_code → VARCHAR(16)}、
 * {@code marks_and_nos / cargo_description → VARCHAR(500)}、{@code temperature_range → VARCHAR(32)}、
 * {@code remark → VARCHAR(1000)}、{@code settlement_currency → CHAR(3)}。
 * 少标一个 {@code @Size} 就等于超长时撞 MySQL 1406 → 500 而不是 400。
 *
 * <p><b>{@code serviceItems} 复用 order 模块的 {@code ServiceItemRequest}</b> ——
 * 因此它带着两个**内部字段** {@code supplierId} (我方供应商) 与 {@code costAmount} (我方成本额)。
 * 这两个字段在门户写入侧会被**强制丢弃** (见
 * {@code PortalFreightOrderController.stripInternalCost}), 客户填了也不生效 ——
 * <b>但 {@code costAmount} 上的 {@code @PositiveOrZero} 仍会生效</b>: 客户若传负值,
 * 校验发生在丢弃之前 —— jakarta 的级联校验在 controller 边界就炸
 * ({@code MethodArgumentNotValidException}), 落到
 * {@code GlobalExceptionHandler.handleValidation} → HTTP 400 +
 * {@code CommonErrorCode.PARAM_INVALID} (4001, 「参数校验失败」),
 * <b>不是</b> order 域的码 (order 域根本走不到)。这是本轮已知的契约毛刺,
 * 记录在 4.6 设计文档 §十二「本轮不修的既有缺陷与已知风险」第 13 条; 前端 TS 类型没有这两个字段,
 * 正常客户端不会触发。
 */
public record PortalFreightOrderRequest(
        @NotBlank @Size(max = 32) String businessType,
        @NotBlank @Size(max = 16) String tradeDirection,
        @NotBlank @Size(max = 16) String incoterms,
        @NotBlank @Size(max = 16) String serviceType,
        @Size(max = 255) String originAddress,
        @Size(max = 255) String destAddress,
        LocalDate cargoReadyDate,
        LocalDate etd,
        LocalDate eta,
        Integer containerQty,
        @Size(max = 16) String containerTypeCode,
        @Size(max = 500) String marksAndNos,
        @Size(max = 500) String cargoDescription,
        Boolean isOversized,
        @Size(max = 32) String temperatureRange,
        @Size(max = 3) String settlementCurrency,
        @Size(max = 1000) String remark,
        @Valid List<CargoRequest> cargo,
        @Valid List<ServiceItemRequest> serviceItems
) {}
