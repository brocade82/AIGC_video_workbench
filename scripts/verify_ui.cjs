const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const edge = 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe';
const root = path.resolve(__dirname, '..');
const shots = path.join(root, 'docs', 'screenshots');
const uiBase = process.env.UI_URL || 'http://127.0.0.1:5173';
fs.mkdirSync(shots, { recursive: true });

(async () => {
  const browser = await chromium.launch({
    headless: true,
    executablePath: edge,
    args: ['--no-sandbox', '--disable-gpu']
  });
  const errors = [];

  async function capture(page, name, width, height) {
    await page.setViewportSize({ width, height });
    await page.goto(uiBase, { waitUntil: 'networkidle', timeout: 30000 });
    await page.waitForTimeout(1200);
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
    const text = await page.evaluate(() => document.body.innerText.slice(0, 80).replace(/\n/g, ' '));
    await page.screenshot({ path: path.join(shots, name), fullPage: false });
    console.log(`${name}: overflow=${overflow} :: ${text}`);
  }

  const desktop = await browser.newPage();
  desktop.on('console', (msg) => {
    if (msg.type() === 'error') errors.push(`console: ${msg.text()}`);
  });
  desktop.on('pageerror', (err) => errors.push(`pageerror: ${err.message}`));
  await capture(desktop, 'vue_create_desktop.png', 1440, 900);
  await desktop.click('text=分镜工作台');
  await desktop.waitForTimeout(1200);
  await desktop.screenshot({ path: path.join(shots, 'vue_workbench_desktop.png') });
  await desktop.click('text=任务中心');
  await desktop.waitForTimeout(900);
  await desktop.screenshot({ path: path.join(shots, 'vue_tasks_desktop.png') });
  const liveCounts = await desktop.evaluate(() => ({
    taskRows: document.querySelectorAll('.task-table .el-table__row').length,
    assetCards: document.querySelectorAll('.asset-item').length
  }));
  console.log('live counts:', JSON.stringify(liveCounts));
  await desktop.click('text=成片管理');
  await desktop.waitForTimeout(900);
  await desktop.screenshot({ path: path.join(shots, 'vue_videos_desktop.png') });
  await desktop.click('text=合规中心');
  await desktop.waitForTimeout(900);
  await desktop.screenshot({ path: path.join(shots, 'vue_compliance_desktop.png') });
  await desktop.close();

  const mobile = await browser.newPage();
  mobile.on('console', (msg) => {
    if (msg.type() === 'error') errors.push(`console: ${msg.text()}`);
  });
  mobile.on('pageerror', (err) => errors.push(`pageerror: ${err.message}`));
  await capture(mobile, 'vue_create_mobile.png', 390, 844);
  await mobile.click('text=任务中心');
  await mobile.waitForTimeout(1000);
  await mobile.screenshot({ path: path.join(shots, 'vue_tasks_mobile.png') });
  await mobile.close();

  await browser.close();
  console.log('errors:', errors.length ? errors.join('\n') : 'none');
  if (errors.length) process.exitCode = 1;
})();
