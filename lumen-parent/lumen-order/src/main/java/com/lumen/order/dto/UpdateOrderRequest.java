package com.lumen.order.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * **编辑**委托单请求 (管理端 + 门户端共用, Iteration 4.7).
 *
 * <p><b>与 {@link CreateOrderRequest} 的唯一差别: 没有 {@code customerId}</b> ——
 * 客户归属是**服务的属性, 不是可编辑字段**。4.6 之前编辑端点沿用
 * {@code CreateOrderRequest}, 于是出现自相矛盾的契约:
 * {@code customerId} 标着 {@code @NotNull} (不传 → 400),
 * 而 {@code OrderServiceImpl.update} **一律忽略** body 里的这个值
 * (归属以库里原值为准)。调用方被迫传一个用不上的字段, 传错也不报错。
 *
 * <p><b>其余 19 个字段与 {@code CreateOrderRequest} 逐字同口径</b> ——
 * {@code CreateOrderRequest} 20 个组件, 去掉 {@code customerId} 剩 19 个;
 * 长度约束仍逐列对齐 {@code t_order} 的真实列宽 (V42), 别在拆 DTO 时放松或收紧。
 *
 * <p><b>{@code @JsonIgnoreProperties(ignoreUnknown = true)} 是有意加的</b> ——
 * 老前端 (admin-web 现网版本) 编辑时仍然会带 {@code customerId}。这个字段在本类型里
 * 已不存在, 若不开这个开关, 未知字段的处理就取决于
 * {@code DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES} 的**框架默认值**
 * (Spring Boot 默认关) —— 一旦某个模块改了全局配置, 老前端编辑会直接 400。
 * 显式写死开关 = 把兼容承诺写进代码, 而不是靠默认值碰运气。
 * {@code OrderAdminUpdateIT#update_withLegacyCustomerId_stillOk} 守着这条承诺。
 *
 * <p><b>门户端的编辑端点复用的就是本 DTO</b> (4.7) —— 门户收参用
 * {@code com.lumen.customer.dto.PortalFreightOrderRequest}, 由
 * {@code PortalFreightOrderController.toUpdateRequest} 转成本类型走
 * {@code OrderService.updateOwned}。门户那份与本类型<b>字段完全一致 (19 个)</b>,
 * 同样没有 {@code customerId} —— 客户由服务端从登录态注入,
 * 归属以库里原值为准; 服务项里的内部成本 ({@code supplierId} / {@code costAmount})
 * 在写入侧被抹掉。
 *
 * <p>门户的<b>建单</b>路径仍走 {@code CreateOrderRequest}
 * ({@code PortalFreightOrderController.toCreateRequest}) —— 建单要落 DRAFT 态,
 * 与编辑不是同一条路。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateOrderRequest(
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
