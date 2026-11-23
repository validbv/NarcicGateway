import 'dotenv/config';
import express from 'express';
import cors from 'cors';
import cookieParser from 'cookie-parser';
import path from 'path';
import { fileURLToPath } from 'url';
import apiRoutes from './server/routes/api.js';
import adminRoutes from './server/routes/admin.js';
import { initAdminAuth } from './server/auth.js';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const app = express();
const PORT = process.env.PORT || 3000;

// Initialize default admin credentials if not set
initAdminAuth();

// Standard middlewares
app.use(cors());
app.use(express.json({ limit: '10mb' }));
app.use(express.urlencoded({ extended: true, limit: '10mb' }));
app.use(cookieParser());

// Trust reverse proxy (for Nginx / Cloudflare / Caddy IP forwarding)
app.set('trust proxy', 1);

// API Routes
app.use('/api', apiRoutes);
app.use('/api/admin', adminRoutes);

// Direct download shorthand: /download/:id -> /api/download/:id
app.get('/download/:id', (req, res) => {
  res.redirect(`/api/download/${req.params.id}`);
});

// Admin panel direct URL
app.get('/admin', (req, res) => {
  res.sendFile(path.join(__dirname, 'public', 'admin.html'));
});

// Serve static assets from public/
app.use(express.static(path.join(__dirname, 'public')));

// Catch-all route to serve landing page
app.get('*', (req, res) => {
  res.sendFile(path.join(__dirname, 'public', 'index.html'));
});

// Error handling middleware
app.use((err, req, res, next) => {
  console.error('[SERVER ERROR]', err);
  if (err.code === 'LIMIT_FILE_SIZE') {
    return res.status(400).json({ error: 'حجم فایل بیش از حد مجاز (۵۰۰ مگابایت) است.' });
  }
  res.status(500).json({ error: 'خطای غیرمنتظره در سرور رخ داده است.' });
});

app.listen(PORT, '0.0.0.0', () => {
  console.log(`====================================================`);
  console.log(`🛡️  Narcic Gateway Official Server is Running!`);
  console.log(`🌐 Public Website:  http://localhost:${PORT}`);
  console.log(`⚙️  Admin Panel:     http://localhost:${PORT}/admin`);
  console.log(`📦 Port:            ${PORT}`);
  console.log(`====================================================`);
});
