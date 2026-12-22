import { router } from 'expo-router';
import { useEffect } from 'react';
import { Alert } from 'react-native';

import { useCurrentSession, useSession } from '@/providers';
import { ReportScreen } from '@/screens/report/report-screen';

/** The financial report (US55), opened from the Dashboard and pushed over the tabs. */
export default function ReportRoute() {
  const session = useCurrentSession();
  const { signOut } = useSession();

  useEffect(() => {
    if (!session) router.replace('/auth/sign-in');
  }, [session]);

  if (!session) return null;

  return (
    <ReportScreen
      session={session}
      onAuthError={(message) => {
        Alert.alert('Session ended', message);
        signOut();
        router.replace('/auth/sign-in');
      }}
    />
  );
}
