import { defineAccessResource } from '@/domain/common/page/access/access';

export function reportAccess(reportKey: string) {
  return defineAccessResource(reportKey.replaceAll('.', ':'), {
    query: 'query',
    print: 'print',
    export: 'export',
  });
}
