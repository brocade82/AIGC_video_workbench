// UI verification uses an isolated HTTP fixture and an owned headless browser; no generation APIs.
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const { spawn } = require('node:child_process');
const assert = require('node:assert/strict');
const root = path.resolve(__dirname, '..');
const dist = path.join(root, 'workbench_ui/dist');
const artifactRoot = path.join(root, '.workbench-launcher/asset-search-verification');
const profile = path.join(artifactRoot, 'browser-' + Date.now());
const picture = 'data:image/svg+xml,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="160" height="90"><rect width="160" height="90" fill="#16817b"/></svg>');
const assets = Array.from({ length: 72 }, (_, i) => ({
  id: String(i + 1), name: `街景 ${i + 1}.jpg`, type: 'image', imageOrigin: 'REAL',
  description: '城市街道', source: '本地图库', sourceType: 'upload', licenseStatus: 'PENDING',
  uploadedAt: '2026-10-06T09:00:00', url: picture, reviewed: false, available: true
}));
Object.assign(assets[0], { name: '西湖晨光.jpg', description: '杭州西湖清晨' });
Object.assign(assets[54], { name: '晚霞.jpg', description: '杭州西湖晚霞', uploadedAt: null });
Object.assign(assets[70], { name: 'AI 图片 1-1.png', description: '南浔 古镇水乡', imageOrigin: 'AI', sourceType: 'generated' });
Object.assign(assets[71], { name: 'AI 图片 2-1.png', description: '山间云海', imageOrigin: 'AI', sourceType: 'generated' });
const project = { id: 8, serialNo: 1, title: '素材搜索测试', city: '杭州', scenicSpot: '西湖',
  videoStyle: '唯美抒情', duration: '30s', status: 'SCRIPT_READY', voiceProvider: 'edge', musicProvider: 'none',
  videoProvider: 'comfyui-cloud-new', createdAt: '2026-10-06T09:00:00', resultVideoReady: false,
  storyboards: [{ id: 11, sceneNo: 1, duration: 30, visualPrompt: '西湖清晨', narration: '西湖如画',
    copywriting: '西湖如画', subtitle: '西湖如画||West Lake', emotion: '宁静', imageUrl: picture }], jobs: [] };
