/**
 * Narcic Gateway Client Frontend Application
 */

let allReleases = [];
let currentPlatformFilter = 'all';
let qrcodeInstance = null;

// Initialize on page load
document.addEventListener('DOMContentLoaded', () => {
  initTheme();
  detectUserOS();
  loadSiteInfo();
  loadReleases();
});

/**
 * Theme Manager (System / Dark / Light)
 */
function initTheme() {
  const savedTheme = localStorage.getItem('narcic_theme') || 'system';
  applyTheme(savedTheme);

  // Listen to system changes
  const mediaQuery = window.matchMedia('(prefers-color-scheme: dark)');
  mediaQuery.addEventListener('change', () => {
    if ((localStorage.getItem('narcic_theme') || 'system') === 'system') {
      applyTheme('system');
    }
  });
}

function applyTheme(mode) {
  const root = document.documentElement;
  const isSystemDark = window.matchMedia('(prefers-color-scheme: dark)').matches;
  let effectiveDark = true;

  if (mode === 'dark') {
    effectiveDark = true;
  } else if (mode === 'light') {
    effectiveDark = false;
  } else {
    // system
    effectiveDark = isSystemDark;
  }

  if (effectiveDark) {
    root.classList.add('dark');
    root.classList.remove('light');
  } else {
    root.classList.remove('dark');
    root.classList.add('light');
  }

  // Update navbar button state
  const icon = document.getElementById('themeToggleIcon');
  const text = document.getElementById('themeToggleText');
  if (icon && text) {
    if (mode === 'dark') {
      icon.setAttribute('data-lucide', 'moon');
      text.innerText = 'شب';
    } else if (mode === 'light') {
      icon.setAttribute('data-lucide', 'sun');
      text.innerText = 'روز';
    } else {
      icon.setAttribute('data-lucide', 'monitor');
      text.innerText = 'سیستم';
    }
    if (window.lucide) lucide.createIcons();
  }
}

function cycleTheme() {
  const current = localStorage.getItem('narcic_theme') || 'system';
  let next = 'dark';
  if (current === 'system') next = 'dark';
  else if (current === 'dark') next = 'light';
  else next = 'system';

  localStorage.setItem('narcic_theme', next);
  applyTheme(next);
  const label = next === 'system' ? 'حالت هماهنگ با سیستم فعال شد.' : (next === 'dark' ? 'حالت شب فعال شد.' : 'حالت روز فعال شد.');
  showToast(label);
}

/**
 * Detect Visitor's Operating System
 */
function detectUserOS() {
  const ua = navigator.userAgent;
  let os = 'android'; // default
  let osLabel = 'اندروید (APK)';
  let iconName = 'smartphone';

  if (/Windows/i.test(ua)) {
    os = 'windows';
    osLabel = 'ویندوز (MSI Setup / Portable)';
    iconName = 'monitor';
  } else if (/Android/i.test(ua)) {
    os = 'android';
    osLabel = 'اندروید (APK)';
    iconName = 'smartphone';
  } else if (/Linux/i.test(ua) && !/Android/i.test(ua)) {
    os = 'linux';
    osLabel = 'لینوکس (AppImage / DEB)';
    iconName = 'terminal';
  } else if (/Macintosh|Mac OS X/i.test(ua)) {
    os = 'macos';
    osLabel = 'مک (macOS DMG)';
    iconName = 'apple';
  }

  window.detectedOS = os;
  const smartDownloadText = document.getElementById('smartDownloadText');
  const smartOsIcon = document.getElementById('smartOsIcon');

  if (smartDownloadText) {
    smartDownloadText.innerText = `دانلود مستقیم نسخه ${osLabel}`;
  }
  if (smartOsIcon) {
    smartOsIcon.setAttribute('data-lucide', iconName);
  }
}

/**
 * Fetch and populate site settings & stats
 */
