// 일부러 망가뜨려 본다: 이상한 입력 → 인증 공격 → 동시 요청 → 재배포·장애 → 횟수 제한.
// 기대는 "안 망가짐"이 아니라 "정한 대로 거절하고, 데이터가 맞고, 스스로 돌아옴"이다. 먼저: stack.sh build && stack.sh up
const { BLOG, SHOTS, ADMIN, PW, RUN, wait, must, raw, call, ok, upload, cookieOf, mailLink, login, makeUser, png, stack, step, finish, hasFront, browser, problems, btn, uiLogin } = require('./lib');
const crypto = require('crypto');

const no5xx = (rs) => { const bad = rs.filter((r) => r.s === 0 || r.s >= 500); must(!bad.length, `${bad.length}건 5xx·끊김: ${bad.slice(0, 5).map((r) => `${r.label || ''}→${r.s || r.err} ${r.code || ''}`).join(', ')}`); };
const tally = (rs) => Object.entries(rs.reduce((o, r) => ((o[r.s] = (o[r.s] || 0) + 1), o), {})).map(([k, v]) => `${k}×${v}`).join(' ');
const times = (n, f) => Promise.all(Array.from({ length: n }, (_, i) => f(i)));
const b64 = (o) => Buffer.from(typeof o === 'string' ? o : JSON.stringify(o)).toString('base64url');

