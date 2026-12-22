import { cacheDirectory, deleteAsync, moveAsync } from 'expo-file-system/legacy';
import * as Print from 'expo-print';
import * as Sharing from 'expo-sharing';

import { reportFileName, reportHtml } from '@/features/reports/lib/report-html';
import type { FinancialReport } from '@/features/reports/lib/reports-api';

/**
 * Turns the report into a PDF on the phone and opens the share sheet (US55). The document is made
 * locally from data already on screen, so nothing is sent anywhere until the user picks an app.
 */
export async function shareReport(report: FinancialReport, userName: string): Promise<void> {
  if (!(await Sharing.isAvailableAsync())) {
    throw new Error('Sharing a file is not available on this device.');
  }

  const margin = 36;
  const { uri } = await Print.printToFileAsync({
    html: reportHtml(report, userName),
    // A4 in points. iOS takes its margins from here, Android from the page's own @page rule.
    width: 595,
    height: 842,
    margins: { top: margin, bottom: margin, left: margin, right: margin },
  });

  // The printer names the file with a random id; whoever receives it should see what it is.
  const named = `${cacheDirectory}${reportFileName(report)}`;
  await deleteAsync(named, { idempotent: true });
  await moveAsync({ from: uri, to: named });

  await Sharing.shareAsync(named, {
    mimeType: 'application/pdf',
    UTI: 'com.adobe.pdf',
    dialogTitle: 'Share your financial report',
  });
}