const requests = [], errors = [];
let vectorAvailable = false, browser, socket, send;
const server = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://localhost');
  if (url.pathname.startsWith('/api/')) {
    requests.push(url);
    assert.equal(req.method, 'GET', 'Verification must not modify project data');
    let result;
    if (url.pathname === '/api/assets/catalog') {
      const p = url.searchParams;
      const terms = (p.get('q') || '').trim().toLowerCase().split(/\s+/).filter(Boolean);
      const found = assets.filter(a => (!p.get('origin') || a.imageOrigin === p.get('origin'))
        && (!p.get('type') || a.type === p.get('type'))
        && (!p.get('license') || ['PENDING', 'UNREVIEWED'].includes(p.get('license')))
        && (p.get('recent') !== 'true' || a.uploadedAt)
        && terms.every(term => `${a.name} ${a.description} ${a.source}`.toLowerCase().includes(term)));
      const page = Number(p.get('page') || 0), size = Number(p.get('size') || 40);
      result = { total: found.length, items: found.slice(page * size, (page + 1) * size),
        counts: { image: 72, realImage: 70, aiImage: 2, unknownImage: 0, audio: 0, video: 0, reviewed: 0 } };
    } else if (url.pathname === '/api/assets/vector/options') result = { available: vectorAvailable };
    else if (url.pathname === '/api/assets/vector/search') result = { items: [assets[70]] };
    else if (url.pathname === '/api/workbench/projects') result = [project];
    else if (url.pathname === '/api/workbench/projects/8') result = project;
    else if (url.pathname === '/api/workbench/media-options') result = { musicProviders: [] };
    else { errors.push('Unexpected API: ' + req.url); result = {}; }
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' }); res.end(JSON.stringify(result)); return;
  }
  const requested = path.resolve(dist, '.' + decodeURIComponent(url.pathname));
  const file = requested.startsWith(dist + path.sep) && fs.existsSync(requested) && fs.statSync(requested).isFile()
    ? requested : path.join(dist, 'index.html');
  res.writeHead(200, { 'Content-Type': ({ '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html' })[path.extname(file)] || 'application/octet-stream' });
  fs.createReadStream(file).pipe(res);
});
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
async function run() {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const base = 'http://127.0.0.1:' + server.address().port;
  fs.mkdirSync(profile, { recursive: true });
  browser = spawn('C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe',
    ['--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--remote-debugging-port=0',
      '--remote-allow-origins=*', '--user-data-dir=' + profile, 'about:blank'], { windowsHide: true, stdio: 'ignore' });
  const portFile = path.join(profile, 'DevToolsActivePort');
  for (let i = 0; !fs.existsSync(portFile) && i < 80; i++) await delay(100);
  assert(fs.existsSync(portFile), 'Browser debug endpoint did not start');
  const port = fs.readFileSync(portFile, 'utf8').split('\n')[0];
  const tabs = await (await fetch('http://127.0.0.1:' + port + '/json/list')).json();
  socket = new WebSocket(tabs.find(tab => tab.type === 'page').webSocketDebuggerUrl);
  await new Promise((resolve, reject) => { socket.addEventListener('open', resolve, { once: true }); socket.addEventListener('error', reject, { once: true }); });
  let id = 0; const pending = new Map();
  socket.addEventListener('message', event => {
    const message = JSON.parse(event.data);
    if (message.id) {
      const promise = pending.get(message.id);
      if (promise) { pending.delete(message.id); message.error ? promise.reject(new Error(JSON.stringify(message.error))) : promise.resolve(message.result); }
    } else if (message.method === 'Runtime.exceptionThrown') errors.push(message.params.exceptionDetails.text);
  });
  send = (method, params = {}) => new Promise((resolve, reject) => {
    const requestId = ++id; pending.set(requestId, { resolve, reject }); socket.send(JSON.stringify({ id: requestId, method, params }));
  });
  const evaluate = async expression => {
    const reply = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true });
    if (reply.exceptionDetails) throw new Error(JSON.stringify(reply.exceptionDetails));
    return reply.result.value;
  };
  const until = async expression => {
    for (let i = 0; i < 100; i++) { if (await evaluate(expression)) return; await delay(100); }
    fs.writeFileSync(path.join(artifactRoot, 'failure.png'), Buffer.from((await send('Page.captureScreenshot')).data, 'base64'));
    throw new Error('UI did not reach: ' + expression + '\n' + await evaluate('document.body.innerText'));
  };
  const enter = async (selector, text) => {
    await evaluate(`(() => { const input = document.querySelector(${JSON.stringify(selector)}); input.value = ${JSON.stringify(text)}; input.dispatchEvent(new Event('input', {bubbles:true})); input.dispatchEvent(new KeyboardEvent('keyup', {key:'Enter', bubbles:true})); })()`);
  };
  const clear = async selector => {
    const parent = `document.querySelector(${JSON.stringify(selector)}).closest('.el-input')`;
    await evaluate(`(${parent}).dispatchEvent(new Event('mouseenter'))`);
    await until(`!!(${parent}).querySelector('.el-input__clear')`);
    await evaluate(`(${parent}).querySelector('.el-input__clear').click()`);
  };
  const button = text => evaluate(`Array.from(document.querySelectorAll('button')).find(b => b.offsetHeight && b.innerText.trim() === ${JSON.stringify(text)}).click()`);
  const choose = async (selector, text) => {
    await evaluate(`document.querySelector(${JSON.stringify(selector)}).querySelector('.el-select__wrapper').click()`);
    const option = `Array.from(document.querySelectorAll('.el-select-dropdown__item')).find(o => o.offsetHeight && o.innerText.trim() === ${JSON.stringify(text)})`;
    await until(`!!(${option})`); await evaluate(`(${option}).click()`);
  };
  await send('Runtime.enable'); await send('Page.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1000, deviceScaleFactor: 1, mobile: false });
  const keyword = 'input[aria-label="搜索素材"]';
  await send('Page.navigate', { url: base + '/assets' });
  await until(`document.querySelectorAll('.asset-item').length === 40`);
  assert.equal(await evaluate(`document.querySelector('${keyword}').disabled`), false);
  await enter(keyword, '西湖'); await until(`document.querySelectorAll('.asset-item').length === 2`);
  assert(requests.some(u => u.searchParams.get('q') === '西湖' && u.searchParams.get('size') === '40'));
  assert.equal(await evaluate(`document.body.innerText.includes('晚霞.jpg')`), true);
  await button('最近'); await until(`document.querySelectorAll('.asset-item').length === 1`);
  assert.equal(requests.at(-1).searchParams.get('recent'), 'true');
  await clear(keyword); await until(`document.querySelectorAll('.asset-item').length === 40`);
  await button('AI 图片'); await enter(keyword, '南浔'); await until(`document.querySelectorAll('.asset-item').length === 1`);
  assert.equal(requests.at(-1).searchParams.get('origin'), 'AI');
  await enter(keyword, '不存在的关键词'); await until(`document.body.innerText.includes('未找到匹配素材')`);
  await clear(keyword); await until(`document.querySelectorAll('.asset-item').length === 2`);
  await button('全部'); await until(`document.querySelectorAll('.asset-item').length === 40`);
  await evaluate(`Array.from(document.querySelectorAll('.el-pager li.number')).find(n => n.innerText === '2').click()`);
  await until(`document.querySelectorAll('.asset-item').length === 32`);
  await enter(keyword, '西湖'); await until(`document.querySelectorAll('.asset-item').length === 2`);
  assert.equal(requests.at(-1).searchParams.get('page'), '0');
  fs.writeFileSync(path.join(artifactRoot, 'assets.png'), Buffer.from((await send('Page.captureScreenshot')).data, 'base64'));
  vectorAvailable = true;
  await send('Page.navigate', { url: base + '/assets' });
  await until(`!!document.querySelector('.search-kind')`);
  await choose('.search-kind', '语义检索'); await enter(keyword, '静谧水乡');
  await until(`document.body.innerText.includes('语义检索找到 1 张图片')`);
  assert(requests.some(u => u.pathname === '/api/assets/vector/search' && u.searchParams.get('query') === '静谧水乡'));
  await send('Page.navigate', { url: base + '/storyboard/8' });
  await until(`Array.from(document.querySelectorAll('button')).some(b => b.innerText.trim() === '从素材库更换图片' && !b.disabled)`);
  await button('从素材库更换图片');
  await until(`document.querySelectorAll('.library-image-card').length === 24`);
  const picker = 'input[aria-label="搜索素材库图片"]';
  await enter(picker, '西湖'); await until(`document.querySelectorAll('.library-image-card').length === 2`);
  assert.equal(requests.at(-1).searchParams.get('size'), '24');
  assert.equal(requests.at(-1).searchParams.get('type'), 'image');
  await enter(picker, '南浔'); await until(`document.querySelectorAll('.library-image-card').length === 1`);
  await evaluate(`Array.from(document.querySelectorAll('.library-filters .el-radio-button')).find(b => b.innerText === 'AI 图片').click()`);
  await choose('.library-review-filter', '未审核');
  await until(`document.querySelectorAll('.library-image-card').length === 1 && !document.querySelector('.library-search-row button').classList.contains('is-loading')`);
  assert.equal(requests.at(-1).searchParams.get('origin'), 'AI');
  assert.equal(requests.at(-1).searchParams.get('license'), 'UNREVIEWED');
  await delay(400);
  fs.writeFileSync(path.join(artifactRoot, 'picker.png'), Buffer.from((await send('Page.captureScreenshot')).data, 'base64'));
  await clear(picker); await until(`document.querySelectorAll('.library-image-card').length === 2`);
  assert.equal(requests.at(-1).searchParams.has('q'), false);
  assert.equal(await evaluate('document.documentElement.scrollWidth > innerWidth + 1'), false);
  assert.deepEqual(errors, []);
  console.log('Asset search UI passed: keyword without vectors, names/descriptions/AI prompts, all-page search, Enter/clear, origin/recent/review filters, page reset, semantic mode, image picker. No project writes or real API calls.');
}
run().catch(error => { console.error(error); process.exitCode = 1; }).finally(async () => {
  if (send && socket?.readyState === WebSocket.OPEN) { try { await send('Browser.close'); } catch {} }
  socket?.close(); server.closeAllConnections(); await new Promise(resolve => server.close(resolve));
  if (browser) { for (let i = 0; browser.exitCode === null && i < 20; i++) await delay(100); if (browser.exitCode === null) browser.kill(); }
  const resolved = path.resolve(profile);
  if (resolved.startsWith(path.resolve(artifactRoot) + path.sep) && path.basename(resolved).startsWith('browser-')) {
    fs.rmSync(resolved, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
  }
});
