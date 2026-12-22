import { router } from 'expo-router';
import { ReactNode, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, ScrollView, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { ThemedText } from '@/components/themed-text';
import { ThemedView } from '@/components/themed-view';
import { BackButton } from '@/components/ui/back-button';
import { Button, Chip } from '@/components/ui/primitives';
import { Brand, MaxContentWidth, Radius, Spacing, Status } from '@/constants/theme';
import { ApiRequestError } from '@/features/auth/lib/api-client';
import { formatDate, formatLongDate, formatMoney } from '@/features/finances/components/finance-ui';
import { fetchPeriods, type FinancialPeriod } from '@/features/finances/lib/finances-api';
import { outcomeOf } from '@/features/reports/lib/report-html';
import { fetchReport, type FinancialReport, type ReportSlice } from '@/features/reports/lib/reports-api';
import { shareReport } from '@/features/reports/lib/share-report';
import { useTheme } from '@/hooks/use-theme';
import type { Session } from '@/types/api';
import { describeError } from '@/utils/errors';

/** Rows drawn before "Show all": a year of transactions would make the screen slow to open. */
const FIRST_TRANSACTIONS = 30;

/**
 * US55: everything the user did in one financial period, on screen and as a PDF to share.
 *
 * The periods are the user's own, newest first, and the screen opens on the current one.
 */
export function ReportScreen({
  session,
  onAuthError,
}: {
  session: Session;
  onAuthError: (message: string) => void;
}) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();

  const [periods, setPeriods] = useState<FinancialPeriod[]>([]);
  const [periodId, setPeriodId] = useState<string | null>(null);
  const [report, setReport] = useState<FinancialReport | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [showAll, setShowAll] = useState(false);
  const [sharing, setSharing] = useState(false);

  // Kept in a ref so a new callback from the route does not reload the report.
  const authError = useRef(onAuthError);
  useEffect(() => {
    authError.current = onAuthError;
  }, [onAuthError]);

  const fail = (e: unknown) => {
    if (e instanceof ApiRequestError && e.status === 401) {
      authError.current('Your session has expired. Please sign in again.');
      return;
    }
    setError(describeError(e));
  };

  useEffect(() => {
    let cancelled = false;
    fetchPeriods(session, { size: 100 })
      .then((page) => {
        if (cancelled) return;
        setPeriods(page.data);
        setPeriodId((current) => current ?? page.data[0]?.id ?? null);
      })
      .catch((e) => {
        if (!cancelled) fail(e);
      });
    return () => {
      cancelled = true;
    };
  }, [session, attempt]);

  useEffect(() => {
    if (!periodId) return;
    // A slow answer for a period the user has already left must not replace the one they chose.
    let cancelled = false;
    fetchReport(session, periodId)
      .then((next) => {
        if (!cancelled) setReport(next);
      })
      .catch((e) => {
        if (!cancelled) fail(e);
      });
    return () => {
      cancelled = true;
    };
  }, [session, periodId, attempt]);

  const choose = (id: string) => {
    if (id === periodId) return;
    setPeriodId(id);
    setReport(null);
    setError(null);
    setShowAll(false);
  };

  const retry = () => {
    setError(null);
    setAttempt((current) => current + 1);
  };

  const share = async () => {
    if (!report) return;
    setSharing(true);
    setError(null);
    try {
      await shareReport(report, session.userName);
    } catch (e) {
      setError(describeError(e));
    } finally {
      setSharing(false);
    }
  };

  const outcome = report ? outcomeOf(report) : null;
  const transactions = report
    ? showAll
      ? report.transactions
      : report.transactions.slice(0, FIRST_TRANSACTIONS)
    : [];

  return (
    <View style={[styles.screen, { backgroundColor: theme.background, paddingTop: insets.top }]}>
      <View style={styles.header}>
        <BackButton onPress={() => (router.canGoBack() ? router.back() : router.replace('/'))} />
        <ThemedText type="title">Financial report</ThemedText>
      </View>

      <ScrollView
        contentContainerStyle={[styles.page, { paddingBottom: insets.bottom + Spacing.five }]}>
        {periods.length > 0 ? (
          <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={styles.periods}>
            {periods.map((period) => (
              <Chip
                key={period.id}
                label={
                  period.status === 'CURRENT'
                    ? 'This period'
                    : `${formatDate(period.startDate)} – ${formatDate(period.endDate)}`
                }
                selected={period.id === periodId}
                onPress={() => choose(period.id)}
              />
            ))}
          </ScrollView>
        ) : null}

        {error ? (
          <View style={styles.errorBox}>
            <ThemedText style={{ color: Status.danger }}>{error}</ThemedText>
            {!report ? <Button label="Try again" secondary onPress={retry} /> : null}
          </View>
        ) : null}
        {!report && !error ? <ActivityIndicator style={styles.loader} /> : null}

        {report && outcome ? (
          <>
            <ThemedText type="small" themeColor="textSecondary">
              {formatLongDate(report.period.startDate)} – {formatLongDate(report.period.endDate)}
            </ThemedText>

            <Section title="Summary">
              <Line label={`Income (${report.summary.incomeCount})`} value={formatMoney(report.summary.totalIncome)} />
              <Line
                label={`Expenses (${report.summary.expenseCount})`}
                value={formatMoney(report.summary.totalExpenses)}
              />
              {report.summary.carriedDebt.amount > 0 ? (
                <Line label="Debt from the previous period" value={formatMoney(report.summary.carriedDebt)} />
              ) : null}
              <Line
                label={outcome.label}
                value={formatMoney(outcome.amount)}
                strong
                colour={outcome.good ? Brand.green : Status.danger}
              />
            </Section>

            <Button
              primary
              label={sharing ? 'Preparing the PDF…' : 'Share as PDF'}
              onPress={share}
              disabled={sharing}
            />

            <Section title="Spending by category">
              <Slices slices={report.spendingByCategory} empty="No expenses in this period." />
            </Section>

            <Section title="Income by source">
              <Slices slices={report.incomeBySource} empty="No income in this period." />
            </Section>

            {/* Left out, not shown as zero, when there was no budget. */}
            {report.budgets.map((budget) => (
              <Section key={budget.id} title={budget.name ? `Budget: ${budget.name}` : 'Budget'}>
                <ThemedText type="small" themeColor="textMuted">
                  {formatLongDate(budget.startDate)} – {formatLongDate(budget.endDate)}
                </ThemedText>
                <Line label="Planned" value={formatMoney(budget.planned)} />
                <Line label="Spent" value={formatMoney(budget.spent)} />
                <Balance amount={budget.balance.amount} currency={report.currency} strong />
                {budget.categories.map((line) => (
                  <View key={line.categoryId} style={[styles.budgetLine, { borderColor: theme.border }]}>
                    <Line label={line.name} value={`${formatMoney(line.spent)} of ${formatMoney(line.planned)}`} />
                    <Balance amount={line.balance.amount} currency={report.currency} />
                  </View>
                ))}
              </Section>
            ))}

            <Section title={`Transactions (${report.transactions.length})`}>
              {report.transactions.length === 0 ? (
                <ThemedText type="small" themeColor="textSecondary">
                  Nothing recorded in this period.
                </ThemedText>
              ) : null}
              {transactions.map((row) => (
                <View key={row.id} style={[styles.transaction, { borderColor: theme.border }]}>
                  <View style={styles.copy}>
                    <ThemedText type="small">{row.description?.trim() || row.label}</ThemedText>
                    <ThemedText type="caption" themeColor="textMuted">
                      {formatDate(row.date)} · {row.label}
                    </ThemedText>
                  </View>
                  <ThemedText
                    type="smallBold"
                    style={row.type === 'INCOME' ? { color: Brand.green } : undefined}>
                    {row.type === 'INCOME' ? '+' : '−'}
                    {formatMoney(row.amount)}
                  </ThemedText>
                </View>
              ))}
              {transactions.length < report.transactions.length ? (
                <Button
                  label={`Show all ${report.transactions.length}`}
                  secondary
                  onCard
                  onPress={() => setShowAll(true)}
                />
              ) : null}
            </Section>
          </>
        ) : null}
      </ScrollView>
    </View>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <ThemedView type="backgroundElement" style={styles.card}>
      <ThemedText type="smallBold">{title}</ThemedText>
      {children}
    </ThemedView>
  );
}

