// Local browser check. Every application API request is intercepted; no generation API is contacted.
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const contentCheck = process.argv.includes('--content');
const output = path.resolve('logs/generation-ui');
fs.mkdirSync(output, { recursive: true });
const downloads = path.join(output, `downloads-${Date.now()}`);
fs.mkdirSync(downloads, { recursive: true });

const project = { id: 987654, title: '验证项目·城市慢游', city: '杭州', scenicSpot: '西湖', theme: '自然风光',
  targetAudience: '游客', videoStyle: '唯美抒情', duration: '30s', voiceProvider: 'edge', voiceLanguage: 'zh',
  voiceName: 'zh-CN-YunxiNeural', videoProvider: 'comfyui-cloud-new', aspectRatio: '16:9', outputResolution: '2K',
  fitMode: 'cover', musicProvider: 'funmusic', musicPrompt: '轻柔古筝', musicVolumePercent: 50,
  customMaterials: '人物穿红衣，黄昏逆光，镜头缓慢推进', resultVideoReady: false, status: 'SCRIPT_READY',
  createdAt: '2026-10-05T14:00:00Z', stage2ArchiveId: '100-stage2',
  contentPlan: { core_angle: '沿西湖寻找城市慢生活', emotional_tone: '温暖、宁静', key_elements: ['湖面', '夕照'],
    narrative_rhythm: '慢起→递进→余韵', style_notes: '暖色光线、自然运镜' },
  storyboards: [{ id: 21, sceneNo: 1, shotType: '正片', generationPrompt: 'SAVED original prompt',
    visualPrompt: '黄昏西湖湖面', cameraMovement: '缓慢推进', copywriting: '在湖畔寻找慢生活',
    narration: '在湖畔寻找慢生活', subtitle: '在湖畔寻找慢生活||Discover slow life by the lake.', emotion: '温暖',
    duration: 30, bgmStyle: '轻柔古筝', imageOrigin: 'REAL' }], ragSources: [] };
project.description = '沿着湖岸，寻找城市的慢生活。';
project.videoFps = 24; project.videoSteps = 20; project.videoSeed = -1;
const base = { projectId: project.id, provider: 'comfyui-cloud-new', status: 'COMPLETED', requestSent: true,
  createdAt: '2026-10-05T14:00:00Z', finishedAt: '2026-10-05T14:01:00Z', jobId: 51 };
