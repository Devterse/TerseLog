// 기능이 잘 되는지 화면에서 확인한다(횟수 제한을 푼 상태). 먼저: stack.sh build && stack.sh up
const { BLOG, ADMIN, PW, RUN, wait, must, raw, call, ok, mailLink, login, makeUser, png, stack, step, finish, hasFront, browser, problems, btn, see, uiLogin, phoneAccount } = require('./lib');

(async () => {
  must(hasFront(), '프론트 빌드가 없음. FRONT_DIR을 지정해 stack.sh build부터 다시 한다');
  await stack(['up', '-d', '--wait'], { RELAX: '1' });
  const admin = (await login(ADMIN.email, ADMIN.password)).j.data.accessToken;
  const board = await ok('POST', '/boards', admin, { name: '일반' + RUN, description: '확인용', writePermission: 'USER' });
  const notice = await ok('POST', '/boards', admin, { name: '공지' + RUN, description: '관리자만', writePermission: 'ADMIN' });
  const [a, b, c] = await Promise.all(['fa', 'fb', 'fc'].map((n) => makeUser(n)));
  const post = (u, title, content = '본문') => ok('POST', `/boards/${board}/posts`, u.token, { title, content });
  const br = await browser();
  const width = (p) => p.evaluate(() => document.documentElement.scrollWidth - innerWidth);
  const toast = async (p) => (await p.locator('[role=alert],[aria-live] span.flex-1').allInnerTexts()).join('/').replace(/\s+/g, ' ');

  const account = async () => {
    const p = await br.page();
    const mail = `new-${RUN}@example.com`;
    await step('가입 → 메일 인증 → 로그인 → 새로고침 유지', async () => {
      await p.goto(BLOG + '/signup');
      const f = p.locator('form input:not([type=checkbox])');
      const types = await f.evaluateAll((e) => e.map((x) => x.id + ':' + x.type));
      must(types.length === 4, '가입 칸이 이메일·닉네임·비밀번호·비밀번호 확인이 아님: ' + types);
      for (const [i, t] of types.entries()) await f.nth(i).fill(/password$/.test(t) ? PW : /email/.test(t) ? mail : '새회원' + RUN);
      for (const box of await p.locator('form input[type=checkbox]').all()) await box.check();   // 나이 확인
      await p.locator('form button[type=submit]').click();
      const link = await mailLink(mail);
      must((await login(mail)).code === 'a022', '인증 전인데 로그인됨');
      await p.goto(link);
      await wait(800);
      const confirm = p.locator('main').getByRole('button', { name: /인증/ });
      if (await confirm.count()) await confirm.first().click();
      await see(p, /완료/);
      await uiLogin(p, mail);
      await p.reload();
      await btn(p, '내 메뉴').waitFor();
    }, p);
    await step('비밀번호 재설정 메일 → 새 비밀번호로만 로그인', async () => {
      const q = await br.page();
      await q.goto(BLOG + '/password-reset');
      await q.locator('input[type=email]').fill(mail);
      await q.locator('form button[type=submit]').click();
      await q.goto(await mailLink(mail, 1));
      const f = q.locator('input[type=password]');
      await f.first().waitFor();
      for (let i = 0; i < await f.count(); i++) await f.nth(i).fill('Changed-pass-2');
      await q.locator('form button[type=submit]').click();
      await q.waitForURL(/\/login/);
      must((await login(mail, 'Changed-pass-2')).s === 200, '새 비밀번호로 로그인 안 됨');
      must((await login(mail, PW)).s === 401, '옛 비밀번호로 로그인됨');
    });
    await step('설정: 닉네임·이메일 변경, 중복·틀린 비밀번호 안내, 새 이메일은 인증해야 로그인', async () => {
      const q = await br.page();
      await uiLogin(q, c.email);
      await q.goto(BLOG + '/settings');
      await q.fill('#set-nickname', b.nickname);
      await q.locator('#set-nickname').press('Enter');
      await see(q, /이미 사용 중/);
      await q.fill('#set-nickname', '관리자' + RUN);
      await q.locator('#set-nickname').press('Enter');
      await see(q, /사용할 수 없는 닉네임/);
      await q.fill('#set-nickname', '바뀐' + RUN);
      await q.locator('#set-nickname').press('Enter');
      await see(q, /변경|수정|저장/);
      const changed = `renamed-${RUN}@example.com`;
      await q.fill('#set-email', b.email);
      await q.fill('#set-account-pw', PW);
      await btn(q, '이메일 변경').click();
      await see(q, /이미 가입된 이메일/);
      await q.fill('#set-email', changed);
      await q.fill('#set-account-pw', 'wrong-pass-1');
      await btn(q, '이메일 변경').click();
      await see(q, /비밀번호가 올바르지/);
      await q.fill('#set-account-pw', PW);
      await btn(q, '이메일 변경').click();
      await see(q, /이메일이 변경되었습니다/);
      must((await login(changed)).code === 'a022', '새 이메일을 인증하지 않았는데 로그인됨');
      await ok('POST', '/auth/email-verification/confirm', null, { token: (await mailLink(changed)).split('token=')[1] });
      must((await login(changed.toUpperCase())).s === 200, '새 이메일로 로그인 안 됨(대소문자 무관)');
      must((await login(c.email)).s === 401, '옛 이메일로 로그인됨');
    });
    await step('로그인하면 보던 화면으로, 외부 주소로 보내는 링크는 무시', async () => {
      const id = await post(a, '돌아오기');
      for (const [to, want] of [[`/posts/${id}`, `/posts/${id}`], ['https://example.com', null], ['//example.com', null], ['/\\example.com', null]]) {
        const q = await br.page();
        await q.goto(BLOG + '/login?redirect=' + encodeURIComponent(to));
        await q.fill('#login-email', a.email);
        await q.fill('#login-password', PW);
        await q.locator('form button[type=submit]').click();
        await btn(q, '내 메뉴').waitFor();
        await wait(500);
        must(q.url().startsWith(BLOG) && (!want || q.url() === BLOG + want), `${to} → ${q.url()}`);
        await q.context().close();
      }
    });
    await step('탭 3개를 동시에 새로고침해도 로그인 유지', async () => {
      const q = await br.page();
      await uiLogin(q, a.email);
      const tabs = await Promise.all([1, 2].map(() => q.context().newPage()));
      await Promise.all([q, ...tabs].map((t) => t.goto(BLOG + '/')));
      for (const t of [q, ...tabs]) await btn(t, '내 메뉴').waitFor();
    });
  };

  const posts = async () => {
    const p = await br.page();
    await uiLogin(p, a.email);
    let id;
    await step('글쓰기: 빈칸 안내, 서식 버튼, 이미지, 등록 연타해도 1개', async () => {
      await p.goto(`${BLOG}/boards/${board}/write`);
      await btn(p, '게시하기').click();
      await see(p, '제목을 입력해주세요.');
      await p.fill('#post-title', '화면글' + RUN);
      for (const n of ['제목 (H2)', '굵게', '목록', '코드 블록']) { await p.locator('textarea').press('Control+End'); await btn(p, n).click(); await wait(80); }
      await p.locator('textarea').press('Control+End');   // 커서가 코드 블록 안이면 이미지도 코드가 된다
      await p.locator('input[type=file]').setInputFiles({ name: 'a.png', mimeType: 'image/png', buffer: png(40, 30) });
      await p.waitForFunction(() => /!\[이미지\]\(http/.test(document.querySelector('textarea').value));
      await btn(p, '게시하기').evaluate((e) => { e.click(); e.click(); e.click(); });
      await p.waitForURL(/posts\/\d+$/);
      id = +p.url().split('/').pop();
      await p.locator('.prose img').waitFor();
      must(await p.locator('.prose img').evaluate((i) => i.decode().then(() => i.naturalWidth)) === 40, '이미지가 안 열림');
      must(await p.locator('.prose h2').count() && await p.locator('.prose pre').count(), '서식 없음');
      const l = await ok('GET', `/boards/${board}/posts?keyValue=${encodeURIComponent('화면글' + RUN)}`);
      must(l.totalElements === 1, `${l.totalElements}개 등록됨`);
    }, p);
    await step('글 수정·삭제, 남의 글에는 버튼 없음', async () => {
      await p.getByRole('link', { name: '수정', exact: true }).click();
      await p.locator('#post-title').waitFor();
      await p.fill('#post-title', '고친글' + RUN);
      await btn(p, '수정 완료').click();
      await p.waitForURL(/posts\/\d+$/);
      await see(p, '고친글' + RUN);
      await btn(p, '삭제').click();
      await p.waitForURL(new RegExp(`/boards/${board}$`));
      must((await call('GET', '/posts/' + id)).s === 404, '안 지워짐');
      await p.goto(`${BLOG}/posts/${await post(b, '남의글')}`);
      await p.locator('h1').waitFor();
      must(await p.getByRole('link', { name: '수정', exact: true }).count() === 0, '남의 글에 수정 버튼');
    }, p);
    await step('고치던 글: 나가기 전에 묻고, 취소하면 내용 유지', async () => {
      await p.goto(`${BLOG}/posts/${await post(a, '고칠 글')}/edit`);
      await p.fill('#post-title', '고치던 글');
      p.accept = false; p.asked = [];
      await p.getByRole('link', { name: 'TerseLog' }).first().click();
      await wait(400);
      must(p.asked.length === 1 && await p.inputValue('#post-title') === '고치던 글', `물음 ${p.asked.length}번`);
      p.accept = true;
    }, p);
    await step('쓰던 새 글: 묻지 않고 저장한 뒤 나가고, 서버가 막히면 묻고 내용 유지', async () => {
      const name = '나가며저장' + RUN;
      const saved = async () => (await ok('GET', '/drafts', a.token)).filter((d) => d.title === name);
      await p.goto(`${BLOG}/boards/${board}/write`);
      await p.fill('#post-title', name);
      p.accept = false; p.asked = [];
      await p.route('**/api/v1/drafts', (r) => r.abort());
      await p.getByRole('link', { name: 'TerseLog' }).first().click();
      await wait(400);
      must(p.asked.length === 1 && await p.inputValue('#post-title') === name, `물음 ${p.asked.length}번`);
      await p.unroute('**/api/v1/drafts');
      p.asked = [];
      await p.getByRole('link', { name: 'TerseLog' }).first().click();
      await p.waitForURL(BLOG + '/');
      const drafts = await saved();
      must(!p.asked.length && drafts.length === 1, `물음 ${p.asked.length}번, 임시저장 ${drafts.length}개`);
      await ok('DELETE', '/drafts/' + drafts[0].id, a.token);
      p.accept = true;
    }, p);
    p.accept = true;
    await step('임시저장: 자동 저장 → 새로고침해도 이어 쓰기 → 목록에서 열어 게시하면 사라짐, 남은 못 봄', async () => {
      const name = '임시글' + RUN;
      await p.goto(`${BLOG}/boards/${board}/write`);
      await p.fill('#post-title', name);
      await p.locator('textarea').fill('자동 저장된 본문');
      await see(p, /임시저장됨/, { timeout: 15000 });   // 10초 뒤 자동 저장
      await p.waitForURL(/draft=\d+/);
      const draft = new URL(p.url()).searchParams.get('draft');
      must((await call('GET', '/drafts/' + draft, b.token)).code === 'p018', '남의 임시저장이 보임');
      await p.reload();
      await p.locator('#post-title').waitFor();
      must(await p.inputValue('#post-title') === name && await p.locator('textarea').inputValue() === '자동 저장된 본문', '이어 쓸 내용이 없음');
      await p.getByRole('link', { name: /임시저장 목록/ }).click();
      await p.getByRole('link', { name: new RegExp(name) }).click();
      await btn(p, '게시하기').click();
      await p.waitForURL(/posts\/\d+$/);
      await see(p, '자동 저장된 본문');
      must((await ok('GET', '/drafts', a.token)).every((d) => d.id !== +draft), '게시했는데 임시저장이 남음');
    }, p);
    await step('나만 보기: 작성자만 보이고, 남에게는 목록·주소·이전 글·다음 글 어디에도 없음', async () => {
      const name = '비밀글' + RUN;
      const before = await post(a, '비밀 앞글');
      await p.goto(`${BLOG}/boards/${board}/write`);
      await p.fill('#post-title', name);
      await p.locator('textarea').fill('나만 볼 본문');
      await p.getByText('나만 보기', { exact: true }).click();
      await btn(p, '저장하기').click();
      await p.waitForURL(/posts\/\d+$/);
      const secret = +p.url().split('/').pop();
      await see(p, '나만 볼 본문');
      for (const token of [undefined, b.token, admin]) {
        must((await call('GET', '/posts/' + secret, token)).code === 'p003', '남에게 글이 열림');
        must((await call('GET', `/posts/${secret}/comments`, token)).code === 'p003', '남에게 댓글이 열림');
        must((await ok('GET', `/boards/${board}/posts?keyValue=${encodeURIComponent(name)}`, token)).totalElements === 0, '남의 검색에 나옴');
        must((await ok('GET', `/posts?keyValue=${encodeURIComponent(name)}`, token)).totalElements === 0, '남의 전체 검색에 나옴');
        must((await ok('GET', '/posts?size=100', token)).content.every((x) => x.id !== secret), '남의 새 글 목록에 나옴');
        must((await ok('GET', `/posts/${before}/adjacent`, token)).next?.id !== secret, '다음 글로 새어 나감');
      }
      await p.goto(`${BLOG}/boards/${board}?keyValue=${encodeURIComponent(name)}`);
      await p.getByRole('link', { name: new RegExp(name + '.*나만 보기') }).waitFor();
    }, p);
    await step('나만 보기 글의 이미지: 작성자에게만 보이고, 공개 범위를 바꾸면 바로 따라감', async () => {
      const file = async (token) => (await raw('GET', '/images/' + name, { headers: token ? { Authorization: 'Bearer ' + token } : {} })).s;
      await p.goto(`${BLOG}/boards/${board}/write`);
      await p.fill('#post-title', '사진 일기' + RUN);
      await p.getByText('나만 보기', { exact: true }).click();
      await p.locator('input[type=file]').setInputFiles({ name: 'a.png', mimeType: 'image/png', buffer: png(41, 30) });
      const shown = () => p.waitForFunction(() => document.querySelector('.prose img')?.naturalWidth === 41);
      await shown();   // 미리보기
      const name = (await p.locator('textarea').inputValue()).match(/[0-9a-f-]{36}\.png/)[0];
      must(await file(b.token) === 404, '글에 넣기 전 이미지가 남에게 열림');
      await btn(p, '저장하기').click();
      await p.waitForURL(/posts\/\d+$/);
      await shown();
      const id = p.url().split('/').pop();
      for (const token of [undefined, b.token, admin]) must(await file(token) === 404, '나만 보기 글의 이미지가 남에게 열림');
      await post(b, '남의 이미지 주소를 넣은 글', `![](/images/${name})`);
      must(await file() === 404, '남이 자기 공개 글에 주소를 넣자 열림');
      const change = (visibility) => ok('PUT', '/posts/' + id, a.token, { title: 't', content: `![](/images/${name})`, boardId: board, visibility });
      await change('PUBLIC');
      must(await file() === 200, '공개로 바꿨는데 안 열림');
      await change('PRIVATE');
      must(await file() === 404 && await file(a.token) === 200, '다시 나만 보기로 바꿨는데 그대로임');
    }, p);
    await step('글 읽기: 코드 색과 복사, 목차로 이동, 이전 글로 이동', async () => {
      await post(a, '읽기 앞글' + RUN);
      const long = '글\n\n'.repeat(40);
      const x = await post(a, '읽기 글' + RUN, `## 첫째\n\n${long}## 둘째\n\n\`\`\`ts\nconst a = 1\n\`\`\`\n\n${long}`);
      const q = await br.page({ viewport: { width: 1400, height: 800 }, permissions: ['clipboard-read', 'clipboard-write'] });
      await q.goto(`${BLOG}/posts/${x}`);
      await q.getByRole('navigation', { name: '목차' }).getByRole('button', { name: '둘째' }).click();
      await q.waitForFunction(() => { const y = document.querySelector('#section-2').getBoundingClientRect().top; return y > 0 && y < 200; });
      must(await q.locator('.hljs-keyword').innerText() === 'const', '코드 색 없음');
      await btn(q, '복사').click();
      await btn(q, '복사됨').waitFor();
      must(await q.evaluate(() => navigator.clipboard.readText()) === 'const a = 1', '복사한 내용이 다름');
      await q.getByRole('navigation', { name: '이전 글과 다음 글' }).getByRole('link', { name: /이전 글/ }).click();
      await q.locator('h1', { hasText: '읽기 앞글' }).waitFor();
    });
    await step('공지 게시판: 회원은 주소로 직접 들어가도 못 씀', async () => {
      await p.goto(`${BLOG}/boards/${notice}/write`);
      await see(p, /글을 쓸 권한이 없습니다/);
      must((await call('POST', `/boards/${notice}/posts`, a.token, { title: 'x', content: 'x' })).s === 403, 'API는 열림');
    }, p);
    await step('검색·정렬·페이지, 새로고침 유지, 없는 페이지는 마지막으로', async () => {
      for (let i = 0; i < 12; i++) await post(b, `${i % 2 ? '짝' : '홀'}수글${i}`);
      const box = p.getByLabel('검색어', { exact: true });
      await p.goto(`${BLOG}/boards/${board}?page=2`);
      await box.fill('홀수글');
      await box.press('Enter');
      await see(p, '홀수글0');
      must(!/page=2/.test(p.url()), '검색했는데 2페이지에 남음');
      await p.reload();
      await see(p, '홀수글0');
      must(!(await p.locator('section[aria-label="글 목록"]').innerText()).includes('짝수글'), '검색 결과가 섞임');
      await p.goto(`${BLOG}/boards/${board}?page=999`);
      const last = (await ok('GET', `/boards/${board}/posts?size=10`, a.token)).totalPages;   // 앞 단계가 만든 글 수에 따라 달라진다
      must(last > 1, '글이 한 페이지뿐임');
      await p.waitForURL(new RegExp(`page=${last}$`));
      for (const s of ['HITS', 'COMMENT']) {
        // 화면의 첫 줄이 서버가 준 순서와 같은지 본다(어떤 글이 위인지는 앞 단계가 남긴 조회수·댓글에 따라 다르다)
        const [top] = (await ok('GET', `/boards/${board}/posts?size=10&sortType=${s}`, a.token)).content;
        await p.goto(`${BLOG}/boards/${board}?sortType=${s}`);
        await p.locator('section[aria-label="글 목록"] li').first().getByText(top.title).waitFor();
      }
    }, p);
    await step('메인페이지: 새 글 5개, 모든 게시판에서 찾기, 뒤로 가면 찾은 목록 그대로, X는 처음으로', async () => {
      const word = '메인찾기' + RUN;
      const inBody = await post(b, '본문에만 있는 글' + RUN, `앞말 ${word} 뒷말`);
      await ok('POST', `/boards/${notice}/posts`, admin, { title: word + ' 공지', content: '본문' });
      await p.goto(BLOG + '/');
      const list = p.locator('main ol li');
      await list.nth(4).waitFor();
      must(await list.count() === 5, `새 글이 ${await list.count()}개`);
      const box = p.getByLabel('검색어', { exact: true });
      await box.fill(word);
      await box.press('Enter');
      await see(p, '글 2개를 찾았어요');
      must((await p.locator('main ol mark').allInnerTexts()).join() === [word, word].join(), '찾은 말이 표시되지 않음');
      must((await list.first().innerText()).includes('공지' + RUN), '게시판 이름이 없음');
      await list.nth(1).getByRole('link').click();
      await p.waitForURL(new RegExp(`/posts/${inBody}$`));
      await p.goBack();
      await see(p, '글 2개를 찾았어요');
      await btn(p, '검색어 지우기').click();
      await see(p, '방금 올라온 글');
      must(new URL(p.url()).search === '', '주소에 검색어가 남음');
    }, p);
    await step('본문 스크립트가 실행되지 않음', async () => {
      const x = await post(a, '<img src=x onerror=alert(1)>', '<script>alert(1)</script> [x](javascript:alert(1)) <img src=x onerror=alert(1)> [y](https://example.com)');
      p.asked = [];
      await p.goto(`${BLOG}/posts/${x}`);
      await p.locator('.prose a').first().waitFor();
      await wait(400);
      must(!p.asked.length, '스크립트가 실행됨');
      must(await p.locator('.prose script, .prose [onerror], .prose a[href^="javascript"]').count() === 0, '위험한 태그가 남음');
    }, p);
    await step('휴대폰 폭(320·375)에서 화면이 옆으로 밀리지 않음', async () => {
      const x = await post(a, 'W'.repeat(100), 'x'.repeat(300) + '\n\n`com.devterse.terselog.api.common.exception.GlobalExceptionHandler`\n\n|항목|설명|기본값|필수|비고|예시|\n|-|-|-|-|-|-|\n|spring.data.redis.timeout|연결 대기 시간|2000ms|아니오|운영에서 조정|500ms|\n\n```\n' + 'c'.repeat(300) + '\n```');
      for (const w of [320, 375]) {
        await p.setViewportSize({ width: w, height: 800 });
        for (const u of [`/posts/${x}`, `/boards/${board}`, '/']) {
          await p.goto(BLOG + u);
          await p.locator('main h1, main h2').first().waitFor();
          await wait(200);
          must(await width(p) <= 0, `${w}px ${u}: ${await width(p)}px 넘침`);
        }
      }
      await p.setViewportSize({ width: 1100, height: 800 });
    }, p);
  };

  const comments = async () => {
    const p = await br.page();
    await uiLogin(p, b.email);
    const count = (n) => p.waitForFunction((x) => document.querySelector('#comments-heading span')?.innerText === x, String(n));
    await step('댓글·답글: 등록(더블클릭), 수정, 삭제, 개수', async () => {
      await p.goto(`${BLOG}/posts/${await post(a, '댓글글')}`);
      await p.getByPlaceholder(/댓글 남기기/).fill('첫 댓글 <b>x</b>');
      await btn(p, '등록').dblclick();
      await count(1);
      must(await p.locator('li b').count() === 0, '댓글 HTML이 태그로 처리됨');
      await btn(p, '답글 달기').click();
      await p.getByPlaceholder('답글을 입력하세요...').fill('첫 답글');
      await btn(p, '답글 등록').dblclick();
      await count(2);
      await btn(p, '댓글 수정').click();
      await p.getByLabel('댓글 수정', { exact: true }).and(p.locator('textarea')).fill('고친 댓글');
      await btn(p, '저장').click();
      await see(p, '고친 댓글');
      await btn(p, '댓글 삭제').click();
      await see(p, '삭제된 댓글');
      await btn(p, '답글 삭제').click();
      await see(p, /아직 등록된 댓글이 없습니다/);
      await count(0);
      must(!/오류/.test(await toast(p)), await toast(p));
    }, p);
    await step('답글 21개째도 바로 보임, 댓글 2페이지', async () => {
      const x = await post(a, '많은댓글');
      const parent = await ok('POST', `/posts/${x}/comments`, b.token, { content: '부모' });
      for (let i = 0; i < 20; i++) await ok('POST', `/posts/${x}/comments`, b.token, { content: '답글' + i, parentId: parent });
      await p.goto(`${BLOG}/posts/${x}`);
      await btn(p, '답글 달기').click();
      await p.getByPlaceholder('답글을 입력하세요...').fill('방금 쓴 답글');
      await btn(p, '답글 등록').click();
      await p.locator('li li').getByText('방금 쓴 답글').waitFor();
    }, p);
    await step('다른 곳에서 지워진 댓글에 답글: 안내하고 쓴 내용 유지', async () => {
      const x = await post(a, '충돌');
      const cm = await ok('POST', `/posts/${x}/comments`, b.token, { content: '곧 삭제' });
      await p.goto(`${BLOG}/posts/${x}`);
      await btn(p, '답글 달기').click();
      await p.getByPlaceholder('답글을 입력하세요...').fill('늦은 답글');
      await ok('DELETE', `/posts/${x}/comments/${cm}`, b.token);
      await btn(p, '답글 등록').click();
      await wait(800);
      must(/오류/.test(await toast(p)), '안내 없음');
      must(await p.getByPlaceholder('답글을 입력하세요...').inputValue() === '늦은 답글', '쓴 내용이 사라짐');
    }, p);
  };

  const adminUi = async () => {
    const p = await br.page();
    await uiLogin(p, ADMIN.email, ADMIN.password);
    await step('관리자: 회원 권한 주기·빼기, 자기 자신은 못 바꿈', async () => {
      const t = await makeUser('ft');
      await p.goto(BLOG + '/admin');
      await p.getByRole('tab', { name: /회원/ }).click();
      const row = (u) => p.locator('section[aria-label="회원 목록"] tbody tr').filter({ hasText: u });
      await p.locator('section[aria-label="회원 목록"] tbody tr').first().waitFor();
      const list = p.locator('section[aria-label="회원 목록"]');
      const find = async (u) => {   // 회원이 많으면 다른 페이지에 있다
        for (const dir of ['다음 페이지', '이전 페이지']) {
          while (!(await row(u).count())) {
            const go = list.getByRole('button', { name: dir });
            if (!(await go.count()) || await go.isDisabled()) break;
            await go.click();
            await wait(500);
          }
        }
      };
      await find(t.email);
      await row(t.email).getByRole('button', { name: 'ADMIN 부여' }).click();
      await row(t.email).getByRole('button', { name: 'USER로 변경' }).waitFor();
      must((await call('GET', '/users', t.token)).s === 200, '권한이 안 들어감');
      await row(t.email).getByRole('button', { name: 'USER로 변경' }).click();
      await row(t.email).getByRole('button', { name: 'ADMIN 부여' }).waitFor();
      must((await call('GET', '/users', t.token)).s === 401, '권한을 뺐는데 옛 토큰이 통함');
      await find(ADMIN.email);
      must(await row(ADMIN.email).getByRole('button', { name: '탈퇴', exact: true }).isDisabled(), '자기 탈퇴 버튼이 열림');
    }, p);
    await step('관리자: 아이콘을 골라 게시판을 만들고 고치면 메뉴에 보임, 휴대폰 메뉴로 이동', async () => {
      const name = '아이콘' + RUN;
      const saved = async () => (await ok('GET', '/boards', admin)).find((b) => b.name === name);
      const icon = (label) => p.getByRole('dialog').getByRole('radio', { name: label, exact: true });
      await p.goto(BLOG + '/admin');
      await btn(p, '새 게시판').click();
      await p.fill('#board-name', name);
      await p.fill('#board-desc', '확인용');
      await icon('비행기').check({ force: true });   // 라디오 버튼은 숨겨져 있고 그림이 보인다
      await btn(p, '만들기').click();
      await p.locator('aside').getByRole('link', { name }).waitFor();
      const made = await saved();
      must(made.icon === 'PLANE', '고른 아이콘이 저장 안 됨 ' + made.icon);
      await ok('PUT', '/boards/' + made.id, admin, { name, description: '확인용', writePermission: 'USER' });
      must((await saved()).icon === 'PLANE', '아이콘을 보내지 않은 수정이 아이콘을 바꿈');
      must((await call('POST', '/boards', admin, { name: 'x' + RUN, description: 'x', writePermission: 'USER', icon: '없음' })).s === 400, '없는 아이콘이 들어감');
      const m = await br.page({ viewport: { width: 390, height: 844 } });
      await m.goto(`${BLOG}/boards/${board}`);   // 첫 화면(/)은 로그인해야 열린다
      await btn(m, '메뉴').click();
      await m.getByRole('dialog').getByRole('link', { name }).click();
      await m.getByRole('heading', { name, level: 1 }).waitFor();
      must(await m.getByRole('dialog').count() === 0, '이동한 뒤에도 메뉴가 열려 있음');
      must((await call('DELETE', '/boards/' + made.id, admin)).s === 200, '게시판 삭제 실패');
    }, p);
    await step('관리자: 글 있는 게시판은 삭제 안 됨, 빈 게시판은 됨', async () => {
      await post(a, '게시판삭제확인');
      must((await call('DELETE', '/boards/' + board, admin)).code === 'b009', '글 있는 게시판이 지워짐');
      const e = await ok('POST', '/boards', admin, { name: '빈' + RUN, description: 'x', writePermission: 'USER' });
      must((await call('DELETE', '/boards/' + e, admin)).s === 200, '빈 게시판 삭제 실패');
    });
    await step('회원 화면: 관리자 메뉴 없음, 주소로 들어가도 막힘', async () => {
      const q = await br.page();
      await uiLogin(q, a.email);
      await btn(q, '내 메뉴').click();
      await q.locator('#account-menu').getByText('로그아웃').waitFor();
      must(await q.getByRole('link', { name: '관리자' }).count() === 0, '관리자 메뉴가 보임');
      await q.goto(BLOG + '/admin');
      await wait(600);
      must(!/\/admin/.test(q.url()), '관리자 화면이 열림');
    });
    await step('탈퇴: 이름이 가려지고 다시 로그인할 수 없음', async () => {
      const w = await makeUser('fw');
      const x = await post(w, '탈퇴할 사람 글');
      await ok('DELETE', '/users/' + w.id, w.token, { currentPassword: PW });
      must((await login(w.email)).s === 401, '탈퇴했는데 로그인됨');
      const q = await br.page();
      await q.goto(`${BLOG}/posts/${x}`);
      await see(q, '탈퇴한 회원');
      must(!(await q.locator('main').innerText()).includes(w.nickname), '이름이 남음');
    });
  };

  const schedules = async () => {
    const p = await br.page();
    const u = await makeUser('fs');
    const title = '일정' + RUN;
    await step('일정: 추가하면 시간에 맞춰 사이트와 메일로 알림, 알림을 누르면 그날 일정이 열림', async () => {
      await uiLogin(p, u.email);
      await btn(p, '내 메뉴').click();
      await p.locator('#account-menu').getByRole('link', { name: '일정 관리' }).click();
      await btn(p, '새 일정').click();
      const at = new Date(Date.now() + 9 * 3600e3 + 12 * 60e3).toISOString();   // 한국 시간으로 12분 뒤 → 1~2분 뒤 '10분 전 알림'(11분이면 입력하는 사이 분이 넘어가 다음 주로 밀린다)
      await p.fill('#schedule-title', title);
      await p.fill('#schedule-date', at.slice(0, 10));
      await p.fill('#schedule-time', at.slice(11, 16));
      await p.selectOption('#schedule-repeat', 'WEEKLY');
      await btn(p, '1시간 전').click();
      await btn(p, '10분 전').click();
      await btn(p, '추가').click();
      await p.locator('main').getByRole('button', { name: title }).first().waitFor();
      await p.getByRole('button', { name: '알림, 읽지 않은 알림 1개' }).waitFor({ timeout: 200000 });
      await p.getByRole('button', { name: /^알림/ }).click();
      await p.locator('#notification-panel').getByRole('button', { name: title }).click();
      await p.waitForURL(/schedule\?date=/);
      await btn(p, '알림').waitFor();
      const box = await (await fetch('http://127.0.0.1:18025/api/v1/search?query=' + encodeURIComponent('to:' + u.email))).json();
      must(box.messages.filter((m) => /10분 뒤에 시작하는 일정/.test(m.Subject) && m.Snippet.includes(title)).length === 1, '알림 메일이 한 통이 아님: ' + box.messages.map((m) => m.Subject));
    }, p);
    await step('휴대폰: 오른쪽 위 종으로 알림을, 메뉴 맨 아래 사용자로 설정과 일정을 엶', async () => {
      const m = await br.page({ viewport: { width: 320, height: 700 } });
      await uiLogin(m, u.email);
      await btn(m, '알림').click();
      await m.getByRole('dialog').getByRole('button', { name: title }).waitFor();
      await m.keyboard.press('Escape');
      await phoneAccount(m);
      await m.getByRole('dialog').getByRole('button', { name: '설정', exact: true }).click();
      for (const name of ['계정', '비밀번호', '알림', '로그아웃·탈퇴']) {
        await m.getByRole('dialog', { name: '설정' }).getByRole('button', { name, exact: true }).click();
        must(await m.locator('#set-nickname').isVisible() === (name === '계정'), name + '에서 다른 항목이 보임');
        must(await width(m) <= 0, `설정 ${name}이 옆으로 밀림`);
        await btn(m, '설정 목록').click();
      }
      await m.getByRole('dialog').getByRole('button', { name: '닫기' }).click();
      await phoneAccount(m);
      await m.getByRole('dialog').getByRole('link', { name: '일정 관리' }).click();
      await m.locator('main').getByRole('button', { name: title }).first().waitFor();
      must(await width(m) <= 0, '일정 화면이 옆으로 밀림');
    }, p);
    await step('휴대폰: 메인에서 글쓰기를 눌러 게시판을 골라야 올라감, 위쪽은 한 줄', async () => {
      const other = await ok('POST', '/boards', admin, { name: '둘째' + RUN, description: '확인용', writePermission: 'USER' });   // 하나뿐이면 저절로 골라진다
      const m = await br.page({ viewport: { width: 360, height: 740 } });
      await uiLogin(m, u.email);
      await m.locator('main').getByRole('link', { name: '글쓰기' }).click();
      await m.fill('#post-title', '메인글' + RUN);
      await m.locator('textarea').fill('메인에서 씀');
      const tops = await Promise.all([m.locator('#post-board'), btn(m, '미리보기'), btn(m, '게시하기')].map(async (x) => (await x.boundingBox()).y));
      must(Math.max(...tops) - Math.min(...tops) < 10 && await width(m) <= 0, '위쪽이 한 줄이 아님 ' + tops);
      must((await m.locator('#post-board').boundingBox()).width > 90, '게시판 칸이 좁아 이름을 읽을 수 없음');
      await btn(m, '게시하기').click();
      await m.locator('p[aria-hidden]', { hasText: '게시판을 선택해주세요.' }).waitFor();
      await m.selectOption('#post-board', String(board));
      await btn(m, '게시하기').click();
      await m.waitForURL(/\/posts\/\d+$/);
      await ok('DELETE', '/boards/' + other, admin);
    }, p);
    await step('컴퓨터: 설정은 보던 화면 위에 뜨고, 줄인 사이드바는 새로고침해도 그대로, 로그아웃됨', async () => {
      const q = await br.page({ viewport: { width: 1280, height: 800 } });
      await uiLogin(q, u.email);
      await q.goto(`${BLOG}/boards/${board}`);
      await btn(q, '내 메뉴').click();
      await q.locator('#account-menu').getByRole('button', { name: '설정' }).click();
      await q.getByRole('dialog', { name: '설정' }).getByRole('button', { name: '알림', exact: true }).click();
      await q.getByRole('dialog', { name: '설정' }).getByRole('switch').first().waitFor();
      must(q.url() === `${BLOG}/boards/${board}`, '보던 화면을 떠남 ' + q.url());
      await q.keyboard.press('Escape');
      await btn(q, '사이드바 줄이기').click();
      await q.reload();
      await btn(q, '사이드바 펼치기').waitFor();
      await btn(q, '내 메뉴').click();
      await q.locator('#account-menu').getByRole('button', { name: '로그아웃' }).click();
      await q.waitForURL(/\/login/);
    }, p);
    await step('일정: 남이 보거나 고치거나 지울 수 없고, 삭제하면 달력에서 사라짐', async () => {
      const day = new Date(Date.now() + 9 * 3600e3).toISOString().slice(0, 10);
      const end = new Date(Date.now() + 9 * 3600e3 + 864e5).toISOString().slice(0, 10);
      const list = (who) => ok('GET', `/schedules?from=${day}&to=${end}`, who.token);
      const mine = (await list(u))[0];
      must((await list(b)).length === 0, '남의 일정이 보임');
      const body = { title: '바꿈', memo: '', date: day, time: null, repeat: 'NONE', reminders: [] };
      for (const token of [b.token, admin]) {
        must((await call('PUT', '/schedules/' + mine.id, token, body)).s === 404, '남의 일정을 고침');
        must((await call('DELETE', '/schedules/' + mine.id, token)).s === 404, '남의 일정을 지움');
      }
      await p.locator('main').getByRole('button', { name: title }).first().click();
      await btn(p, '삭제').click();
      await btn(p, '삭제하기').click();
      await p.getByRole('dialog').waitFor({ state: 'detached' });
      must((await list(u)).length === 0, '삭제한 일정이 남음');
      await p.locator('main').getByRole('button', { name: title }).first().waitFor({ state: 'detached' });
    }, p);
  };

  await Promise.all([account(), posts(), comments(), adminUi(), schedules()]);
  await step('화면 스크립트 오류와 서버 오류(5xx)가 없음', async () => must(!problems.js.length && !problems.http5xx.length, [...problems.js, ...problems.http5xx].join(', ')));
  await br.close();
  finish('features.json');
})().catch((e) => { console.error('중단:', e.stack); process.exit(2); });