async function loadSiteInfo() {
  try {
    const res = await fetch('/api/site-info');
    if (!res.ok) return;
    const data = await res.json();

    const { settings, totalDownloads } = data;

    // Announcement
    const announcementBar = document.getElementById('announcementBar');
    const announcementText = document.getElementById('announcementText');
    if (settings && settings.announcementActive && settings.announcement) {
      if (announcementBar) announcementBar.classList.remove('hidden');
      if (announcementText) announcementText.innerText = settings.announcement;
    }

    // Slogan
    const siteSlogan = document.getElementById('siteSlogan');
    if (siteSlogan && settings.siteSlogan) {
      siteSlogan.innerHTML = `کلاینت پیشرفته، سبک و فوق‌العاده سریع با هسته‌های ترکیبی <b class="text-cyan-400 font-bold">Xray</b>، <b class="text-purple-400 font-bold">Sing-box</b>، <b class="text-emerald-400 font-bold">Hysteria 2</b> و تونل ضدفیلتر <b class="text-blue-400 font-bold">AmneziaWG</b> برای عبور آسان از شدیدترین محدودیت‌های اینترنت.`;
    }

    // Total Downloads
    const heroTotalDownloads = document.getElementById('heroTotalDownloads');
    if (heroTotalDownloads && totalDownloads !== undefined) {
      heroTotalDownloads.innerText = formatNumberPersian(totalDownloads);
    }

    // Social Links (Only Telegram)
    if (settings.telegramChannel) {
      const navTg = document.getElementById('navTelegramLink');
      const footerTg = document.getElementById('footerTelegram');
      if (navTg) navTg.href = settings.telegramChannel;
      if (footerTg) footerTg.href = settings.telegramChannel;
    }

  } catch (err) {
    console.error('Failed to load site info:', err);
  }
}

/**
 * Fetch and render releases
 */
async function loadReleases() {
  try {
    const res = await fetch('/api/releases');
    if (!res.ok) throw new Error('Network error');
    allReleases = await res.json();
    renderReleases();
    setupSmartDownloadButton();
  } catch (err) {
    console.error('Failed to load releases:', err);
    const container = document.getElementById('releasesContainer');
    if (container) {
      container.innerHTML = `
        <div class="col-span-full py-12 text-center text-red-400">
          <p class="text-sm font-semibold">خطا در برقراری ارتباط با سرور دانلودها.</p>
        </div>
      `;
    }
  }
}

/**
 * Switch platform tabs
 */
function switchPlatformTab(platform) {
  currentPlatformFilter = platform;

  // Update tab buttons style
  const tabs = document.querySelectorAll('.platform-tab');
  tabs.forEach(tab => {
    tab.className = 'platform-tab px-5 py-2.5 rounded-xl text-xs sm:text-sm font-semibold text-gray-400 hover:text-white transition-all flex items-center gap-2';
  });

  const activeTab = document.getElementById(`tab-${platform}`);
  if (activeTab) {
    activeTab.className = 'platform-tab px-5 py-2.5 rounded-xl text-xs sm:text-sm font-bold transition-all flex items-center gap-2 bg-cyan-500 text-black shadow-[0_0_15px_rgba(0,240,255,0.4)]';
  }

  renderReleases();
}

/**
 * Configure top Hero Smart Download Button
 */
function setupSmartDownloadButton() {
  const os = window.detectedOS || 'android';
  // Find latest for current OS
  const matched = allReleases.find(r => r.platform === os && r.isLatest) || allReleases.find(r => r.platform === os);
  const btn = document.getElementById('smartDownloadBtn');

  if (matched && btn) {
    btn.href = `/api/download/${matched.id}`;
    btn.onclick = () => {
      onUserDownload(matched.id, matched.title);
    };
    const smartDownloadText = document.getElementById('smartDownloadText');
    if (smartDownloadText) {
      smartDownloadText.innerText = `دانلود مستقیم ${matched.title} (${matched.version})`;
    }
  }
}

function onUserDownload(id, title) {
  showToast(`دانلود ${title || 'فایل'} آغاز شد.`);
  const rel = allReleases.find(r => r.id === id);
  if (rel) {
    rel.downloadsCount = (rel.downloadsCount || 0) + 1;
    setTimeout(() => {
      renderReleases();
      loadSiteInfo();
    }, 1200);
  }
}

/**
 * Render Releases Cards
 */
