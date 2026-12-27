// @vitest-environment jsdom
import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { sm2 } from 'sm-crypto';

const html = readFileSync('login.html', 'utf8');
const script = html.match(/<script>([\s\S]*?)<\/script>/)![1]!;
const fetchMock = vi.fn();
const policyResponse = {
  ok: true,
  json: async () => ({ code: 0, data: { minLength: 15, maxLength: 64, complexityEnabled: false } }),
};
const runtime = window as unknown as {
  captchaChallenge: Record<string, unknown> | null;
  captchaLoading: boolean;
  verifyCaptcha: (stopTime: number) => void;
  submitLogin: (ticket: string) => Promise<void>;
  changePassword: () => Promise<void>;
  resetPasswordByEmail: () => Promise<void>;
  passwordChangeTicket: string;
  getSafeRedirectUrl: () => string;
  showPasswordChange: (ticket: string) => void;
  submitRecoveryCodeRequest: (ticket: string) => void;
};

beforeEach(() => {
  vi.useFakeTimers();
  document.documentElement.innerHTML = html;
  // 只替代 jsdom 缺失的画布绘制，执行完整登录脚本和真实表单事件。
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({
    clearRect: vi.fn(),
    drawImage: vi.fn(),
  } as unknown as CanvasRenderingContext2D);
  fetchMock.mockReset();
  fetchMock.mockImplementation(async () => ({ json: async () => ({ code: 1 }) }));
  vi.stubGlobal('fetch', fetchMock);
  vi.stubGlobal('sm2', sm2);
  window.eval(script);
});

afterEach(() => {
  vi.clearAllTimers();
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  document.documentElement.innerHTML = '';
});

function element<ElementType extends HTMLElement>(id: string) {
  return document.getElementById(id) as ElementType;
}

function sliderPointer(width = 300) {
  const slider = element('captchaSlider');
  slider.setPointerCapture = vi.fn();
  vi.spyOn(slider, 'getBoundingClientRect').mockReturnValue(new DOMRect(10, 20, width, 46));
  return (type: string, clientX: number, clientY = 38, pointerId = 1, button = 0) => {
    slider.dispatchEvent(
      Object.assign(new MouseEvent(type, { clientX, clientY, button }), { pointerId }),
    );
  };
}

function prepareSlider(width = 300) {
  element('captchaModal').hidden = false;
  runtime.captchaChallenge = {
    identity: '',
    challengeId: 'test',
    templateImageWidth: 50,
    backgroundImageWidth: 300,
  };
  return sliderPointer(width);
}

function submittedTrack() {
  const request = fetchMock.mock.calls.find(([url]) => url.endsWith('/captcha/verify'));
  return JSON.parse(request![1].body).track as {
    left: number;
    startTime: number;
    stopTime: number;
    trackList: { type: string; x: number; y: number; t: number }[];
  };
}

it('窄屏滑轨使用原生文字，按下时隐藏提示，取消时复位', () => {
  const pointer = prepareSlider(240);
  const hint = element('captchaHint');
  const handle = element('captchaHandle');
  expect(element('captchaSlider')).not.toBeInstanceOf(HTMLCanvasElement);
  expect(hint.textContent).toBe('按住滑块，拖动完成拼图');
  expect(hint.hidden).toBe(false);
  pointer('pointerdown', 24);
  expect(hint.hidden).toBe(true);
  pointer('pointermove', 84);
  expect(handle.style.left).toBe('25%');
  pointer('pointercancel', 84);
  expect(handle.style.left).toBe('0%');
  expect(hint.hidden).toBe(false);
});

it('滑块从实际按下点计算位置和轨迹', () => {
  const pointer = prepareSlider();
  pointer('pointerdown', 24);
  pointer('pointermove', 99, 40);
  pointer('pointerup', 99, 40);
  expect(element('captchaHint').hidden).toBe(true);
  expect(element('captchaHandle').style.left).toBe('25%');
  expect(submittedTrack()).toMatchObject({
    left: 75,
    trackList: [
      { type: 'down', x: 0, y: 0 },
      { type: 'move', x: 75, y: 2 },
      { type: 'up', x: 75, y: 2 },
    ],
  });
});

