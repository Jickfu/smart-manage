import { defineAccessResource } from '@/domain/common/page/access/access';
export const travelAccess = defineAccessResource('demo:office:travel', {
  list: 'listPage',
  detail: 'detail',
  save: 'save',
  submit: 'submit',
});
