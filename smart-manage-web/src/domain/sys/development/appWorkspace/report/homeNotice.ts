import { applicationHomes } from '@/domain/common/registry/applicationHomes.gen';

/** 专属首页随前端装配，跨环境交付的通用布局不会覆盖它。 */
export function homeNotice(application: string) {
  return applicationHomes.some((item) => item.appNumber === application.split('.')[1])
    ? '本应用已有专属首页，发布的编排仅在没有专属首页的环境中生效'
    : undefined;
}