it.each([1, 2])('鼠标非主键 button=%i 不会开始拖动或消耗拼图', (button) => {
  const pointer = prepareSlider();
  fetchMock.mockClear();
  pointer('pointerdown', 24, 38, 1, button);
  pointer('pointerup', 24, 38, 1, button);
  expect(fetchMock).not.toHaveBeenCalled();
  expect(element('captchaSlider').setPointerCapture).not.toHaveBeenCalled();
  pointer('pointerdown', 24);
  pointer('pointerup', 99);
  expect(submittedTrack().left).toBe(75);
});

it.each([
  [107, 103.75, 104],
  [20, -5, 0],
  [240, 270, 250],
])('缩放时按松开位置 %i 计算实际轨迹和滑块边界内的最终位置', (clientX, offset, left) => {
  const pointer = prepareSlider(240);
  pointer('pointerdown', 24);
  pointer('pointermove', 88);
  vi.advanceTimersByTime(120);
  pointer('pointerup', clientX);
  const track = submittedTrack();
  expect(track.left).toBe(left);
  expect(track.trackList.at(-1)).toEqual({ type: 'up', x: offset, y: 0, t: 120 });
  expect(track.stopTime - track.startTime).toBe(120);
});

it('长轨迹多次等距抽样后仍保留首尾点和完整拖动时长', () => {
  const pointer = prepareSlider();
  pointer('pointerdown', 24);
  for (let index = 1; index <= 2042; index++) {
    vi.advanceTimersByTime(1);
    pointer('pointermove', 24 + Math.floor(index / 10));
  }
  vi.advanceTimersByTime(1);
  pointer('pointerup', 235);
  const track = submittedTrack();
  expect(track.trackList.length).toBeLessThanOrEqual(512);
  expect(track.trackList[0]).toEqual({ type: 'down', x: 0, y: 0, t: 0 });
  expect(track.trackList.slice(1, -1).map((point) => point.t)).toEqual(
    Array.from({ length: 255 }, (_, index) => (index + 1) * 8),
  );
  expect(track.trackList.at(-1)).toEqual({ type: 'up', x: 211, y: 0, t: 2043 });
  expect(track.stopTime - track.startTime).toBe(2043);
});

it.each(['pointercancel', 'lostpointercapture'])(
  '%s 不提交，原挑战可重新拖动且不受其他手指干扰',
  (cancelEvent) => {
    const pointer = prepareSlider();
    fetchMock.mockClear();
    pointer('pointerdown', 24);
    pointer('pointermove', 50);
    pointer(cancelEvent, 55);
    pointer('pointerup', 60);
    expect(fetchMock).not.toHaveBeenCalled();
    pointer('pointerdown', 30);
    pointer('pointerdown', 14, 38, 2);
    pointer('pointermove', 140, 38, 2);
    pointer('pointercancel', 150, 38, 2);
    pointer('pointerup', 160, 38, 2);
    expect(fetchMock).not.toHaveBeenCalled();
    pointer('pointermove', 90);
    pointer('pointerup', 105);
    expect(submittedTrack()).toMatchObject({
      left: 75,
      trackList: [
        { type: 'down', x: 0 },
        { type: 'move', x: 60 },
        { type: 'up', x: 75 },
      ],
    });
  },
);

function openLoginCaptcha() {
  element<HTMLInputElement>('username').value = 'test-user';
  element<HTMLInputElement>('password').value = 'test-only-value';
  element('loginForm').dispatchEvent(new Event('submit', { cancelable: true }));
}

function mockCaptchaImages() {
  vi.spyOn(HTMLImageElement.prototype, 'src', 'set').mockImplementation(function (
    this: HTMLImageElement,
  ) {
    this.dispatchEvent(new Event('load'));
  });
}

