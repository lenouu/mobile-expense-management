package com.expensemanagement.backend.ReportManagement.Services.ServiceInterface;

import com.expensemanagement.backend.ReportManagement.Dtos.DtoResponses.ReportResponses;

import java.util.UUID;

/** The financial report of one period (US55). */
public interface ReportService
{
    /**
     * Everything the caller did in one of their financial periods.
     *
     * @param periodId one of the caller's periods, or null for the current one
     * @throws com.expensemanagement.backend.Exceptions.ResourceNotFoundException if the period does
     *         not exist or belongs to someone else
     */
    ReportResponses.Report generate(UUID userId, UUID periodId);
}
