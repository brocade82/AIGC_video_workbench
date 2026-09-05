/**
 * 浙江文旅AI生成系统 — 前端交互逻辑
 */

// ============================================================
// 全局状态
// ============================================================
const API_BASE = window.location.origin;
let currentResult = null; // 缓存当前生成结果

// ============================================================
// DOM 元素
// ============================================================
const $ = (sel) => document.querySelector(sel);
const $$ = (sel) => document.querySelectorAll(sel);

const form = $('#generateForm');
const btnGenerate = $('#btnGenerate');
const btnPoster = $('#btnPoster');
const btnLoadExample = $('#btnLoadExample');
const btnClear = $('#btnClear');
const statusBar = $('#statusBar');
const loadingOverlay = $('#loadingOverlay');
const loadingText = $('#loadingText');

// ============================================================
// 初始化
// ============================================================
async function init() {
    await loadOptions();
    bindEvents();
}

// 从后端加载下拉框选项
async function loadOptions() {
    try {
        const res = await fetch(`${API_BASE}/api/options`);
        const json = await res.json();
        if (json.code !== 0) throw new Error('加载选项失败');
        const data = json.data;

        populateSelect('city', data.cities);
        populateSelect('scenic_spot', data.scenic_spots, true);
        populateSelect('theme', data.themes);
        populateSelect('target_audience', data.target_audiences);
        populateSelect('video_style', data.video_styles);
        populateSelect('duration', data.durations);
    } catch (err) {
        console.error('加载选项失败:', err);
        // 使用默认选项作为降级方案
        populateSelect('city', ['杭州','宁波','温州','嘉兴','湖州','绍兴','金华','衢州','舟山','台州','丽水']);
        populateSelect('scenic_spot', ['西湖','雁荡山','乌镇','西塘古镇','普陀山','神仙居','天台山','仙都','江郎山','横店影视城','南浔古镇','西溪国家湿地公园','千岛湖','台州府城','云和梯田'], true);
        populateSelect('theme', ['自然风光','人文历史','非遗文化','美食','综合']);
        populateSelect('target_audience', ['年轻人','家庭亲子','老年人','游客','商务']);
        populateSelect('video_style', ['大气磅礴','唯美抒情','活泼快剪','纪实人文','科技感']);
        populateSelect('duration', ['15s','30s','60s','90s','3min']);
    }
}

function populateSelect(id, options, hasEmpty = false) {
    const select = document.getElementById(id);
    if (!select) return;
    const currentValue = select.value;
    select.innerHTML = '';

    if (hasEmpty) {
        const opt = document.createElement('option');
        opt.value = '';
        opt.textContent = id === 'scenic_spot' ? '不指定（全景介绍）' : '请选择';
        select.appendChild(opt);
    } else if (id !== 'scenic_spot') {
        const opt = document.createElement('option');
        opt.value = '';
        opt.textContent = '请选择';
        select.appendChild(opt);
    }

    options.forEach(text => {
        const opt = document.createElement('option');
        opt.value = text;
        opt.textContent = text;
        select.appendChild(opt);
    });

    // 恢复之前的值
    if (currentValue && [...select.options].some(o => o.value === currentValue)) {
        select.value = currentValue;
    }
}

// ============================================================
// 事件绑定
// ============================================================
function bindEvents() {
    // 表单提交 → 生成视频文案分镜
    form.addEventListener('submit', async (e) => {
        e.preventDefault();
        await handleGenerate();
    });

    // 海报生成按钮
    btnPoster.addEventListener('click', handleGeneratePoster);

    // 加载示例
    btnLoadExample.addEventListener('click', loadExample);

    // 清空
    btnClear.addEventListener('click', clearResults);

    // Tab 切换
    $$('.tab').forEach(tab => {
        tab.addEventListener('click', () => switchTab(tab.dataset.tab));
    });

    // 海报弹窗关闭
    $('.modal-close')?.addEventListener('click', closePosterModal);
    $('.modal-overlay')?.addEventListener('click', closePosterModal);
}