it.each(['发送前', '等待响应时'])('校验请求%s账号变化时放弃旧拼图和票据', async (stage) => {
  mockCaptchaImages();
  const pointer = sliderPointer();
  fetchMock.mockClear();
  fetchMock.mockResolvedValueOnce({
    json: async () => ({
      code: 0,
      data: { challengeId: 'sample', backgroundImageWidth: 600, templateImageWidth: 110 },
    }),
  });
  fetchMock.mockResolvedValueOnce({
    json: async () => ({ code: 0, data: { captchaTicket: 'old-ticket' } }),
  });
  openLoginCaptcha();
  await vi.advanceTimersByTimeAsync(0);
  const username = element<HTMLInputElement>('username');
  pointer('pointerdown', 25);
  vi.advanceTimersByTime(100);
  if (stage === '发送前') username.value = 'Test-User';
  pointer('pointerup', 110);
  if (stage === '等待响应时') username.value = 'another';
  await vi.advanceTimersByTimeAsync(2000);
  expect(fetchMock.mock.calls.map(([url]) => url.split('/').pop())).toEqual(
    stage === '发送前' ? ['challenge'] : ['challenge', 'verify'],
  );
  expect(element('captchaModal').hidden).toBe(true);
  expect(document.querySelector('main')!.hasAttribute('inert')).toBe(false);
  expect(element<HTMLButtonElement>('loginBtn').disabled).toBe(false);
  expect(element('errorMsgText').textContent).toBe('账号或邮箱已变化，请重新验证');
});

it.each([
  ['login', '/sys/base/login', 'test-user'],
  ['recovery', '/sys/base/login/password/email/code', 'recovery@example.org'],
  ['registration', '/sys/base/registration/code', 'registration@example.org'],
] as const)('%s 加载拼图并将验证票据交给对应业务', async (purpose, endpoint, identity) => {
  const pointer = sliderPointer();
  mockCaptchaImages();
  fetchMock.mockClear();
  let finishAction!: () => void;
  const actionResponse = new Promise((resolve) => {
    finishAction = () => resolve({ code: 1, msg: '测试响应' });
  });
  fetchMock.mockImplementation(async (url: string) => ({
    ok: true,
    json: async () => {
      if (url.endsWith('/challenge')) {
        return {
          code: 0,
          data: {
            challengeId: 'sample',
            backgroundImage: 'bg',
            templateImage: 'piece',
            backgroundImageWidth: 600,
            backgroundImageHeight: 360,
            templateImageWidth: 110,
            templateImageHeight: 360,
          },
        };
      }
      if (url.endsWith('/verify')) return { code: 0, data: { captchaTicket: 'test-ticket' } };
      if (url.endsWith('/publicKey')) return { code: 0, data: sm2.generateKeyPairHex().publicKey };
      if (url.endsWith(endpoint)) return actionResponse;
      return { code: 1 };
    },
  }));
  if (purpose === 'login') {
    openLoginCaptcha();
  } else if (purpose === 'registration') {
    element('openRegistrationBtn').click();
    element<HTMLInputElement>('registrationEmail').value = identity;
    element('sendRegistrationCodeBtn').click();
  } else {
    element('forgotPasswordBtn').click();
    element<HTMLInputElement>('recoveryEmail').value = identity;
    element('emailRecoveryForm').dispatchEvent(new Event('submit', { cancelable: true }));
  }
  await vi.advanceTimersByTimeAsync(0);
  expect(element('captchaStatus').textContent).toBe('');
  expect(element('captchaHint').hidden).toBe(false);
  expect(element('captchaRefreshBtn').hidden).toBe(false);
  expect(document.querySelector('main')!.hasAttribute('inert')).toBe(true);
  // 邮箱更改大小写后仍指向同一登录标识。
  if (purpose === 'recovery')
    element<HTMLInputElement>('recoveryEmail').value = identity.toUpperCase();
  pointer('pointerdown', 25);
  vi.advanceTimersByTime(160);
  pointer('pointermove', 75);
  vi.advanceTimersByTime(110);
  pointer('pointerup', 100);
  expect(element('captchaStatus').textContent).toBe('正在校验...');
  expect(element('captchaRefreshBtn').hidden).toBe(true);
  await vi.advanceTimersByTimeAsync(0);
  expect(element('captchaModal').hidden).toBe(true);
  expect(document.querySelector('main')!.hasAttribute('inert')).toBe(false);
  expect(JSON.parse(fetchMock.mock.calls[0]![1].body)).toEqual({ username: identity });
  expect(JSON.parse(fetchMock.mock.calls[1]![1].body)).toMatchObject({
    username: identity,
    challengeId: 'sample',
    track: {
      backgroundImageWidth: 300,
      backgroundImageHeight: 180,
      templateImageWidth: 55,
      templateImageHeight: 180,
      top: 0,
      left: 75,
      trackList: [
        { type: 'down', x: 0, y: 0, t: 0 },
        { type: 'move', x: 50, y: 0, t: 160 },
        { type: 'up', x: 75, y: 0, t: 270 },
      ],
    },
  });
  expect(fetchMock.mock.lastCall?.[0]).toMatch(new RegExp(endpoint + '$'));
  expect(JSON.parse(fetchMock.mock.lastCall![1].body)).toMatchObject({
    [purpose === 'login' ? 'username' : 'email']:
      purpose === 'recovery' ? identity.toUpperCase() : identity,
    captchaTicket: 'test-ticket',
  });

  // 弹窗已经关闭，票据对应的业务请求仍在处理中，不能切到另一张表单。
  const navigation = {
    login: ['forgotPasswordBtn', 'openRegistrationBtn'],
    recovery: ['backFromRecoveryBtn', 'backFromResetBtn', 'resetPasswordByEmailBtn'],
    registration: ['cancelRegistrationBtn', 'registerBtn'],
  }[purpose];
  element(navigation[0]!).click();
  expect(element('loginForm').hidden).toBe(purpose !== 'login');
  expect(element('registrationForm').hidden).toBe(purpose !== 'registration');
  expect(element('emailRecoveryForm').hidden).toBe(purpose !== 'recovery');
  for (const id of navigation) expect(element<HTMLButtonElement>(id).disabled).toBe(true);
  finishAction();
  await vi.advanceTimersByTimeAsync(0);
  for (const id of navigation) expect(element<HTMLButtonElement>(id).disabled).toBe(false);
  expect(element('errorMsgText').textContent).toBe('测试响应');
});

