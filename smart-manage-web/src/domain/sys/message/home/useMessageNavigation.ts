import { useMenuNavigation } from '@/pages/workbench/useMenuNavigation';

const targets = {
  email_record: 'sys/message/email-record',
  inbox_broadcast: 'sys/message/inbox-broadcast',
};

export function useMessageNavigation() {
  const navigate = useMenuNavigation('message');
  return (number: keyof typeof targets) => navigate(number, targets[number]);
}