// ============================================================
// 生成流程
// ============================================================
async function handleGenerate() {
    const params = getFormParams();
    if (!params) return;

    showLoading('AI正在检索浙江文旅素材并创作中...');

    try {
        // Step 1: 先检索 RAG 素材
        statusBar.textContent = '正在检索浙江文旅素材...';
        statusBar.className = 'status-bar';

        // Step 2: 调用生成接口
        statusBar.textContent = '统筹智能体策划中...';
        const res = await fetch(`${API_BASE}/api/generate`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(params),
        });

        if (!res.ok) {
            const err = await res.json();
            throw new Error(err.detail || `HTTP ${res.status}`);
        }

        const result = await res.json();
        currentResult = result;
        renderResult(result);
        statusBar.textContent = '✅ 生成完成！';
        statusBar.className = 'status-bar success';

    } catch (err) {
        console.error('生成失败:', err);
        statusBar.textContent = `❌ 生成失败：${err.message}`;
        statusBar.className = 'status-bar error';
    } finally {
        hideLoading();
    }
}

async function handleGeneratePoster() {
    const params = getFormParams();
    if (!params) return;

    // 海报只需要部分参数
    const posterParams = {
        city: params.city,
        scenic_spot: params.scenic_spot,
        theme: params.theme,
        style: '国风',
        custom_materials: params.custom_materials,
    };

    showLoading('正在生成海报文案...');

    try {
        const res = await fetch(`${API_BASE}/api/generate-poster`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(posterParams),
        });

        if (!res.ok) {
            const err = await res.json();
            throw new Error(err.detail || `HTTP ${res.status}`);
        }

        const result = await res.json();
        showPosterModal(result);

    } catch (err) {
        console.error('海报生成失败:', err);
        statusBar.textContent = `❌ 海报生成失败：${err.message}`;
        statusBar.className = 'status-bar error';
    } finally {
        hideLoading();
    }
}

// ============================================================
// 表单处理
// ============================================================
function getFormParams() {
    const city = $('#city').value.trim();
    const scenic_spot = $('#scenic_spot').value.trim();
    const theme = $('#theme').value;
    const target_audience = $('#target_audience').value;
    const video_style = $('#video_style').value;
    const duration = $('#duration').value;
    const custom_materials = $('#custom_materials').value.trim();

    // 基础校验
    const required = { city, theme, target_audience, video_style, duration };
    const labels = { city: '城市', theme: '主题', target_audience: '目标人群', video_style: '视频风格', duration: '视频时长' };

    for (const [key, val] of Object.entries(required)) {
        if (!val) {
            statusBar.textContent = `❌ 请选择「${labels[key]}」`;
            statusBar.className = 'status-bar error';
            return null;
        }
    }

    return { city, scenic_spot, theme, target_audience, video_style, duration, custom_materials };
}

function loadExample() {
    $('#city').value = '杭州';
    $('#scenic_spot').value = '西湖';
    $('#theme').value = '自然风光';
    $('#target_audience').value = '年轻人';
    $('#video_style').value = '唯美抒情';
    $('#duration').value = '30s';
    $('#custom_materials').value = '春天清晨拍摄，重点展示苏堤春晓和断桥，强调柳树、桃花和薄雾';
    statusBar.textContent = '📥 已加载示例参数（杭州·西湖），点击生成即可';
    statusBar.className = 'status-bar success';
}

function clearResults() {
    currentResult = null;
    // 重置分镜Tab
    $('#storyboardContainer').innerHTML = `
        <div class="empty-state">
            <div class="empty-icon">🎬</div>
            <p>填写左侧参数并点击生成</p>
            <p class="empty-hint">系统将基于RAG检索的真实浙江文旅素材<br>自动生成专业视频分镜脚本</p>
        </div>`;
    $('#storyboardHeader').style.display = 'none';
    // 重置文案Tab
    $('#copywritingContent').innerHTML = `
        <div class="empty-state">
            <div class="empty-icon">📝</div>
            <p>生成后将在此显示完整宣传文案</p>
        </div>`;
    // 重置素材Tab
    $('#sourcesContent').innerHTML = `
        <div class="empty-state">
            <div class="empty-icon">📚</div>
            <p>生成后将展示RAG检索到的参考素材</p>
        </div>`;
    statusBar.textContent = '';
    statusBar.className = 'status-bar';
    switchTab('storyboard');
}

// ============================================================
// 结果渲染
// ============================================================
function renderResult(data) {
    renderStoryboard(data);
    renderCopywriting(data);
    renderSources(data.rag_sources || []);
    switchTab('storyboard');
    // 滚动到结果区
    $('#tab-storyboard').scrollIntoView({ behavior: 'smooth', block: 'start' });
}

