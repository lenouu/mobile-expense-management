package com.expensemanagement.backend.ReportManagement.Dtos.DtoResponses;

import com.expensemanagement.backend.PeriodManagement.Dtos.DtoResponses.PeriodResponses;
import com.expensemanagement.backend.Shared.Money;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Outgoing payloads for the financial report (US55). */
public class ReportResponses
{
    /** Body of {@code GET /api/reports}: one financial period, complete. */
    @Getter
    @Builder
    @AllArgsConstructor
    public static class Report
    {
        private final PeriodResponses.Period period;
        private final String currency;
        private final Summary summary;
        /** Spending by category, the largest first. */
        private final List<Slice> spendingByCategory;
        /** Income by source, the largest first. */
        private final List<Slice> incomeBySource;
        /** Budgets whose dates touch the period, the earliest first; empty when there are none. */
        private final List<BudgetLine> budgets;
        /** Every income and expense of the period, oldest first. */
        private final List<Transaction> transactions;
    }

    /** The same figures as {@code GET /api/v1/analytics/savings}. */
    @Getter
    @Builder
    @AllArgsConstructor
    public static class Summary
    {
        private final Money totalIncome;
        private final Money totalExpenses;
        /** Shortfall brought in from the previous period; 0 when there was none. */
        private final Money carriedDebt;
        /** Null unless the period ended ahead. */
        private final Money savings;
        /** Null unless the period ended short. */
        private final Money debt;
        private final int incomeCount;
        private final int expenseCount;
    }

    /** One category or income source, and its part of the total. */
    @Getter
    @Builder
    @AllArgsConstructor
    public static class Slice
    {
        private final UUID id;
        private final String name;
        private final Money total;
        /** Percentage of the spending (or income) of the period, one decimal. */
        private final double share;
        private final int count;
    }

    /**
     * A budget against what was spent under it. The figures are the whole budget's, as on the
     * Budget screen, even when its dates go beyond the period.
     */
    @Getter
    @Builder
    @AllArgsConstructor
    public static class BudgetLine
    {
        private final UUID id;
        /** Null for an unnamed budget, which goes by its dates. */
        private final String name;
        private final LocalDate startDate;
        private final LocalDate endDate;
        private final Money planned;
        private final Money spent;
        /** Planned minus spent; negative when the budget was exceeded. */
        private final Money balance;
        private final List<AllocationLine> categories;
    }

    @Getter
    @Builder
    @AllArgsConstructor
    public static class AllocationLine
    {
        private final UUID categoryId;
        private final String name;
        private final Money planned;
        private final Money spent;
        private final Money balance;
    }

    public enum TransactionType
    {
        INCOME,
        EXPENSE
    }

    @Getter
    @Builder
    @AllArgsConstructor
    public static class Transaction
    {
        private final UUID id;
        private final TransactionType type;
        private final LocalDate date;
        /** The category of an expense, or the source of an income. */
        private final String label;
        private final String description;
        private final Money amount;
    }
}
