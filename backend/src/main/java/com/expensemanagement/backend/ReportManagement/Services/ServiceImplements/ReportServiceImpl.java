package com.expensemanagement.backend.ReportManagement.Services.ServiceImplements;

import com.expensemanagement.backend.BudgetManagement.Entities.Budget;
import com.expensemanagement.backend.BudgetManagement.Repositories.BudgetRepository;
import com.expensemanagement.backend.BudgetManagement.Repositories.CategoryAllocationRepository;
import com.expensemanagement.backend.ExpenseManagement.Entities.Expense;
import com.expensemanagement.backend.ExpenseManagement.Repositories.ExpenseRepository;
import com.expensemanagement.backend.IncomeManagement.Entities.Income;
import com.expensemanagement.backend.IncomeManagement.Repositories.IncomeRepository;
import com.expensemanagement.backend.PeriodManagement.Entities.FinancialPeriod;
import com.expensemanagement.backend.PeriodManagement.Mappers.PeriodMappers;
import com.expensemanagement.backend.PeriodManagement.Services.ServiceInterface.FinancialPeriodService;
import com.expensemanagement.backend.ReportManagement.Dtos.DtoResponses.ReportResponses;
import com.expensemanagement.backend.ReportManagement.Services.ServiceInterface.ReportService;
import com.expensemanagement.backend.SavingsManagement.Dtos.DtoResponses.SavingsResponses;
import com.expensemanagement.backend.SavingsManagement.Services.ServiceInterface.SavingsService;
import com.expensemanagement.backend.Shared.Money;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * The financial report (US55).
 *
 * <p>It adds no arithmetic of its own to what other screens already show: savings and debt come
 * from {@link SavingsService}, a budget's spending from the queries behind the Budget screen, and
 * the two breakdowns are summed from the very transactions the report lists.
 */
@Service
public class ReportServiceImpl implements ReportService
{
    private static final Pageable OLDEST_FIRST = Pageable.unpaged(Sort.by("date", "createdAt"));

    private final FinancialPeriodService periodService;
    private final SavingsService savingsService;
    private final ExpenseRepository expenseRepository;
    private final IncomeRepository incomeRepository;
    private final BudgetRepository budgetRepository;
    private final CategoryAllocationRepository allocationRepository;

    public ReportServiceImpl(FinancialPeriodService periodService, SavingsService savingsService,
                             ExpenseRepository expenseRepository, IncomeRepository incomeRepository,
                             BudgetRepository budgetRepository, CategoryAllocationRepository allocationRepository)
    {
        this.periodService = periodService;
        this.savingsService = savingsService;
        this.expenseRepository = expenseRepository;
        this.incomeRepository = incomeRepository;
        this.budgetRepository = budgetRepository;
        this.allocationRepository = allocationRepository;
    }

    /** Not read-only: asking for the current period creates it for a user who has none yet. */
    @Override
    @Transactional
    public ReportResponses.Report generate(UUID userId, UUID periodId)
    {
        FinancialPeriod period = periodId == null
                ? periodService.current(userId)
                : periodService.findMine(userId, periodId);
        LocalDate from = period.getStartDate();
        LocalDate to = period.getEndDate();

        List<Expense> expenses = expenseRepository
                .findAllByUserIdAndDateBetween(userId, from, to, OLDEST_FIRST).getContent();
        List<Income> incomes = incomeRepository
                .findAllByUserIdAndDateBetween(userId, from, to, OLDEST_FIRST).getContent();

        SavingsResponses.PeriodSummary savings = savingsService.summaryFor(userId, period);
        String currency = savings.getTotalIncome().currency();

        return ReportResponses.Report.builder()
                .period(PeriodMappers.toPeriod(period, LocalDate.now()))
                .currency(currency)
                .summary(ReportResponses.Summary.builder()
                        .totalIncome(savings.getTotalIncome())
                        .totalExpenses(savings.getTotalExpenses())
                        .carriedDebt(savings.getCarriedDebt())
                        .savings(savings.getSavings())
                        .debt(savings.getDebt())
                        .incomeCount(incomes.size())
                        .expenseCount(expenses.size())
                        .build())
                .spendingByCategory(slices(expenses, e -> e.getCategory().getId(),
                        e -> e.getCategory().getName(), Expense::getAmount, currency))
                .incomeBySource(slices(incomes, i -> i.getSource().getId(),
                        i -> i.getSource().getName(), Income::getAmount, currency))
                .budgets(budgets(userId, from, to, currency))
                .transactions(transactions(incomes, expenses, currency))
                .build();
    }

