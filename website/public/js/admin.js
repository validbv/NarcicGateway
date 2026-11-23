/**
 * Narcic Gateway Admin Dashboard Application
 */

let trendChartInstance = null;
let pieChartInstance = null;
let selectedFile = null;
let adminReleases = [];

document.addEventListener('DOMContentLoaded', () => {
  checkAuth();
  setupDropZone();
});

function getAuthHeader() {
  const token = localStorage.getItem('narcic_token');
  return token ? { 'Authorization': `Bearer ${token}` } : {};
}

function adminFetch(url, options = {}) {
  const headers = {
    ...getAuthHeader(),
    ...(options.headers || {})
  };
  return fetch(url, { ...options, headers });
}

/**
 * Check Authentication Status
 */
async function checkAuth() {
  try {
    const res = await adminFetch('/api/admin/me');
    if (res.ok) {
      showDashboard();
    } else {
      localStorage.removeItem('narcic_token');
      showLogin();
    }
  } catch (err) {
    showLogin();
  }
}

function showLogin() {
  document.getElementById('loginView').classList.remove('hidden');
  document.getElementById('dashboardView').classList.add('hidden');
  if (window.lucide) lucide.createIcons();
}

function showDashboard() {
  document.getElementById('loginView').classList.add('hidden');
  document.getElementById('dashboardView').classList.remove('hidden');
  if (window.lucide) lucide.createIcons();
  loadStats();
  loadAdminReleases();
  loadSettings();
}

/**
 * Login Handler
 */
async function handleLogin(e) {
  e.preventDefault();
  const username = document.getElementById('loginUsername').value.trim();
  const password = document.getElementById('loginPassword').value;
  const errorElem = document.getElementById('loginError');
  const submitBtn = document.getElementById('loginSubmitBtn');

  errorElem.classList.add('hidden');
  submitBtn.disabled = true;
  submitBtn.innerHTML = `در حال ورود...`;

  try {
    const res = await fetch('/api/admin/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password })
    });

    const data = await res.json();

    if (res.ok && data.success) {
      if (data.token) {
        localStorage.setItem('narcic_token', data.token);
      }
      showToast('ورود با موفقیت انجام شد.');
      showDashboard();
    } else {
      errorElem.innerText = data.error || 'خطا در ورود.';
      errorElem.classList.remove('hidden');
    }
  } catch (err) {
    errorElem.innerText = 'خطای ارتباط با سرور.';
    errorElem.classList.remove('hidden');
  } finally {
    submitBtn.disabled = false;
    submitBtn.innerHTML = `<i data-lucide="log-in" class="w-4 h-4"></i><span>ورود امن به پنل</span>`;
    if (window.lucide) lucide.createIcons();
  }
}

/**
 * Logout Handler
 */
async function handleLogout() {
  try {
    await adminFetch('/api/admin/logout', { method: 'POST' });
  } catch {}
  localStorage.removeItem('narcic_token');
  showLogin();
  showToast('خروج انجام شد.');
}

/**
 * Admin Tab Navigation
 */
function switchAdminTab(tabName) {
  const tabs = ['overview', 'upload', 'releases', 'settings'];

  tabs.forEach(t => {
    const content = document.getElementById(`tabContent-${t}`);
    const btn = document.getElementById(`adm-tab-${t}`);
    if (content) content.classList.add('hidden');
    if (btn) {
      btn.className = 'admin-tab px-4 py-2.5 rounded-xl text-xs sm:text-sm font-semibold text-gray-400 hover:text-white flex items-center gap-2';
    }
  });

  const activeContent = document.getElementById(`tabContent-${tabName}`);
  const activeBtn = document.getElementById(`adm-tab-${tabName}`);

  if (activeContent) activeContent.classList.remove('hidden');
  if (activeBtn) {
    activeBtn.className = 'admin-tab px-4 py-2.5 rounded-xl text-xs sm:text-sm font-bold flex items-center gap-2 bg-cyan-500 text-black shadow-[0_0_15px_rgba(0,240,255,0.4)]';
  }

  if (window.lucide) lucide.createIcons();

  if (tabName === 'overview') {
    loadStats();
  } else if (tabName === 'releases') {
    if (adminReleases && adminReleases.length > 0) {
      renderReleasesTable();
    }
    loadAdminReleases();
  } else if (tabName === 'settings') {
    loadSettings();
  }
}

