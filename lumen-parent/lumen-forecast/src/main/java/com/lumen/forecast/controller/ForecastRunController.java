package com.lumen.forecast.controller;

import com.lumen.common.api.PageResult;
import com.lumen.common.api.R;
import com.lumen.common.audit.Audit;
import com.lumen.forecast.dto.ForecastDtos;
import com.lumen.forecast.service.ForecastRunService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 需求预测批次 REST 控制器（4.55）：列表 / 详情 / 创建 / 执行 / 校准. */
@RestController
@RequestMapping("/api/v1/forecast/runs")
@RequiredArgsConstructor
public class ForecastRunController {

    private final ForecastRunService svc;

    @GetMapping
    @PreAuthorize("hasAuthority('forecast:run:list')")
    public R<PageResult<ForecastDtos.RunVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                                  @RequestParam(defaultValue = "20") long pageSize,
                                                  @RequestParam(required = false) String status,
                                                  @RequestParam(required = false) String dimensionType,
                                                  @RequestParam(required = false) String keyword) {
        return R.ok(svc.page(pageNum, pageSize, status, dimensionType, keyword));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('forecast:run:view')")
    public R<ForecastDtos.RunVO> get(@PathVariable Long id) {
        return R.ok(svc.getDetail(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('forecast:run:create')")
    @Audit(action = "create", resource = "forecast-run")
    public R<ForecastDtos.RunVO> create(@Valid @RequestBody ForecastDtos.CreateRunRequest req) {
        return R.ok(svc.create(req));
    }

    @PostMapping("/{id}/execute")
    @PreAuthorize("hasAuthority('forecast:run:execute')")
    @Audit(action = "execute", resource = "forecast-run")
    public R<ForecastDtos.RunVO> execute(@PathVariable Long id) {
        return R.ok(svc.execute(id));
    }

    @PostMapping("/{id}/recalibrate")
    @PreAuthorize("hasAuthority('forecast:run:recalibrate')")
    @Audit(action = "recalibrate", resource = "forecast-run")
    public R<ForecastDtos.RunVO> recalibrate(@PathVariable Long id) {
        return R.ok(svc.recalibrate(id));
    }
}
