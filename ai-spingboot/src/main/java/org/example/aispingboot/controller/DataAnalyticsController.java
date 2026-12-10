package org.example.aispingboot.controller;

import lombok.RequiredArgsConstructor;
import org.example.aispingboot.DTO.response.DashboardOverviewResponseDTO;
import org.example.aispingboot.common.Result;
import org.example.aispingboot.service.DataAnalyticsService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/data-analytics")
@RequiredArgsConstructor
@PreAuthorize("hasRole('2')")
public class DataAnalyticsController {
    private final DataAnalyticsService dataAnalyticsService;

    @GetMapping("/overview")
    public Result<DashboardOverviewResponseDTO> getOverview() {
        return Result.ok(dataAnalyticsService.getOverview());
    }
}
