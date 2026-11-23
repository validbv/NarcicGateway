import express from 'express';
import path from 'path';
import fs from 'fs';
import mime from 'mime-types';
import db from '../db.js';
import { fileURLToPath } from 'url';

const router = express.Router();
const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const UPLOAD_DIR = path.resolve(__dirname, '../../uploads/releases');

// GET /api/site-info
router.get('/site-info', (req, res) => {
  const settings = db.getSettings();
  const stats = db.getStats();
  
  // Find latest versions for hero display
  const allReleases = db.getReleases({ visibleOnly: true });
  const latestAndroid = allReleases.find(r => r.platform === 'android' && r.isLatest) || allReleases.find(r => r.platform === 'android');
  const latestWindows = allReleases.find(r => r.platform === 'windows' && r.isLatest) || allReleases.find(r => r.platform === 'windows');
  const latestLinux = allReleases.find(r => r.platform === 'linux' && r.isLatest) || allReleases.find(r => r.platform === 'linux');
  const latestMac = allReleases.find(r => r.platform === 'macos' && r.isLatest) || allReleases.find(r => r.platform === 'macos');

  res.json({
    settings,
    totalDownloads: stats.totalDownloads,
    latestVersions: {
      android: latestAndroid ? latestAndroid.version : null,
      windows: latestWindows ? latestWindows.version : null,
      linux: latestLinux ? latestLinux.version : null,
      macos: latestMac ? latestMac.version : null,
    }
  });
});

// GET /api/releases
router.get('/releases', (req, res) => {
  const { platform } = req.query;
  const releases = db.getReleases({ platform, visibleOnly: true });
  res.json(releases);
});

// GET /api/releases/latest (In-app updater & Quick download)
router.get('/releases/latest', (req, res) => {
  const { platform = 'android', arch } = req.query;
  const releases = db.getReleases({ platform, visibleOnly: true });

  let matched = null;
  if (arch) {
    matched = releases.find(r => r.arch === arch && r.isLatest) || releases.find(r => r.arch === arch);
  }
  if (!matched) {
    matched = releases.find(r => r.isLatest) || releases[0];
  }

  if (!matched) {
    return res.status(404).json({ error: 'هیچ نسخه‌ای برای این پلتفرم یافت نشد.' });
  }

  // Compatible with standard Android in-app update checks (e.g. AppUpdater / GitHub release format)
  const downloadUrl = `${req.protocol}://${req.get('host')}/api/download/${matched.id}`;
  
  res.json({
    version: matched.version,
    versionCode: parseInt(matched.version.replace(/\D/g, ''), 10) || 100,
    title: matched.title,
    platform: matched.platform,
    arch: matched.arch,
    downloadUrl,
    fileSize: matched.fileSize,
    sha256: matched.sha256,
    changelog: matched.changelog,
    publishedAt: matched.createdAt,
    mandatory: false
  });
});

// GET /api/download/:id
router.get('/download/:id', (req, res) => {
  const { id } = req.params;
  const release = db.getReleaseById(id);

  if (!release || !release.isVisible) {
    return res.status(404).json({ error: 'فایل درخواستی یافت نشد یا در دسترس نیست.' });
  }

  const filePath = path.join(UPLOAD_DIR, release.filename);

  // Check if file exists on disk
  if (!fs.existsSync(filePath)) {
    // If not on disk (for pre-populated default demo entries), send error or fallback
    return res.status(404).json({
      error: 'فایل باینری این نسخه هنوز روی سرور آپلود نشده است. لطفاً از پنل مدیریت فایل را بارگذاری کنید.'
    });
  }

  // Increment download stats
  const clientIp = req.headers['x-forwarded-for'] || req.socket.remoteAddress || '';
  const userAgent = req.headers['user-agent'] || '';
  db.incrementDownload(release.id, { ip: clientIp, userAgent });

  // Stream file with range support for download managers (IDM, etc.)
  const stat = fs.statSync(filePath);
  const fileSize = stat.size;
  const range = req.headers.range;

  const mimeType = mime.lookup(filePath) || 'application/octet-stream';
  const encodedFilename = encodeURIComponent(release.originalName || release.filename);

  if (range) {
    const parts = range.replace(/bytes=/, '').split('-');
    const start = parseInt(parts[0], 10);
    const end = parts[1] ? parseInt(parts[1], 10) : fileSize - 1;
    const chunksize = (end - start) + 1;
    const file = fs.createReadStream(filePath, { start, end });
    const head = {
      'Content-Range': `bytes ${start}-${end}/${fileSize}`,
      'Accept-Ranges': 'bytes',
      'Content-Length': chunksize,
      'Content-Type': mimeType,
      'Content-Disposition': `attachment; filename="${release.originalName}"; filename*=UTF-8''${encodedFilename}`
    };
    res.writeHead(206, head);
    file.pipe(res);
  } else {
    const head = {
      'Content-Length': fileSize,
      'Content-Type': mimeType,
      'Accept-Ranges': 'bytes',
      'Content-Disposition': `attachment; filename="${release.originalName}"; filename*=UTF-8''${encodedFilename}`
    };
    res.writeHead(200, head);
    fs.createReadStream(filePath).pipe(res);
  }
});

export default router;
