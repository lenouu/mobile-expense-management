import { authRequest, type Session } from '@/features/auth/lib/api-client';
import type { FinancialPeriod } from '@/features/finances/lib/finances-api';
import type { Money } from '@/types/api';

// US55: the financial report of one period.

export type ReportSlice = { id: string; name: string; total: Money; share: number; count: number };

export type ReportBudget = {
  id: string;
  name: string | null;
  startDate: string;
  endDate: string;
  planned: Money;
  spent: Money;
  /** Planned minus spent; negative when the budget was exceeded. */
  balance: Money;
  categories: { categoryId: string; name: string; planned: Money; spent: Money; balance: Money }[];
};

export type ReportTransaction = {
  id: string;
  type: 'INCOME' | 'EXPENSE';
  /** YYYY-MM-DD */
  date: string;
  /** The category of an expense, or the source of an income. */
  label: string;
  description: string | null;
  amount: Money;
};

export type FinancialReport = {
  period: FinancialPeriod;
  currency: string;
  summary: {
    totalIncome: Money;
    totalExpenses: Money;
    /** Shortfall brought in from the previous period. */
    carriedDebt: Money;
    /** Null unless the period ended ahead. */
    savings: Money | null;
    /** Null unless the period ended short. */
    debt: Money | null;
    incomeCount: number;
    expenseCount: number;
  };
  spendingByCategory: ReportSlice[];
  incomeBySource: ReportSlice[];
  budgets: ReportBudget[];
  /** Oldest first. */
  transactions: ReportTransaction[];
};

/** GET /reports - one of my periods. */
export function fetchReport(session: Session, periodId: string) {
  return authRequest<FinancialReport>(`/reports?periodId=${periodId}`, session);
}
