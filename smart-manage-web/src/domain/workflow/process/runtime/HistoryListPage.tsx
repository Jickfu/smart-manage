import type { PageComponentProps } from '@/domain/common/page/types';
import InstanceListPage from './InstanceListPage';

export default function HistoryListPage(props: PageComponentProps) {
  return <InstanceListPage {...props} history />;
}