function renderReleases() {
  const container = document.getElementById('releasesContainer');
  if (!container) return;

  let filtered = allReleases;
  if (currentPlatformFilter !== 'all') {
    filtered = allReleases.filter(r => r.platform.toLowerCase() === currentPlatformFilter.toLowerCase());
  }

  if (filtered.length === 0) {
    container.innerHTML = `
      <div class="col-span-full py-12 text-center text-gray-500">
        <i data-lucide="package-open" class="w-12 h-12 mx-auto mb-3 text-gray-600"></i>
        <p class="text-sm">هیچ فایلی برای پلتفرم انتخابی یافت نشد.</p>
      </div>
    `;
    if (window.lucide) lucide.createIcons();
    return;
  }

  container.innerHTML = filtered.map(rel => {
    const platformMeta = getPlatformBadge(rel.platform);
    const sizeStr = formatBytesClient(rel.fileSize);
    const downloadUrl = `${window.location.origin}/api/download/${rel.id}`;

    return `
      <div class="glass-panel p-6 border ${rel.isLatest ? 'border-cyan-500/40 shadow-[0_0_20px_rgba(0,240,255,0.15)]' : 'border-gray-800'} relative flex flex-col justify-between group">
        
        <!-- Header -->
        <div>
          <div class="flex items-center justify-between mb-4">
            <span class="inline-flex items-center gap-1.5 px-3 py-1 rounded-lg text-xs font-bold ${platformMeta.bg} ${platformMeta.text} border ${platformMeta.border}">
              <i data-lucide="${platformMeta.icon}" class="w-3.5 h-3.5"></i>
              <span>${platformMeta.label}</span>
            </span>

            <div class="flex items-center gap-2">
              ${rel.isLatest ? '<span class="text-[10px] font-bold px-2 py-0.5 rounded bg-cyan-500 text-black">آخرین نسخه</span>' : ''}
              <span class="text-xs font-mono text-cyan-300 font-bold">v${rel.version}</span>
            </div>
          </div>

          <h3 class="text-base font-bold text-white mb-1.5 group-hover:text-cyan-400 transition-colors">
            ${escapeHtml(rel.title)}
          </h3>

          <div class="flex items-center gap-3 text-xs text-slate-200 font-mono mb-4">
            <span class="bg-gray-900/80 px-2 py-0.5 rounded border border-gray-700 text-slate-200 font-bold">${rel.arch.toUpperCase()}</span>
            <span>•</span>
            <span class="text-slate-200 font-bold">${sizeStr}</span>
            <span>•</span>
            <span class="text-emerald-400 font-bold flex items-center gap-1">
              <i data-lucide="download" class="w-3 h-3"></i>
              ${formatNumberPersian(rel.downloadsCount || 0)} دانلود
            </span>
          </div>

          <!-- Changelog snippet -->
          ${rel.changelog ? `
            <div class="mb-5 bg-black/50 rounded-xl p-3 border border-gray-800 text-xs text-slate-100 leading-relaxed font-sans">
              <div class="font-bold text-slate-200 text-xs mb-1.5 flex items-center gap-1">
                <i data-lucide="sparkles" class="w-3 h-3 text-cyan-400"></i>
                <span>تغییرات این نسخه:</span>
              </div>
              <div class="whitespace-pre-line text-xs text-slate-100 line-clamp-3 leading-relaxed">${escapeHtml(rel.changelog)}</div>
            </div>
          ` : ''}
        </div>

        <!-- Actions -->
        <div class="space-y-2.5 pt-2 border-t border-gray-800/80">
          
          <!-- Direct Download Button -->
          <a href="/api/download/${rel.id}" onclick="onUserDownload('${rel.id}', '${escapeHtml(rel.title)}')" class="btn-cyber-primary w-full py-3 rounded-xl text-xs font-bold flex items-center justify-center gap-2 shadow-lg">
            <i data-lucide="download" class="w-4 h-4"></i>
            <span>دانلود مستقیم با سرعت بالا</span>
          </a>

          <!-- Auxiliary Tools -->
          <div class="grid grid-cols-3 gap-1.5 text-xs font-semibold text-slate-200">
            
            <button onclick="copyToClipboard('${downloadUrl}', 'لینک مستقیم دانلود کپی شد.')" class="bg-gray-900/80 hover:bg-gray-800 p-2 rounded-lg border border-gray-800 hover:text-white flex items-center justify-center gap-1 transition-all" title="کپی لینک مستقیم">
              <i data-lucide="copy" class="w-3.5 h-3.5"></i>
              <span>کپی لینک</span>
            </button>

            <button onclick="openQrModal('${downloadUrl}', '${escapeHtml(rel.title)}')" class="bg-gray-900/80 hover:bg-gray-800 p-2 rounded-lg border border-gray-800 hover:text-white flex items-center justify-center gap-1 transition-all" title="اسکن بارکد QR">
              <i data-lucide="qr-code" class="w-3.5 h-3.5"></i>
              <span>بارکد QR</span>
            </button>

            <button onclick="copyToClipboard('${rel.sha256}', 'کد هش SHA-256 در کلیپ‌بورد کپی شد.')" class="bg-gray-900/80 hover:bg-gray-800 p-2 rounded-lg border border-gray-800 hover:text-white flex items-center justify-center gap-1 transition-all" title="کپی هش اصالت فایل">
              <i data-lucide="hash" class="w-3.5 h-3.5"></i>
              <span>SHA-256</span>
            </button>

          </div>

        </div>

      </div>
    `;
  }).join('');

  if (window.lucide) {
    lucide.createIcons();
  }
}

