import { act } from 'react';

/** jsdom 中模拟从磁盘重新选择文件，不绕过选择器的校验和重置。 */
export async function chooseJsonFile(host: HTMLElement, content: string) {
  const input = host.querySelector<HTMLInputElement>('input[type="file"]')!;
  const file = Object.assign(new File([content], 'design.json'), { text: async () => content });
  Object.defineProperty(input, 'files', { configurable: true, value: [file] });
  await act(async () => {
    input.dispatchEvent(new Event('change', { bubbles: true }));
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