it.each(['challenge', 'verify'])('关闭后重开不响应旧的 %s 请求', async (stage) => {
  fetchMock.mockClear();
  let finishOld!: (response: unknown) => void;
  let finishCurrent!: (response: unknown) => void;
  fetchMock
    .mockReturnValueOnce(
      new Promise((resolve) => {
        finishOld = resolve;
      }),
    )
    .mockReturnValueOnce(
      new Promise((resolve) => {
        finishCurrent = resolve;
      }),
    );
  if (stage === 'challenge') {
    openLoginCaptcha();
  } else {
    const pointer = prepareSlider();
    pointer('pointerdown', 24);
    pointer('pointerup', 98);
  }
  element('captchaCloseBtn').click();
  expect(document.querySelector('main')!.hasAttribute('inert')).toBe(false);
  openLoginCaptcha();
  // 旧的获取请求可能已被计数，需等待它返回。旧校验请求不影响获取新图。
  expect(fetchMock).toHaveBeenCalledTimes(stage === 'challenge' ? 1 : 2);
  finishOld({
    json: async () =>
      stage === 'challenge'
        ? { code: 100429, msg: '旧请求限流' }
        : { code: 0, data: { captchaTicket: 'old-ticket' } },
  });
  await vi.advanceTimersByTimeAsync(0);
  expect(element('captchaModal').hidden).toBe(false);
  expect(runtime.captchaLoading).toBe(true);
  expect(element('captchaStatus').textContent).toBe('正在加载验证...');
  expect(element('captchaRefreshBtn').hidden).toBe(true);
  expect(fetchMock).toHaveBeenCalledTimes(2);
  finishCurrent({ json: async () => ({ code: 1, msg: '当前请求失败' }) });
  await vi.advanceTimersByTimeAsync(0);
  expect(element('captchaStatus').textContent).toBe('当前请求失败');
  expect(element('captchaRefreshBtn').hidden).toBe(false);
  expect(runtime.captchaLoading).toBe(false);
});

