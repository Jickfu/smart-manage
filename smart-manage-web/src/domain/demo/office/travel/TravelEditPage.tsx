import type { PageComponentProps } from '@/domain/common/page/types';
import OfficeEdit from '../travel/OfficeEdit';

export default function TravelEditPage(props: PageComponentProps) {
  return <OfficeEdit {...props} kind="travel" />;
}
