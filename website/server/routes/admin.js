import express from 'express';
import multer from 'multer';
import path from 'path';
import fs from 'fs';
import { fileURLToPath } from 'url';
import db from '../db.js';
import {
  hashPassword,
  verifyPassword,
  createToken,
  requireAdmin
} from '../auth.js';
import {
  calculateFileHash,
  sanitizeFilename,
  getSystemMetrics
} from '../utils.js';

const router = express.Router();
const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const UPLOAD_DIR = path.resolve(__dirname, '../../uploads/releases');

// Ensure upload directory exists
if (!fs.existsSync(UPLOAD_DIR)) {
  fs.mkdirSync(UPLOAD_DIR, { recursive: true });
}

// Multer Storage Configuration
const storage = multer.diskStorage({
  destination: (req, file, cb) => {
    cb(null, UPLOAD_DIR);
  },
  filename: (req, file, cb) => {
    const timestamp = Date.now();
    const safeName = sanitizeFilename(file.originalname);
    cb(null, `${timestamp}-${safeName}`);
  }
});

const upload = multer({
  storage,
  limits: {
    fileSize: 500 * 1024 * 1024 // 500MB max file size
  }
});

// ===================== AUTHENTICATION =====================

// POST /api/admin/login
router.post('/login', (req, res) => {
  const { username, password } = req.body;
  const admin = db.getAdmin();

  if (!username || !password) {
    return res.status(400).json({ error: 'نام کاربری و کلمه عبور را وارد نمایید.' });
  }

  if (username !== admin.username || !verifyPassword(password, admin.passwordHash, admin.salt)) {
    return res.status(401).json({ error: 'نام کاربری یا کلمه عبور نادرست است.' });
  }

  // Update last login
  db.updateAdmin({ lastLogin: new Date().toISOString() });

  const token = createToken(username);

  // Set HTTP-only cookie (only use secure flag when connection is actually HTTPS)
  const isHttps = req.secure || req.headers['x-forwarded-proto'] === 'https';
  res.cookie('narcic_token', token, {
    httpOnly: true,
    maxAge: 7 * 24 * 60 * 60 * 1000, // 7 days
    sameSite: 'lax',
    secure: isHttps
  });

  res.json({
    success: true,
    message: 'ورود موفقیت‌آمیز بود.',
    token,
    user: { username }
  });
});

// POST /api/admin/logout
router.post('/logout', (req, res) => {
  res.clearCookie('narcic_token');
  res.json({ success: true, message: 'خروج انجام شد.' });
});

// GET /api/admin/me
router.get('/me', requireAdmin, (req, res) => {
  const admin = db.getAdmin();
  res.json({
    username: admin.username,
    lastLogin: admin.lastLogin
  });
});

// PUT /api/admin/credentials
router.put('/credentials', requireAdmin, (req, res) => {
  const { currentPassword, newUsername, newPassword } = req.body;
  const admin = db.getAdmin();

  if (!verifyPassword(currentPassword, admin.passwordHash, admin.salt)) {
    return res.status(400).json({ error: 'کلمه عبور فعلی اشتباه است.' });
  }

  const updates = {};
  if (newUsername && newUsername.trim()) {
    updates.username = newUsername.trim();
  }
  if (newPassword && newPassword.length >= 6) {
    const { hash, salt } = hashPassword(newPassword);
    updates.passwordHash = hash;
    updates.salt = salt;
  } else if (newPassword) {
    return res.status(400).json({ error: 'رمز عبور جدید باید حداقل ۶ کاراکتر باشد.' });
  }

  db.updateAdmin(updates);
  res.json({ success: true, message: 'مشخصات ورود با موفقیت به‌روزرسانی شد.' });
});

// ===================== DASHBOARD & STATS =====================

// GET /api/admin/stats
router.get('/stats', requireAdmin, (req, res) => {
  const stats = db.getStats();
  const system = getSystemMetrics();
  
  // Calculate total disk size of uploaded files
  let totalUploadSize = 0;
  if (fs.existsSync(UPLOAD_DIR)) {
    const files = fs.readdirSync(UPLOAD_DIR);
    for (const f of files) {
      try {
        const s = fs.statSync(path.join(UPLOAD_DIR, f));
        totalUploadSize += s.size;
      } catch {}
    }
  }

  res.json({
    ...stats,
    system,
    totalUploadSizeBytes: totalUploadSize
  });
});