/**
 * Load Dashboard Stats & Charts
 */
async function loadStats() {
  try {
    const res = await adminFetch('/api/admin/stats');
    if (!res.ok) {
      if (res.status === 401) showLogin();
      return;
    }
    const stats = await res.json();

    // Summary Cards
    document.getElementById('statTotalDownloads').innerText = stats.totalDownloads.toLocaleString();
    document.getElementById('statTodayDownloads').innerText = stats.todayDownloads.toLocaleString();
    document.getElementById('statTotalReleases').innerText = stats.totalReleases.toLocaleString();
    document.getElementById('statDiskUsage').innerText = formatBytesAdmin(stats.totalUploadSizeBytes || 0);

    // Host Metrics
    if (stats.system) {
      document.getElementById('sysNodeVer').innerText = stats.system.nodeVersion || '-';
      document.getElementById('sysRam').innerText = `${stats.system.memory.used} / ${stats.system.memory.total} (${stats.system.memory.usagePercent}%)`;
      document.getElementById('sysArch').innerText = `${stats.system.platform} (${stats.system.arch})`;
      
      const upHours = Math.floor(stats.system.uptimeSeconds / 3600);
      const upMins = Math.floor((stats.system.uptimeSeconds % 3600) / 60);
      document.getElementById('sysUptime').innerText = `${upHours} ساعت و ${upMins} دقیقه`;
    }

    // Render Charts
    renderDailyTrendChart(stats.dailyStats || {});
    renderPlatformPieChart(stats.platformBreakdown || {});

    // Render Recent Logs
    renderLogsTable(stats.recentLogs || []);

  } catch (err) {
    console.error('Failed to load stats:', err);
  }
}

/**
 * Render Daily Trend Chart (Chart.js)
 */
function renderDailyTrendChart(dailyData) {
  const canvas = document.getElementById('downloadsTrendChart');
  if (!canvas) return;

  const dates = Object.keys(dailyData).sort();
  const counts = dates.map(d => dailyData[d]);

  if (trendChartInstance) {
    trendChartInstance.destroy();
  }

  const ctx = canvas.getContext('2d');
  const gradient = ctx.createLinearGradient(0, 0, 0, 250);
  gradient.addColorStop(0, 'rgba(0, 240, 255, 0.4)');
  gradient.addColorStop(1, 'rgba(0, 240, 255, 0)');

  trendChartInstance = new Chart(ctx, {
    type: 'line',
    data: {
      labels: dates.length ? dates : ['امروز'],
      datasets: [{
        label: 'تعداد دانلود',
        data: counts.length ? counts : [0],
        borderColor: '#00f0ff',
        backgroundColor: gradient,
        borderWidth: 2.5,
        fill: true,
        tension: 0.35,
        pointBackgroundColor: '#00f0ff',
        pointRadius: 4,
        pointHoverRadius: 6
      }]
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
      plugins: {
        legend: { display: false }
      },
      scales: {
        x: {
          grid: { color: 'rgba(255, 255, 255, 0.05)' },
          ticks: { color: '#9ca3af', font: { family: 'Vazirmatn', size: 10 } }
        },
        y: {
          grid: { color: 'rgba(255, 255, 255, 0.05)' },
          ticks: { color: '#9ca3af', font: { family: 'Vazirmatn', size: 10 } },
          beginAtZero: true
        }
      }
    }
  });
}

/**
 * Render Platform Breakdown Pie Chart
 */
