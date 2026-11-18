package com.lumen.order.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DTO 的 jakarta bean validation 约束回归测试 (Iteration 4.6 Task 3).
 *
 * <p><b>为什么这道防线必须有</b>: DTO 上的 {@code @Size} / {@code @NotBlank} / {@code @PositiveOrZero}
 * 是「超长字符串在 controller 口被挡成 400」的唯一保障 —— 少了它, 超长值会一路走到 MySQL 报 1406 → 500。
 * 而 {@code @Valid} 级联漏标则会让嵌套 record 的约束**完全不生效** (jakarta 不会自动级联),
 * 这类假绿只能靠本测试兜住。
 *
 * <p><b>不用 {@code @SpringBootTest}</b> —— 直接用 Hibernate Validator 8.0.1 的
 * {@link Validation#buildDefaultValidatorFactory()} 起一个纯内存校验器, 不拉 Spring 上下文。
 */
@DisplayName("委托单 DTO 的 jakarta 约束")
class OrderDtoValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        if (factory != null) {
            factory.close();
        }
    }

    // ------------------------------------------------------------ 工具方法

    /** 造一个「全部合法」的货物明细行。 */
    private CargoRequest cargo() {
        return new CargoRequest("钢材", "STEEL", "7208", "CARTON", 10d, "CTN",
                1000d, 900d, 12.5d, 100d, 80d, 50d, true,
                5000d, "CNY", "ACME", "A1", false, null, null, null);
    }

    /** 造一个「全部合法」的服务项行。 */
    private ServiceItemRequest serviceItem() {
        return new ServiceItemRequest("OCEAN_FREIGHT", "海运费", "FREIGHT", "PER_CONTAINER",
                1d, 3000d, 3000d, "CNY", null, 2500d, false, null);
    }

    /** 造一个「全部合法」的建单请求 (含一货一服务项)。 */
    private CreateOrderRequest request() {
        return new CreateOrderRequest(
                42L, "OCEAN_FCL", "EXPORT", "FOB", "D2D",
                "上海洋山港", "洛杉矶港",
                null, null, null,
                1, "40HQ",
                "MSKU1234567", "五金配件",
                false, null,
                "CNY", "测试委托单",
                List.of(cargo()), List.of(serviceItem()));
    }

    /** 断言某条约束确实报错了 —— 按属性路径定位, 避免「随便哪个约束报错就算过」。 */
    private void assertViolation(CreateOrderRequest req, String propertyPath) {
        assertViolation((Object) req, propertyPath);
    }

    /**
     * {@link UpdateOrderRequest} 的同名断言 —— 4.7 拆出的编辑请求类型。
     *
     * <p>它身上的 jakarta 约束 ({@code @NotBlank} / {@code @Size} / {@code @Valid})
     * 是从 {@code CreateOrderRequest} 抄来的 —— 抄错一条的话, 两个方向的运行时表现是<b>相反</b>的:
     * 上限被<b>抄大</b> (比如把 {@code businessType} 的 {@code @Size(max = 32)} 抄成
     * {@code @Size(max = 64)}) → 33~64 字的字符串越过了 jakarta, 一路走到 MySQL 的
     * {@code t_order.business_type VARCHAR(32)} 报 1406 → <b>500 而不是 400</b>;
     * 上限被<b>抄小</b> (比如抄成 {@code @Size(max = 10)}) → 本该合法的 20 字字符串
     * 被 jakarta 提前挡下 → <b>400</b> (比该有的严)。
     *
     * <p>本文件下面几组用例就是这些约束的防线:
     * {@code updateSizeBoundary_bothDirections} 逐个守住 12 个 {@code @Size} 的上限 (双向),
     * {@code updateBlankTradeDirection_fails} / {@code updateBlankIncoterms_fails} /
     * {@code updateBlankServiceType_fails} / {@code updateBlankBusinessType_fails} 守住 4 个
     * {@code @NotBlank}, {@code updateNestedBlankFeeType_fails} /
     * {@code updateNestedCargoNameTooLong_fails} 守住两个集合组件上的 {@code @Valid} 级联。
     */
    private void assertViolation(UpdateOrderRequest req, String propertyPath) {
        assertViolation((Object) req, propertyPath);
    }

    /** 校验任意被校验对象 —— 按属性路径定位违规。 */
    private void assertViolation(Object req, String propertyPath) {
        assertThat(validator.validate(req))
                .as("属性路径 %s 上应有一条违规", propertyPath)
                .anyMatch(v -> v.getPropertyPath().toString().startsWith(propertyPath));
    }

    // ------------------------------------------------------------ 嵌套级联

    @Test
    @DisplayName("级联: cargo 里的 cargoNameCn 超 128 → 校验失败 (@Valid 生效)")
    void nestedCargoNameTooLong_fails() {
        CargoRequest tooLong = new CargoRequest("钢".repeat(129), null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        CreateOrderRequest req = new CreateOrderRequest(
                42L, "OCEAN_FCL", "EXPORT", "FOB", "D2D", null, null, null, null, null,
                null, null, null, null, null, null, "CNY", null,
                List.of(tooLong), List.of(serviceItem()));

        assertViolation(req, "cargo[0].cargoNameCn");
    }

    @Test
    @DisplayName("级联: serviceItems 里的 feeType 空串 → 校验失败 (@NotBlank 生效)")
    void nestedBlankFeeType_fails() {
        ServiceItemRequest blank = new ServiceItemRequest("", "海运费", "FREIGHT", "PER_CONTAINER",
                1d, 3000d, 3000d, "CNY", null, 2500d, false, null);
        CreateOrderRequest req = new CreateOrderRequest(
                42L, "OCEAN_FCL", "EXPORT", "FOB", "D2D", null, null, null, null, null,
                null, null, null, null, null, null, "CNY", null,
                List.of(cargo()), List.of(blank));

        assertViolation(req, "serviceItems[0].feeType");
    }

    @Test
    @DisplayName("级联: serviceItems 里的 feeType 超 32 → 校验失败 (@Size 生效)")
    void nestedFeeTypeTooLong_fails() {
        ServiceItemRequest tooLong = new ServiceItemRequest("F".repeat(33), "海运费", "FREIGHT", "PER_CONTAINER",
                1d, 3000d, 3000d, "CNY", null, 2500d, false, null);
        CreateOrderRequest req = new CreateOrderRequest(
                42L, "OCEAN_FCL", "EXPORT", "FOB", "D2D", null, null, null, null, null,
                null, null, null, null, null, null, "CNY", null,
                List.of(cargo()), List.of(tooLong));

        assertViolation(req, "serviceItems[0].feeType");
    }

    // ------------------------------------------------------------ CreateOrderRequest 自身

    @Test
    @DisplayName("businessType 空串 → 校验失败")
    void blankBusinessType_fails() {
        CreateOrderRequest req = new CreateOrderRequest(
                42L, "", "EXPORT", "FOB", "D2D", null, null, null, null, null,
                null, null, null, null, null, null, "CNY", null,
                List.of(cargo()), List.of(serviceItem()));

        assertViolation(req, "businessType");
    }

    @Test
    @DisplayName("businessType 超 32 → 校验失败")
    void businessTypeTooLong_fails() {
        CreateOrderRequest req = new CreateOrderRequest(
                42L, "B".repeat(33), "EXPORT", "FOB", "D2D", null, null, null, null, null,
                null, null, null, null, null, null, "CNY", null,
                List.of(cargo()), List.of(serviceItem()));

        assertViolation(req, "businessType");
    }

    @Test
    @DisplayName("settlementCurrency 超 3 (列是 CHAR(3)) → 校验失败")
    void settlementCurrencyTooLong_fails() {
        CreateOrderRequest req = new CreateOrderRequest(
                42L, "OCEAN_FCL", "EXPORT", "FOB", "D2D", null, null, null, null, null,
                null, null, null, null, null, null, "CNYX", null,
                List.of(cargo()), List.of(serviceItem()));

        assertViolation(req, "settlementCurrency");
    }

    @Test
    @DisplayName("customerId 为 null → 校验失败")
    void nullCustomerId_fails() {
        CreateOrderRequest req = new CreateOrderRequest(
                null, "OCEAN_FCL", "EXPORT", "FOB", "D2D", null, null, null, null, null,
                null, null, null, null, null, null, "CNY", null,
                List.of(cargo()), List.of(serviceItem()));

        assertViolation(req, "customerId");
    }

    @Test
    @DisplayName("全部合法的请求 → 无违规")
    void validRequest_passes() {
        assertThat(validator.validate(request())).isEmpty();
    }

    // ------------------------------------------------------------ UpdateOrderRequest (4.7)

    /**
     * 造一个「全部合法」的**编辑**请求 (含一货一服务项)。
     *
     * <p>{@code UpdateOrderRequest} 没有 {@code customerId} —— 客户归属不是可编辑字段。
     * 所以「customerId 为 null → 校验失败」那条**只对 {@code CreateOrderRequest} 成立**,
     * 不适用于这个类型 (这里压根没有那个属性路径可校验)。
     */
    private UpdateOrderRequest updateRequest() {
        return new UpdateOrderRequest(
                "OCEAN_FCL", "EXPORT", "FOB", "D2D",
                "上海洋山港", "洛杉矶港",
                null, null, null,
                1, "40HQ",
                "MSKU1234567", "五金配件",
                false, null,
                "CNY", "测试委托单",
                List.of(cargo()), List.of(serviceItem()));
    }

    @Test
    @DisplayName("UpdateOrderRequest: businessType 空串 → 校验失败 (@NotBlank 生效)")
    void updateBlankBusinessType_fails() {
        UpdateOrderRequest req = new UpdateOrderRequest(
                "", "EXPORT", "FOB", "D2D",
                null, null,                     // originAddress / destAddress
                null, null, null,               // cargoReadyDate / etd / eta
                null,                           // containerQty
                null, null, null,               // containerTypeCode / marksAndNos / cargoDescription
                null,                           // isOversized
                null,                           // temperatureRange
                "CNY",                          // settlementCurrency
                null,                           // remark
                List.of(cargo()), List.of(serviceItem()));

        assertViolation(req, "businessType");
    }

    @Test
    @DisplayName("UpdateOrderRequest: settlementCurrency 超 3 (列是 CHAR(3)) → 校验失败 (@Size 生效)")
    void updateSettlementCurrencyTooLong_fails() {
        UpdateOrderRequest req = new UpdateOrderRequest(
                "OCEAN_FCL", "EXPORT", "FOB", "D2D",
                null, null,                     // originAddress / destAddress
                null, null, null,               // cargoReadyDate / etd / eta
                null,                           // containerQty
                null, null, null,               // containerTypeCode / marksAndNos / cargoDescription
                null,                           // isOversized
                null,                           // temperatureRange
                "CNYX",                         // settlementCurrency —— 超 3 字符
                null,                           // remark
                List.of(cargo()), List.of(serviceItem()));

        assertViolation(req, "settlementCurrency");
    }

    @Test
    @DisplayName("UpdateOrderRequest: 级联 cargo 里的 cargoNameCn 超 128 → 校验失败 (@Valid 生效)")
    void updateNestedCargoNameTooLong_fails() {
        CargoRequest tooLong = new CargoRequest("钢".repeat(129), null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        UpdateOrderRequest req = new UpdateOrderRequest(
                "OCEAN_FCL", "EXPORT", "FOB", "D2D",
                null, null,                     // originAddress / destAddress
                null, null, null,               // cargoReadyDate / etd / eta
                null,                           // containerQty
                null, null, null,               // containerTypeCode / marksAndNos / cargoDescription
                null,                           // isOversized
                null,                           // temperatureRange
                "CNY",                          // settlementCurrency
                null,                           // remark
                List.of(tooLong), List.of(serviceItem()));

        // 证明 UpdateOrderRequest 上的 @Valid 也传到了嵌套 ——
        // 不标的话嵌套 record 的约束完全不生效, 超长字符串会一路走到 MySQL 报 1406 → 500。
        assertViolation(req, "cargo[0].cargoNameCn");
    }

    @Test
    @DisplayName("UpdateOrderRequest: 全部合法 → 无违规")
    void validUpdateRequest_passes() {
        assertThat(validator.validate(updateRequest())).isEmpty();
    }

    // ---------------------------------------------------- UpdateOrderRequest 的 jakarta 约束全覆盖

    /**
     * {@link UpdateOrderRequest} 的具名字段构造器 ——
     * 19 个位置参数太容易写错: 位置传错一位编译器不会报错 (相邻的两个 String 组件
     * 尤其容易串位)。这里逐个具名替换, 改哪个字段一目了然。
     *
     * <p>默认值与 {@link #updateRequest()} 一致 (那份请求本身零违规),
     * 所以断言里看到的违规只可能来自被替换的那个字段。
     */
    private final class UpdateBuilder {
        private String businessType = "OCEAN_FCL";
        private String tradeDirection = "EXPORT";
        private String incoterms = "FOB";
        private String serviceType = "D2D";
        private String originAddress = "上海洋山港";
        private String destAddress = "洛杉矶港";
        private LocalDate cargoReadyDate = null;
        private LocalDate etd = null;
        private LocalDate eta = null;
        private Integer containerQty = 1;
        private String containerTypeCode = "40HQ";
        private String marksAndNos = "MSKU1234567";
        private String cargoDescription = "五金配件";
        private Boolean isOversized = false;
        private String temperatureRange = null;
        private String settlementCurrency = "CNY";
        private String remark = "测试委托单";
        private List<CargoRequest> cargoRows = List.of(cargo());
        private List<ServiceItemRequest> serviceItemRows = List.of(serviceItem());

        /** 替换一个 String 字段 —— 字段名写错会立刻抛异常 (而不是悄悄塞到别的字段上)。 */
        UpdateBuilder string(String field, String value) {
            switch (field) {
                case "businessType" -> businessType = value;
                case "tradeDirection" -> tradeDirection = value;
                case "incoterms" -> incoterms = value;
                case "serviceType" -> serviceType = value;
                case "originAddress" -> originAddress = value;
                case "destAddress" -> destAddress = value;
                case "containerTypeCode" -> containerTypeCode = value;
                case "marksAndNos" -> marksAndNos = value;
                case "cargoDescription" -> cargoDescription = value;
                case "temperatureRange" -> temperatureRange = value;
                case "settlementCurrency" -> settlementCurrency = value;
                case "remark" -> remark = value;
                default -> throw new IllegalArgumentException(
                        "UpdateOrderRequest 没有这个 String 字段: " + field);
            }
            return this;
        }

        UpdateBuilder serviceItems(List<ServiceItemRequest> rows) {
            this.serviceItemRows = rows;
            return this;
        }

        UpdateOrderRequest build() {
            return new UpdateOrderRequest(businessType, tradeDirection, incoterms, serviceType,
                    originAddress, destAddress, cargoReadyDate, etd, eta, containerQty,
                    containerTypeCode, marksAndNos, cargoDescription, isOversized,
                    temperatureRange, settlementCurrency, remark, cargoRows, serviceItemRows);
        }
    }

    // ---- serviceItems 上的 @Valid 级联 (与 CreateOrderRequest 侧对称)

    @Test
    @DisplayName("UpdateOrderRequest: 级联 serviceItems[0].feeType 空串 → 校验失败 (@Valid 生效)")
    void updateNestedBlankFeeType_fails() {
        ServiceItemRequest blank = new ServiceItemRequest("", "海运费", "FREIGHT", "PER_CONTAINER",
                1d, 3000d, 3000d, "CNY", null, 2500d, false, null);
        UpdateOrderRequest req = new UpdateBuilder()
                .serviceItems(List.of(blank))
                .build();

        // 违规必须落在**嵌套属性路径**上 —— 证明是 @Valid 级联进去报的,
        // 不是顶层随便哪个约束报错就算过 (删掉 serviceItems 上的 @Valid, 这条就红)。
        assertViolation(req, "serviceItems[0].feeType");
    }

    // ---- 四个 @NotBlank 全部守住 (原先只有 businessType)

    @Test
    @DisplayName("UpdateOrderRequest: tradeDirection 空串 → 校验失败 (@NotBlank 生效)")
    void updateBlankTradeDirection_fails() {
        UpdateOrderRequest req = new UpdateBuilder().string("tradeDirection", "").build();

        assertViolation(req, "tradeDirection");
    }

    @Test
    @DisplayName("UpdateOrderRequest: incoterms 空串 → 校验失败 (@NotBlank 生效)")
    void updateBlankIncoterms_fails() {
        UpdateOrderRequest req = new UpdateBuilder().string("incoterms", "").build();

        assertViolation(req, "incoterms");
    }

    @Test
    @DisplayName("UpdateOrderRequest: serviceType 空串 → 校验失败 (@NotBlank 生效)")
    void updateBlankServiceType_fails() {
        UpdateOrderRequest req = new UpdateBuilder().string("serviceType", "").build();

        assertViolation(req, "serviceType");
    }

    // ---- 12 个 @Size 全部守住 (双向边界)

    /**
     * 12 个 {@code @Size} 的上限 —— N 逐个取自 {@code t_order} 的真实列宽 (V42 迁移),
     * 括号里是列定义。
     *
     * <p>三个参数分别是: 字段名 / 上限 N / 恰好 N 字的合法值。
     * 「恰好 N 字的值」用重复字符填充 (只有 {@code settlementCurrency} 例外,
     * 用 {@code "CNY"} —— 3 字, 刚好等于 {@code CHAR(3)} 的宽度);
     * 「超一位的值」由它再拼一个字符得到, 长度恰好 N+1。
     */
    static Stream<Arguments> sizeBoundaries() {
        return Stream.of(
                Arguments.of("businessType", 32, "A".repeat(32)),       // business_type VARCHAR(32)
                Arguments.of("tradeDirection", 16, "A".repeat(16)),    // trade_direction VARCHAR(16)
                Arguments.of("incoterms", 16, "A".repeat(16)),         // incoterms VARCHAR(16)
                Arguments.of("serviceType", 16, "A".repeat(16)),       // service_type VARCHAR(16)
                Arguments.of("originAddress", 255, "A".repeat(255)),   // origin_address VARCHAR(255)
                Arguments.of("destAddress", 255, "A".repeat(255)),     // dest_address VARCHAR(255)
                Arguments.of("temperatureRange", 32, "A".repeat(32)), // temperature_range VARCHAR(32)
                Arguments.of("containerTypeCode", 16, "A".repeat(16)), // container_type_code VARCHAR(16)
                Arguments.of("marksAndNos", 500, "A".repeat(500)),     // marks_and_nos VARCHAR(500)
                Arguments.of("cargoDescription", 500, "A".repeat(500)), // cargo_description VARCHAR(500)
                Arguments.of("settlementCurrency", 3, "CNY"),          // settlement_currency CHAR(3)
                Arguments.of("remark", 1000, "A".repeat(1000)));       // remark VARCHAR(1000)
    }

    /**
     * 每个 {@code @Size} 的**双向**边界 —— 刚好 N 字必须无违规, N+1 字必须有违规。
     *
     * <p><b>两个方向缺一不可</b> (只测一个方向都留洞):
     * <ul>
     *   <li>「N 字无违规」守的是**上限被抄小** —— 比如 {@code remark} 的
     *       {@code @Size(max = 1000)} 被抄成 {@code @Size(max = 10)}, 1000 字的
     *       合法值反而违规 → 红。</li>
     *   <li>「N+1 字有违规」守的是**上限被抄大** —— 比如 {@code businessType} 的
     *       {@code @Size(max = 32)} 被抄成 {@code @Size(max = 64)}, 33 字就不再违规 → 红。</li>
     * </ul>
     *
     * <p>断言只看**被测字段的属性路径**: 「N 字」看该路径上**没有**违规 (别的字段不干扰),
     * 「N+1 字」看该路径上**有**违规。
     */
    @ParameterizedTest(name = "{0}: 长度 {1} 无违规 / 长度 {1}+1 有违规")
    @MethodSource("sizeBoundaries")
    void updateSizeBoundary_bothDirections(String field, int limit, String atLimitValue) {
        UpdateOrderRequest atLimit = new UpdateBuilder()
                .string(field, atLimitValue)
                .build();
        assertThat(validator.validate(atLimit))
                .as("%s 长度 %d (= 列宽上限) 不该触发违规 (守「上限被抄小」)", field, limit)
                .noneMatch(v -> v.getPropertyPath().toString().startsWith(field));

        UpdateOrderRequest overLimit = new UpdateBuilder()
                .string(field, atLimitValue + "X")
                .build();
        assertThat(validator.validate(overLimit))
                .as("%s 长度 %d (> 列宽上限) 该触发违规 (守「上限被抄大」)", field, limit + 1)
                .anyMatch(v -> v.getPropertyPath().toString().startsWith(field));
    }

    // ------------------------------------------------------------ CargoRequest

    @Test
    @DisplayName("pkgQty = -1 → 校验失败 (负数)")
    void negativePkgQty_fails() {
        CargoRequest req = new CargoRequest("钢材", null, null, null, -1d, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(validator.validate(req))
                .anyMatch(v -> v.getPropertyPath().toString().equals("pkgQty"));
    }

    @Test
    @DisplayName("pkgQty = 0 → 通过 (件数未知, 散货拼箱 LCL 常见; 与 DDL NOT NULL DEFAULT 0 一致)")
    void zeroPkgQty_passes() {
        CargoRequest req = new CargoRequest("钢材", null, null, null, 0d, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(validator.validate(req)).isEmpty();
    }

    @Test
    @DisplayName("pkgQty = null → 通过 (不传 = 件数未知)")
    void nullPkgQty_passes() {
        CargoRequest req = new CargoRequest("钢材", null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(validator.validate(req)).isEmpty();
    }

    @Test
    @DisplayName("cargoNameCn 超 128 → 校验失败 (列是 VARCHAR(128))")
    void cargoNameTooLong_fails() {
        CargoRequest req = new CargoRequest("钢".repeat(129), null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(validator.validate(req))
                .anyMatch(v -> v.getPropertyPath().toString().equals("cargoNameCn"));
    }

    @Test
    @DisplayName("cargoNameCn 为空白串 → 校验失败 (4.7: 品名必填)")
    void cargoNameCn_blank_fails() {
        CargoRequest req = new CargoRequest("  ", null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(validator.validate(req))
                .anyMatch(v -> v.getPropertyPath().toString().equals("cargoNameCn"));
    }

    @Test
    @DisplayName("cargoNameCn 为 null → 校验失败 (4.7: 与 DDL 改 NOT NULL 同口径)")
    void cargoNameCn_null_fails() {
        CargoRequest req = new CargoRequest(null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(validator.validate(req))
                .anyMatch(v -> v.getPropertyPath().toString().equals("cargoNameCn"));
    }

    // ------------------------------------------------------------ ServiceItemRequest

    @Test
    @DisplayName("服务项 qty / unitPrice / amount 为负 → 校验失败")
    void negativeServiceItemNumbers_fail() {
        ServiceItemRequest req = new ServiceItemRequest("OCEAN_FREIGHT", "海运费", "FREIGHT", "PER_CONTAINER",
                -1d, -2d, -3d, "CNY", null, -4d, false, null);

        Set<String> paths = validator.validate(req).stream()
                .map(v -> v.getPropertyPath().toString())
                .collect(java.util.stream.Collectors.toSet());

        assertThat(paths).contains("qty", "unitPrice", "amount", "costAmount");
    }

    @Test
    @DisplayName("服务项 calcBasis 空串 → 校验失败 (列是 NOT NULL)")
    void blankCalcBasis_fails() {
        ServiceItemRequest req = new ServiceItemRequest("OCEAN_FREIGHT", "海运费", "FREIGHT", "",
                1d, 3000d, 3000d, "CNY", null, 2500d, false, null);

        assertThat(validator.validate(req))
                .anyMatch(v -> v.getPropertyPath().toString().equals("calcBasis"));
    }

    @Test
    @DisplayName("服务项 costAmount = null → 通过 (可空列)")
    void nullCostAmount_passes() {
        ServiceItemRequest req = new ServiceItemRequest("OCEAN_FREIGHT", "海运费", "FREIGHT", "PER_CONTAINER",
                1d, 3000d, 3000d, "CNY", null, null, false, null);

        assertThat(validator.validate(req)).isEmpty();
    }
}
