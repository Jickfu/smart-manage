import type { PageComponentProps } from '@/domain/common/page/types';
import OfficeList from '../travel/OfficeList';

export default function ExpenseListPage(props: PageComponentProps) {
  return <OfficeList {...props} kind="expense" />;
}
