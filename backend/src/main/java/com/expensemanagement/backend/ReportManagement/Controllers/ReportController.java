package com.expensemanagement.backend.ReportManagement.Controllers;

import com.expensemanagement.backend.ReportManagement.Dtos.DtoResponses.ReportResponses;
import com.expensemanagement.backend.ReportManagement.Services.ServiceInterface.ReportService;
import com.expensemanagement.backend.Swagger.SwaggerConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** US55: the caller's financial report for one period. Read-only; nothing is stored. */
@RestController
@RequestMapping("/api/reports")
@Tag(name = "Reports", description = "The caller's financial report for a period")
@SecurityRequirement(name = SwaggerConfig.BEARER_SCHEME)
public class ReportController
{
    private final ReportService reportService;

    public ReportController(ReportService reportService)
    {
        this.reportService = reportService;
    }

    @GetMapping
    @Operation(summary = "Financial report for one of my periods (US55)",
            description = """
                    Income, expenses and savings or debt; spending by category and income by source;
                    the budgets that touch the period; and every transaction, oldest first.

                    `budgets` is empty when there was none. A period with nothing recorded gives a
                    report of zeros, not an error.""")
    @ApiResponse(responseCode = "200", description = "The report")
    @ApiResponse(responseCode = "400", description = "Invalid periodId", content = @Content)
    @ApiResponse(responseCode = "404", description = "No such period among yours", content = @Content)
    public ReportResponses.Report report(
            @AuthenticationPrincipal Jwt jwt,
            @Parameter(description = "One of your periods; omit to use the current one")
            @RequestParam(required = false) UUID periodId)
    {
        return reportService.generate(UUID.fromString(jwt.getSubject()), periodId);
    }
}
