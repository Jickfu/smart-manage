import { describe, expect, it } from 'vitest';
import { resolveSensitiveContactUpdate } from './sensitiveContact';

describe('resolveSensitiveContactUpdate', () => {
  it('omits masked values when the operator neither sees nor replaces the original', () => {
    expect(
      resolveSensitiveContactUpdate('138****1234', {
        isAddNew: false,
        canReadSensitive: false,
        changed: false,
      }),
    ).toBeUndefined();
  });

  it('明文未主动修改时也不提交', () => {
    expect(
      resolveSensitiveContactUpdate('alice@example.com', {
        isAddNew: false,
        canReadSensitive: true,
        changed: false,
      }),
    ).toBeUndefined();
  });

  it('仅开启重新填写但没有提供新值时仍保留原值', () => {
    expect(
      resolveSensitiveContactUpdate('', {
        isAddNew: false,
        canReadSensitive: false,
        changed: true,
      }),
    ).toBeUndefined();
  });

  it('submits an explicitly re-entered value', () => {
    expect(
      resolveSensitiveContactUpdate(' 13812341234 ', {
        isAddNew: false,
        canReadSensitive: false,
        changed: true,
      }),
    ).toBe('13812341234');
  });
});