function Line({
  label,
  value,
  strong,
  colour,
}: {
  label: string;
  value: string;
  strong?: boolean;
  colour?: string;
}) {
  return (
    <View style={styles.line}>
      <ThemedText type={strong ? 'smallBold' : 'small'} style={styles.copy}>
        {label}
      </ThemedText>
      <ThemedText type={strong ? 'smallBold' : 'small'} style={[styles.value, colour ? { color: colour } : null]}>
        {value}
      </ThemedText>
    </View>
  );
}

/** What is left, or by how much the plan was exceeded: said in words, not only in red. */
function Balance({ amount, currency, strong }: { amount: number; currency: string; strong?: boolean }) {
  return (
    <Line
      label={amount < 0 ? 'Over by' : 'Left'}
      value={formatMoney({ amount: Math.abs(amount), currency })}
      strong={strong}
      colour={amount < 0 ? Status.danger : Brand.green}
    />
  );
}

function Slices({ slices, empty }: { slices: ReportSlice[]; empty: string }) {
  if (slices.length === 0) {
    return (
      <ThemedText type="small" themeColor="textSecondary">
        {empty}
      </ThemedText>
    );
  }
  return slices.map((slice) => (
    <Line key={slice.id} label={`${slice.name} · ${slice.share.toFixed(1)}%`} value={formatMoney(slice.total)} />
  ));
}

const styles = StyleSheet.create({
  screen: { flex: 1 },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: Spacing.three,
    paddingHorizontal: Spacing.four,
    paddingVertical: Spacing.two,
  },
  page: {
    width: '100%',
    maxWidth: MaxContentWidth,
    alignSelf: 'center',
    gap: Spacing.three,
    paddingHorizontal: Spacing.four,
    paddingTop: Spacing.two,
  },
  periods: { gap: Spacing.two },
  errorBox: { gap: Spacing.two },
  loader: { paddingVertical: Spacing.five },
  card: { borderRadius: Radius.card, padding: Spacing.three, gap: Spacing.two },
  line: { flexDirection: 'row', justifyContent: 'space-between', gap: Spacing.three },
  copy: { flex: 1 },
  value: { flexShrink: 1, textAlign: 'right' },
  budgetLine: { borderTopWidth: 1, paddingTop: Spacing.two, gap: Spacing.half },
  transaction: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: Spacing.three,
    borderTopWidth: 1,
    paddingTop: Spacing.two,
  },
});