const records = [
  { ...base, id: '100-stage2', kind: 'STAGE2', provider: 'stage2', input: { custom_materials: project.customMaterials },
    response: { content_plan: project.contentPlan, continuity: { subject: 'lake' }, search_query: '西湖夕照' } },
  { ...base, id: '101-video', kind: 'VIDEO', storyboardId: 21, sceneNo: 1, remoteTaskId: 'cloud-test-51',
    resultPath: 'scene_1.mp4', basis: { imagePath: 'saved-frame.png', generationPrompt: 'SAVED original prompt' },
    input: { prompt: 'ACTUAL final video prompt with constraints', width: 2560, height: 1440,
      referenceImage: 'uploaded-frame.png', workflow: { prompt: { 104: { inputs: { prompt: 'ACTUAL final video prompt with constraints' } }, 15: { inputs: { noise_seed: 1234 } } } } } },
  { ...base, id: '102-voice', kind: 'VOICE', provider: 'edge', storyboardId: 21, sceneNo: 1,
    input: { text: '实际朗读正文', voice: 'zh-CN-YunxiNeural', rate: '+6%', pitch: '+2Hz' } },
  { ...base, id: '103-music', kind: 'MUSIC', provider: 'videodb-music',
    input: { prompt: 'ACTUAL English instrumental music', sourcePrompt: '转换前中文配乐描述', duration: 30 } },
  { ...base, id: '104-reuse', kind: 'VIDEO', storyboardId: 21, sceneNo: 1,
    status: 'REUSED', requestSent: false, reusedFrom: '101-video', createdAt: '2026-10-05T14:02:00Z' }
];
let legacy = false;
let sequence = 0;
let ws;
const pending = new Map();
const errors = [];
const apiRequests = [];
function rpc(method, params = {}) {
  const id = ++sequence;
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject }); ws.send(JSON.stringify({ id, method, params }));
  });
}
async function evaluate(expression) {
  const result = await rpc('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true });
  if (result.exceptionDetails) throw new Error(JSON.stringify(result.exceptionDetails));
  return result.result.value;
}
async function until(expression, message) {
  const end = Date.now() + 12000;
  while (Date.now() < end) {
    if (await evaluate(expression)) return;
    await new Promise(resolve => setTimeout(resolve, 100));
  }
  throw new Error(message);
}
async function clickText(selector, text) {
  const found = await evaluate(`(() => { const item = [...document.querySelectorAll(${JSON.stringify(selector)})].find(e => e.textContent.trim() === ${JSON.stringify(text)}); if (!item) return false; item.click(); return true; })()`);
  assert(found, `Missing element: ${text}`);
}
async function fulfill(event) {
  const url = new URL(event.request.url);
  if (!url.pathname.startsWith('/api/')) {
    await rpc('Fetch.continueRequest', { requestId: event.requestId });
    return;
  }
  apiRequests.push(`${event.request.method} ${url.pathname}`);
  if (!contentCheck && event.request.method !== 'GET' && event.request.method !== 'OPTIONS') {
    errors.push(`Unexpected mutation ${event.request.method} ${url.pathname}`);
  }
  let data = {};
  const p = url.pathname;
  if (contentCheck && event.request.method === 'PUT' && p.endsWith('/content')) {
    const body = JSON.parse(event.request.postData); project.title = body.title; project.description = body.copywriting;
    project.customMaterials = body.originalRequirements; project.contentPlan = body.contentPlan; project.contentNeedsStoryboard = true;
    project.contentSavedAt = '2026-10-06T12:05:00'; data = project;
  } else if (contentCheck && event.request.method === 'POST' && p.endsWith('/content/copywriting')) {
    project.description = '模拟生成：家庭黄昏慢游。'; project.contentNeedsStoryboard = true;
    project.contentSavedAt = project.contentGeneratedAt = '2026-10-06T12:06:00'; data = project;
  } else if (contentCheck && event.request.method === 'POST' && p.endsWith('/content/storyboard')) {
    project.storyboards[0].generationPrompt = 'NEW saved-content storyboard'; project.contentNeedsStoryboard = false;
    project.contentSavedAt = project.storyboardGeneratedAt = '2026-10-06T12:07:00'; data = project;
  } else if (contentCheck && event.request.method === 'PUT' && p.endsWith('/video-settings')) {
    Object.assign(project, JSON.parse(event.request.postData)); data = project;
  } else if (p.endsWith('/system/status')) data = { status: 'ok', ffmpegAvailable: true, textEngineOnline: true };
  else if (p.endsWith('/projects')) data = [{ ...project, storyboardCount: 1,
    ...(legacy ? { contentPlan: {}, stage2ArchiveId: null } : {}) }];
  else if (/\/projects\/987654$/.test(p)) data = { ...project, ...(legacy ? { contentPlan: {}, stage2ArchiveId: null } : {}) };
  else if (p.endsWith('/generation-records')) data = legacy ? [] : records.filter(r =>
    (!url.searchParams.get('kind') || r.kind === url.searchParams.get('kind')) &&
    (!url.searchParams.get('storyboardId') || r.storyboardId === Number(url.searchParams.get('storyboardId'))))
    .slice().sort((a, b) => b.createdAt.localeCompare(a.createdAt) || b.id.localeCompare(a.id))
    .map(({ input, response, basis, ...metadata }) => metadata);
  else if (p.includes('/generation-records/')) data = records.find(r => r.id === p.split('/').pop()) || {};
  else if (p.endsWith('/export-data')) data = { ...project, ...(url.searchParams.get('includeRecords') === 'true' ? { generationRecords: records } : {}) };
  else if (p.endsWith('/assets')) data = [];
  else if (p.endsWith('/media-options')) data = { voiceProviders: [], videoProviders: [], musicProviders: [] };
  else if (p.endsWith('/options')) data = { data: {} };
  await rpc('Fetch.fulfillRequest', { requestId: event.requestId, responseCode: 200,
    responseHeaders: [{ name: 'Content-Type', value: 'application/json; charset=utf-8' },
      { name: 'Access-Control-Allow-Origin', value: '*' }, { name: 'Access-Control-Allow-Headers', value: '*' }],
    body: Buffer.from(JSON.stringify(data)).toString('base64') });
}

async function main() {
  const targets = await (await fetch('http://127.0.0.1:18979/json')).json();
  const target = targets.find(t => t.type === 'page'); assert(target, 'No browser target');
  ws = new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((resolve, reject) => { ws.onopen = resolve; ws.onerror = reject; });
  ws.onmessage = event => {
    const message = JSON.parse(event.data);
    if (message.id) {
      const callback = pending.get(message.id); pending.delete(message.id);
      if (callback) message.error ? callback.reject(new Error(message.error.message)) : callback.resolve(message.result);
    } else if (message.method === 'Fetch.requestPaused') void fulfill(message.params).catch(e => errors.push(e.message));
    else if (message.method === 'Runtime.exceptionThrown') errors.push(JSON.stringify(message.params.exceptionDetails));
  };
  await rpc('Runtime.enable'); await rpc('Page.enable');
  await rpc('Fetch.enable', { patterns: [{ urlPattern: '*://*/api/*' }] });
  await rpc('Browser.setDownloadBehavior', { behavior: 'allow', downloadPath: downloads });
  await rpc('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1000, deviceScaleFactor: 1, mobile: false });
  await rpc('Page.navigate', { url: 'http://127.0.0.1:18978/storyboard/987654' });
  await until(`document.body.innerText.includes('内容策划') && document.querySelector('.field-row textarea')`, 'Workbench failed to load');
  if (contentCheck) { await verifyContent(); return; }
  await evaluate(`document.querySelector('.content-plan > summary').click()`);
  await until(`document.body.innerText.includes('沿西湖寻找城市慢生活')`, 'Content plan missing');
  await clickText('.generation-inputs > summary', '本套分镜的生成记录');
  await until(`document.body.innerText.includes('阶段二完整原始响应')`, 'Raw Stage2 response missing');
  await clickText('.generation-inputs > summary', '背景音乐实际生成输入');
  await until(`document.body.innerText.includes('ACTUAL English instrumental music') && document.body.innerText.includes('转换前中文配乐描述')`, 'Music actual input missing');
  await clickText('.generation-inputs > summary', '当前镜头实际生成输入');
  await until(`document.body.innerText.includes('本次复用已有素材') && document.body.innerText.includes('ACTUAL final video prompt with constraints')`, 'Reuse source link missing');
  const screenshot = await rpc('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false });
  fs.writeFileSync(path.join(output, 'desktop.png'), Buffer.from(screenshot.data, 'base64'));
  assert(await evaluate(`document.documentElement.scrollWidth <= innerWidth`), 'Desktop horizontal overflow');

  await evaluate(`(() => { const field = [...document.querySelectorAll('.field-row')].find(e => e.textContent.includes('英文视频生成提示词')); const input = field.querySelector('textarea'); Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value').set.call(input, 'DRAFT changed prompt'); input.dispatchEvent(new Event('input', {bubbles: true})); })()`);
  await clickText('button', '导出分镜 JSON');
  await until(`document.querySelector('.el-dialog')?.innerText.includes('后端已保存分镜')`, 'Export dialog missing');
  await clickText('.el-checkbox__label', '附带实际生成记录与阶段二原始响应');
  await clickText('.el-dialog button', '导出 JSON');
  await until(`!document.querySelector('.el-dialog') || !document.querySelector('.el-dialog').offsetParent`, 'Saved export did not finish');
  await clickText('button', '导出分镜 JSON');
  await clickText('.el-radio__label', '当前编辑草稿');
  await clickText('.el-dialog button', '导出 JSON');
  const end = Date.now() + 8000;
  let exported = [];
  while (Date.now() < end) {
    exported = fs.readdirSync(downloads).filter(n => n.endsWith('.json')).map(n => JSON.parse(fs.readFileSync(path.join(downloads, n), 'utf8')));
    if (exported.some(d => d.source === 'saved') && exported.some(d => d.source === 'draft')) break;
    await new Promise(resolve => setTimeout(resolve, 100));
  }
  const saved = exported.find(d => d.source === 'saved'), draft = exported.find(d => d.source === 'draft');
  assert(saved && draft, 'Both export files must exist');
  assert.equal(saved.storyboard[0].generationPrompt, 'SAVED original prompt');
  assert.equal(draft.storyboard[0].generationPrompt, 'DRAFT changed prompt');
  assert.equal(saved.params.outputResolution, '2K'); assert.equal(saved.generation_records.length, 5);
  assert(saved.generation_records.some(r => r.response?.continuity));

  await rpc('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 1, mobile: true });
  await evaluate(`document.querySelector('.content-plan').scrollIntoView()`);
  await new Promise(resolve => setTimeout(resolve, 300));
  assert(await evaluate(`document.documentElement.scrollWidth <= innerWidth`), 'Mobile horizontal overflow');
  const mobile = await rpc('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false });
  fs.writeFileSync(path.join(output, 'mobile.png'), Buffer.from(mobile.data, 'base64'));

  legacy = true;
  await evaluate(`document.documentElement.dataset.reloadCheck = 'pending'`);
  await rpc('Page.reload');
  await until(`!document.documentElement.dataset.reloadCheck && document.querySelector('.content-plan')?.textContent.includes('尚未保存有效策划')`, 'Legacy page failed to load');
  await evaluate(`document.querySelector('.content-plan > summary').click()`);
  await until(`document.body.innerText.includes('暂无策划摘要')`, 'Legacy missing-plan label missing');
  await clickText('.generation-inputs > summary', '当前镜头实际生成输入');
  await until(`document.body.innerText.includes('旧素材没有实际请求记录')`, 'Legacy missing-record label missing');
  assert.equal(errors.length, 0, JSON.stringify(errors));
  assert(apiRequests.every(r => r.startsWith('GET ') || r.startsWith('OPTIONS ')), 'No application mutations allowed');
  console.log(JSON.stringify({ passed: true, checks: ['content plan', 'raw Stage2', 'translated music', 'reuse link', 'saved/draft export', 'desktop/mobile layout', 'legacy labels'], apiRequests: apiRequests.length }));
}

async function setInput(selector, value) {
  assert(await evaluate(`(() => { const input = document.querySelector(${JSON.stringify(selector)}); if (!input) return false; const prototype = input instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype; Object.getOwnPropertyDescriptor(prototype, 'value').set.call(input, ${JSON.stringify(value)}); input.dispatchEvent(new Event('input', {bubbles:true})); input.dispatchEvent(new Event('change', {bubbles:true})); return true; })()`), `Missing input ${selector}`);
}
async function option(text) {
  await until(`Array.from(document.querySelectorAll('.el-select-dropdown__item')).some(e => e.offsetParent && e.textContent.trim() === ${JSON.stringify(text)})`, `Option did not open ${text}`);
  const found = await evaluate(`(() => { const item = [...document.querySelectorAll('.el-select-dropdown__item')].find(e => e.offsetParent && e.textContent.trim() === ${JSON.stringify(text)}); if (!item) return false; item.click(); return true; })()`);
  assert(found, `Missing option ${text}`);
}
async function imageCheck(name) {
  assert(await evaluate('document.documentElement.scrollWidth <= innerWidth'), `Overflow ${name}`);
  const shot = await rpc('Page.captureScreenshot', {format:'png', captureBeyondViewport:false});
  fs.writeFileSync(path.join(output, name + '.png'), Buffer.from(shot.data,'base64'));
}
async function verifyContent() {
  assert(await evaluate(`!document.querySelector('.content-plan').open && !document.body.innerText.includes('重做整套分镜方案')`), 'Duplicate planning action remains');
  await until(`document.querySelector('.long-field textarea')?.clientHeight >= 150`, 'Prompt editor is still too small');
  await evaluate(`document.querySelector('.long-field .text-tools button').click()`);
  await until(`document.querySelector('.el-dialog')?.innerText.includes('英文视频生成提示词')`, 'Expanded editor missing');
  await until(`document.querySelector('.el-dialog textarea')?.clientHeight >= 300 && getComputedStyle(document.querySelector('.el-overlay')).opacity === '1'`, 'Expanded editor layout did not settle');
  await new Promise(resolve => setTimeout(resolve, 400));
  await imageCheck('expanded-shot-editor');
  await setInput('.el-dialog textarea', 'Cancel this draft');
  await clickText('.el-dialog button','取消');
  await until(`!document.querySelector('.el-overlay')?.offsetParent`, 'Editor did not close');
  assert.equal(await evaluate(`document.querySelector('.long-field textarea').value`), 'SAVED original prompt');
  await evaluate(`document.querySelector('.long-field .text-tools button').click()`);
  await until(`document.querySelector('.el-dialog textarea')?.offsetParent`, 'Editor did not reopen');
  await setInput('.el-dialog textarea', 'Expanded applied draft');
  await clickText('.el-dialog button','应用到编辑区');
  await until(`!document.querySelector('.el-overlay')?.offsetParent && document.querySelector('.long-field textarea')?.value === 'Expanded applied draft'`, 'Expanded draft not applied');
  await setInput('.long-field textarea', 'SAVED original prompt');
  await evaluate(`document.querySelector('.long-field').scrollIntoView()`);
  await imageCheck('large-shot-editor');
  await clickText('.toolbar button', '策划与文案');
  await until(`document.querySelector('.content-page textarea')?.value === ${JSON.stringify(project.customMaterials)}`, 'Content page not loaded');
  assert(!apiRequests.some(r=>r.startsWith('POST ')), 'Planning navigation unexpectedly generated content');
  await setInput('.plan-edit-grid textarea', '家庭黄昏慢游');
  const copySelector = '.content-page .band:nth-child(2) textarea';
  await evaluate(`(() => { const item = [...document.querySelectorAll('.content-page .band')].find(e => e.querySelector('h3')?.textContent === '完整宣传文案'); const input = item.querySelector('textarea'); input.id = 'copy-check'; })()`);
  await setInput('#copy-check', '用户保存的完整文案/shot/黄昏湖畔');
  await until(`document.body.innerText.includes('有未保存的编辑')`, 'Dirty state missing');
  await clickText('.content-actions button','保存修改');
  await until(`document.body.innerText.includes('策划或文案已更新，当前分镜尚未更新') && !document.body.innerText.includes('有未保存的编辑')`, 'Saved content not reflected');
  assert(await evaluate(`document.querySelector('.content-times')?.innerText.includes('2026-10-06 12:05')`), 'Content save time missing');
  assert.equal(project.contentPlan.core_angle,'家庭黄昏慢游');
  assert.equal(project.description,'用户保存的完整文案/shot/黄昏湖畔');
  assert.equal(project.storyboards[0].generationPrompt,'SAVED original prompt');
  await clickText('.content-page button','生成文案');
  await until(`document.querySelector('.el-message-box')?.innerText.includes('生成完整文案')`,'Copy confirmation missing');
  await clickText('.el-message-box button','确认生成');
  await until(`document.querySelector('#copy-check')?.value === '模拟生成：家庭黄昏慢游。'`,'Generated copy did not load');
  assert(await evaluate(`document.querySelector('.content-times')?.innerText.includes('2026-10-06 12:06')`), 'Copy generation time missing');
  assert.equal(project.storyboards[0].generationPrompt,'SAVED original prompt');
  await clickText('.content-page button','生成分镜');
  await until(`document.querySelector('.el-message-box')?.innerText.includes('覆盖镜头编辑')`,'Storyboard confirmation missing');
  await clickText('.el-message-box button','确认生成');
  await until(`!document.body.innerText.includes('策划或文案已更新，当前分镜尚未更新') && !document.body.innerText.includes('正在生成，请稍候')`,'Storyboard generation failed');
  assert(await evaluate(`document.querySelector('.content-times')?.innerText.includes('2026-10-06 12:07')`), 'Storyboard generation time missing');
  assert.equal(project.storyboards[0].generationPrompt,'NEW saved-content storyboard');
  await clickText('.content-actions button','导出文案 TXT');
  await clickText('.content-actions button','导出策划 JSON');
  const end = Date.now()+5000;
  while(Date.now()<end) {
    const completed = fs.readdirSync(downloads);
    if (completed.some(name=>name.endsWith('.json')) && completed.some(name=>name.endsWith('.txt'))) break;
    await new Promise(resolve=>setTimeout(resolve,100));
  }
  const names = fs.readdirSync(downloads);
  const json = names.find(name=>name.endsWith('.json')); const txt=names.find(name=>name.endsWith('.txt'));
  assert(json && txt,'Content exports missing');
  assert.equal(JSON.parse(fs.readFileSync(path.join(downloads,json),'utf8')).contentPlan.core_angle,'家庭黄昏慢游');
  assert(fs.readFileSync(path.join(downloads,txt),'utf8').includes('模拟生成：家庭黄昏慢游。'));
  await evaluate('document.querySelector(".content-page").scrollIntoView()');
  await new Promise(resolve => setTimeout(resolve, 3200));
  await imageCheck('content-desktop');
  await rpc('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true});
  await until(`document.querySelector('.sidebar')?.classList.contains('collapsed')`, 'Mobile navigation did not collapse');
  await new Promise(resolve => setTimeout(resolve, 400));
  await imageCheck('content-mobile');
  await rpc('Emulation.setDeviceMetricsOverride',{width:1440,height:1000,deviceScaleFactor:1,mobile:false});
  await clickText('.content-actions button','进入分镜工作台');
  await until(`document.querySelector('.video-settings > summary')`,'Technical settings missing');
  await evaluate(`document.querySelector('.video-settings > summary').click()`);
  await evaluate(`document.querySelector('.technical-grid .el-form-item:nth-child(1) .el-select__wrapper').click()`);
  await option('30 FPS');
  await setInput('.technical-grid .el-form-item:nth-child(2) input','28');
  await evaluate(`document.querySelector('.technical-grid .el-form-item:nth-child(3) .el-select__wrapper').click()`);
  await option('固定种子');
  await setInput('.technical-grid .el-form-item:nth-child(4) input','123');
  await clickText('.video-settings button','保存技术参数');
  await until(`document.querySelector('.video-settings summary').innerText.includes('30 FPS · 28 步 · 种子 123')`,'Technical settings did not persist');
  assert.equal(project.videoFps,30); assert.equal(project.videoSteps,28); assert.equal(project.videoSeed,123);
  await evaluate(`document.querySelector('.video-settings').scrollIntoView()`); await imageCheck('technical-settings');
  await evaluate(`document.querySelector('.content-plan > summary').click()`);
  assert(await evaluate(`document.querySelector('.content-plan .content-times')?.innerText.includes('2026-10-06 12:07')`), 'Workbench time not synchronized');
  project.contentPlan = { core_angle: '', emotional_tone: '', key_elements: [], narrative_rhythm: '', style_notes: '' };
  project.contentSavedAt = project.contentGeneratedAt = project.storyboardGeneratedAt = null;
  await rpc('Page.reload');
  await until(`document.querySelector('.content-plan')?.textContent.includes('尚未保存有效策划')`, 'Empty legacy plan still appears as provided');
  await evaluate(`document.querySelector('.content-plan > summary').click()`);
  assert(await evaluate(`!document.querySelector('.content-plan dl') && document.querySelector('.content-plan .content-times')?.innerText.includes('暂无记录')`), 'Empty plan or legacy timestamps are misleading');
  await clickText('.toolbar button', '策划与文案');
  await until(`document.querySelector('.content-page .plan-edit-grid textarea')?.value === ''`, 'Empty plan editor did not load');
  await clickText('.content-actions button', '保存修改');
  await until(`document.querySelector('.content-page .content-times')?.innerText.includes('2026-10-06 12:05') && document.querySelector('.save-state')?.textContent === '内容已保存'`, 'Empty plan did not save');
  assert.deepEqual(project.contentPlan, {}, 'Blank fields must be submitted as an empty plan');
  assert.equal(errors.length,0,JSON.stringify(errors));
  assert(apiRequests.every(r=>r.startsWith('GET ') || r.startsWith('OPTIONS ') || /^PUT .*\/(content|video-settings)$/.test(r) || /^POST .*\/content\/(copywriting|storyboard)$/.test(r)),'Unexpected API mutation');
  console.log(JSON.stringify({passed:true,checks:['expanded text editor','content persistence','copy without shot replacement','saved content storyboard','TXT/JSON exports','desktop/mobile layout','technical settings save'],apiRequests:apiRequests.length}));
}
main().catch(async error => {
  console.error(error);
  console.error(JSON.stringify({ errors, apiRequests, body: ws?.readyState === WebSocket.OPEN ? await evaluate('document.body.innerText.slice(0, 1200)') : '' }));
  process.exitCode = 1;
}).finally(async () => {
  if (ws?.readyState === WebSocket.OPEN) { await rpc('Browser.close').catch(() => {}); ws.close(); }
});
