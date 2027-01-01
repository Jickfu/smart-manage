/** 设计单据和报表共用功能、权限与菜单的第三段编码。 */
export function validCode(code: string) {
  return (
    code.length <= 30 &&
    /^[a-z][a-z0-9]*(?:_[a-z0-9]+)*$/.test(code) &&
    !['home', 'edit', 'constructor', 'prototype'].includes(code)
  );
}

/** 基础设置允许包含连字符等普通编码，只有设计应用可使用报表与首页布局。 */
export function validDesignApplication(domain: string, application: string) {
  return [domain, application].every((part) => /^[a-z][a-z0-9_]{0,39}$/.test(part));
}

export function validPublishedKey(key: string) {
  const parts = key.split('.');
  return parts.length === 3 && validDesignApplication(parts[0]!, parts[1]!) && validCode(parts[2]!);
}