it.each(['close', 'refresh'])('校验失败后 %s 不再触发旧挑战的延迟刷新', async (action) => {
  const pointer = prepareSlider();
  fetchMock.mockClear();
  fetchMock.mockResolvedValue({ json: async () => ({ code: 100400, msg: '拼图不匹配' }) });
  pointer('pointerdown', 24);
  pointer('pointerup', 98);
  await vi.advanceTimersByTimeAsync(0);
  pointer('pointerdown', 24);
  pointer('pointerup', 120);
  expect(fetchMock).toHaveBeenCalledTimes(1);
  if (action === 'close') {
    element('captchaCloseBtn').click();
    openLoginCaptcha();
  } else {
    element('captchaRefreshBtn').click();
  }
  await vi.advanceTimersByTimeAsync(1500);
  expect(fetchMock).toHaveBeenCalledTimes(2);
});

it.each(['返回前', '返回后'])(
  '在首张图响应%s重开也要遵守间隔，不能展示已关闭的拼图',
  async (stage) => {
    mockCaptchaImages();
    fetchMock.mockClear();
    let finishFirst!: () => void;
    fetchMock.mockReturnValueOnce(
      new Promise((resolve) => {
        finishFirst = () =>
          resolve({
            json: async () => ({
              code: 0,
              data: { challengeId: 'closed', minIntervalMillis: 5000 },
            }),
          });
      }),
    );
    fetchMock.mockResolvedValueOnce({
      json: async () => ({
        code: 0,
        data: {
          challengeId: 'current',
          backgroundImageWidth: 600,
          templateImageWidth: 110,
          minIntervalMillis: 5000,
        },
      }),
    });
    openLoginCaptcha();
    element('captchaCloseBtn').click();
    if (stage === '返回前') openLoginCaptcha();
    finishFirst();
    await vi.advanceTimersByTimeAsync(100);
    if (stage === '返回后') openLoginCaptcha();
    await vi.advanceTimersByTimeAsync(4899);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(runtime.captchaChallenge).toBeNull();
    await vi.advanceTimersByTimeAsync(1);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(runtime.captchaChallenge?.challengeId).toBe('current');
  },
);

function preparePasswordForms() {
  element<HTMLInputElement>('username').value = 'test-user';
  for (const id of [
    'password',
    'newPassword',
    'confirmPassword',
    'recoveryNewPassword',
    'recoveryConfirmPassword',
  ]) {
    element<HTMLInputElement>(id).value = 'a test-only long password';
  }
  element<HTMLInputElement>('recoveryCode').value = '123456';
  runtime.passwordChangeTicket = 'test-ticket';
}

it.each(['submitLogin', 'changePassword', 'resetPasswordByEmail'] as const)(
  '%s 使用部署公钥加密，并在下次提交时读取轮换后的公钥',
  async (entry) => {
    preparePasswordForms();
    for (const keyPair of [sm2.generateKeyPairHex(), sm2.generateKeyPairHex()]) {
      fetchMock.mockClear();
      fetchMock.mockImplementation(async (url: string) => ({
        ok: true,
        json: async () =>
          url.endsWith('/password/publicKey')
            ? { code: 0, data: keyPair.publicKey }
            : url.endsWith('/password/policy')
              ? await policyResponse.json()
              : { code: 1, msg: '测试响应' },
      }));
      runtime.passwordChangeTicket = 'test-ticket';
      await runtime[entry]('test-ticket');
      await vi.advanceTimersByTimeAsync(0);
      const request = fetchMock.mock.calls.find(([, options]) => options?.method === 'POST');
      expect(request).toBeDefined();
      const payload = JSON.parse(request![1].body);
      expect(sm2.doDecrypt(payload.password ?? payload.newPassword, keyPair.privateKey, 1)).toBe(
        'a test-only long password',
      );
      expect(fetchMock.mock.calls[0]?.[1]).toEqual({ cache: 'no-store' });
    }
  },
);

