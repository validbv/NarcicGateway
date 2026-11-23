import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const DATA_DIR = path.resolve(__dirname, '../data');
const DB_FILE = path.join(DATA_DIR, 'db.json');

// Ensure data directory exists
if (!fs.existsSync(DATA_DIR)) {
  fs.mkdirSync(DATA_DIR, { recursive: true });
}

// Default initial state
const defaultState = {
  settings: {
    siteTitle: 'نرسیس گیت‌وی | Narcic Gateway',
    siteSlogan: 'کلاینت پرسرعت، چند‌هسته‌ای و ضد‌فیلتر برای دسترسی به اینترنت آزاد',
    announcement: 'نسخه جدید نرسیس گیت‌وی با پشتیبانی قدرتمند از Hysteria 2 و Sing-box منتشر شد!',
    announcementActive: true,
    telegramChannel: 'https://t.me/Narcic_team',
    githubRepo: 'https://github.com/valid7996/Narcic-Getway',
    supportContact: 'https://t.me/Narcic_team',
    maintenanceMode: false,
    appScheme: 'narcicgeteway://'
  },
  admin: {
    username: process.env.ADMIN_USER || 'admin',
    passwordHash: '', // Will be initialized by auth.js
    salt: '',
    lastLogin: null
  },
  releases: [
    {
      id: 'narcic-android-universal-v2.4.0',
      title: 'نسخه رسمی اندروید (Universal)',
      version: '2.4.0',
      platform: 'android',
      arch: 'universal',
      releaseType: 'stable',
      filename: 'NarcicGateway-v2.4.0-universal.apk',
      originalName: 'NarcicGateway-v2.4.0-universal.apk',
      fileSize: 48500000,
      sha256: 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855',
      changelog: '• اضافه شدن هسته فوق سریع Hysteria 2\n• پشتیبانی از پروتکل‌های AmneziaWG و VLESS REALITY\n• بهبود پایداری در شرایط اختلال شدید DPI\n• رادار پایش لحظه‌ای پینگ و اتصال هوشمند',
      isLatest: true,
      isVisible: true,
      downloadsCount: 1420,
      createdAt: '2026-11-20T10:00:00.000Z',
      updatedAt: '2026-11-20T10:00:00.000Z'
    },
    {
      id: 'narcic-android-arm64-v2.4.0',
      title: 'نسخه بهینه اندروید (ARM64-v8a)',
      version: '2.4.0',
      platform: 'android',
      arch: 'arm64-v8a',
      releaseType: 'stable',
      filename: 'NarcicGateway-v2.4.0-arm64-v8a.apk',
      originalName: 'NarcicGateway-v2.4.0-arm64-v8a.apk',
      fileSize: 34200000,
      sha256: '9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08',
      changelog: '• بهینه‌سازی شده برای مصرف حداقل باتری روی پردازنده‌های ۶۴ بیتی\n• عملکرد حداکثری هسته Sing-box',
      isLatest: true,
      isVisible: true,
      downloadsCount: 2310,
      createdAt: '2026-11-20T10:00:00.000Z',
      updatedAt: '2026-11-20T10:00:00.000Z'
    },
    {
      id: 'narcic-windows-x64-v2.4.0',
      title: 'نسخه دسکتاپ ویندوز (MSI Installer)',
      version: '2.4.0',
      platform: 'windows',
      arch: 'x86_64',
      releaseType: 'stable',
      filename: 'NarcicGateway-v2.4.0-windows-x64.msi',
      originalName: 'NarcicGateway-v2.4.0-windows-x64.msi',
      fileSize: 62400000,
      sha256: '5e884898da28047151d0e56f8dc6292773603d0d6aabbdd62a11ef721d1542d8',
      changelog: '• کلاینت کامل دسکتاپ ویندوز با رابط شیشه‌ای Liquid UI\n• قابلیت System Proxy و Tun Mode با کارت شبکه مجازی Wintun\n• پشتیبانی از مانیتورینگ زنده ترافیک و میانبرهای کیبورد',
      isLatest: true,
      isVisible: true,
      downloadsCount: 890,
      createdAt: '2026-11-20T10:30:00.000Z',
      updatedAt: '2026-11-20T10:30:00.000Z'
    },
    {
      id: 'narcic-linux-appimage-v2.4.0',
      title: 'نسخه لینوکس (AppImage Portable)',
      version: '2.4.0',
      platform: 'linux',
      arch: 'x86_64',
      releaseType: 'stable',
      filename: 'NarcicGateway-v2.4.0-linux-x86_64.AppImage',
      originalName: 'NarcicGateway-v2.4.0-linux-x86_64.AppImage',
      fileSize: 68100000,
      sha256: '4b227777d4dd1fc61c6f884f48641d02b4d121d3fd328cb08b5531fcacdabf8a',
      changelog: '• بدون نیاز به نصب (قابل اجرا روی اوبونتو، دبیان، فدورا، آرچ)\n• اتصال از طریق Tun Mode و IP Tables',
      isLatest: true,
      isVisible: true,
      downloadsCount: 340,
      createdAt: '2026-11-21T12:00:00.000Z',
      updatedAt: '2026-11-21T12:00:00.000Z'
    }
  ],
  downloadLogs: [
    {
      id: 'log-1',
      releaseId: 'narcic-android-arm64-v2.4.0',
      platform: 'android',
      version: '2.4.0',
      ipMasked: '5.127.***.***',
      userAgent: 'Mozilla/5.0 (Android 14; Mobile)',
      timestamp: '2026-11-23T12:30:00.000Z'
    },
    {
      id: 'log-2',
      releaseId: 'narcic-windows-x64-v2.4.0',
      platform: 'windows',
      version: '2.4.0',
      ipMasked: '2.188.***.***',
      userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64)',
      timestamp: '2026-11-23T13:45:00.000Z'
    }
  ],
  dailyStats: {
    '2026-11-20': 520,
    '2026-11-21': 980,
    '2026-11-22': 1450,
    '2026-11-23': 2010
  }
};

