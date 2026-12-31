import { getBillFormHandler, getBillListHandler } from '@/domain/common/registry/domainExtensions';

/** 部署情况按当前浏览器加载的处理器清单判断。服务端登记不能代替前端实现。 */
export function missingClientHandler(key: string, event: string) {
  return (
    (event.startsWith('form.') && !getBillFormHandler(key)) ||
    (event.startsWith('list.') && !getBillListHandler(key))
  );
}
