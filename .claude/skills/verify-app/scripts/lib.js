// features.js와 break.js가 함께 쓰는 도구. 확인용 서버(stack.sh)만 부른다.
const https = require('https');
const http = require('http');
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');
const os = require('os');
const { execFile, execSync } = require('child_process');

const WORK = process.env.VERIFY_WORK || path.join(process.env.TMPDIR || '/tmp', 'terselog-verify');
const SHOTS = path.join(WORK, 'shots');
fs.mkdirSync(SHOTS, { recursive: true });
const BLOG = 'https://blog.terselog.localhost:19443';
const API_HOST = 'api.terselog.localhost';
const ADMIN = { email: 'check-admin@example.com', password: 'Check-admin-1' };
const PW = 'Check-user-1';
const RUN = Date.now().toString(36).slice(-5);

const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const must = (ok, msg) => { if (!ok) throw new Error(msg); };

// 이름 해석과 인증서 검사를 이 요청에서만 바꾼다(/etc/hosts와 시스템 인증서를 건드리지 않는다)
const lookup = (_h, o, cb) => (o.all ? cb(null, [{ address: '127.0.0.1', family: 4 }]) : cb(null, '127.0.0.1', 4));
const agent = new https.Agent({ keepAlive: true, maxSockets: 100, rejectUnauthorized: false, lookup });

// 보낸 그대로의 요청. 연결 실패는 status 0으로 돌려준다
function raw(method, url, { headers = {}, body, chunked, timeout = 60000 } = {}) {
  return new Promise((resolve) => {
    const t = Date.now();
    // DELETE 본문은 길이를 직접 적지 않으면 Node가 빠뜨린다
    const h = body === undefined || chunked ? headers : { 'Content-Length': Buffer.byteLength(body), ...headers };
    const req = https.request({ host: API_HOST, port: 18443, method, path: url, headers: h, agent, timeout }, (res) => {
      const parts = [];
      res.on('data', (d) => parts.push(d));
      res.on('error', () => resolve({ s: 0, ms: Date.now() - t, err: '응답 끊김' }));
      res.on('end', () => {
        const buf = Buffer.concat(parts);
        let j = null;
        try { j = JSON.parse(buf.toString()); } catch { /* JSON이 아닌 응답 */ }
        resolve({ s: res.statusCode, h: res.headers, buf, j, code: j?.code, ms: Date.now() - t });
      });
    });
    req.on('timeout', () => req.destroy(new Error('시간 초과')));
    req.on('error', (e) => resolve({ s: 0, ms: Date.now() - t, err: e.code || e.message }));
    if (chunked) for (const c of chunked) req.write(c);
    else if (body !== undefined) req.write(body);
    req.end();
  });
}
const call = (method, url, token, data, headers = {}) =>
  raw(method, '/api/v1' + url, {
    headers: { ...(data === undefined ? {} : { 'Content-Type': 'application/json' }), ...(token ? { Authorization: 'Bearer ' + token } : {}), ...headers },
    body: data === undefined ? undefined : typeof data === 'string' ? data : JSON.stringify(data),
  });
// 준비 단계용: 실패하면 바로 멈추고 data만 돌려준다
async function ok(...args) {
  const r = await call(...args);
  must(r.s >= 200 && r.s < 300, `준비 요청 실패 ${args[0]} ${args[1]} → ${r.s} ${r.code || r.err || ''}`);
  return r.j.data;
}
function upload(token, name, type, buf) {
  const b = 'verify' + Date.now();
  const body = Buffer.concat([Buffer.from(`--${b}\r\nContent-Disposition: form-data; name="file"; filename="${name}"\r\nContent-Type: ${type}\r\n\r\n`), buf, Buffer.from(`\r\n--${b}--\r\n`)]);
  return raw('POST', '/api/v1/images', { headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'multipart/form-data; boundary=' + b, 'Content-Length': body.length }, body });
}
const cookieOf = (r) => (r.h['set-cookie'] || []).map((c) => c.split(';')[0]).join('; ');

const local = (p) => new Promise((resolve, reject) => {
  http.get('http://127.0.0.1:18025' + p, (r) => { let s = ''; r.on('data', (d) => (s += d)); r.on('end', () => resolve(JSON.parse(s))); }).on('error', reject);
});
// nth번째(0부터) 메일의 링크
async function mailLink(to, nth = 0) {
  for (let i = 0; i < 60; i++) {
    const r = await local('/api/v1/search?query=' + encodeURIComponent('to:' + to));
    if (r.messages.length > nth) return (await local('/api/v1/message/' + r.messages[0].ID)).Text.match(/http\S+token=\S+/)[0];
    await wait(250);
  }
  throw new Error('메일이 오지 않음');
}
const login = async (email, password = PW) => call('POST', '/auth/login', null, { email, password });
// 가입 → 메일 인증 → 로그인까지 마친 회원
async function makeUser(prefix, { verify = true } = {}) {
  const nickname = `${prefix}${RUN}`;
  const email = `${prefix}-${RUN}@example.com`;
  const id = await ok('POST', '/users', null, { email, nickname, password: PW });
  if (!verify) return { id, nickname, email };
  await ok('POST', '/auth/email-verification/confirm', null, { token: (await mailLink(email)).split('token=')[1] });
  return { id, nickname, email, token: (await login(email)).j.data.accessToken };
}