class Database {
  constructor() {
    this.data = null;
    this.init();
  }

  init() {
    if (!fs.existsSync(DB_FILE)) {
      this.data = JSON.parse(JSON.stringify(defaultState));
      this.save();
    } else {
      try {
        const raw = fs.readFileSync(DB_FILE, 'utf-8');
        this.data = JSON.parse(raw);
        // Ensure missing keys exist
        if (!this.data.settings) this.data.settings = defaultState.settings;
        if (!this.data.releases) this.data.releases = defaultState.releases;
        if (!this.data.downloadLogs) this.data.downloadLogs = [];
        if (!this.data.dailyStats) this.data.dailyStats = {};
      } catch (err) {
        console.error('[DB] Error parsing db.json, creating backup and resetting:', err);
        if (fs.existsSync(DB_FILE)) {
          fs.copyFileSync(DB_FILE, `${DB_FILE}.bak.${Date.now()}`);
        }
        this.data = JSON.parse(JSON.stringify(defaultState));
        this.save();
      }
    }
  }

  save() {
    try {
      const tempFile = `${DB_FILE}.tmp.${Date.now()}`;
      fs.writeFileSync(tempFile, JSON.stringify(this.data, null, 2), 'utf-8');
      fs.renameSync(tempFile, DB_FILE);
    } catch (err) {
      console.error('[DB] Failed to save database:', err);
    }
  }

  // --- Settings ---
  getSettings() {
    return { ...this.data.settings };
  }

  updateSettings(newSettings) {
    this.data.settings = { ...this.data.settings, ...newSettings };
    this.save();
    return this.data.settings;
  }

  // --- Admin ---
  getAdmin() {
    return this.data.admin;
  }

  updateAdmin(adminData) {
    this.data.admin = { ...this.data.admin, ...adminData };
    this.save();
    return this.data.admin;
  }

  // --- Releases ---
  getReleases(filter = {}) {
    let list = [...this.data.releases];
    if (filter.platform) {
      list = list.filter(r => r.platform.toLowerCase() === filter.platform.toLowerCase());
    }
    if (filter.visibleOnly) {
      list = list.filter(r => r.isVisible);
    }
    // Sort: latest first, then creation date desc
    return list.sort((a, b) => (b.isLatest ? 1 : 0) - (a.isLatest ? 1 : 0) || new Date(b.createdAt) - new Date(a.createdAt));
  }

