#!/bin/bash
# ==============================================================================
# Narcic Gateway Server - One-Click Deployment Script for Linux (Ubuntu/Debian)
# اسکریپت نصب و راه‌اندازی خودکار سرور نرسیس گیت‌وی
# ==============================================================================

set -e

GREEN='\033[032m'
CYAN='\033[036m'
YELLOW='\033[1;33m'
RED='\033[031m'
NC='\033[0m'

echo -e "${CYAN}====================================================${NC}"
echo -e "${CYAN}   🛡️  Narcic Gateway Official Server Setup          ${NC}"
echo -e "${CYAN}   نصب خودکار وب‌سایت و پنل مدیریت نرسیس گیت‌وی       ${NC}"
echo -e "${CYAN}====================================================${NC}"

# Check if running as root
if [ "$EUID" -ne 0 ]; then
  echo -e "${YELLOW}[!] لطفاً اسکریپت را با دسترسی root یا sudo اجرا نمایید.${NC}"
  exit 1
fi

# 1. Update packages & install Node.js if missing
if ! command -v node &> /dev/null; then
  echo -e "${CYAN}[1/4] در حال نصب Node.js...${NC}"
  curl -fsSL https://deb.nodesource.com/setup_22.x | bash -
  apt-get install -y nodejs
else
  echo -e "${GREEN}[✔] Node.js از قبل نصب است: $(node -v)${NC}"
fi

# 2. Install dependencies
echo -e "${CYAN}[2/4] نصب پکیج‌های پروژه...${NC}"
npm install --production

# 3. Create required persistent directories
mkdir -p data uploads/releases

# 4. Setup systemd service
SERVICE_PATH="/etc/systemd/system/narcic-gateway.service"
CURRENT_DIR=$(pwd)

echo -e "${CYAN}[3/4] ساخت و فعال‌سازی سرویس systemd...${NC}"

cat > $SERVICE_PATH <<EOF
[Unit]
Description=Narcic Gateway Web & Download Server
After=network.target

[Service]
Type=simple
User=root
WorkingDirectory=$CURRENT_DIR
ExecStart=/usr/bin/node server.js
Restart=always
RestartSec=10
Environment=NODE_ENV=production
Environment=PORT=3000

[Install]
WantedBy=multi-user.target
EOF

systemctl daemon-reload
systemctl enable narcic-gateway
systemctl restart narcic-gateway

echo -e "${CYAN}[4/4] وضعیت سرویس:${NC}"
systemctl status narcic-gateway --no-pager -l

echo ""
echo -e "${GREEN}====================================================${NC}"
echo -e "${GREEN}🎉 سرور نرسیس گیت‌وی با موفقیت راه‌اندازی شد!        ${NC}"
echo -e "${GREEN}====================================================${NC}"
echo -e "🌐 آدرس وب‌سایت:     http://YOUR_SERVER_IP:3000"
echo -e "⚙️  پنل مدیریت:      http://YOUR_SERVER_IP:3000/admin"
echo -e "👤 کاربر پیش‌فرض:    admin"
echo -e "🔑 رمز پیش‌فرض:      admin123"
echo ""
echo -e "${YELLOW}نکته برای اتصال دامنه و SSL (Nginx Reverse Proxy):${NC}"
echo "می‌توانید ترافیک پورت 80 و 443 را با Nginx به پورت 3000 هدایت کنید:"
echo "proxy_pass http://127.0.0.1:3000;"
echo "client_max_body_size 500M;"
