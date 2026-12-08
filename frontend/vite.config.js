import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const proxy = { '/api': env.TABLEHUB_API_TARGET || 'http://localhost:8083' };
  return { plugins: [react()], server: { proxy }, preview: { proxy } };
});