function renderPlatformPieChart(platformData) {
  const canvas = document.getElementById('platformPieChart');
  if (!canvas) return;

  if (pieChartInstance) {
    pieChartInstance.destroy();
  }

  const ctx = canvas.getContext('2d');
  const labels = ['اندروید', 'ویندوز', 'لینوکس', 'مک'];
  const data = [
    platformData.android || 0,
    platformData.windows || 0,
    platformData.linux || 0,
    platformData.macos || 0
  ];

  pieChartInstance = new Chart(ctx, {
    type: 'doughnut',
    data: {
      labels,
      datasets: [{
        data,
        backgroundColor: ['#00e676', '#0070f3', '#ffd60a', '#a855f7'],
        borderColor: '#07080d',
        borderWidth: 3
      }]
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
      plugins: {
        legend: {
          position: 'bottom',
          labels: { color: '#d1d5db', font: { family: 'Vazirmatn', size: 11 } }
        }
      },
      cutout: '70%'
    }
  });
}

/**
 * Render Logs Table
 */
function renderLogsTable(logs) {
  const tbody = document.getElementById('logsTableBody');
  if (!tbody) return;

  if (!logs || logs.length === 0) {
    tbody.innerHTML = `<tr><td colspan="5" class="py-6 text-center text-gray-500">تاکنون دانلودی ثبت نشده است.</td></tr>`;
    return;
  }

  tbody.innerHTML = logs.map(l => {
    const timeStr = new Date(l.timestamp).toLocaleTimeString('fa-IR', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
    const dateStr = new Date(l.timestamp).toLocaleDateString('fa-IR');
    return `
      <tr class="hover:bg-white/5 transition-colors">
        <td class="py-2.5 uppercase font-bold text-cyan-400">${escapeHtml(l.platform)}</td>
        <td class="py-2.5 font-bold">${escapeHtml(l.version)}</td>
        <td class="py-2.5 text-gray-400">${escapeHtml(l.ipMasked)}</td>
        <td class="py-2.5 text-gray-400 max-w-xs truncate" title="${escapeHtml(l.userAgent)}">${escapeHtml(l.userAgent)}</td>
        <td class="py-2.5 text-gray-500 text-[11px]">${dateStr} ${timeStr}</td>
      </tr>
    `;
  }).join('');
}

/**
 * Drag & Drop Setup
 */
function setupDropZone() {
  const dropZone = document.getElementById('dropZone');
  const fileInput = document.getElementById('releaseFileInput');

  if (!dropZone || !fileInput) return;

  dropZone.addEventListener('click', () => fileInput.click());

  ['dragenter', 'dragover'].forEach(eventName => {
    dropZone.addEventListener(eventName, e => {
      e.preventDefault();
      dropZone.classList.add('border-cyan-400', 'bg-cyan-950/20');
    });
  });

  ['dragleave', 'drop'].forEach(eventName => {
    dropZone.addEventListener(eventName, e => {
      e.preventDefault();
      dropZone.classList.remove('border-cyan-400', 'bg-cyan-950/20');
    });
  });

  dropZone.addEventListener('drop', e => {
    if (e.dataTransfer.files && e.dataTransfer.files[0]) {
      fileInput.files = e.dataTransfer.files;
      handleFileSelect({ target: fileInput });
    }
  });
}

/**
 * File Selection & Auto-Fill Detection
 */
function handleFileSelect(e) {
  const file = e.target.files[0];
  if (!file) return;

  selectedFile = file;

  // Update Display
  const display = document.getElementById('fileInfoDisplay');
  display.innerHTML = `
    <div class="text-sm font-bold text-cyan-400 flex items-center justify-center gap-2">
      <i data-lucide="file-check" class="w-4 h-4"></i>
      <span>${escapeHtml(file.name)}</span>
    </div>
    <div class="text-xs text-gray-400 mt-1 font-mono">${formatBytesAdmin(file.size)}</div>
  `;
  if (window.lucide) lucide.createIcons();

  // Smart Autofill based on filename
  const name = file.name.toLowerCase();
  const upTitle = document.getElementById('upTitle');
  const upVersion = document.getElementById('upVersion');
  const upPlatform = document.getElementById('upPlatform');
  const upArch = document.getElementById('upArch');

  // Try extracting version
  const verMatch = file.name.match(/v?(\d+\.\d+\.\d+)/i);
  if (verMatch && upVersion && !upVersion.value) {
    upVersion.value = verMatch[1];
  }

  // Detect platform & arch
  if (name.endsWith('.apk')) {
    upPlatform.value = 'android';
    if (name.includes('arm64')) {
      upArch.value = 'arm64-v8a';
      if (!upTitle.value) upTitle.value = `نرسیس گیت‌وی اندروید (ARM64)`;
    } else if (name.includes('armeabi')) {
      upArch.value = 'armeabi-v7a';
      if (!upTitle.value) upTitle.value = `نرسیس گیت‌وی اندروید (ARMv7)`;
    } else {
      upArch.value = 'universal';
      if (!upTitle.value) upTitle.value = `نرسیس گیت‌وی رسمی اندروید (Universal)`;
    }
  } else if (name.endsWith('.msi') || (name.endsWith('.zip') && name.includes('win'))) {
    upPlatform.value = 'windows';
    upArch.value = 'x86_64';
    if (!upTitle.value) upTitle.value = `نرسیس گیت‌وی دسکتاپ ویندوز`;
  } else if (name.endsWith('.appimage') || name.endsWith('.deb') || name.endsWith('.rpm')) {
    upPlatform.value = 'linux';
    upArch.value = 'x86_64';
    if (!upTitle.value) upTitle.value = `نرسیس گیت‌وی نسخه لینوکس`;
  } else if (name.endsWith('.dmg')) {
    upPlatform.value = 'macos';
    upArch.value = 'dmg';
    if (!upTitle.value) upTitle.value = `نرسیس گیت‌وی برای مک (macOS)`;
  }
}

/**
 * Handle Upload Form Submit (with real progress bar)
 */
function handleUploadSubmit(e) {
  e.preventDefault();

  if (!selectedFile) {
    alert('لطفاً یک فایل برای آپلود انتخاب کنید.');
    return;
  }

  const formData = new FormData();
  formData.append('file', selectedFile);
  formData.append('title', document.getElementById('upTitle').value);
  formData.append('version', document.getElementById('upVersion').value);
  formData.append('platform', document.getElementById('upPlatform').value);
  formData.append('arch', document.getElementById('upArch').value);
  formData.append('releaseType', document.getElementById('upReleaseType').value);
  formData.append('changelog', document.getElementById('upChangelog').value);
  formData.append('isLatest', document.getElementById('upIsLatest').checked);
  formData.append('isVisible', document.getElementById('upIsVisible').checked);

  const progressContainer = document.getElementById('uploadProgressBarContainer');
  const progressBar = document.getElementById('uploadProgressBar');
  const progressPercent = document.getElementById('uploadProgressPercent');
  const progressStatus = document.getElementById('uploadProgressStatus');
  const submitBtn = document.getElementById('uploadSubmitBtn');

  progressContainer.classList.remove('hidden');
  submitBtn.disabled = true;
  progressBar.style.width = '0%';
  progressPercent.innerText = '0%';
  progressStatus.innerText = 'در حال ارسال فایل به سرور...';

  const xhr = new XMLHttpRequest();
  xhr.open('POST', '/api/admin/releases', true);
  const token = localStorage.getItem('narcic_token');
  if (token) {
    xhr.setRequestHeader('Authorization', `Bearer ${token}`);
  }

  xhr.upload.onprogress = event => {
    if (event.lengthComputable) {
      const percent = Math.round((event.loaded / event.total) * 100);
      progressBar.style.width = `${percent}%`;
      progressPercent.innerText = `${percent}% (${formatBytesAdmin(event.loaded)} / ${formatBytesAdmin(event.total)})`;
      if (percent >= 100) {
        progressStatus.innerText = 'فایل دریافت شد. در حال محاسبه هش SHA-256 و ذخیره در دیتابیس...';
      }
    }
  };

  xhr.onload = () => {
    submitBtn.disabled = false;
    progressContainer.classList.add('hidden');

    if (xhr.status === 200 || xhr.status === 201) {
      showToast('نسخه جدید با موفقیت آپلود و منتشر گردید.');
      document.getElementById('uploadForm').reset();
      selectedFile = null;
      document.getElementById('fileInfoDisplay').innerHTML = `
        <p class="text-sm font-bold text-white">فایل را به اینجا بکشید یا برای انتخاب کلیک کنید</p>
        <p class="text-xs text-gray-500 mt-1">فرمت‌های مجاز: APK, MSI, ZIP, AppImage, DEB, RPM, DMG, TAR.GZ</p>
      `;
      switchAdminTab('releases');
    } else {
      try {
        const err = JSON.parse(xhr.responseText);
        alert('خطا در آپلود: ' + (err.error || 'ناشناخته'));
      } catch {
        alert('خطای سرور در آپلود فایل.');
      }
    }
  };

  xhr.onerror = () => {
    submitBtn.disabled = false;
    progressContainer.classList.add('hidden');
    alert('ارتباط با سرور در حین آپلود قطع شد.');
  };

  xhr.send(formData);
}

/**
 * Load Releases Table & Fast Render
 */
function renderReleasesTable() {
  const tbody = document.getElementById('releasesTableBody');
  if (!tbody) return;

  if (!adminReleases || adminReleases.length === 0) {
    tbody.innerHTML = `<tr><td colspan="7" class="py-8 text-center text-slate-300 font-medium">هیچ فایلی هنوز ثبت نشده است. از تب «بارگذاری و آپلود فایل جدید» فایل اضافه کنید.</td></tr>`;
    return;
  }

  tbody.innerHTML = adminReleases.map(rel => {
    const downloadUrl = `${window.location.origin}/api/download/${rel.id}`;
    return `
      <tr class="hover:bg-white/5 transition-colors">
        <td class="py-3.5 px-3 font-bold uppercase text-cyan-400 whitespace-nowrap">
          <span class="px-2 py-1 rounded-md bg-cyan-500/10 border border-cyan-500/20 text-[11px]">${escapeHtml(rel.platform)}</span>
        </td>
        <td class="py-3.5 px-3">
          <div class="font-bold text-white">${escapeHtml(rel.title)}</div>
          <div class="text-[11px] font-mono text-gray-400 truncate max-w-xs">${escapeHtml(rel.filename)}</div>
        </td>
        <td class="py-3.5 px-3 font-mono whitespace-nowrap">
          <span class="text-white font-bold">v${escapeHtml(rel.version)}</span>
          <span class="text-cyan-300 text-[11px] block">${escapeHtml(rel.arch)}</span>
        </td>
        <td class="py-3.5 px-3 font-mono text-gray-200 whitespace-nowrap">${formatBytesAdmin(rel.fileSize)}</td>
        <td class="py-3.5 px-3 font-mono font-bold text-emerald-400 whitespace-nowrap">${(rel.downloadsCount || 0).toLocaleString('fa-IR')}</td>
        <td class="py-3.5 px-3 whitespace-nowrap">
          <div class="flex items-center gap-1.5">
            ${rel.isLatest ? '<span class="px-2 py-0.5 rounded text-[10px] bg-cyan-500/20 text-cyan-400 font-bold border border-cyan-500/30">LATEST</span>' : ''}
            ${rel.isVisible ? '<span class="px-2 py-0.5 rounded text-[10px] bg-emerald-500/20 text-emerald-400 font-semibold border border-emerald-500/30">عمومی</span>' : '<span class="px-2 py-0.5 rounded text-[10px] bg-gray-800 text-gray-400">مخفی</span>'}
          </div>
        </td>
        <td class="py-3.5 px-3 text-center whitespace-nowrap">
          <div class="flex items-center justify-center gap-1">
            <a href="/api/download/${rel.id}" target="_blank" class="p-1.5 rounded-lg bg-gray-800 hover:text-cyan-400 text-gray-300" title="تست دانلود مستقیم">
              <i data-lucide="download" class="w-3.5 h-3.5"></i>
            </a>
            <button onclick="copyToClipboardAdmin('${downloadUrl}')" class="p-1.5 rounded-lg bg-gray-800 hover:text-white text-gray-300" title="کپی لینک دانلود">
              <i data-lucide="link" class="w-3.5 h-3.5"></i>
            </button>
            <button onclick="openEditModal('${rel.id}')" class="p-1.5 rounded-lg bg-blue-900/40 hover:text-blue-300 text-blue-400 border border-blue-500/30" title="ویرایش">
              <i data-lucide="edit" class="w-3.5 h-3.5"></i>
            </button>
            <button onclick="handleDeleteRelease('${rel.id}', '${escapeHtml(rel.title)}')" class="p-1.5 rounded-lg bg-red-950/40 hover:text-red-300 text-red-400 border border-red-500/30" title="حذف">
              <i data-lucide="trash-2" class="w-3.5 h-3.5"></i>
            </button>
          </div>
        </td>
      </tr>
    `;
  }).join('');

  if (window.lucide) lucide.createIcons();
}

async function loadAdminReleases() {
  const tbody = document.getElementById('releasesTableBody');
  if (tbody && (!adminReleases || adminReleases.length === 0)) {
    tbody.innerHTML = `<tr><td colspan="7" class="py-8 text-center text-cyan-400 font-bold"><div class="inline-flex items-center gap-2"><span class="w-2 h-2 rounded-full bg-cyan-400 animate-ping"></span>در حال بارگذاری لیست فایل‌ها...</div></td></tr>`;
  }
  try {
    const res = await adminFetch('/api/admin/releases');
    if (!res.ok) {
      if (res.status === 401) {
        showToast('جلسه کاری شما به پایان رسیده، لطفاً مجدداً وارد شوید.', 'error');
        showLogin();
      }
      return;
    }
    adminReleases = await res.json();
    renderReleasesTable();
  } catch (err) {
    console.error('Failed to load admin releases:', err);
    if (tbody) {
      tbody.innerHTML = `<tr><td colspan="7" class="py-8 text-center text-red-400">خطا در دریافت لیست فایل‌ها. روی «تازه‌سازی لیست» کلیک کنید.</td></tr>`;
    }
  }
}

/**
 * Edit Release Modal Handlers
 */
function openEditModal(id) {
  const rel = adminReleases.find(r => r.id === id);
  if (!rel) return;

  document.getElementById('editRelId').value = rel.id;
  document.getElementById('editTitle').value = rel.title;
  document.getElementById('editVersion').value = rel.version;
  document.getElementById('editArch').value = rel.arch;
  document.getElementById('editChangelog').value = rel.changelog || '';
  document.getElementById('editIsLatest').checked = Boolean(rel.isLatest);
  document.getElementById('editIsVisible').checked = rel.isVisible !== false;

  document.getElementById('editModal').classList.remove('hidden');
  if (window.lucide) lucide.createIcons();
}

function closeEditModal() {
  document.getElementById('editModal').classList.add('hidden');
}

async function handleEditSubmit(e) {
  e.preventDefault();
  const id = document.getElementById('editRelId').value;
  const updates = {
    title: document.getElementById('editTitle').value,
    version: document.getElementById('editVersion').value,
    arch: document.getElementById('editArch').value,
    changelog: document.getElementById('editChangelog').value,
    isLatest: document.getElementById('editIsLatest').checked,
    isVisible: document.getElementById('editIsVisible').checked
  };

  try {
    const res = await adminFetch(`/api/admin/releases/${id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(updates)
    });
    if (res.ok) {
      showToast('مشخصات نسخه با موفقیت ذخیره شد.');
      closeEditModal();
      loadAdminReleases();
    } else {
      alert('خطا در به‌روزرسانی.');
    }
  } catch {
    alert('خطای ارتباط با سرور.');
  }
}

/**
 * Delete Release
 */
async function handleDeleteRelease(id, title) {
  if (!confirm(`آیا از حذف کامل نسخه "${title}" و پاک شدن فایل آن از روی سرور اطمینان دارید؟ این عملیات غیرقابل بازگشت است.`)) {
    return;
  }

  try {
    const res = await adminFetch(`/api/admin/releases/${id}`, { method: 'DELETE' });
    if (res.ok) {
      showToast('نسخه با موفقیت حذف گردید.');
      loadAdminReleases();
      loadStats();
    } else {
      alert('خطا در حذف نسخه.');
    }
  } catch {
    alert('خطای ارتباط با سرور.');
  }
}

/**
 * Settings Handlers
 */
async function loadSettings() {
  try {
    const res = await adminFetch('/api/admin/settings');
    if (!res.ok) return;
    const settings = await res.json();

    document.getElementById('setSiteTitle').value = settings.siteTitle || '';
    document.getElementById('setTelegram').value = settings.telegramChannel || '';
    if (document.getElementById('setSupport')) document.getElementById('setSupport').value = settings.supportContact || '';
    document.getElementById('setAppScheme').value = settings.appScheme || 'narcicgeteway://';
    document.getElementById('setAnnouncement').value = settings.announcement || '';
    document.getElementById('setAnnouncementActive').checked = Boolean(settings.announcementActive);
  } catch (err) {
    console.error('Failed to load settings:', err);
  }
}

async function handleSettingsSubmit(e) {
  e.preventDefault();
  const updates = {
    siteTitle: document.getElementById('setSiteTitle').value,
    telegramChannel: document.getElementById('setTelegram').value,
    supportContact: document.getElementById('setSupport') ? document.getElementById('setSupport').value : '',
    appScheme: document.getElementById('setAppScheme').value,
    announcement: document.getElementById('setAnnouncement').value,
    announcementActive: document.getElementById('setAnnouncementActive').checked
  };

  try {
    const res = await adminFetch('/api/admin/settings', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(updates)
    });
    if (res.ok) {
      showToast('تنظیمات سایت با موفقیت ذخیره شد.');
    } else {
      alert('خطا در ذخیره تنظیمات.');
    }
  } catch {
    alert('خطای ارتباط با سرور.');
  }
}

async function handlePasswordChange(e) {
  e.preventDefault();
  const newUsername = document.getElementById('pwdNewUsername').value.trim();
  const currentPassword = document.getElementById('pwdCurrent').value;
  const newPassword = document.getElementById('pwdNew').value;

  try {
    const res = await adminFetch('/api/admin/credentials', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ currentPassword, newUsername, newPassword })
    });
    const data = await res.json();

    if (res.ok && data.success) {
      showToast('مشخصات ورود جدید با موفقیت ثبت شد.');
      document.getElementById('passwordForm').reset();
    } else {
      alert(data.error || 'خطا در تغییر رمز عبور.');
    }
  } catch {
    alert('خطای ارتباط با سرور.');
  }
}

/**
 * Utilities
 */
function formatBytesAdmin(bytes) {
  if (!+bytes) return '0 B';
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB'];
  const i = Math.floor(Math.log(bytes) / Math.log(k));
  return `${parseFloat((bytes / Math.pow(k, i)).toFixed(1))} ${sizes[i]}`;
}

function copyToClipboardAdmin(text) {
  navigator.clipboard.writeText(text).then(() => {
    showToast('لینک مستقیم در کلیپ‌بورد کپی شد.');
  });
}

function showToast(message) {
  const toast = document.getElementById('toast');
  const msgElem = document.getElementById('toastMessage');
  if (toast && msgElem) {
    msgElem.innerText = message;
    toast.classList.add('show');
    setTimeout(() => {
      toast.classList.remove('show');
    }, 3200);
  }
}

function escapeHtml(string) {
  const div = document.createElement('div');
  div.innerText = string || '';
  return div.innerHTML;
}