    /** Groups rows by category or source, with each group's part of the whole. */
    private static <T> List<ReportResponses.Slice> slices(List<T> rows, Function<T, UUID> id,
                                                          Function<T, String> name,
                                                          Function<T, BigDecimal> amount, String currency)
    {
        BigDecimal whole = rows.stream().map(amount).reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<UUID, List<T>> groups = new LinkedHashMap<>();
        rows.forEach(row -> groups.computeIfAbsent(id.apply(row), key -> new ArrayList<>()).add(row));

        return groups.entrySet().stream()
                .map(group -> {
                    BigDecimal total = group.getValue().stream().map(amount)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    return ReportResponses.Slice.builder()
                            .id(group.getKey())
                            .name(name.apply(group.getValue().getFirst()))
                            .total(Money.of(total, currency))
                            // Amounts are always above 0, so a group means a whole above 0.
                            .share(total.multiply(BigDecimal.valueOf(100))
                                    .divide(whole, 1, RoundingMode.HALF_UP).doubleValue())
                            .count(group.getValue().size())
                            .build();
                })
                .sorted(Comparator.comparing((ReportResponses.Slice slice) -> slice.getTotal().amount()).reversed()
                        .thenComparing(ReportResponses.Slice::getName))
                .toList();
    }

    private List<ReportResponses.BudgetLine> budgets(UUID userId, LocalDate from, LocalDate to, String currency)
    {
        return budgetRepository.findAllOverlapping(userId, from, to).stream()
                .sorted(Comparator.comparing(Budget::getStartDate))
                .map(budget -> budgetLine(userId, budget, currency))
                .toList();
    }

    private ReportResponses.BudgetLine budgetLine(UUID userId, Budget budget, String currency)
    {
        BigDecimal spent = expenseRepository.totalsByBudget(userId, budget.getId()).getTotal();

        Map<UUID, BigDecimal> spentByCategory = new HashMap<>();
        for (Object[] row : expenseRepository.sumByCategoryForBudget(userId, budget.getId()))
        {
            spentByCategory.put((UUID) row[0], (BigDecimal) row[1]);
        }

        List<ReportResponses.AllocationLine> categories = allocationRepository
                .findAllByBudgetId(budget.getId()).stream()
                .map(allocation -> {
                    UUID categoryId = allocation.getCategory().getId();
                    BigDecimal planned = allocation.getAllocatedAmount();
                    BigDecimal used = spentByCategory.getOrDefault(categoryId, BigDecimal.ZERO);
                    return ReportResponses.AllocationLine.builder()
                            .categoryId(categoryId)
                            .name(allocation.getCategory().getName())
                            .planned(Money.of(planned, currency))
                            .spent(Money.of(used, currency))
                            .balance(Money.of(planned.subtract(used), currency))
                            .build();
                })
                .sorted(Comparator.comparing(ReportResponses.AllocationLine::getName))
                .toList();

        return ReportResponses.BudgetLine.builder()
                .id(budget.getId())
                .name(budget.getName())
                .startDate(budget.getStartDate())
                .endDate(budget.getEndDate())
                .planned(Money.of(budget.getOverallAmount(), currency))
                .spent(Money.of(spent, currency))
                .balance(Money.of(budget.getOverallAmount().subtract(spent), currency))
                .categories(categories)
                .build();
    }

    /** Both ledgers in one list, oldest first; on the same day, income comes before spending. */
    private static List<ReportResponses.Transaction> transactions(List<Income> incomes, List<Expense> expenses,
                                                                  String currency)
    {
        List<ReportResponses.Transaction> all = new ArrayList<>(incomes.size() + expenses.size());
        for (Income income : incomes)
        {
            all.add(ReportResponses.Transaction.builder()
                    .id(income.getId())
                    .type(ReportResponses.TransactionType.INCOME)
                    .date(income.getDate())
                    .label(income.getSource().getName())
                    .description(StringUtils.hasText(income.getName()) ? income.getName() : income.getDescription())
                    .amount(Money.of(income.getAmount(), currency))
                    .build());
        }
        for (Expense expense : expenses)
        {
            all.add(ReportResponses.Transaction.builder()
                    .id(expense.getId())
                    .type(ReportResponses.TransactionType.EXPENSE)
                    .date(expense.getDate())
                    .label(expense.getCategory().getName())
                    .description(expense.getDescription())
                    .amount(Money.of(expense.getAmount(), currency))
                    .build());
        }
        // A stable sort, so each ledger keeps its own order within a day.
        all.sort(Comparator.comparing(ReportResponses.Transaction::getDate));
        return all;
    }
}
