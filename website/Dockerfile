FROM node:22-alpine

# Set working directory
WORKDIR /app

# Install dependencies first for better caching
COPY package*.json ./
RUN npm ci --only=production

# Copy application files
COPY . .

# Ensure data and uploads directories exist with proper permissions
RUN mkdir -p /app/data /app/uploads/releases

# Expose default port
EXPOSE 3000

# Environment variables defaults
ENV PORT=3000 \
    NODE_ENV=production

# Persist data and uploaded releases
VOLUME ["/app/data", "/app/uploads"]

# Run server
CMD ["node", "server.js"]
