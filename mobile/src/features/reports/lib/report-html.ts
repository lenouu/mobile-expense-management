import type { FinancialReport, ReportSlice } from '@/features/reports/lib/reports-api';
import type { Money } from '@/types/api';

// The report as a printable page (US55). Plain functions with no app imports at run time, so the
// document can be checked without a phone.

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** Names and descriptions are typed by the user, so they are never placed in the page as markup. */
export function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function money(value: Money): string {
  const amount = value.amount.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  return `${escapeHtml(amount)} ${escapeHtml(value.currency)}`;
}

function day(iso: string): string {
  const [year, month, date] = iso.split('-').map(Number);
  return `${date} ${MONTHS[month - 1]} ${year}`;
}

function breakdown(title: string, slices: ReportSlice[], empty: string): string {
  const rows = slices
    .map(
      (slice) =>
        `<tr><td>${escapeHtml(slice.name)}</td><td class="n">${slice.count}</td><td class="n">${slice.share.toFixed(1)}%</td><td class="n">${money(slice.total)}</td></tr>`,
    )
    .join('');
  return `<h2>${title}</h2>${
    rows
      ? `<table><thead><tr><th>Name</th><th class="n">Entries</th><th class="n">Share</th><th class="n">Amount</th></tr></thead><tbody>${rows}</tbody></table>`
      : `<p class="muted">${empty}</p>`
  }`;
}

/** The outcome in one line: saved, short, or neither. */
export function outcomeOf(report: FinancialReport): { label: string; amount: Money; good: boolean } {
  const { savings, debt } = report.summary;
  if (debt) return { label: 'Debt', amount: debt, good: false };
  return { label: 'Savings', amount: savings ?? { amount: 0, currency: report.currency }, good: true };
}

/** `FinFlow-report-2026-12-01-to-2026-12-31.pdf` */
export function reportFileName(report: FinancialReport): string {
  return `FinFlow-report-${report.period.startDate}-to-${report.period.endDate}.pdf`;
}

export function reportHtml(report: FinancialReport, userName: string): string {
  const { summary, period } = report;
  const outcome = outcomeOf(report);

  const budgets = report.budgets
    .map((budget) => {
      const dates = `${day(budget.startDate)} – ${day(budget.endDate)}`;
      const lines = budget.categories
        .map(
          (line) =>
            `<tr><td>${escapeHtml(line.name)}</td><td class="n">${money(line.planned)}</td><td class="n">${money(line.spent)}</td><td class="n${line.balance.amount < 0 ? ' bad' : ''}">${money(line.balance)}</td></tr>`,
        )
        .join('');
      return `<h3>${budget.name ? `${escapeHtml(budget.name)} · ` : ''}${dates}</h3>
<table><thead><tr><th>Category</th><th class="n">Planned</th><th class="n">Spent</th><th class="n">Balance</th></tr></thead><tbody>${lines}
<tr class="total"><td>Whole budget</td><td class="n">${money(budget.planned)}</td><td class="n">${money(budget.spent)}</td><td class="n${budget.balance.amount < 0 ? ' bad' : ''}">${money(budget.balance)}</td></tr></tbody></table>`;
    })
    .join('');

  const transactions = report.transactions
    .map(
      (row) =>
        `<tr><td>${day(row.date)}</td><td>${escapeHtml(row.label)}</td><td>${escapeHtml(row.description ?? '')}</td><td class="n ${row.type === 'INCOME' ? 'good' : ''}">${row.type === 'INCOME' ? '+' : '−'}${money(row.amount)}</td></tr>`,
    )
    .join('');

  return `<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>FinFlow financial report</title>
<style>
@page { margin: 36px; }
body { font-family: Helvetica, Arial, sans-serif; color: #02284C; font-size: 12px; line-height: 1.45; margin: 0; }
h1 { font-size: 24px; margin: 0 0 4px; }
h2 { font-size: 16px; margin: 26px 0 8px; page-break-after: avoid; }
h3 { font-size: 13px; margin: 14px 0 6px; page-break-after: avoid; }
p { margin: 0 0 4px; }
.muted { color: #5B7088; }
table { width: 100%; border-collapse: collapse; }
thead { display: table-header-group; }
tr { page-break-inside: avoid; }
th { text-align: left; font-size: 11px; color: #5B7088; border-bottom: 1.5px solid #02284C; padding: 5px 6px; }
td { border-bottom: 1px solid #E2E8F0; padding: 5px 6px; vertical-align: top; }
.n { text-align: right; white-space: nowrap; }
.good { color: #01725A; }
.bad { color: #B42318; }
.total td { font-weight: bold; }
.summary td:first-child { width: 60%; }
</style></head><body>
<h1>Financial report</h1>
<p>${day(period.startDate)} – ${day(period.endDate)}${period.status === 'CURRENT' ? ' (period still running)' : ''}</p>
<p class="muted">${escapeHtml(userName)}</p>

<h2>Summary</h2>
<table class="summary"><tbody>
<tr><td>Income</td><td class="n">${money(summary.totalIncome)}</td></tr>
<tr><td>Expenses</td><td class="n">${money(summary.totalExpenses)}</td></tr>
${summary.carriedDebt.amount > 0 ? `<tr><td>Debt carried from the previous period</td><td class="n">${money(summary.carriedDebt)}</td></tr>` : ''}
<tr class="total"><td>${outcome.label}</td><td class="n ${outcome.good ? 'good' : 'bad'}">${money(outcome.amount)}</td></tr>
</tbody></table>

${breakdown('Spending by category', report.spendingByCategory, 'No expenses in this period.')}
${breakdown('Income by source', report.incomeBySource, 'No income in this period.')}
${budgets ? `<h2>Budget</h2>${budgets}` : ''}

<h2>Transactions (${report.transactions.length})</h2>
${
  transactions
    ? `<table><thead><tr><th>Date</th><th>Category or source</th><th>Description</th><th class="n">Amount</th></tr></thead><tbody>${transactions}</tbody></table>`
    : '<p class="muted">Nothing recorded in this period.</p>'
}
</body></html>`;
}
