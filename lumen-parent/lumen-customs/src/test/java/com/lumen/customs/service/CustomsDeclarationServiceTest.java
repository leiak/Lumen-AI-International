package com.lumen.customs.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lumen.customs.CustomsException;
import com.lumen.customs.dto.CustomsDtos;
import com.lumen.customs.entity.CustomsDeclaration;
import com.lumen.customs.entity.CustomsDeclarationItem;
import com.lumen.customs.entity.CustomsDocument;
import com.lumen.customs.entity.HsCode;
import com.lumen.customs.event.CustomsEvent;
import com.lumen.customs.mapper.CustomsDeclarationItemMapper;
import com.lumen.customs.mapper.CustomsDeclarationMapper;
import com.lumen.customs.mapper.CustomsDocumentMapper;
import com.lumen.customs.service.impl.CustomsDeclarationServiceImpl;
import com.lumen.customs.service.impl.DefaultCustomsPreCheckHook;
import com.lumen.extension.outbox.DomainEvent;
import com.lumen.extension.outbox.EventBus;
import com.lumen.extension.state.StateMachineEngine;
import com.lumen.numbering.service.NumberGenerator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CustomsDeclarationServiceTest {

    @Mock private CustomsDeclarationMapper declarationMapper;
    @Mock private CustomsDeclarationItemMapper itemMapper;
    @Mock private CustomsDocumentMapper documentMapper;
    @Mock private NumberGenerator numberGenerator;
    @Mock private HsCodeService hsCodeService;
    @Mock private CustomsGateway gateway;
    @Mock private TaxCalculator taxCalculator;
    @Mock private StateMachineEngine stateMachineEngine;
    @Mock private EventBus eventBus;

    private CustomsDeclarationService service;

    @BeforeEach
    void setUp() {
        for (Class<?> entity : new Class<?>[]{CustomsDeclaration.class,
                CustomsDeclarationItem.class, CustomsDocument.class}) {
            MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
            assistant.setCurrentNamespace(entity.getName());
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        when(numberGenerator.generate("DEC")).thenReturn("DEC-20261211-000001");
        doAnswer(inv -> {
            CustomsDeclaration row = inv.getArgument(0);
            row.setId(100L);
            return 1;
        }).when(declarationMapper).insert(any(CustomsDeclaration.class));
        when(declarationMapper.update(any(), any())).thenReturn(1);
        when(itemMapper.updateById(any(CustomsDeclarationItem.class))).thenReturn(1);
        when(taxCalculator.calculate(any(), any())).thenReturn(new BigDecimal("120.00"));
        when(gateway.submit(any(), any())).thenReturn(
                new CustomsDtos.GatewayAck("CUS-DEC-1", true, "ACCEPTED"));
        service = new CustomsDeclarationServiceImpl(declarationMapper, itemMapper, documentMapper,
                numberGenerator, new DefaultCustomsPreCheckHook(hsCodeService), gateway,
                taxCalculator, stateMachineEngine, eventBus);
    }

    @Test
    @DisplayName("create：落草稿头/明细/单证")
    void create() {
        CustomsDtos.View view = service.create(1L, request("REQ-1"));

        assertThat(view.declarationStatus()).isEqualTo("DRAFT");
        assertThat(view.declarationNo()).isEqualTo("DEC-20261211-000001");
        verify(declarationMapper, times(1)).insert(any(CustomsDeclaration.class));
        verify(itemMapper, times(1)).insert(any(CustomsDeclarationItem.class));
        verify(documentMapper, times(1)).insert(any(CustomsDocument.class));
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("同 request_id 重复创建：幂等返回旧单")
    void duplicateRequestId() {
        when(declarationMapper.selectOne(any())).thenReturn(declaration("DRAFT"));

        CustomsDtos.View view = service.create(1L, request("REQ-1"));

        assertThat(view.id()).isEqualTo(100L);
        verify(declarationMapper, never()).insert(any(CustomsDeclaration.class));
    }

    @Test
    @DisplayName("preSubmit：HS 有效且证件齐全 → PENDING_DECLARE")
    void preSubmitPasses() {
        when(declarationMapper.selectOne(any())).thenReturn(declaration("DRAFT"));
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));
        when(hsCodeService.findActive(1L, "8471")).thenReturn(hs(null));

        CustomsDtos.View view = service.preSubmit(1L, 100L);

        assertThat(view.declarationStatus()).isEqualTo("PENDING_DECLARE");
        assertThat(lastEventType()).isEqualTo("customs.pre_submit");
    }

    @Test
    @DisplayName("preSubmit：HS 未找到 → 阻断")
    void preSubmitFailsOnMissingHs() {
        when(declarationMapper.selectOne(any())).thenReturn(declaration("DRAFT"));
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));
        when(hsCodeService.findActive(1L, "8471")).thenReturn(null);

        assertThatThrownBy(() -> service.preSubmit(1L, 100L)).isInstanceOf(CustomsException.class);
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("preSubmit：监管证件缺失 → 阻断")
    void preSubmitFailsOnMissingDoc() {
        CustomsDeclarationItem item = item();
        item.setDocNo(null);
        when(declarationMapper.selectOne(any())).thenReturn(declaration("DRAFT"));
        when(itemMapper.selectList(any())).thenReturn(List.of(item));
        when(hsCodeService.findActive(1L, "8471")).thenReturn(hs("QUARANTINE"));

        assertThatThrownBy(() -> service.preSubmit(1L, 100L)).isInstanceOf(CustomsException.class);
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("submit：网关受理后 DECLARED 并发布事件")
    void submit() {
        CustomsDeclaration row = declaration("PENDING_DECLARE");
        when(declarationMapper.selectOne(any())).thenReturn(row);
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));
        when(hsCodeService.findActive(1L, "8471")).thenReturn(hs(null));

        CustomsDtos.View view = service.submit(1L, 100L);

        assertThat(view.declarationStatus()).isEqualTo("DECLARED");
        assertThat(view.totalTax()).isEqualByComparingTo("120.00");
        verify(gateway, times(1)).submit(any(), any());
        assertThat(lastEventType()).isEqualTo("customs.submitted");
    }

    @Test
    @DisplayName("release：RELEASED 并发布 customs.released")
    void release() {
        when(declarationMapper.selectOne(any())).thenReturn(declaration("DECLARED"));

        CustomsDtos.View view = service.release(1L, 100L);

        assertThat(view.declarationStatus()).isEqualTo("RELEASED");
        assertThat(lastEventType()).isEqualTo("customs.released");
    }

    @Test
    @DisplayName("close：CLOSED 并发布 customs.closed")
    void close() {
        when(declarationMapper.selectOne(any())).thenReturn(declaration("RELEASED"));

        CustomsDtos.View view = service.close(1L, 100L);

        assertThat(view.declarationStatus()).isEqualTo("CLOSED");
        assertThat(lastEventType()).isEqualTo("customs.closed");
    }

    @Test
    @DisplayName("redraft：RETURNED → DRAFT 并发布 customs.returned（4.41）")
    void redraft() {
        when(declarationMapper.selectOne(any())).thenReturn(declaration("RETURNED"));

        CustomsDtos.View view = service.redraft(1L, 100L, "补充资料");

        assertThat(view.declarationStatus()).isEqualTo("DRAFT");
        verify(stateMachineEngine).assertTransition("CUSTOMS", "RETURNED", "DRAFT");
        assertThat(lastEventType()).isEqualTo("customs.returned");
    }

    @Test
    @DisplayName("redraft：非 RETURNED 前置态被拒且不发事件（4.41）")
    void redraftRejectsWrongState() {
        when(declarationMapper.selectOne(any())).thenReturn(declaration("DRAFT"));

        assertThatThrownBy(() -> service.redraft(1L, 100L, "x"))
                .isInstanceOf(CustomsException.class)
                .hasMessageContaining("只有已退回");
        verify(eventBus, never()).publish(any());
        verify(stateMachineEngine, never()).assertTransition(any(), any(), any());
    }

    @Test
    @DisplayName("redraft：CAS 未命中抛错且不发事件（4.41）")
    void redraftRejectsCasMiss() {
        when(declarationMapper.selectOne(any())).thenReturn(declaration("RETURNED"));
        when(declarationMapper.update(any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.redraft(1L, 100L, null))
                .isInstanceOf(CustomsException.class);
        verify(eventBus, never()).publish(any());
    }

    @Test
    @DisplayName("inspectException：INSPECTING → INSPECTION_EXCEPTION 并发布 customs.inspection_exception（4.41）")
    void inspectException() {
        CustomsDeclaration row = declaration("INSPECTING");
        when(declarationMapper.selectOne(any())).thenReturn(row);

        CustomsDtos.View view = service.inspectException(1L, 100L, "箱体破损");

        assertThat(view.declarationStatus()).isEqualTo("INSPECTION_EXCEPTION");
        assertThat(row.getInspectionResult()).isEqualTo("箱体破损");
        assertThat(row.getRemark()).isEqualTo("箱体破损");
        verify(stateMachineEngine).assertTransition("CUSTOMS", "INSPECTING", "INSPECTION_EXCEPTION");
        assertThat(lastEventType()).isEqualTo("customs.inspection_exception");
    }

    @Test
    @DisplayName("inspectException：非 INSPECTING 前置态被拒且不发事件（4.41）")
    void inspectExceptionRejectsWrongState() {
        when(declarationMapper.selectOne(any())).thenReturn(declaration("DECLARED"));

        assertThatThrownBy(() -> service.inspectException(1L, 100L, "x"))
                .isInstanceOf(CustomsException.class)
                .hasMessageContaining("只有查验中");
        verify(eventBus, never()).publish(any());
        verify(stateMachineEngine, never()).assertTransition(any(), any(), any());
    }

    @Test
    @DisplayName("inspectException：CAS 未命中抛错且不发事件（4.41）")
    void inspectExceptionRejectsCasMiss() {
        when(declarationMapper.selectOne(any())).thenReturn(declaration("INSPECTING"));
        when(declarationMapper.update(any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.inspectException(1L, 100L, "箱体破损"))
                .isInstanceOf(CustomsException.class);
        verify(eventBus, never()).publish(any());
    }

    private String lastEventType() {
        ArgumentCaptor<DomainEvent> captor = ArgumentCaptor.forClass(DomainEvent.class);
        verify(eventBus, times(1)).publish(captor.capture());
        return captor.getValue().eventType();
    }

    private static CustomsDtos.CreateRequest request(String requestId) {
        return new CustomsDtos.CreateRequest(7L, 8L, "BL-1", "EXPORT", "GENERAL", "SEA",
                "CN", "US", 9L, 10L, 11L, new BigDecimal("1000.00"), "USD",
                new BigDecimal("7.1"), requestId, "remark",
                List.of(new CustomsDtos.ItemRequest(1, "8471", "电脑", "Computer", null, null,
                        null, new BigDecimal("2"), "台", new BigDecimal("500"), null, "USD",
                        "CN", "DOC-1")),
                List.of(new CustomsDtos.DocumentRequest("INVOICE", "INV-1",
                        LocalDate.of(2026, 12, 1), 1L)));
    }

    @Test
    @DisplayName("list：按状态 + 委托单过滤，id 倒序")
    void listFiltersByStatusAndOrder() {
        CustomsDeclaration declared = declaration("DECLARED");
        declared.setId(101L);
        CustomsDeclaration draft = declaration("DRAFT");
        draft.setId(102L);
        when(declarationMapper.selectList(any())).thenReturn(List.of(draft, declared));
        when(itemMapper.selectList(any())).thenReturn(List.of(item()));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<CustomsDeclaration>> cap =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        List<CustomsDtos.View> views = service.list(1L, "DECLARED", 7L);
        verify(declarationMapper).selectList(cap.capture());

        var wrapper = cap.getValue();
        String sql = wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(1L, "DECLARED", 7L);
        assertThat(sql.toUpperCase()).contains("ORDER BY", "DESC");
        assertThat(views).hasSize(2);
        assertThat(views.get(0).id()).isEqualTo(102L);
        assertThat(views.get(0).items()).hasSize(1);
    }

    @Test
    @DisplayName("list：空白过滤参数不进 where")
    void listIgnoresBlankFilters() {
        when(declarationMapper.selectList(any())).thenReturn(List.of());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<CustomsDeclaration>> cap =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        service.list(1L, "  ", null);
        verify(declarationMapper).selectList(cap.capture());

        var wrapper = cap.getValue();
        wrapper.getSqlSegment();
        assertThat(wrapper.getParamNameValuePairs().values()).containsExactly(1L);
    }

    private static CustomsDeclaration declaration(String status) {
        CustomsDeclaration row = new CustomsDeclaration();
        row.setId(100L);
        row.setTenantId(1L);
        row.setDeclarationNo("DEC-20261211-000001");
        row.setRequestId("REQ-1");
        row.setOrderId(7L);
        row.setDeclCompanyId(9L);
        row.setDeclarationType("EXPORT");
        row.setDeclarationStatus(status);
        row.setDeclarationStatus(status);
        row.setDocStatus("MISSING");
        row.setGatewayAttempts(0);
        row.setPreclassifyHsCode("8471");
        return row;
    }

    private static CustomsDeclarationItem item() {
        CustomsDeclarationItem item = new CustomsDeclarationItem();
        item.setId(200L);
        item.setTenantId(1L);
        item.setDeclarationId(100L);
        item.setItemNo(1);
        item.setHsCode("8471");
        item.setCargoNameCn("电脑");
        item.setQty(new BigDecimal("2"));
        item.setUnit("台");
        item.setTotalValue(new BigDecimal("1000.00"));
        item.setDocNo("DOC-1");
        return item;
    }

    private static HsCode hs(String regulationDoc) {
        HsCode hs = new HsCode();
        hs.setId(1L);
        hs.setTenantId(1L);
        hs.setHsCode("8471");
        hs.setHsVersion("2026");
        hs.setEffectiveFrom(LocalDate.of(2026, 1, 1));
        hs.setRegulationDoc(regulationDoc);
        hs.setImportTaxRate(new BigDecimal("0.05"));
        hs.setExportTaxRate(new BigDecimal("0.13"));
        hs.setVatRate(new BigDecimal("0.13"));
        return hs;
    }
}