(async () => {
  await stack(['up', '-d', '--wait'], { RELAX: '1' });   // 다시 돌릴 때도 완화된 제한에서 시작한다
  const admin = (await login(ADMIN.username, ADMIN.password)).j.data.accessToken;
  const board = await ok('POST', '/boards', admin, { name: '파괴' + RUN, description: 'x', writePermission: 'USER' });
  const users = await Promise.all(['ba', 'bb', 'bc', 'bd', 'be'].map((n) => makeUser(n)));
  const [a, b, victim, m1, m2] = users;
  const post = (u, title = '글', content = '본문') => ok('POST', `/boards/${board}/posts`, u.token, { title, content });
  const pid = await post(a, '기준글');

  console.log('\n# 1. 이상한 입력');
  await step('깨진 JSON·엉뚱한 타입: 모두 4xx', async () => {
    const bodies = ['', '{', 'null', '[]', '"x"', '123', '{"title":{}}', '{"title":["a"],"content":["b"]}', '{"title":null,"content":null}', '['.repeat(20000), '{"a":'.repeat(5000), '\u0000', '{"title":"a","content":"b"', '{"username":1e999}'];
    const urls = [['POST', '/auth/login'], ['POST', '/users'], ['POST', `/boards/${board}/posts`], ['PUT', '/posts/' + pid], ['POST', `/posts/${pid}/comments`], ['PATCH', `/users/${a.id}/password`], ['POST', '/auth/password-reset'], ['POST', '/auth/email-verification/confirm']];
    const rs = [];
    for (const [m, u] of urls) rs.push(...await Promise.all(bodies.map(async (x) => ({ label: `${m} ${u} ${x.slice(0, 20)}`, ...await call(m, u, a.token, x) }))));
    no5xx(rs);
    const passed = rs.filter((r) => r.s < 400);
    must(!passed.length, '통과함: ' + passed.map((r) => r.label).join(', '));
    return `${rs.length}건 ${tally(rs)}`;
  });
  await step('이상한 글자(널 문자, 짝 없는 이모지 조각, 방향 바꾸기, 매우 김)', async () => {
    const odd = ['a\u0000b', '\ud800', '\u202Eabc', '👨‍👩‍👧‍👦'.repeat(20), '가'.repeat(256), '\t\n ', '\u200b', "'; DROP TABLE tb_post; --", '${jndi:ldap://x}', '%s%n{{7*7}}'];
    const rs = [];
    for (const x of odd) {
      const l = JSON.stringify(x).slice(0, 16);
      rs.push({ label: '글 ' + l, ...await call('POST', `/boards/${board}/posts`, a.token, { title: x, content: x }) });
      rs.push({ label: '댓글 ' + l, ...await call('POST', `/posts/${pid}/comments`, a.token, { content: x }) });
      rs.push({ label: '닉네임 ' + l, ...await call('PUT', '/users/' + a.id, a.token, { nickname: x }) });
      rs.push({ label: '로그인 ' + l, ...await call('POST', '/auth/login', null, { username: x, password: x }) });
      rs.push({ label: '검색 ' + l, ...await call('GET', `/boards/${board}/posts?keyValue=${encodeURIComponent(x.replace(/\ud800/, '%'))}`) });
    }
    no5xx(rs);
    must((await call('GET', '/posts/' + pid)).s === 200, '기준 글이 사라짐');
    return tally(rs);
  });
  await step('이상한 주소·쪽 번호·쿼리', async () => {
    const q = ['page=-1', 'page=0', 'page=2147483647', 'page=2147483648', 'page=abc', 'size=0', 'size=-5', 'size=1000000', 'sortType=ZZ', 'searchType=ZZ&keyValue=a', 'keyValue=' + 'a'.repeat(101), 'keyValue=%25', 'keyValue=_', 'keyValue=%5C', 'keyValue=%00', 'keyValue=%FF%FE', 'keyValue=%zz', 'page=1&page=2'];
    const rs = await Promise.all(q.map(async (x) => ({ label: x.slice(0, 30), ...await call('GET', `/boards/${board}/posts?${x}`) })));
    for (const x of ['0', '-1', 'abc', '9223372036854775807', '99999999999999999999', '1%2F..%2F2', '1;a=b', '%00', '..%2f..%2factuator%2fenv']) rs.push({ label: '/posts/' + x, ...await call('GET', '/posts/' + x) });
    no5xx(rs);
    const big = await call('GET', `/boards/${board}/posts?size=1000000`);
    must(big.s >= 400 || big.j.data.size <= 1000, '한 번에 ' + big.j?.data?.size + '개까지 읽힘');
    const pct = await ok('GET', `/boards/${board}/posts?keyValue=%25%25%25`);
    must(pct.totalElements === 0, '%가 와일드카드로 동작함');
    return tally(rs);
  });
  await step('너무 큰 본문(길이 표시·쪼개 보내기), 잘못된 형식·메서드', async () => {
    const big = '{"title":"' + 'a'.repeat(1100000) + '"}'; const H = { 'Content-Type': 'application/json', Authorization: 'Bearer ' + a.token }; const u = `/api/v1/boards/${board}/posts`;
    const r = [await raw('POST', u, { headers: H, body: big }), await raw('POST', u, { headers: H, chunked: big.match(/.{1,200000}/g) }), await raw('POST', u, { headers: { ...H, 'Content-Type': 'application/xml' }, body: '<a/>' }), await raw('PATCH', `/api/v1/posts/${pid}`, { headers: H, body: '{}' }), await raw('GET', '/api/v1/boards', { headers: { 'X-Big': 'a'.repeat(30000) } })];
    must(r[0].s === 413 && r[1].s === 413, `큰 본문 ${r[0].s || r[0].err} ${r[1].s || r[1].err}`);
    must(r[2].s === 415 && r[3].s === 405, `형식 ${r[2].s} 메서드 ${r[3].s}`);
    must(r[4].s >= 400 && r[4].s < 500, `큰 헤더 ${r[4].s || r[4].err}`);
  });
  await step('이미지로 속이기: HTML·SVG·빈 파일·잘린 PNG·크기만 큰 PNG·경로 조작', async () => {
    const files = [['x.png', 'image/png', Buffer.from('<script>1</script>')], ['x.svg', 'image/svg+xml', Buffer.from('<svg onload="alert(1)"/>')], ['x.png', 'image/png', Buffer.alloc(0)], ['x.png', 'image/png', png(50, 50).subarray(0, 40)], ['x.png', 'image/png', png(10, 10, [30000, 30000])], ['x.png', 'image/png', png(10, 10, [0, 0])], ['big.png', 'image/png', Buffer.alloc(5.5 * 1024 * 1024)]];
    const rs = []; for (const [n, t, f] of files) rs.push({ label: `${n} ${f.length}B`, ...await upload(a.token, n, t, f) });
    no5xx(rs);
    must(rs.every((r) => r.s >= 400), '받아 버림: ' + rs.filter((r) => r.s < 400).map((r) => r.label));
    const up = await upload(a.token, '../../../etc/evil.png', 'image/png', png(5, 5));
    must(up.s === 201 && !/evil|\.\./.test(up.j.data.url), '파일 이름이 그대로 쓰임 ' + up.s);
    const name = up.j.data.url.split('/').pop();
    must((await call('DELETE', '/images/' + name, b.token)).s === 403, '남의 이미지를 지움');
    for (const x of ['/images/../../../etc/passwd', '/images/..%2f..%2f..%2fetc%2fpasswd', '/images/%2e%2e/%2e%2e/etc/passwd', '/images/']) { const r = await raw('GET', x); must(r.s >= 400 && r.s < 500, `${x} → ${r.s}`); }
    return tally(rs);
  });
  await step('요청에 권한을 끼워 넣어도 무시', async () => {
    const id = (await call('POST', '/users', null, { username: 'evil_' + RUN, password: PW, email: `evil-${RUN}@example.com`, nickname: '침입' + RUN, roles: ['ADMIN'], role: 'ADMIN', emailVerified: true, id: 1 })).j.data;
    await call('PUT', '/users/' + b.id, b.token, { nickname: b.nickname, roles: ['ADMIN'], role: 'ADMIN' });
    const l = (await ok('GET', '/users?size=100', admin)).content.filter((u) => [id, b.id].includes(u.id));
    must(l.length >= 1 && l.every((u) => !u.roles.includes('ADMIN')), '관리자가 됨');
    const e = l.find((u) => u.id === id); must(!e || !e.emailVerified, '메일 인증을 건너뜀');
  });

  console.log('\n# 2. 인증 공격');
  await step('위조·변조 토큰은 모두 401', async () => {
    const [h, p, s] = a.token.split('.'); const claims = JSON.parse(Buffer.from(p, 'base64url'));
    const sign = (hd, pl, key) => { const x = `${b64(hd)}.${b64(pl)}`; return `${x}.${crypto.createHmac('sha256', key).update(x).digest('base64url')}`; };
    const bad = [`${b64({ alg: 'none' })}.${p}.`, `${h}.${b64({ ...claims, roles: ['ROLE_ADMIN'] })}.${s}`, `${h}.${b64({ ...claims, userId: 1 })}.${s}`, sign({ alg: 'HS256' }, { ...claims, userId: 1 }, 'secret'), sign({ alg: 'HS256' }, claims, ''), `${h}.${p}`, 'x', '', 'null', 'a.b.c', '.'.repeat(5000)];
    const rs = await Promise.all(bad.map(async (t) => ({ label: t.slice(0, 20), ...await raw('GET', '/api/v1/users/me', { headers: { Authorization: 'Bearer ' + t } }) })));
    must(rs.every((r) => r.s === 401), tally(rs));
  });
  await step('남의 것·관리자 기능을 직접 부르면 거절', async () => {
    const cm = await ok('POST', `/posts/${pid}/comments`, a.token, { content: '내 댓글' });
    const list = [['PUT', '/posts/' + pid, b.token, { boardId: board, title: 'x', content: 'x' }, 403], ['DELETE', '/posts/' + pid, b.token, undefined, 403], ['PUT', `/posts/${pid}/comments/${cm}`, b.token, { content: 'x' }, 403], ['DELETE', `/posts/${pid}/comments/${cm}`, b.token, undefined, 403], ['GET', '/users', b.token, undefined, 403], ['GET', '/users/' + a.id, b.token, undefined, 403], ['PATCH', `/users/${b.id}/role`, b.token, { role: 'ADMIN' }, 403], ['PATCH', `/users/${a.id}/password`, b.token, { currentPassword: PW, newPassword: 'Hacked-pass-1' }, 403], ['DELETE', '/users/' + a.id, b.token, { currentPassword: PW }, 403], ['POST', '/boards', b.token, { name: 'x', description: 'x', writePermission: 'USER' }, 403], ['DELETE', '/boards/' + board, b.token, undefined, 403], ['POST', `/boards/${board}/posts`, null, { title: 'x', content: 'x' }, 401], ['POST', '/auth/logout-all', null, undefined, 401]];
    const bad = []; for (const [m, u, t, d, want] of list) { const r = await call(m, u, t, d); if (r.s !== want) bad.push(`${m} ${u} ${r.s}(기대 ${want})`); }
    must(!bad.length, bad.join(', '));
    return list.length + '가지';
  });
  await step('운영 정보가 밖에서 보이지 않음(Actuator, API 문서)', async () => {
    for (const u of ['/actuator', '/actuator/health', '/actuator/env', '/actuator/heapdump', '/v3/api-docs', '/swagger-ui.html', '/.env', '/h2-console']) { const r = await raw('GET', u); must(r.s >= 400 && r.s < 500, `${u} → ${r.s}`); }
  });
  await step('다른 사이트에서 부르기(CORS)·계정 존재 숨기기', async () => {
    const r = await raw('POST', '/api/v1/auth/refresh', { headers: { Origin: 'https://evil.example.com' } });
    must(r.s === 403 && !r.h['access-control-allow-origin'], '다른 사이트 허용 ' + r.s);
    const x = await login('no_such_user', 'Wrong-pass-1'); const y = await login(b.username, 'Wrong-pass-1');
    must(x.s === y.s && x.code === y.code && x.j.message === y.j.message, '로그인 응답으로 가입 여부가 드러남');
    const [r1, r2] = [await call('POST', '/auth/password-reset', null, { email: b.email }), await call('POST', '/auth/password-reset', null, { email: 'nobody@example.com' })];
    must(r1.s === r2.s && r1.code === r2.code, '재설정 응답으로 가입 여부가 드러남');
  });
  await step('같은 쿠키로 동시 갱신 10번: 세션이 안 끊기고, 훔친 옛 쿠키는 전부 끊음', async () => {
    const l = await login(victim.username); const old = cookieOf(l);
    const refresh = (ck) => raw('POST', '/api/v1/auth/refresh', { headers: { Cookie: ck } });
    const rs = await times(10, () => refresh(old)); no5xx(rs);
    const win = rs.filter((r) => r.s === 200); must(win.length === 10, `성공 ${win.length}번(재사용 유예 안이라 모두 새 쿠키를 받아야 함)`);
    let cur = cookieOf(win[0]); must(new Set(win.map(cookieOf)).size === 10, '같은 쿠키를 두 번 줌'); const again = await refresh(cur); must(again.s === 200, '새 쿠키가 안 통함 ' + again.code); cur = cookieOf(again);
    await wait(11000);   // 재사용 유예(app.jwt.refresh-reuse-grace=10s)를 넘긴다
    const theft = await refresh(old); must(theft.code === 'a015', '재사용을 못 잡음 ' + theft.code);
    must((await refresh(cur)).s === 401, '다른 세션이 살아 있음');
    must((await call('GET', '/users/me', again.j.data.accessToken)).s === 401, '옛 접근 토큰이 살아 있음');
  });

  await step('로그아웃한 직후 옛 쿠키로 갱신: 로그아웃한 세션이 살아나지 않음', async () => {
    const send = (path, ck) => raw('POST', '/api/v1/auth' + path, { headers: { Cookie: ck } });
    const old = cookieOf(await login(victim.username)); const r = await send('/refresh', old); must(r.s === 200, '갱신 실패 ' + r.code);
    must((await send('/logout', cookieOf(r))).s === 200, '로그아웃 실패');
    const x = await send('/refresh', old); must(x.s === 401 && x.code === 'a007', '로그아웃한 세션이 살아남 ' + x.s + ' ' + x.code);
  });

  console.log('\n# 3. 동시에 몰리기');
  await step('댓글 60개 동시 등록 + 절반 동시 삭제: 개수가 실제와 같음', async () => {
    const x = await post(a, '동시댓글'); const us = [a, b, m1, m2];
    const made = await times(60, (i) => call('POST', `/posts/${x}/comments`, us[i % 4].token, { content: 'c' + i })); no5xx(made);
    const okd = made.map((r, i) => [r, us[i % 4]]).filter(([r]) => r.s === 201);
    const del = await Promise.all(okd.filter((_, i) => i % 2).map(([r, u]) => call('DELETE', `/posts/${x}/comments/${r.j.data}`, u.token))); no5xx(del);
    const [p, l] = [await ok('GET', '/posts/' + x), await ok('GET', `/posts/${x}/comments?size=1`)];
    must(p.commentCnt === l.totalElements, `표시 ${p.commentCnt} 실제 ${l.totalElements}`);
    return `등록 ${tally(made)}, 삭제 ${tally(del)}, 남은 ${l.totalElements}`;
  });
  await step('같은 아이디로 동시 가입 10번: 1명만', async () => {
    const rs = await times(10, () => call('POST', '/users', null, { username: 'race_' + RUN, password: PW, email: `race-${RUN}@example.com`, nickname: '경주' + RUN })); no5xx(rs);
    must(rs.filter((r) => r.s === 201).length === 1, tally(rs)); return tally(rs);
  });
  await step('글을 지우는 동시에 댓글 달기: 멈추거나 남는 댓글 없음', async () => {
    for (let k = 0; k < 5; k++) { const x = await post(a, '삭제경주'); const rs = await Promise.all([...Array.from({ length: 8 }, () => call('POST', `/posts/${x}/comments`, b.token, { content: 'c' })), call('DELETE', '/posts/' + x, a.token)]); no5xx(rs); must((await call('GET', '/posts/' + x)).s === 404 || rs.at(-1).s === 409, '글이 남음 ' + rs.at(-1).s); must((await call('GET', `/posts/${x}/comments`)).s === 404 || rs.at(-1).s === 409, '댓글이 조회됨'); }
  });
  await step('같은 글 동시 수정 15번: 200·409만, 제목과 본문이 섞이지 않음', async () => {
    const rs = await times(15, (i) => call('PUT', '/posts/' + pid, a.token, { boardId: board, title: 't' + i, content: 't' + i })); no5xx(rs);
    must(rs.every((r) => [200, 409].includes(r.s)), tally(rs)); const p = await ok('GET', '/posts/' + pid); must(p.title === p.content, `섞임 ${p.title}/${p.content}`); return tally(rs);
  });
  await step('게시판을 지우는 동시에 글쓰기: 주인 없는 글 없음', async () => {
    for (let k = 0; k < 5; k++) { const x = await ok('POST', '/boards', admin, { name: `경주${k}${RUN}`, description: 'x', writePermission: 'USER' }); const rs = await Promise.all([call('DELETE', '/boards/' + x, admin), ...Array.from({ length: 4 }, () => call('POST', `/boards/${x}/posts`, a.token, { title: 'x', content: 'x' }))]); no5xx(rs); const made = rs.slice(1).filter((r) => r.s === 201); must(rs[0].s !== 200 || !made.length, '게시판은 지워졌는데 글이 등록됨'); }
  });
  await step('조회 300번 동시: 5xx 없음', async () => { const rs = await times(300, (i) => call('GET', i % 2 ? '/posts/' + pid : `/boards/${board}/posts`)); no5xx(rs); return `가장 늦은 응답 ${Math.max(...rs.map((r) => r.ms))}ms`; });
  await step('관리자 셋이 동시에 서로 권한 빼기: 최소 1명은 남음', async () => {
    for (const u of [m1, m2]) await ok('PATCH', `/users/${u.id}/role`, admin, { role: 'ADMIN' });
    const me = (await ok('GET', '/users/me', admin)).id;
    const rs = await Promise.all([call('PATCH', `/users/${m1.id}/role`, admin, { role: 'USER' }), call('PATCH', `/users/${m2.id}/role`, m1.token, { role: 'USER' }), call('PATCH', `/users/${me}/role`, m2.token, { role: 'USER' })]); no5xx(rs);
    const alive = []; for (const [n, w] of [[ADMIN.username, ADMIN.password], [m1.username, PW], [m2.username, PW]]) { const t = (await login(n, w)).j.data.accessToken; if ((await call('GET', '/users', t)).s === 200) alive.push(t); }
    must(alive.length >= 1, '관리자가 아무도 없음'); await call('PATCH', `/users/${me}/role`, alive[0], { role: 'ADMIN' }); return `${tally(rs)}, 남은 관리자 ${alive.length}명`;
  });
  await step('여기까지 서버 로그에 처리 못 한 예외가 없음', async () => { const n = (await stack(['logs', 'app'], { RELAX: '1' })).split('\n').filter((l) => / ERROR /.test(l)); must(!n.length, `${n.length}건: ${n.slice(0, 2).join(' ').slice(0, 300)}`); });

  console.log('\n# 4. 고장 내기');
  await step('메일 서버 꺼짐: 가입은 되고, 켠 뒤 다시 받기로 인증', async () => {
    await stack(['stop', 'mailpit']); const email = `nomail-${RUN}@example.com`; const r = await call('POST', '/users', null, { username: 'nomail_' + RUN, password: PW, email, nickname: '무메일' + RUN }); await wait(1000); await stack(['up', '-d', '--wait', 'mailpit']);
    must(r.s === 201 && r.ms < 5000, `가입 ${r.s} ${r.ms}ms`); must((await call('POST', '/auth/email-verification', null, { email })).s === 200, '다시 받기 실패');
    must((await call('POST', '/auth/email-verification/confirm', null, { token: (await mailLink(email)).split('token=')[1] })).s === 200, '인증 실패');
  });
  // 준비 단계의 완화된 제한(RELAX)을 여기서 운영 기본값으로 되돌린다. 컨테이너가 새로 만들어지므로 재배포와 같다
  const session = await login(b.username); const img = (await upload(a.token, 'k.png', 'image/png', png(8, 8))).j.data.url;
  const alive = async (label, ms = 60000) => { const t = Date.now(); while (Date.now() - t < ms) { const r = await Promise.all([call('GET', '/boards'), login(b.username)]); if (r.every((x) => x.s === 200)) return Date.now() - t; await wait(500); } throw new Error(label + ': 스스로 돌아오지 않음'); };
  await step('사용 중 재배포: 실패한 요청 없음, 로그인 유지', async () => {
    let stop = false; const rs = []; const load = (async () => { while (!stop) { rs.push(await call('GET', '/boards')); await wait(150); } })();
    await stack(['up', '-d', '--wait', '--force-recreate', '--no-deps', 'app']); await wait(1000); stop = true; await load; no5xx(rs);
    must((await call('GET', '/users/me', session.j.data.accessToken)).s === 200, '로그인이 풀림');
    return `요청 ${rs.length}건, 가장 늦은 응답 ${Math.max(...rs.map((r) => r.ms))}ms`;
  });
  await step('Redis 꺼짐: 읽기·댓글은 되고 로그인은 바로 실패, 켜면 복구', async () => {
    await stack(['stop', 'redis']);
    const [r, c, l] = await Promise.all([call('GET', '/posts/' + pid), call('POST', `/posts/${pid}/comments`, a.token, { content: 'redis 없음' }), login(b.username)]);
    await stack(['up', '-d', '--wait', 'redis']);
    must(r.s === 200 && c.s === 201, `읽기 ${r.s}, 댓글 ${c.s}`); must(l.s >= 500 && l.ms < 5000, `로그인 ${l.s} ${l.ms}ms`); return `로그인 ${l.s} ${l.ms}ms, 복구 ${await alive('Redis')}ms`;
  });
  await step('Redis 멈춤(응답 없음): 읽기가 같이 멈추지 않음', async () => {
    await stack(['pause', 'redis']); let rs; try { rs = await Promise.all([...Array.from({ length: 40 }, () => call('GET', '/posts/' + pid)), ...Array.from({ length: 40 }, () => call('GET', '/boards')), ...Array.from({ length: 10 }, () => login(b.username))]); } finally { await stack(['unpause', 'redis']); }
    const read = rs.slice(0, 80); no5xx(read); const max = Math.max(...read.map((r) => r.ms)); must(max < 10000, `읽기 ${max}ms`); return `읽기 80건 가장 늦은 응답 ${max}ms, 복구 ${await alive('Redis')}ms`;
  });
  await step('DB 꺼짐: 내부 정보 없는 오류로 답하고, 켜면 재시작 없이 복구', async () => {
    await stack(['stop', 'mariadb']); const rs = await times(5, () => call('GET', '/boards')); const body = rs.map((r) => r.buf?.toString() || '').join(' '); await stack(['up', '-d', '--wait', 'mariadb']);
    must(rs.every((r) => r.s >= 500 && r.j?.traceId), 'traceId 있는 오류가 아님 ' + tally(rs)); must(rs.every((r) => r.ms < 10000), `오류까지 ${Math.max(...rs.map((r) => r.ms))}ms(프론트는 15초만 기다린다)`); must(!/SQL|jdbc|mariadb|Exception|org\.|com\./i.test(body), '내부 정보 노출 ' + body.slice(0, 200));
    return `${tally(rs)} ${Math.max(...rs.map((r) => r.ms))}ms, 복구 ${await alive('DB')}ms`;
  });
  await step('DB 멈춤(응답 없음): DB를 쓰던 요청도 프론트(15초)보다 먼저 오류로 끝나고, 풀리면 재시작 없이 복구', async () => {
    // q "SQL": 컨테이너 안에서 앱 계정으로 SQL 실행(비밀번호는 명령 인자 대신 MYSQL_PWD). 잠금 세션이 글 행을 쥐고 있게 해서 수정 요청이 DB 연결을 쓰는 중(락 대기)에 멈추게 한다
    const db = (script) => stack(['exec', '-T', 'mariadb', 'sh', '-c', `q() { MYSQL_PWD="$MARIADB_PASSWORD" mariadb -N -u"$MARIADB_USER" "$MARIADB_DATABASE" -e "$1"; }; ${script}`]);
    const FRONT_MS = 15000; let holder, paused = false, using, fresh;
    try {
      holder = db(`q "START TRANSACTION; SELECT id FROM tb_post WHERE id=${pid} FOR UPDATE; SELECT SLEEP(60)"`).catch(() => {});
      await wait(2000); const edit = call('PUT', '/posts/' + pid, a.token, { boardId: board, title: '멈춤', content: '멈춤' }); await wait(1000);
      await stack(['pause', 'mariadb']); paused = true;
      // 응답이 오지 않는 회귀여도 멈춤은 프론트 대기 시간에서 끝낸다
      const got = await Promise.race([Promise.all([edit, times(3, () => call('GET', '/boards'))]), wait(FRONT_MS).then(() => null)]);
      must(got, `DB 멈춤 ${FRONT_MS}ms 안에 응답이 오지 않음(프론트는 15초만 기다린다)`); [using, fresh] = got;
    } finally {
      if (paused) await stack(['unpause', 'mariadb']);
      if (holder) { await db(`for i in $(q "SELECT id FROM information_schema.processlist WHERE info LIKE 'SELECT SLEEP(%'"); do q "KILL $i"; done`).catch(() => {}); await holder; }
    }
    const rs = [using, ...fresh]; const body = rs.map((r) => r.buf?.toString() || '').join(' '); const freshMax = Math.max(...fresh.map((r) => r.ms));
    must(rs.every((r) => r.s >= 500 && r.j?.traceId), 'traceId 있는 오류가 아님 ' + tally(rs)); must(rs.every((r) => r.ms < FRONT_MS), `오류까지 ${Math.max(...rs.map((r) => r.ms))}ms(프론트는 15초만 기다린다)`); must(!/SQL|jdbc|mariadb|Exception|org\.|com\./i.test(body), '내부 정보 노출 ' + body.slice(0, 200));
    // 연결을 쓰던 요청은 읽기 제한(약 10초)으로, 새 요청은 연결 대기(약 6초)로 끝난다. 수정이 더 늦어야 "연결 사용 중" 경로를 거친 것이다
    must(using.ms >= 8000 && using.ms > freshMax, `수정 ${using.ms}ms가 연결 사용 중 경로가 아님(새 요청 최대 ${freshMax}ms)`);
    return `DB를 쓰던 수정 ${using.s} ${using.ms}ms, 새 요청 ${tally(fresh)} 최대 ${freshMax}ms, 복구 ${await alive('DB')}ms`;
  });
  if (hasFront()) await step('화면: 서버가 죽었을 때 안내, 살아나면 다시 시도로 복구', async () => {
    const br = await browser(); const p = await br.page(); await uiLogin(p, a.username);
    await stack(['kill', 'app']);   // 정상 종료가 아니라 강제 종료
    await p.goto(BLOG + '/', { waitUntil: 'commit' }); await wait(2500); const blank = !(await p.locator('main').innerText()).trim();
    await btn(p, '다시 시도').waitFor({ timeout: 45000 }); await p.screenshot({ path: SHOTS + '/서버꺼짐.png' });
    await stack(['up', '-d', '--wait', 'app']); await btn(p, '다시 시도').click(); await btn(p, '로그아웃').waitFor({ timeout: 20000 }); await br.close();
    must(!blank, '기다리는 동안 빈 화면'); must(!problems.js.length, problems.js.join());
  });
  await step('전체 껐다 켜기(서버 재부팅): 글·이미지·로그인 유지', async () => {
    const before = await ok('GET', '/posts/' + pid); await stack(['down']); await stack(['up', '-d', '--wait']); await alive('전체');
    const after = await ok('GET', '/posts/' + pid); must(after.title === before.title && after.commentCnt === before.commentCnt, '글이 달라짐'); must((await raw('GET', new URL(img).pathname)).s === 200, '이미지 없음');
    must((await raw('POST', '/api/v1/auth/refresh', { headers: { Cookie: cookieOf(session) } })).s === 200, '로그인이 풀림');
  });

  console.log('\n# 5. 횟수 제한(운영 기본값)');
  await step('댓글 도배: 10개 뒤 429', async () => { const rs = []; for (let i = 0; i < 12; i++) rs.push(await call('POST', `/posts/${pid}/comments`, b.token, { content: '도배' + i })); must(rs.filter((r) => r.s === 201).length === 10 && rs.at(-1).s === 429, tally(rs)); });
  await step('비밀번호 대입: 5번 뒤 잠금, 가짜 IP로도 우회 못 함', async () => { const rs = []; for (let i = 0; i < 6; i++) rs.push(await call('POST', '/auth/login', null, { username: m1.username, password: 'Guess-pass-' + i }, { 'X-Forwarded-For': '9.9.9.' + i, 'X-Real-IP': '8.8.8.' + i, Forwarded: 'for=7.7.7.' + i })); must(rs.slice(0, 5).every((r) => r.s === 401) && rs[5].s === 429, rs.map((r) => r.s).join()); must((await login(m1.username)).s === 429, '맞는 비밀번호로 잠금이 풀림'); });
  await step('가입 도배: 5번 뒤 429', async () => { await stack(['exec', '-T', 'redis', 'sh', '-c', "redis-cli --scan --pattern 'rate:user:join:*' | xargs -r redis-cli del"]); const rs = []; for (let i = 0; i < 7; i++) rs.push(await call('POST', '/users', null, { username: `spam${i}_${RUN}`, password: PW, email: `spam${i}-${RUN}@example.com`, nickname: `스팸${i}${RUN}` })); must(rs.filter((r) => r.s === 201).length === 5 && rs.at(-1).s === 429, tally(rs)); });
  await step('서버 로그에 비밀번호·메일 주소·토큰이 없음', async () => { const log = await stack(['logs', 'app']); const leak = Object.entries({ 비밀번호: PW, 관리자비밀번호: ADMIN.password, 메일: `${RUN}@example.com`, 접근토큰: a.token.split('.')[2], 쿠키: cookieOf(session).split('=')[1] }).filter(([, v]) => log.includes(v)).map(([k]) => k); must(!leak.length, '로그에 남음: ' + leak); });
  finish('break.json');
})().catch((e) => { console.error('중단:', e.stack); process.exit(2); });
