import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const target = env.TABLEHUB_API_TARGET || 'http://localhost:8083';
  // /ws carries the STOMP live-board updates
  const proxy = { '/api': target, '/ws': { target: target.replace(/^http/, 'ws'), ws: true } };
  return { plugins: [react()], server: { proxy }, preview: { proxy } };
});