it.each(['submitLogin', 'changePassword', 'resetPasswordByEmail'] as const)(
  '%s 在公钥缺失、无效或网络失败时停止提交并恢复按钮',
  async (entry) => {
    preparePasswordForms();
    for (const response of [
      { ok: false },
      { ok: true, json: async () => ({ code: 0, data: null }) },
      { ok: true, json: async () => ({ code: 0, data: '04' + '00'.repeat(64) }) },
      null,
    ]) {
      fetchMock.mockClear();
      fetchMock.mockImplementation(async (url: string) => {
        if (url.endsWith('/password/policy')) return policyResponse;
        if (!response) throw new Error('test-only network failure');
        return response;
      });
      await runtime[entry]('test-ticket');
      await vi.advanceTimersByTimeAsync(0);
      const keyRequests = fetchMock.mock.calls.filter(([url]) =>
        url.endsWith('/password/publicKey'),
      );
      expect(keyRequests).toHaveLength(1);
      expect(fetchMock.mock.calls.some(([, options]) => options?.method === 'POST')).toBe(false);
      expect(element('errorMsgText').textContent).toBe('获取密码加密公钥失败，请稍后重试');
      for (const id of ['loginBtn', 'changePasswordBtn', 'resetPasswordByEmailBtn']) {
        expect(element<HTMLButtonElement>(id).disabled).toBe(false);
      }
    }
  },
);

it.each(['changePassword', 'resetPasswordByEmail'] as const)(
  '%s 在策略慢请求期间立即阻止重复提交',
  async (entry) => {
    preparePasswordForms();
    fetchMock.mockClear();
    let resolvePolicy!: (response: typeof policyResponse) => void;
    const keyPair = sm2.generateKeyPairHex();
    fetchMock.mockImplementation(async (url: string) => {
      if (url.endsWith('/password/policy'))
        return new Promise<typeof policyResponse>((resolve) => {
          resolvePolicy = resolve;
        });
      return {
        ok: true,
        json: async () =>
          url.endsWith('/password/publicKey')
            ? { code: 0, data: keyPair.publicKey }
            : { code: 1, msg: '测试响应' },
      };
    });
    const firstSubmit = runtime[entry]();
    const buttonId = entry === 'changePassword' ? 'changePasswordBtn' : 'resetPasswordByEmailBtn';
    expect(element<HTMLButtonElement>(buttonId).disabled).toBe(true);
    if (entry === 'resetPasswordByEmail') {
      element('resendRecoveryCodeBtn').click();
      expect(element<HTMLButtonElement>('resendRecoveryCodeBtn').disabled).toBe(true);
      expect(element<HTMLButtonElement>('backFromResetBtn').disabled).toBe(true);
    }
    const secondSubmit = runtime[entry]();
    expect(fetchMock.mock.calls.filter(([url]) => url.endsWith('/password/policy'))).toHaveLength(
      1,
    );
    resolvePolicy(policyResponse);
    await Promise.all([firstSubmit, secondSubmit]);
    await vi.advanceTimersByTimeAsync(0);
    expect(
      fetchMock.mock.calls.filter(([, options]) => options?.method === 'POST').map(([url]) => url),
    ).toEqual([
      expect.stringContaining(
        entry === 'changePassword' ? '/login/change-password' : '/password/email/reset',
      ),
    ]);
    expect(element<HTMLButtonElement>(buttonId).disabled).toBe(false);
    if (entry === 'resetPasswordByEmail') {
      expect(element<HTMLButtonElement>('resendRecoveryCodeBtn').disabled).toBe(false);
      expect(element<HTMLButtonElement>('backFromResetBtn').disabled).toBe(false);
    }
  },
);