  getReleaseById(id) {
    return this.data.releases.find(r => r.id === id);
  }

  addRelease(release) {
    const newRelease = {
      id: release.id || `rel-${Date.now()}-${Math.random().toString(36).substr(2, 6)}`,
      title: release.title || 'Narcic Gateway',
      version: release.version || '1.0.0',
      platform: release.platform || 'android',
      arch: release.arch || 'universal',
      releaseType: release.releaseType || 'stable',
      filename: release.filename,
      originalName: release.originalName || release.filename,
      fileSize: release.fileSize || 0,
      sha256: release.sha256 || '',
      changelog: release.changelog || '',
      isLatest: Boolean(release.isLatest),
      isVisible: release.isVisible !== false,
      downloadsCount: 0,
      createdAt: new Date().toISOString(),
      updatedAt: new Date().toISOString()
    };

    if (newRelease.isLatest) {
      // Unset other latest for the same platform & arch
      this.data.releases.forEach(r => {
        if (r.platform === newRelease.platform && r.arch === newRelease.arch) {
          r.isLatest = false;
        }
      });
    }

    this.data.releases.unshift(newRelease);
    this.save();
    return newRelease;
  }

  updateRelease(id, updates) {
    const idx = this.data.releases.findIndex(r => r.id === id);
    if (idx === -1) return null;

    if (updates.isLatest) {
      const current = this.data.releases[idx];
      const targetPlatform = updates.platform || current.platform;
      const targetArch = updates.arch || current.arch;
      this.data.releases.forEach((r, i) => {
        if (i !== idx && r.platform === targetPlatform && r.arch === targetArch) {
          r.isLatest = false;
        }
      });
    }

    this.data.releases[idx] = {
      ...this.data.releases[idx],
      ...updates,
      updatedAt: new Date().toISOString()
    };
    this.save();
    return this.data.releases[idx];
  }

  deleteRelease(id) {
    const idx = this.data.releases.findIndex(r => r.id === id);
    if (idx === -1) return null;
    const removed = this.data.releases.splice(idx, 1)[0];
    this.save();
    return removed;
  }

  incrementDownload(id, meta = {}) {
    const release = this.data.releases.find(r => r.id === id);
    if (release) {
      release.downloadsCount = (release.downloadsCount || 0) + 1;

      // Update daily stats
      const today = new Date().toISOString().split('T')[0];
      this.data.dailyStats[today] = (this.data.dailyStats[today] || 0) + 1;

      // Add to download logs
      const logEntry = {
        id: `dl-${Date.now()}-${Math.random().toString(36).substr(2, 4)}`,
        releaseId: release.id,
        platform: release.platform,
        version: release.version,
        userAgent: (meta.userAgent || 'Unknown').substring(0, 120),
        ipMasked: meta.ip ? meta.ip.replace(/(\d+)\.(\d+)\.(\d+)\.(\d+)/, '$1.$2.***.***') : 'Unknown',
        timestamp: new Date().toISOString()
      };

      this.data.downloadLogs.unshift(logEntry);
      // Keep only last 500 logs
      if (this.data.downloadLogs.length > 500) {
        this.data.downloadLogs = this.data.downloadLogs.slice(0, 500);
      }

      this.save();
    }
    return release;
  }

  // --- Statistics ---
  getStats() {
    const totalDownloads = this.data.releases.reduce((acc, cur) => acc + (cur.downloadsCount || 0), 0);
    const platformBreakdown = {
      android: 0,
      windows: 0,
      linux: 0,
      macos: 0
    };

    this.data.releases.forEach(r => {
      const p = (r.platform || '').toLowerCase();
      if (platformBreakdown[p] !== undefined) {
        platformBreakdown[p] += (r.downloadsCount || 0);
      }
    });

    const todayStr = new Date().toISOString().split('T')[0];
    const todayDownloads = this.data.dailyStats[todayStr] || 0;

    return {
      totalDownloads,
      todayDownloads,
      totalReleases: this.data.releases.length,
      platformBreakdown,
      dailyStats: this.data.dailyStats,
      recentLogs: this.data.downloadLogs.slice(0, 30)
    };
  }

  exportBackup() {
    return JSON.stringify(this.data, null, 2);
  }
}

export const db = new Database();
export default db;