const crc = (b) => { let c = ~0 >>> 0; for (const v of b) { c ^= v; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; } return ~c >>> 0; };
const chunk = (n, d) => { const l = Buffer.alloc(4); l.writeUInt32BE(d.length); const x = Buffer.concat([Buffer.from(n), d]); const c = Buffer.alloc(4); c.writeUInt32BE(crc(x)); return Buffer.concat([l, x, c]); };
// 실제로 열리는 단색 PNG. claim을 주면 크기만 그렇게 적은(내용은 작은) PNG
function png(w, h, claim = [w, h]) {
  const i = Buffer.alloc(13); i.writeUInt32BE(claim[0]); i.writeUInt32BE(claim[1], 4); i[8] = 8; i[9] = 2;
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', i), chunk('IDAT', zlib.deflateSync(Buffer.alloc((w * 3 + 1) * h))), chunk('IEND', Buffer.alloc(0))]);
}

const stack = (args, env = {}) => new Promise((resolve, reject) => {
  execFile(path.join(__dirname, 'stack.sh'), ['dc', ...args], { env: { ...process.env, ...env }, maxBuffer: 1e8 }, (e, out, err) => (e ? reject(new Error((err || out).slice(-300))) : resolve(out)));
});

// 결과 모으기. 실패해도 다음 항목으로 넘어간다
const results = [];
async function step(name, fn, page) {
  const t = Date.now();
  try {
    const note = await fn();
    results.push({ name, ok: true });
    console.log(`통과  ${name}${note ? ' — ' + note : ''} (${Date.now() - t}ms)`);
  } catch (e) {
    const msg = e.message.replace(/\u001b\[\d+m/g, '').split('\n').slice(0, 3).join(' | ');
    results.push({ name, ok: false, msg });
    console.log(`실패  ${name} — ${msg}`);
    if (page) await page.screenshot({ path: path.join(SHOTS, `실패-${name.replace(/[^\w가-힣]+/g, '_').slice(0, 40)}.png`) }).catch(() => {});
  }
}
function finish(file) {
  const bad = results.filter((r) => !r.ok);
  fs.writeFileSync(path.join(WORK, file), JSON.stringify(results, null, 1));
  console.log(`\n합계 ${results.length}개: 통과 ${results.length - bad.length}, 실패 ${bad.length}`);
  bad.forEach((r) => console.log(`  - ${r.name}: ${r.msg}`));
  process.exit(bad.length ? 1 : 0);
}

const hasFront = () => fs.existsSync(path.join(WORK, 'dist', 'index.html'));
function loadPlaywright() {
  const tries = ['playwright', path.join(WORK, 'node_modules', 'playwright')];
  try { tries.push(path.join(execSync('npm root -g', { stdio: ['ignore', 'pipe', 'ignore'] }).toString().trim(), 'playwright')); } catch { /* npm 없음 */ }
  for (const t of tries) try { return require(t); } catch { /* 다음 위치 */ }
  return null;
}
const problems = { js: [], http5xx: [] };
async function browser() {
  const pw = loadPlaywright();
  must(pw, 'Playwright가 없음(SKILL.md "준비" 참고)');
  const b = await pw.chromium.launch({ args: ['--host-resolver-rules=MAP *.terselog.localhost 127.0.0.1'] });
  const page = async (opts = {}) => {
    const c = await b.newContext({ ignoreHTTPSErrors: true, locale: 'ko-KR', viewport: { width: 1100, height: 800 }, ...opts });
    c.setDefaultTimeout(10000);
    const p = await c.newPage();
    p.accept = true; p.asked = [];
    p.on('pageerror', (e) => problems.js.push(e.message));
    p.on('response', (r) => { if (r.status() >= 500) problems.http5xx.push(`${r.status()} ${new URL(r.url()).pathname}`); });
    p.on('dialog', (d) => { p.asked.push(d.message()); return p.accept ? d.accept() : d.dismiss(); });
    return p;
  };
  return { page, close: () => b.close() };
}
const btn = (p, name) => p.getByRole('button', { name, exact: true });
const see = (p, text, o) => p.getByText(text).first().waitFor(o);
async function uiLogin(p, email, password = PW) {
  await p.goto(BLOG + '/login');
  await p.fill('#login-email', email);
  await p.fill('#login-password', password);
  await p.locator('form button[type=submit]').click();
  await p.getByRole('button', { name: /^알림/ }).waitFor();   // 로그인해야 보인다
}
// 휴대폰: 메뉴 맨 아래의 사용자
async function phoneAccount(p) {
  await btn(p, '메뉴').click();
  await p.getByRole('dialog').getByRole('button', { name: '내 메뉴' }).click();
}

module.exports = { WORK, SHOTS, BLOG, ADMIN, PW, RUN, wait, must, raw, call, ok, upload, cookieOf, mailLink, login, makeUser, png, stack, step, finish, hasFront, browser, problems, btn, see, uiLogin, phoneAccount, cpus: os.cpus().length };
