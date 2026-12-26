import type { PageComponentProps } from '@/domain/common/page/types';
import OfficeEdit from '../travel/OfficeEdit';

export default function ExpenseEditPage(props: PageComponentProps) {
  return <OfficeEdit {...props} kind="expense" />;
}
