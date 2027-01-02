import type { PrintTemplate } from './api';

export const logoLimit = 32 * 1024;
export const logoHint = '仅支持静态 PNG，最大 32 KiB，512 × 256 像素';

// 只构造 PNG 数据地址。导入时先读尺寸，不把文件中的字符串当作图片地址交给浏览器。
export function logoUrl(value: string): string {
  if (typeof value !== 'string' || value.length > Math.ceil(logoLimit / 3) * 4)
    throw new Error(logoHint);
  const text = atob(value);
  if (
    text.length < 45 ||
    text.length > logoLimit ||
    btoa(text) !== value ||
    !text.startsWith('\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR')
  )
    throw new Error(logoHint);
  const view = new DataView(Uint8Array.from(text, (char) => char.charCodeAt(0)).buffer);
  const width = view.getUint32(16),
    height = view.getUint32(20);
  if (!width || width > 512 || !height || height > 256) throw new Error(logoHint);
  let offset = 8;
  while (offset + 12 <= text.length) {
    const type = text.slice(offset + 4, offset + 8);
    if (type === 'acTL') throw new Error(logoHint);
    offset += view.getUint32(offset) + 12;
    if (type === 'IEND' && offset === text.length) return 'data:image/png;base64,' + value;
  }
  throw new Error(logoHint);
}

export async function readLogo(file: File) {
  if (file.size > logoLimit) throw new Error(logoHint);
  const png = btoa(String.fromCharCode(...new Uint8Array(await file.arrayBuffer())));
  const image = new Image();
  image.src = logoUrl(png);
  await image.decode();
  return png;
}

export function verifyGraphics(model: PrintTemplate) {
  if (model.logoPng != null) logoUrl(model.logoPng);
  for (const field of [model.barcodeField, model.qrField]) {
    if (
      field != null &&
      (model.purpose !== 'BILL' || (field !== '$number' && !model.head.includes(field)))
    )
      throw new Error('请检查条码或二维码来源');
  }
}
