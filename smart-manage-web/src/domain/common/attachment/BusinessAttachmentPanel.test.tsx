// @vitest-environment jsdom
import { act, StrictMode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { BusinessAttachmentPanel } from './BusinessAttachmentPanel';

const mocks = vi.hoisted(() => ({
  preview: vi.fn(),
  fromError: vi.fn(),
  updateRemark: vi.fn(),
  upload: vi.fn(),
  warning: vi.fn(),
}));
vi.mock('./api', () => ({ businessAttachmentApi: mocks }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));

const attachments = ['first', 'second'].map((id) => ({
  id,
  originalName: id + '.pdf',
  businessAttachmentId: id,
  mimeType: 'application/pdf',
}));
let container: HTMLDivElement;
let root: Root;
let resolveFirst: (blob: Blob) => void;
let rejectFirst: (error: Error) => void;
const second = new Blob(['second']);
const create = vi.fn(() => 'blob:second');
const revoke = vi.fn();

beforeEach(async () => {
  vi.clearAllMocks();
  installJsdomBrowserStubs();
  vi.stubGlobal(
    'URL',
    class extends URL {
      static createObjectURL = create;
      static revokeObjectURL = revoke;
    },
  );
  mocks.preview.mockImplementation((id: string) =>
    id === 'first'
      ? new Promise<Blob>((resolve, reject) => {
          resolveFirst = resolve;
          rejectFirst = reject;
        })
      : Promise.resolve(second),
  );
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () =>
    root.render(
      <StrictMode>
        <BusinessAttachmentPanel
          resourceType="test"
          attachments={attachments}
          editable={false}
          onUploadingChange={vi.fn()}
          onChange={vi.fn()}
        />
      </StrictMode>,
    ),
  );
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function preview(index: number) {
  const buttons = [...container.querySelectorAll('button')].filter(
    (button) => button.textContent?.replace(/\s/g, '') === '预览',
  );
  await act(async () => buttons[index]!.click());
}

it.each(['倒序成功', '旧请求失败', '关闭后返回'])('%s 不影响最新附件预览', async (scenario) => {
  await preview(0);
  await preview(1);
  expect(document.querySelector('iframe')?.title).toBe('second.pdf');
  if (scenario === '关闭后返回')
    await act(async () => document.querySelector<HTMLButtonElement>('.ant-modal-close')!.click());
  await act(async () => {
    if (scenario === '旧请求失败') rejectFirst(new Error('旧请求失败'));
    else resolveFirst(new Blob(['first']));
  });
  expect(create).toHaveBeenCalledExactlyOnceWith(second);
  expect(mocks.fromError).not.toHaveBeenCalled();
  if (scenario === '关闭后返回') expect(revoke).toHaveBeenCalledExactlyOnceWith('blob:second');
  else {
    expect(document.querySelector('iframe')?.title).toBe('second.pdf');
    expect(revoke).not.toHaveBeenCalled();
  }
});

it('快照保留附件只能从编辑中的草稿移除，保留原备注和文件', async () => {
  const onChange = vi.fn();
  await act(async () =>
    root.render(
      <BusinessAttachmentPanel
        resourceType="test"
        attachments={attachments}
        editable
        retainedAttachmentIds={['first']}
        onUploadingChange={vi.fn()}
        onChange={onChange}
      />,
    ),
  );
  const detach = [...container.querySelectorAll('button')].find(
    (button) => button.textContent === '从本单移除',
  );
  expect(detach).toBeDefined();
  await act(async () => detach!.click());
  expect(onChange).toHaveBeenCalledExactlyOnceWith([attachments[1]], 'detach');
});

it('批量选取时已保存和上传中的文件共同占用件数，不发送超额上传', async () => {
  const onChange = vi.fn();
  const uploading = vi.fn();
  const added = { ...attachments[1]!, isTemp: true, uploadSessionId: 'session' };
  mocks.upload.mockResolvedValue(added);
  await act(async () =>
    root.render(
      <BusinessAttachmentPanel
        resourceType="test"
        attachments={[attachments[0]!]}
        editable
        options={{ maxCount: 2 }}
        onUploadingChange={uploading}
        onChange={onChange}
      />,
    ),
  );
  const input = container.querySelector<HTMLInputElement>('input[type=file]')!;
  Object.defineProperty(input, 'files', {
    value: [new File(['2'], 'second.pdf'), new File(['3'], 'third.pdf')],
  });
  await act(async () => {
    input.dispatchEvent(new Event('change', { bubbles: true }));
  });
  expect(mocks.upload).toHaveBeenCalledOnce();
  expect(mocks.warning).toHaveBeenCalledWith('最多允许上传2件附件');
  expect(onChange).toHaveBeenCalledExactlyOnceWith([attachments[0], added], 'upload');
  expect(uploading.mock.calls).toEqual([[true], [false]]);
});

it('卸载后迟到的响应不创建对象 URL', async () => {
  await preview(0);
  await act(async () => root.render(null));
  await act(async () => resolveFirst(new Blob(['first'])));
  expect(create).not.toHaveBeenCalled();
});

it('当前失败提示错误，成功预览的对象 URL 在卸载时释放一次', async () => {
  await preview(0);
  const error = new Error('当前请求失败');
  await act(async () => rejectFirst(error));
  expect(mocks.fromError).toHaveBeenCalledWith(error, '附件预览失败');
  await preview(1);
  await act(async () => root.render(null));
  expect(revoke).toHaveBeenCalledExactlyOnceWith('blob:second');
});

it('备注保存期间冻结输入，迟到的临时附件响应不能覆盖已经转正的关联', async () => {
  const onChange = vi.fn();
  const initial = { ...attachments[0]!, isTemp: true, uploadSessionId: 'temporary' };
  let finish!: () => void;
  mocks.updateRemark.mockImplementation(
    () =>
      new Promise((resolve) => {
        finish = () => resolve({ ...initial, remark: '已更新' });
      }),
  );
  const renderPanel = (isTemp: boolean) =>
    act(async () =>
      root.render(
        <BusinessAttachmentPanel
          resourceType="test"
          attachments={isTemp ? [initial] : [attachments[0]!]}
          editable
          onUploadingChange={vi.fn()}
          onChange={onChange}
        />,
      ),
    );
  await renderPanel(true);
  await act(async () =>
    container.querySelector<HTMLButtonElement>('.sm-business-attachment-remark-trigger')!.click(),
  );
  const input = document.querySelector<HTMLTextAreaElement>(
    '.sm-business-attachment-remark-editor textarea',
  )!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value')!.set!.call(
      input,
      '已更新',
    );
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () =>
    document
      .querySelector<HTMLButtonElement>('.sm-business-attachment-remark-actions .ant-btn-primary')!
      .click(),
  );
  expect(mocks.updateRemark).toHaveBeenCalledWith('first', 'first', '已更新', 'temporary');
  expect(input.disabled).toBe(true);
  await renderPanel(false);
  await act(async () => finish());
  expect(onChange).toHaveBeenCalledWith([{ ...attachments[0], remark: '已更新' }], 'metadata');
});