it.each(['changePassword', 'resetPasswordByEmail'] as const)(
  '%s 策略加载失败或本地校验失败后恢复按钮且不提交密码',
  async (entry) => {
    preparePasswordForms();
    const buttonId = entry === 'changePassword' ? 'changePasswordBtn' : 'resetPasswordByEmailBtn';
    for (const response of [
      { ok: false, json: async () => ({}) },
      {
        ok: true,
        json: async () => ({
          code: 0,
          data: { minLength: 64, maxLength: 64, complexityEnabled: true },
        }),
      },
    ]) {
      fetchMock.mockClear();
      fetchMock.mockResolvedValue(response);
      await runtime[entry]();
      expect(element<HTMLButtonElement>(buttonId).disabled).toBe(false);
      expect(fetchMock.mock.calls.some(([, options]) => options?.method === 'POST')).toBe(false);
    }
  },
);

it.each(['challenge', 'verify'] as const)('%s 限流显示在登录表单且停止自动刷新', async (stage) => {
  const message = '当前账号和网络登录失败次数过多';
  fetchMock.mockResolvedValue({ json: async () => ({ code: 100429, msg: message }) });
  element<HTMLInputElement>('username').value = 'test-user';
  element<HTMLInputElement>('password').value = 'test-only-value';
  if (stage === 'challenge') {
    element('loginForm').dispatchEvent(new Event('submit', { cancelable: true }));
  } else {
    element('captchaModal').hidden = false;
    element<HTMLButtonElement>('loginBtn').disabled = true;
    runtime.captchaChallenge = {
      identity: 'test-user',
      challengeId: 'test',
      templateImageWidth: 50,
      backgroundImageWidth: 300,
    };
    runtime.verifyCaptcha(100);
  }
  await vi.advanceTimersByTimeAsync(0);
  expect(element('captchaModal').hidden).toBe(true);
  expect(element('errorMsg').classList.contains('is-visible')).toBe(true);
  expect(element('errorMsgText').textContent).toBe(message);
  expect(document.querySelector('main')!.hasAttribute('inert')).toBe(false);
  expect(element<HTMLButtonElement>('loginBtn').disabled).toBe(false);
  expect(runtime.captchaLoading).toBe(false);
  const requests = fetchMock.mock.calls.length;
  await vi.advanceTimersByTimeAsync(2000);
  expect(fetchMock).toHaveBeenCalledTimes(requests);
});

it('获取超时会释放等待并允许手动刷新', async () => {
  fetchMock.mockClear();
  fetchMock.mockImplementationOnce(
    (_url, { signal }) =>
      new Promise((_resolve, reject) => {
        signal.addEventListener('abort', () => reject(new Error('aborted')));
      }),
  );
  openLoginCaptcha();
  await vi.advanceTimersByTimeAsync(30000);
  expect(runtime.captchaLoading).toBe(false);
  expect(element('captchaStatus').textContent).toBe('获取滑块验证超时，请刷新重试');
  expect(element('captchaRefreshBtn').hidden).toBe(false);
  element('captchaRefreshBtn').click();
  await vi.advanceTimersByTimeAsync(0);
  expect(fetchMock).toHaveBeenCalledTimes(2);
});

it.each(['校验失败', '手动刷新', '关闭后重开'])('%s 时遵守当前挑战的获取间隔', async (action) => {
  mockCaptchaImages();
  const pointer = sliderPointer();
  fetchMock.mockClear();
  fetchMock.mockImplementation(async (url: string) => ({
    json: async () =>
      url.endsWith('/challenge')
        ? {
            code: 0,
            data: {
              challengeId: 'sample',
              backgroundImageWidth: 600,
              templateImageWidth: 110,
              minIntervalMillis: 5000,
            },
          }
        : { code: 100400, msg: '拼图不匹配' },
  }));
  const challenges = () => fetchMock.mock.calls.filter(([url]) => url.endsWith('/challenge'));
  openLoginCaptcha();
  await vi.advanceTimersByTimeAsync(500);
  if (action === '校验失败') {
    pointer('pointerdown', 24);
    pointer('pointerup', 98);
  } else {
    element('captchaRefreshBtn').click();
    if (action === '关闭后重开') {
      element('captchaCloseBtn').click();
      openLoginCaptcha();
    }
  }
  await vi.advanceTimersByTimeAsync(4499);
  expect(challenges()).toHaveLength(1);
  await vi.advanceTimersByTimeAsync(1);
  expect(challenges()).toHaveLength(2);
  expect(element('captchaModal').hidden).toBe(false);
  expect(runtime.captchaLoading).toBe(false);
});