/**
 * Helpers
 */
function getPlatformBadge(platform) {
  switch ((platform || '').toLowerCase()) {
    case 'android':
      return { label: 'اندروید', icon: 'smartphone', bg: 'bg-emerald-500/10', text: 'text-emerald-400', border: 'border-emerald-500/20' };
    case 'windows':
      return { label: 'ویندوز', icon: 'monitor', bg: 'bg-blue-500/10', text: 'text-blue-400', border: 'border-blue-500/20' };
    case 'linux':
      return { label: 'لینوکس', icon: 'terminal', bg: 'bg-yellow-500/10', text: 'text-yellow-400', border: 'border-yellow-500/20' };
    case 'macos':
      return { label: 'مک (macOS)', icon: 'apple', bg: 'bg-purple-500/10', text: 'text-purple-400', border: 'border-purple-500/20' };
    default:
      return { label: platform, icon: 'package', bg: 'bg-gray-800', text: 'text-gray-300', border: 'border-gray-700' };
  }
}

function formatBytesClient(bytes) {
  if (!+bytes) return '0 B';
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB'];
  const i = Math.floor(Math.log(bytes) / Math.log(k));
  return `${parseFloat((bytes / Math.pow(k, i)).toFixed(1))} ${sizes[i]}`;
}

function formatNumberPersian(num) {
  const pNums = ['۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹'];
  return num.toString().replace(/\B(?=(\d{3})+(?!\d))/g, ',').replace(/[0-9]/g, w => pNums[+w]);
}

function copyToClipboard(text, msg) {
  if (!text) return;
  navigator.clipboard.writeText(text).then(() => {
    showToast(msg || 'کپی شد.');
  }).catch(() => {
    showToast('خطا در کپی کلیپ‌بورد.');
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

function openQrModal(url, title) {
  const modal = document.getElementById('qrModal');
  const modalTitle = document.getElementById('qrModalTitle');
  const modalUrl = document.getElementById('qrModalUrl');
  const canvasContainer = document.getElementById('qrcodeCanvas');

  if (modalTitle) modalTitle.innerText = `دانلود مستقیم ${title}`;
  if (modalUrl) modalUrl.innerText = url;

  if (canvasContainer) {
    canvasContainer.innerHTML = '';
    new QRCode(canvasContainer, {
      text: url,
      width: 180,
      height: 180,
      colorDark: '#000000',
      colorLight: '#ffffff',
      correctLevel: QRCode.CorrectLevel.M
    });
  }

  if (modal) modal.classList.remove('hidden');
}

function closeQrModal() {
  const modal = document.getElementById('qrModal');
  if (modal) modal.classList.add('hidden');
}

function escapeHtml(string) {
  const div = document.createElement('div');
  div.innerText = string || '';
  return div.innerHTML;
}
