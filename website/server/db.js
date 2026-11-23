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
    announcement: 'نسخه رسمی ۴.۲.۴ نرسیس گیت‌وی با ارتقای هسته‌های Xray 26.11 و Sing-box 1.15 منتشر شد!',
    announcementActive: true,
    telegramChannel: 'https://t.me/Narcic_team',
    supportContact: 'https://t.me/Narcic_team',
    maintenanceMode: false,
    appScheme: 'narcicgeteway://'
  },
  admin: {
    username: process.env.ADMIN_USER || 'NarcicAdmin_98X',
    passwordHash: '2882d0647f0553869707b70a5125505520b204e1f432ba1425f6df364ae4c883daeef9a3c75d6ec944fd9b408ce5cb7ed91f7a2abbf294f110118d37da27d2dc',
    salt: '8481c88d3e3c89f452d8efc2ecd781cf',
    lastLogin: null
  },
  releases: [
    {
      id: 'narcic-android-arm64-v4.2.4',
      title: 'نسخه رسمی اندروید (ARM64-v8a) — پیشنهادی',
      version: '4.2.4',
      platform: 'android',
      arch: 'arm64-v8a',
      releaseType: 'stable',
      filename: 'NarcicGetway-4.2.4-arm64-v8a.apk',
      originalName: 'NarcicGetway-4.2.4-arm64-v8a.apk',
      fileSize: 125277038,
      sha256: '80aca63fdb23597007ced1621e8418a661de9afe0320559439268348b8cfb4c6',
      changelog: '• ارتقای هسته به Xray-core 26.11.9 و Sing-box 1.15\n• رفع مشکل قطعی و صفر شدن ترافیک در پروتکل VLESS Vision\n• پشتیبانی از فینگرپرینت جدید کروم ۱۵۵ (hellochrome_155)\n• پشتیبانی کامل از پروتکل MASQUE روی هسته Sing-box\n• پشتیبانی از پین کردن گواهی امنیتی (Certificate Pinning)\n• رفع باگ اتصالات IKEv2 در اندروید ۱۱ و ۱۲\n• بهینه‌سازی مصرف باتری در حالت خاموش بودن صفحه',
      isLatest: true,
      isVisible: true,
      downloadsCount: 0,
      createdAt: '2026-11-23T14:30:00.000Z',
      updatedAt: '2026-11-23T14:30:00.000Z'
    }
  ],
  downloadLogs: [],
  dailyStats: {}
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