it('拼图校验失败继续在滑块内提示并刷新挑战', async () => {
  fetchMock.mockResolvedValue({ json: async () => ({ code: 100400, msg: '拼图不匹配' }) });
  element('captchaModal').hidden = false;
  runtime.captchaChallenge = {
    identity: '',
    challengeId: 'test',
    templateImageWidth: 50,
    backgroundImageWidth: 300,
  };
  runtime.verifyCaptcha(100);
  await vi.advanceTimersByTimeAsync(0);
  expect(element('captchaModal').hidden).toBe(false);
  expect(element('captchaStatus').textContent).toBe('拼图不匹配');
  expect(element('captchaRefreshBtn').hidden).toBe(false);
  expect(element('errorMsg').classList.contains('is-visible')).toBe(false);
  const requests = fetchMock.mock.calls.length;
  await vi.advanceTimersByTimeAsync(1000);
  expect(fetchMock).toHaveBeenCalledTimes(requests + 1);
  expect(fetchMock.mock.lastCall?.[0]).toContain('/captcha/challenge');
});

it('退出找回流程清空旧邮箱、验证码和新密码，原策略读取失败不覆盖登录页提示', async () => {
  await vi.advanceTimersByTimeAsync(0);
  const input = (id: string) => element<HTMLInputElement>(id);
  fetchMock.mockResolvedValueOnce({ json: async () => ({ code: 0 }) });
  let rejectPolicy!: (error: Error) => void;
  fetchMock.mockReturnValueOnce(
    new Promise((_resolve, reject) => {
      rejectPolicy = reject;
    }),
  );
  element('forgotPasswordBtn').click();
  input('recoveryEmail').value = 'first@example.org';
  runtime.submitRecoveryCodeRequest('ticket');
  await vi.advanceTimersByTimeAsync(0);
  expect(element('emailResetForm').hidden).toBe(false);
  const ids = ['recoveryEmail', 'recoveryCode', 'recoveryNewPassword', 'recoveryConfirmPassword'];
  for (const field of ids.slice(1)) input(field).value = 'previous';
  element('backFromResetBtn').click();
  rejectPolicy(new Error('过期的策略错误'));
  await vi.advanceTimersByTimeAsync(0);
  expect(ids.map((field) => input(field).value)).toEqual(['', '', '', '']);
  expect(element('recoveryEmailHint').textContent).toBe('');
  expect(element('errorMsgText').textContent).toBe('');
});

it('退出首次改密后忽略迟到的策略错误', async () => {
  fetchMock.mockRejectedValueOnce(new Error('过期的策略错误'));
  runtime.showPasswordChange('ticket');
  element('backToLoginBtn').click();
  await vi.advanceTimersByTimeAsync(0);
  expect(element('errorMsgText').textContent).toBe('');
});

it('登录后保留原应用入口和锚点，不重复进入登录页或切换站点', () => {
  const current = location.href;
  const destination = (target: string) => {
    history.replaceState(null, '', '/login.html?redirect=' + encodeURIComponent(target));
    return runtime.getSafeRedirectUrl();
  };
  try {
    const entry = '/index.html?app=base&entry=app#list';
    expect(destination(entry)).toBe(location.origin + entry);
    expect(destination(location.origin + entry)).toBe(location.origin + entry);
    expect(destination('/login.html')).toBe('');
    expect(destination('https://example.org/')).toBe('');
  } finally {
    history.replaceState(null, '', current);
  }
});
