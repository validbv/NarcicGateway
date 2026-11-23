import crypto from 'crypto';
import db from './db.js';

const SECRET_KEY = process.env.JWT_SECRET || 'narcic-gateway-secret-token-2026-secure-key';

export function hashPassword(password, salt) {
  if (!salt) {
    salt = crypto.randomBytes(16).toString('hex');
  }
  const hash = crypto.pbkdf2Sync(password, salt, 10000, 64, 'sha512').toString('hex');
  return { hash, salt };
}

export function verifyPassword(password, hash, salt) {
  const check = crypto.pbkdf2Sync(password, salt, 10000, 64, 'sha512').toString('hex');
  return check === hash;
}

export function createToken(username) {
  const payload = {
    user: username,
    exp: Date.now() + 1000 * 60 * 60 * 24 * 7 // 7 days
  };
  const data = Buffer.from(JSON.stringify(payload)).toString('base64url');
  const signature = crypto.createHmac('sha256', SECRET_KEY).update(data).digest('base64url');
  return `${data}.${signature}`;
}

export function verifyToken(token) {
  if (!token || typeof token !== 'string') return null;
  const parts = token.split('.');
  if (parts.length !== 2) return null;

  const [data, signature] = parts;
  const expectedSig = crypto.createHmac('sha256', SECRET_KEY).update(data).digest('base64url');

  if (crypto.timingSafeEqual(Buffer.from(signature), Buffer.from(expectedSig))) {
    try {
      const payload = JSON.parse(Buffer.from(data, 'base64url').toString('utf8'));
      if (payload.exp && payload.exp > Date.now()) {
        return payload;
      }
    } catch {
      return null;
    }
  }
  return null;
}

// Initialize admin password if not set
export function initAdminAuth() {
  const admin = db.getAdmin();
  if (!admin.passwordHash || !admin.salt) {
    const defaultPassword = process.env.ADMIN_PASSWORD || 'NrG#2026!SecuRe$987x';
    const defaultUser = process.env.ADMIN_USER || 'NarcicAdmin_98X';
    const { hash, salt } = hashPassword(defaultPassword);
    db.updateAdmin({
      username: admin.username || defaultUser,
      passwordHash: hash,
      salt: salt
    });
    console.log(`[AUTH] Admin initialized. Username: ${admin.username || defaultUser}`);
  }
}

// Middleware to authenticate admin requests
export function requireAdmin(req, res, next) {
  const token = req.cookies?.narcic_token || (req.headers.authorization?.replace(/^Bearer\s+/i, ''));
  const user = verifyToken(token);

  if (!user) {
    return res.status(401).json({ error: 'عدم دسترسی: لطفاً وارد حساب مدیریت شوید.' });
  }

  req.adminUser = user;
  next();
}
