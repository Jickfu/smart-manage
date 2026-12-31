/** 浏览器只记录未确认结果的请求号及模板版本。并行窗口按请求独立清理，不存放文件名、业务字段或授权信息。 */
export function pendingImport(prefix: string): string | undefined {
  try {
    return Object.keys(localStorage)
      .filter((key) => key.startsWith(prefix))
      .map((key) => key.slice(prefix.length))
      .find((id) => /^[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i.test(id));
  } catch {
    return undefined;
  }
}

export function trackImport(prefix: string, id: string, version = 1) {
  try {
    localStorage.setItem(prefix + id, String(version));
    return true;
  } catch {
    return false;
  }
}

export function importVersion(prefix: string, id: string) {
  try {
    const version = Number(localStorage.getItem(prefix + id));
    if (Number.isSafeInteger(version) && version > 0) return version;
  } catch {
    return undefined;
  }
}

export function forgetImport(prefix: string, id: string) {
  try {
    localStorage.removeItem(prefix + id);
  } catch {
    // 禁止存储时仍允许用户在当前页面核对和结束。
  }
}