// GET /api/admin/logs
router.get('/logs', requireAdmin, (req, res) => {
  const stats = db.getStats();
  res.json(stats.recentLogs || []);
});

// ===================== RELEASES MANAGEMENT =====================

// GET /api/admin/releases
router.get('/releases', requireAdmin, (req, res) => {
  const releases = db.getReleases();
  res.json(releases);
});

// POST /api/admin/releases (Upload new file)
router.post('/releases', requireAdmin, upload.single('file'), async (req, res) => {
  try {
    const {
      title,
      version,
      platform,
      arch,
      releaseType,
      changelog,
      isLatest,
      isVisible
    } = req.body;

    if (!req.file) {
      return res.status(400).json({ error: 'لطفاً یک فایل برای آپلود انتخاب کنید.' });
    }

    if (!version || !platform) {
      // Clean up uploaded file if validation fails
      fs.unlinkSync(req.file.path);
      return res.status(400).json({ error: 'شماره نسخه و نوع پلتفرم الزامی است.' });
    }

    // Compute SHA-256 Checksum
    const sha256 = await calculateFileHash(req.file.path);

    const newRelease = db.addRelease({
      title: title || `نرسیس گیت‌وی نسخه ${version}`,
      version: version.trim(),
      platform: platform.trim().toLowerCase(),
      arch: (arch || 'universal').trim().toLowerCase(),
      releaseType: (releaseType || 'stable').trim().toLowerCase(),
      filename: req.file.filename,
      originalName: req.file.originalname,
      fileSize: req.file.size,
      sha256,
      changelog: changelog || '',
      isLatest: isLatest === 'true' || isLatest === true,
      isVisible: isVisible === 'true' || isVisible === true
    });

    res.status(201).json({
      success: true,
      message: 'نسخه جدید با موفقیت بارگذاری و ثبت گردید.',
      release: newRelease
    });
  } catch (err) {
    console.error('[UPLOAD ERROR]', err);
    res.status(500).json({ error: 'خطا در بارگذاری فایل: ' + err.message });
  }
});

// PUT /api/admin/releases/:id
router.put('/releases/:id', requireAdmin, (req, res) => {
  const { id } = req.params;
  const updates = req.body;

  if (updates.isLatest !== undefined) updates.isLatest = Boolean(updates.isLatest);
  if (updates.isVisible !== undefined) updates.isVisible = Boolean(updates.isVisible);

  const updated = db.updateRelease(id, updates);
  if (!updated) {
    return res.status(404).json({ error: 'نسخه مورد نظر پیدا نشد.' });
  }

  res.json({ success: true, message: 'تغییرات با موفقیت ذخیره شد.', release: updated });
});

// DELETE /api/admin/releases/:id
router.delete('/releases/:id', requireAdmin, (req, res) => {
  const { id } = req.params;
  const removed = db.deleteRelease(id);

  if (!removed) {
    return res.status(404).json({ error: 'نسخه مورد نظر پیدا نشد.' });
  }

  // Delete physical file from disk if it exists
  const filePath = path.join(UPLOAD_DIR, removed.filename);
  if (fs.existsSync(filePath)) {
    try {
      fs.unlinkSync(filePath);
    } catch (e) {
      console.warn('[DELETE] Could not remove physical file:', e.message);
    }
  }

  res.json({ success: true, message: 'نسخه و فایل مربوطه با موفقیت حذف شدند.' });
});

// ===================== SETTINGS & BACKUP =====================

// GET /api/admin/settings
router.get('/settings', requireAdmin, (req, res) => {
  res.json(db.getSettings());
});

// PUT /api/admin/settings
router.put('/settings', requireAdmin, (req, res) => {
  const updated = db.updateSettings(req.body);
  res.json({ success: true, message: 'تنظیمات سایت با موفقیت به‌روزرسانی شد.', settings: updated });
});

// GET /api/admin/export
router.get('/export', requireAdmin, (req, res) => {
  const backupJson = db.exportBackup();
  const filename = `narcic-backup-${new Date().toISOString().slice(0, 10)}.json`;
  res.setHeader('Content-Disposition', `attachment; filename="${filename}"`);
  res.setHeader('Content-Type', 'application/json');
  res.send(backupJson);
});

export default router;
