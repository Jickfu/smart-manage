/// <reference types="node" />

import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';

describe('login CSP', () => {
  it('declares the anti-framing policy in the deployment header rather than HTML meta', () => {
    const indexHtml = readFileSync('index.html', 'utf8');
    const loginHtml = readFileSync('login.html', 'utf8');
    const nginxExample = readFileSync('../deploy/nginx/smart-manage.conf.example', 'utf8');

    // CSP 规范要求忽略 meta 中的 frame-ancestors；这里只验证仓库模板契约，实际响应仍需部署验收。
    expect(indexHtml).not.toContain('frame-ancestors');
    expect(loginHtml).not.toContain('frame-ancestors');
    expect(nginxExample).toMatch(
      /add_header Content-Security-Policy "frame-ancestors 'none'" always;/,
    );
    expect(nginxExample).toMatch(/add_header X-Frame-Options "DENY" always;/);
    expect(nginxExample).toMatch(/root \/opt\/smart-manage\/dist;/);
    expect(nginxExample).toMatch(/location \/ \{\s+try_files \$uri \$uri\/ \/index\.html;/);
  });

  it('静态资源缺失返回 404，只有哈希资源使用长期缓存', () => {
    const nginxExample = readFileSync('../deploy/nginx/smart-manage.conf.example', 'utf8');
    const assets = nginxExample.match(/location \/assets\/\s*\{([^}]+)\}/)?.[1];
    expect(assets).toContain('try_files $uri =404;');
    expect(assets).toContain('expires 1y;');

    // 用示例中的实际匹配式核对固定文件和应用路由，防止回退的 HTML 被浏览器当成脚本。
    const fixed = nginxExample.match(/location ~ (\S+)\s*\{([^}]+)\}/);
    if (!fixed?.[1]) throw new Error('未配置固定文件的缓存规则');
    expect(fixed[2]).toContain('try_files $uri =404;');
    expect(fixed[2]).toContain('expires -1;');
    const pattern = new RegExp(fixed[1]);
    for (const path of ['/index.html', '/login.html', '/js/sm2.js', '/css/login.css']) {
      expect(path).toMatch(pattern);
    }
    for (const path of ['/apps/base', '/assets/shared/main.js', '/smart-manage-api/login']) {
      expect(path).not.toMatch(pattern);
    }
  });

  it('only authorizes the current inline login script by hash', () => {
    const html = readFileSync('login.html', 'utf8');
    const inlineScript = html.match(/<script>([\s\S]*?)<\/script>/)?.[1];

    expect(inlineScript).toBeDefined();
    // HTML 解析会将 CRLF 规范化为 LF，哈希计算必须与浏览器和 Linux 构建环境保持一致。
    const normalizedInlineScript = inlineScript!.replace(/\r\n?/g, '\n');
    const scriptHash = createHash('sha256').update(normalizedInlineScript).digest('base64');
    expect(html).toContain(`script-src 'self' 'sha256-${scriptHash}'`);
    expect(html).not.toContain("script-src 'self' 'unsafe-inline'");
  });
});

describe('login form visibility', () => {
  it('登录页样式地址随内容变化，防止更新后滑块沿用旧版样式', () => {
    const html = readFileSync('login.html', 'utf8');
    const css = readFileSync('public/css/login.css', 'utf8').replace(/\r\n?/g, '\n');
    const version = createHash('sha256').update(css).digest('hex').slice(0, 12);
    expect(html).toContain(`href="/css/login.css?v=${version}"`);
  });

  it('keeps the password change form hidden until it is requested', () => {
    const html = readFileSync('login.html', 'utf8');
    const css = readFileSync('public/css/login.css', 'utf8');

    expect(html).toMatch(/<form id="passwordChangeForm"[^>]*\shidden>/);
    expect(css).toMatch(/\.sm-form\[hidden\]\s*\{\s*display:\s*none;/);
  });

  it('opens slider verification as a hidden modal instead of rendering the retired text captcha', () => {
    const html = readFileSync('login.html', 'utf8');
    const css = readFileSync('public/css/login.css', 'utf8');

    expect(html).toMatch(/<div\s+id="captchaModal"[^>]*\shidden\s*>/);
    expect(html).toContain('/sys/base/captcha/challenge');
    expect(html).toContain('/sys/base/captcha/verify');
    expect(html).not.toContain('id="captchaImg"');
    expect(css).toMatch(/\.sm-captcha-modal\[hidden\]\s*\{\s*display:\s*none;/);
  });

  it('keeps email recovery in the login panel and reserves the unsupported phone entry', () => {
    const html = readFileSync('login.html', 'utf8');

    expect(html).toMatch(/<form id="emailRecoveryForm"[^>]*\shidden>/);
    expect(html).toMatch(/<form id="emailResetForm"[^>]*\shidden>/);
    expect(html).toContain('通过手机找回');
    expect(html).toContain('暂不支持通过手机找回密码');
    expect(html).toContain('/sys/base/login/password/email/code');
    expect(html).toContain('/sys/base/login/password/email/reset');
    expect(html).not.toContain('虚拟管理员');
  });
});
