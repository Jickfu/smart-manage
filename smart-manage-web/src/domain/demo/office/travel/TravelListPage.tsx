import type { PageComponentProps } from '@/domain/common/page/types';
import OfficeList from '../travel/OfficeList';

export default function TravelListPage(props: PageComponentProps) {
  return <OfficeList {...props} kind="travel" />;
}