function renderStoryboard(data) {
    // Header
    $('#storyboardHeader').style.display = 'block';
    $('#videoTitle').textContent = data.title;
    $('#metaDuration').textContent = `⏱ ${data.total_duration}`;
    $('#metaStyle').textContent = `🎨 ${data.style}`;
    $('#metaAudience').textContent = `👥 ${data.target_audience}`;

    // Shots
    const container = $('#storyboardContainer');
    if (!data.storyboard || data.storyboard.length === 0) {
        container.innerHTML = '<div class="empty-state"><p>暂无分镜数据</p></div>';
        return;
    }

    container.innerHTML = data.storyboard.map(shot => `
        <div class="shot-card">
            <div class="shot-number">
                <span class="num">${shot.shot_id}</span>
                <span>/ ${data.storyboard.length}</span>
            </div>
            <div class="shot-meta">
                <span>⏱ ${shot.duration}</span>
                <span>🎥 ${shot.scene_type}</span>
                <span>🔀 ${shot.transition || '切'}</span>
            </div>
            <div class="shot-visual">${escapeHtml(shot.visual_description)}</div>
            <div class="shot-narration">🗣 ${escapeHtml(shot.narration)}</div>
            <div class="shot-bgm">
                <span>🎵 ${escapeHtml(shot.bgm_style)}</span>
            </div>
        </div>
    `).join('');
}

function renderCopywriting(data) {
    const container = $('#copywritingContent');
    container.innerHTML = `<p>${escapeHtml(data.copywriting).replace(/\n/g, '<br>')}</p>`;
}

function renderSources(sources) {
    const container = $('#sourcesContent');
    if (!sources || sources.length === 0) {
        container.innerHTML = '<div class="empty-state"><p>暂无RAG参考素材</p></div>';
        return;
    }

    container.innerHTML = sources.map((s, i) => `
        <div class="source-card">
            <div class="source-name">📌 ${escapeHtml(s.material_name)}</div>
            <div class="source-type">分类：${escapeHtml(s.scene_type)}</div>
            <div class="source-snippet">${escapeHtml(s.snippet)}</div>
        </div>
    `).join('');
}

// ============================================================
// Tab 切换
// ============================================================
function switchTab(tabName) {
    $$('.tab').forEach(t => t.classList.remove('active'));
    $$('.tab-content').forEach(c => c.style.display = 'none');

    const tabBtn = document.querySelector(`[data-tab="${tabName}"]`);
    const tabContent = document.getElementById(`tab-${tabName}`);

    if (tabBtn) tabBtn.classList.add('active');
    if (tabContent) tabContent.style.display = 'block';
}

// ============================================================
// 海报弹窗
// ============================================================
function showPosterModal(data) {
    const content = $('#posterContent');
    content.innerHTML = `
        <div class="poster-field headline">
            <div class="field-label">主标题</div>
            <div class="field-value">${escapeHtml(data.headline)}</div>
        </div>
        <div class="poster-field">
            <div class="field-label">副标题</div>
            <div class="field-value">${escapeHtml(data.subtitle)}</div>
        </div>
        <div class="poster-field">
            <div class="field-label">正文</div>
            <div class="field-value">${escapeHtml(data.body)}</div>
        </div>
        <div class="poster-field">
            <div class="field-label">底部标语</div>
            <div class="field-value">${escapeHtml(data.tagline)}</div>
        </div>
        <div class="poster-field">
            <div class="field-label">风格关键词</div>
            <div class="poster-keywords">
                ${(data.style_keywords || []).map(k => `<span class="kw-tag">${escapeHtml(k)}</span>`).join('')}
            </div>
        </div>
    `;
    $('#posterModal').style.display = 'flex';
}

function closePosterModal() {
    $('#posterModal').style.display = 'none';
}

// ============================================================
// Loading
// ============================================================
function showLoading(text) {
    loadingText.textContent = text;
    loadingOverlay.style.display = 'flex';
    btnGenerate.disabled = true;
    btnPoster.disabled = true;
}

function hideLoading() {
    loadingOverlay.style.display = 'none';
    btnGenerate.disabled = false;
    btnPoster.disabled = false;
}

// ============================================================
// 工具函数
// ============================================================
function escapeHtml(str) {
    if (!str) return '';
    const div = document.createElement('div');
    div.textContent = str;
    return div.innerHTML;
}

// ============================================================
// 键盘快捷键
// ============================================================
document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') {
        closePosterModal();
    }
    // Ctrl+Enter 提交表单
    if (e.ctrlKey && e.key === 'Enter') {
        form.dispatchEvent(new Event('submit'));
    }
});

// ============================================================
// 启动
// ============================================================
init();
